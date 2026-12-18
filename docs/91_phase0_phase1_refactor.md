# 91. Phase 0 与 Phase 1 架构重构：原子通知快照、唯一安全门卫与统一订单状态机

## 1. 重构动因

经过多轮现网修复后，核心链路虽然在功能上逐步完善，但状态与风控仍分散在两个巨型 Android 服务类中：

1. **`KeyNotificationBridgeService` 半更新与多源字段漂移**：原由约 28 个独立的 `static volatile` 字段拼装通知连接态、当前/备用按钮、行驶状态与锁态提示；多路写入或局部清理时容易留下半更新组合态，同时内部又维护了一套 `isControlBlocked()`。
2. **`PassiveKeyService` 控制链路碎片化**：`PendingControl`、上锁 6 秒旧 token 复核（`lockDeliveryRetry*`）、补发后 6 秒官方锁态验证（`lockVerify*`）以及 3 分钟“上锁未确认”告警（`lockUnconfirmedAlert*`）分别用平铺布尔/时间戳字段管理；手动与自动两条车控路径也各自校验安全保护。
3. **构建脚本与诊断环境信息耦合**：`build.sh` 手动列举纯 Java 源文件与测试类，新增纯 Java 类时易漏编或漏跑测试；`DiagnosticLog` 进程级缓存旧的官方客户端版本信息。

## 2. Phase 0 清理与基建加固

1. **自动扫描纯 Java 源码与全量单测（`GeelyKeyRadarApp/build.sh`）**：
   - 自动扫描不含 Android/AndroidX 导入及显式 `android.` 包引用的纯 Java 类进行离线编译；
   - 自动发现并执行 `tests/com/luca/geelykeyradar/*Test.java` 全部纯逻辑测试。
2. **清理 0 调用死代码与过期说明**：
   - `GeelyBridge.java` 移除废弃的 `ACTION_NOTIFICATION_CTRL`、`ACTION_REMOTE_VIEW_CLICK`、`EXTRA_CMD`、`CTRL_*`、`toDk15Cmd()`、`sendControlFallback()`；
   - `VehicleIdentityStore.java` 移除未使用的 `KEY_SCAN_STABILITY_MODE`、`isScanStabilityModeEnabled()`、`setScanStabilityModeEnabled()`；
   - `KeyNotificationBridgeService.java` 移除未使用的 `cachedContentPi`、`triggerContentIntentWakeup()`、`PACKAGE_CONNECTED_MAP` 与 `extractAndInspectTextFromAction()`；
   - `PassiveKeyService.java` 与 `README.md` 同步清理残留的旧 `AppWidget` 过期描述。
3. **动态环境诊断（`DiagnosticLog.java`）**：
   - 新增 `currentEnvironment()`，在导出日志与动作快照时实时查询当前活跃或已安装官方客户端版本，消除进程常驻期间官方端升级后日志版本号滞留旧值的问题。

## 3. Phase 1 核心纯 Java 抽象与接入

### 3.1 `OfficialKeySnapshot`（原子通知快照）

- 将 `KeyNotificationBridgeService` 原先分散的连接态、当前/备用 `ButtonToken`、`gattAuthReady`、`parkStatus`、`lockHint`、诊断文案等统一收拢到不可变对象 `OfficialKeySnapshot`，并通过 `SNAPSHOT_LOCK` 原子发布替换 `currentSnapshot`。
- 解析阶段使用局部暂存对象 `ParsedTextHints` 汇总可见文本提示，整棵视图解析完毕后才一次性生成新快照；`cleared(keepListenerConnected, clearHistoricalFallback)` 统一执行通知移除或断连清理，保证不会出现半更新状态。
- `ControlTokenStatus` 收归为 `OfficialKeySnapshot.ControlTokenStatus`，消除服务内重复定义。

### 3.2 `SafetyGuard`（唯一车控安全门卫）

- 统一收口 `总开关 -> 插线禁控 -> 行驶保护 -> 蓝牙权限 -> 蓝牙开关 -> 官方端安装 ->（仅自动路径）身份完整度与自动解闭锁分开关` 的优先级校验。
- 删除 `KeyNotificationBridgeService.isControlBlocked()`，`KeyNotificationBridgeService` 仅校验主线程与 `currentSnapshot.isReadyForDispatch()`；`PassiveKeyService.beginControl()`、`processPendingControl()` 与 `manualControlBlockReason()` 统一经 `evaluateSafetyGuard(...)` 调用 `SafetyGuard.evaluate(...)`。

### 3.3 `ControlOrderRunner`（统一车控订单状态机）

- 将 `PendingControl`、等待阻塞节流、上锁 6 秒旧 token 复核、6 秒官方锁态验证与 3 分钟未确认告警收拢为单状态机（`Stage`: `IDLE / WAIT_DISPATCH / WAIT_RETRY / WAIT_VERIFY`）。
- 任意新订单（`beginDispatch`）、手动控制抢占（`onManualControlStarting`）或服务停止/禁用（`resetAll`）均可原子撤销前一轮遗留的复核、验证与告警。
- `PassiveKeyService.resolveLockOrderTick(now)` 通过 `orderRunner.evaluateTick(...)` 驱动状态流转，保留原有全部 `DiagnosticLog` 事件名与诊断字段格式，确保线上日志解析向后兼容。

## 4. 验证情况

- 新增纯 Java 单元测试：`OfficialKeySnapshotTest`、`SafetyGuardTest`、`ControlOrderRunnerTest`；
- `SKIP_INSTALL=1 ... bash build.sh` 全量 57 组纯逻辑单测 + `VersionNamingTest` 全部通过；
- APK 离线编译、DEX 生成与签名对齐通过（输出 `GeelyPassiveKey-v4.6.48-min-654.apk`）。
