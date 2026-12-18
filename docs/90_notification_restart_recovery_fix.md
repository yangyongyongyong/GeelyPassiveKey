# 90. 官方 App 杀后台重开后通知按钮识别与恢复修复

## 1. 问题背景

当吉利银河（`com.geelygalaxy.customer` 2.0.0）等官方 App 被杀后台并重新打开时，可能出现以下问题：

1. **死进程历史按钮残留**：`onNotificationRemoved` 与空列表清零仅清理 `cached*`，未清理 `lastKnown*`（以及 Android < 34 的持久化缓存），导致官方动态 `BroadcastReceiver` 随进程死亡后仍误判“缓存可用”或向死进程空投。
2. **仅解析单个 `RemoteViews`**：`applyGeelyNotification` 原先仅选择 `bigContentView != null ? bigContentView : contentView`，当官方通知同时存在两种视图但按钮或状态仅落在其中之一时会被直接漏掉。
3. **占位通知污染候选与同毫秒重建阻塞**：
   - 无 `RemoteViews` 且无标准 `Action` 的空壳通知会在 `onNotificationPosted` 提前写入 `lastParsedCandidateScore`，抢占或阻塞后续有效通知；
   - 空档期触发 `removeCurrent()` 后，官方 App 同毫秒内重建 `id=5` 可能被 `NotificationEpoch.begin` 拦截，或被 `scanExistingNotifications` 的 250ms 去重跳过。
4. **RemoteViews 按钮定位与补扫缺口**：
   - 按资源 ID 找到隐藏或无监听的子 View 时会短路跳过文本扫描与安全父容器点击；
   - `rescanIfMissing` 在 `geelyNotificationPresent == true` 时即停止，即使 `geelyBleConnected` / `gattAuthReady` 已就绪但当前按钮仍为空也不再重扫；
   - `PassiveKeyService.manualControlBlockReason()` 在报错“未找到通知按钮”前未同步刷新活动通知。

## 2. 修复内容

- **`NotificationEpoch`**：新增 `beginFromActiveScan(key, postTime)`，主动从 `getActiveNotifications()` 读到的活跃通知在时间戳不早于旧快照时允许恢复解析。
- **`NotificationCandidatePolicy`**：
  - 新增 `isActionableNotification(...)`，过滤空分组摘要和无视图/无动作占位通知；
  - 新增 `shouldRescanForButtons(...)`，在通知缺失或官方已连接/鉴权就绪但无当前按钮时允许周期重扫。
- **`KeyNotificationBridgeService`**：
  - `clearOfficialNotification(boolean clearHistoricalFallback)` 在通知确认移除、空扫描或监听断开时同步清理 `lastKnown*`（移除/空扫描时一并清理持久化旧 token）；
  - `applyGeelyNotification` 合并解析 `bigContentView`、`contentView`、`headsUpContentView` 与标准 `Notification.Action`；
  - 按 ID 匹配的按钮仅在可见且自身或其专属父容器可点击/带 `PendingIntent` 时采信，否则回退可见文本或 `contentDescription` 扫描；
  - 按官方 `versionCode` 变化自动淘汰 `NOTIF_IDS_BY_PKG` 与 `pkgContextCache`，`RemoteViews.apply` 失败时刷新包上下文重试；
  - `refreshActiveNotifications()` 强制跳过 250ms 去重重扫，并开放 `isFastRescanActive()`。
- **`PassiveKeyService`**：
  - `manualControlBlockReason()` 在判断通知、连接与按钮前先同步调用 `refreshActiveNotifications()`，并按真实官方 App 名称提示未找到按钮；
  - `processPendingControl()` 处于 `WAIT_BUTTON` 且尚未运行高频补扫时主动拉起 `requestFastRescan`。

## 3. 云端日志 `4217a66c`（2026-12-17）实证补强

从 Cloudflare 日志服务拉取用户上报 `4217a66c-8a99-4c11-9fd7-53a10a6de109`（`GPK-EC54-FACD-A231-941F-B125` / `vivo V2426A` / `v4.6.47-min(653)`，`note="靠近了，为什么没有自动解锁？但是我听到车上连接车钥匙的声音了"`）确认了另一条同源根因：

- 银河 `1.56.1` 与 `2.0.0` 使用**相同的通知布局资源 ID**（`0x7f0d0003` / `0x7f0d0004`），但按钮控件 ID 从 `0x7f0a10c6..10cb` 整体偏移为 `0x7f0a11b8..11bd`。
- 当本应用服务进程常驻期间官方 App 升级或覆盖重装时，静态 `NOTIF_IDS_BY_PKG` 与 `pkgContextCache` 仍保留旧 `PackageContext`（持旧 APK 资产句柄），导致 `RemoteViews.apply(inflateCtx)` 未抛异常却展开了旧版静态树、所有新 `viewId` 的点击动作落空，出现 `official_connected=true`、`notification_parse=PUBLIC_OK` 但 `unlock_button=NONE lock_button=NONE` 的 `WAIT_BUTTON` 超时。
- 本次补强将包变更判定扩展为 `versionCode:lastUpdateTime:sourceDir` 指纹；当检测到看似“已连接”却无任何可点击按钮时强制刷新包上下文与资源 ID 重试展开，并在反射 `mActions` 兜底中动态按 `getResourceEntryName(viewId)` 匹配按钮名。
