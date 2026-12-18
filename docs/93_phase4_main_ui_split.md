# 93. Phase 4 架构重构：主界面纯文本格式化器与 Wi-Fi 设置交互协调器

## 1. 重构背景

在完成 `KeyNotificationBridgeService` 与 `PassiveKeyService`（Phase 0–3）的核心状态机收口后，`MainActivity`（4,238 行）仍直接承载了大量可复用的状态文案拼装与独立的 Wi-Fi 省电交互弹窗逻辑：

1. **纯状态格式化内嵌 Activity**：连续扫描时间线、中断原因中文映射、蓝牙扫描真实状态、Wi-Fi 省电宽限摘要与动作快照空间占用均以 `private static` 方法留在 `MainActivity`，无法纳入纯 Java 单测。
2. **Wi-Fi 省电卡片与弹窗占据约 600 行**：双通道开关监听、权限申请/系统定位跳转、多选 SSID/BSSID 弹窗与状态行更新混在主 Activity 中；且原 `refreshUi()` 中仅同步了 `wifiPauseSwitch`，漏同步 `wifiNearbySwitch`。

## 2. 本阶段改动

### 2.1 `MainUiFormatters`（纯 Java）
- 收拢 `scanContinuityLine`、`formatWallTime`、`formatDuration`、`interruptReasonLabel`、`scanStateText`、`wifiPauseStatusShort`、`wifiPauseStatusLine`、`nearbyStatusLabel` 与 `formatActionSnapshotHealth`。
- 所有函数仅接收基础类型与字符串参数，不依赖 Android 类，可直接在离线单测中验证全部分支。

### 2.2 `WifiSettingsCoordinator`（Android UI 协调器）
- 接管控制页「Wi-Fi 驻留省电」卡片搭建、`REQUEST_WIFI_SSID_PERMISSION` / `REQUEST_WIFI_NEARBY_PERMISSION` 权限回调、当前网络记录、多选 SSID/BSSID 弹窗及双通道状态渲染。
- 在 `refresh(status)` 中同步刷新 `wifiPauseSwitch` 与 `wifiNearbySwitch` 的勾选/禁用状态，修复原 `MainActivity` 仅同步主通道开关的遗漏。
- `MainActivity` 从 4,238 行精简至 ~3,570 行。

## 3. 验证情况

- 新增纯 Java 单元测试 `MainUiFormattersTest`，覆盖连续扫描时长、中断码映射、5 类蓝牙扫描状态、Wi-Fi 宽限文案与动作快照 KiB/MiB 格式化；
- 全量 **61 组**纯逻辑单测 + `VersionNamingTest` + APK 离线编译签名全部通过。
