# 92. Phase 2 与 Phase 3 架构重构：Wi-Fi 省电状态机、常驻通知文案纯化与 GATT 会话控制器

## 1. 重构背景

在 Phase 0 + Phase 1 收口通知快照、唯一安全门卫和车控订单状态机后，`PassiveKeyService` 仍内嵌两块高度状态化的子系统与一组嵌套业务文案分支：

1. **Wi-Fi 驻留省电双通道（22 个分散字段）**：已连接 SSID 采样/脱敏宽限、附近 AP 扫描/丢失宽限、亮屏 20 秒全速恢复窗口以及 `ConnectivityManager.NetworkCallback` 回调散落在主服务多处；旧代码中 `Status.wifiPaused` 还曾重复赋值，且双通道共存时状态归因只能在宿主大函数内联维护。
2. **前台常驻通知文案决策树**：上锁未确认告警、通知监听掉绑恢复、Wi-Fi 省电脱敏宽限与插线禁控仍在 `PassiveKeyService.updateNotificationIfNeeded()` 内以长链条 `if/else` 拼装，无法脱离 Android `NotificationManager` 单测。
3. **GATT 连接态测距与 DK1.5 鉴权观察通道（20 余个分散字段）**：旁路 `AUTH_OBSERVING` 与正常 `RSSI_POLLING` 共用 `activeGatt` 与多个离散布尔/时间戳字段，容易在建连失败、断连回声广播或鉴权晋升时遗留半更新状态。

## 2. Phase 2 改动：`WifiPauseState` + `WifiPauseController` + `ServiceNotificationText`

### 2.1 `WifiPauseState`（纯 Java）
- 统一托管「已连接指定 Wi-Fi」与「附近存在指定 Wi-Fi」配置、采样到期门控、读取失败宽限（脱敏 2 分钟 / 未连接 20 秒 / 附近丢失 180 秒）、车辆安静门限（90 秒）以及亮屏 20 秒临时 `LOW_LATENCY` 窗口。
- `evaluate(...)` 输出互斥归因的 `EvalResult`（已连接通道命中时 `byConnected=true, byNearby=false`），同时提供脱敏后的通知栏省电文案 `notificationSummary()`。

### 2.2 `WifiPauseController`（Android 封装）
- 封装 `ConnectivityManager.NetworkCallback` 注册注销与 300ms 防抖重算、`WifiSsidReader` / `WifiNearbyScanner` 采样、`VehicleIdentityStore` 配置持久化以及 `PassiveKeyService.Status` 填充。
- `PassiveKeyService` 通过 `WifiPauseController.Host` 回调交互，删除 22 个 `wifi*` 成员变量与 4 个不再直接使用的 `android.net.*` 导入。

### 2.3 `ServiceNotificationText`（纯 Java）
- 收拢前台常驻通知主文优先级：`上锁未确认告警 > 服务关闭 > 通知使用权缺失 > 监听掉绑恢复/未绑定 > 未连车（Wi-Fi省电/插线禁控/学习中/等待连接） > 已连接区域`。
- `PassiveKeyService.updateNotificationIfNeeded()` 仅构造 `ServiceNotificationText.Input` 并保留 10 分钟低频保活与文案去重逻辑。

## 3. Phase 3 改动：`GattSessionState` + `GattSessionController`

### 3.1 `GattSessionState`（纯 Java）
- 严格区分 `IDLE / AUTH_OBSERVING / RSSI_POLLING` 三种阶段，统一管理 `attemptId`、连接重试冷却（4.5 秒）、RSSI 停更检测（6 秒）、采样响应过期/无效判定、自关闭 5 秒防回声保护（`shouldBypassSelfEcho`）以及 `cmdId=5` 单次鉴权消费与晋升（`promoteToRssi`）。
- 建连尚未成功即失败时调用 `resetToIdleWithoutCloseEcho()`，避免错误触发自关闭回声过滤。

### 3.2 `GattSessionController`（Android 封装）
- 统一管理 `BluetoothGatt` 句柄、`BluetoothGattCallback`（含 Android 13+ `onCharacteristicChanged(..., value)` 重载）、4 个关联 `Handler` 任务（连接超时、旁路避让启动、观察超时、RSSI 轮询）与 2M PHY / 优先级恢复。
- `PassiveKeyService` 删除 21 个分散的 GATT/Auth 字段、1 个未使用的 `GATT_POLL_MS` 常量以及 7 个 `BluetoothGatt*`/`UUID` 导入，主服务代码规模从重构前的 5,358 行降至 ~4,615 行。

## 4. 验证情况

- 新增纯 Java 单元测试：
  - `WifiPauseStateTest`（已连接稳定期与双宽限、附近通道与 90 秒车辆安静拦截、互斥归因与 20 秒亮屏全速窗口、任务阻塞/总开关清理）
  - `ServiceNotificationTextTest`（告警最高优先级、权限与掉绑宽限、Wi-Fi 脱敏文案、插线禁控仍在扫描提示）
  - `GattSessionStateTest`（旁路鉴权观察与晋升、RSSI 响应分类与停更、自关闭防回声与失败建连隔离、冷却与优先级）
- 全量 60 组纯逻辑单测 + `VersionNamingTest` + APK 离线编译签名全部通过。
