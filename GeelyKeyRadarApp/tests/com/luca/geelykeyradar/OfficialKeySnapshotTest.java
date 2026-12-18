package com.luca.geelykeyradar;

/** 验证官方通知栏不可变快照的隔离清理、就绪门控、token 年龄与行驶窗口。 */
public final class OfficialKeySnapshotTest {

    /** 运行全部 OfficialKeySnapshot 单元测试。 */
    public static void main(String[] args) {
        emptySnapshotBaseline();
        clearedIsolatesHistoricalFallback();
        gattAuthAndBluetoothGates();
        drivingWindowRespectsNinetySeconds();
        tokenStatusAndDiagnostics();
        immutableTransitionsDoNotMutatePrevious();
        System.out.println("OfficialKeySnapshotTest passed");
    }

    /** 空快照处于未就绪状态且不携带任何可用按钮。 */
    private static void emptySnapshotBaseline() {
        OfficialKeySnapshot empty = OfficialKeySnapshot.EMPTY;
        check(!empty.listenerConnected, "初始监听未连接");
        check(!empty.notificationPresent, "初始通知不存在");
        check(!empty.isOfficialConnected(true), "空快照不应判定已连接");
        check(!empty.isReadyForDispatch(), "空快照不应允许分发");
        check(!empty.hasControlIntent(PassiveKeyLogic.Action.UNLOCK), "空快照无解锁意图");
        check(!empty.hasControlIntent(PassiveKeyLogic.Action.LOCK), "空快照无上锁意图");
        check(!empty.hasAnyCurrentControlIntent(), "空快照无当前按钮");
        check(!empty.hasBothCurrentTokens(), "空快照未同时具备两枚按钮");
        check(OfficialKeySnapshot.tokenAge(10_000L, 0L) == -1L, "未记录捕获时间应返回 -1");
    }

    /** 官方通知被移除后，clearHistoricalFallback=true 必须连带丢弃已死进程留下的备用按钮。 */
    private static void clearedIsolatesHistoricalFallback() {
        OfficialKeySnapshot.ButtonToken curUnlock =
                new OfficialKeySnapshot.ButtonToken("viewU", "piU", 1_000L, "broadcast-official");
        OfficialKeySnapshot.ButtonToken curLock =
                new OfficialKeySnapshot.ButtonToken("viewL", "piL", 1_000L, "broadcast-official");
        OfficialKeySnapshot active = new OfficialKeySnapshot(
                true, true, OfficialBrandPolicy.PKG_GALAXY, true, true,
                curUnlock, curLock, curUnlock, curLock,
                "行驶中", 2_000L, "UNLOCKED", 2_000L,
                "ok", "PUBLIC_OK", 2_000L);

        OfficialKeySnapshot keepFallback = active.cleared(true, false);
        check(!keepFallback.notificationPresent, "清空后通知存在标记应关闭");
        check(!keepFallback.bleConnected, "清空后蓝牙连接标记应关闭");
        check(keepFallback.listenerConnected, "keepListenerConnected=true 时应保留监听状态");
        check(keepFallback.gattAuthReady, "清理通知不得擅自抹掉独立 GATT 鉴权标志");
        check(!keepFallback.currentUnlock.isAvailable(), "当前解锁按钮必须清空");
        check(!keepFallback.currentLock.isAvailable(), "当前上锁按钮必须清空");
        check(keepFallback.fallbackUnlock.isAvailable(), "不丢弃备用按钮时应保留历史解锁");
        check(keepFallback.fallbackLock.isAvailable(), "不丢弃备用按钮时应保留历史上锁");
        check(keepFallback.buttonCaptureDiag.contains("缓存官方按钮可用"), "保留缓存时文案应提示缓存可用");

        OfficialKeySnapshot wiped = active.cleared(false, true);
        check(!wiped.listenerConnected, "keepListenerConnected=false 时应标记监听断开");
        check(!wiped.fallbackUnlock.isAvailable(), "彻底清理必须丢弃历史解锁备用按钮");
        check(!wiped.fallbackLock.isAvailable(), "彻底清理必须丢弃历史上锁备用按钮");
        check(wiped.lockHint.isEmpty() && wiped.lockHintAtMs == 0L, "清理后不得保留旧锁态提示");
        check("行驶中".equals(wiped.parkStatus), "独立行驶状态应在有效期内保留");
        check(!wiped.hasControlIntent(PassiveKeyLogic.Action.LOCK), "无备用且通知不存在时不得允许控制");
        check("官方钥匙通知未就绪".equals(wiped.buttonCaptureDiag), "无缓存时应提示官方钥匙通知未就绪");
    }

    /** 系统蓝牙关闭时即使通知或 GATT 标记还在，也绝不判定官方已连接。 */
    private static void gattAuthAndBluetoothGates() {
        OfficialKeySnapshot.ButtonToken fbLock =
                new OfficialKeySnapshot.ButtonToken(null, "piLock", 0L, "broadcast-official");
        OfficialKeySnapshot gattOnly = new OfficialKeySnapshot(
                false, false, "", false, true,
                OfficialKeySnapshot.ButtonToken.NONE, OfficialKeySnapshot.ButtonToken.NONE,
                OfficialKeySnapshot.ButtonToken.NONE, fbLock,
                "", 0L, "", 0L, "", "CLEARED", 0L);

        check(!gattOnly.isOfficialConnected(false), "系统蓝牙关闭时必须视为未连接");
        check(gattOnly.isOfficialConnected(true), "蓝牙开启且 GATT 鉴权就绪时视为已连接");
        check(gattOnly.isReadyForDispatch(), "GATT 鉴权就绪允许直接分发");
        check(gattOnly.hasControlIntent(PassiveKeyLogic.Action.LOCK), "GATT 就绪允许使用备用上锁按钮");
        check(!gattOnly.hasCurrentControlIntent(PassiveKeyLogic.Action.LOCK), "历史备用不得冒充当前可见按钮");

        OfficialKeySnapshot listenerOnly = OfficialKeySnapshot.EMPTY.withListenerConnected(true);
        check(!listenerOnly.isReadyForDispatch(), "仅监听在线但无通知与 GATT 时不可分发");
    }

    /** 行驶中状态严格受 90 秒有效期约束，超时或时钟回退不误拦截。 */
    private static void drivingWindowRespectsNinetySeconds() {
        OfficialKeySnapshot driving = new OfficialKeySnapshot(
                true, true, OfficialBrandPolicy.PKG_GALAXY, true, false,
                OfficialKeySnapshot.ButtonToken.NONE, OfficialKeySnapshot.ButtonToken.NONE,
                OfficialKeySnapshot.ButtonToken.NONE, OfficialKeySnapshot.ButtonToken.NONE,
                "行驶中", 10_000L, "", 0L, "", "PUBLIC_OK", 10_000L);

        check(driving.isDriving(10_000L), "刚观测到行驶中应生效");
        check(driving.isDriving(99_999L), "89.999 秒内仍属于行驶中");
        check(!driving.isDriving(100_000L), "到达 90 秒边界必须过期");
        check(!driving.isDriving(9_000L), "早于观测时间不得误判为行驶中");

        OfficialKeySnapshot parked = new OfficialKeySnapshot(
                true, true, OfficialBrandPolicy.PKG_GALAXY, true, false,
                OfficialKeySnapshot.ButtonToken.NONE, OfficialKeySnapshot.ButtonToken.NONE,
                OfficialKeySnapshot.ButtonToken.NONE, OfficialKeySnapshot.ButtonToken.NONE,
                "已驻车", 10_000L, "", 0L, "", "PUBLIC_OK", 10_000L);
        check(!parked.isDriving(10_500L), "已驻车状态不应判定行驶中");
    }

    /** 验证按钮年龄快照、诊断拼装与动作就绪判断。 */
    private static void tokenStatusAndDiagnostics() {
        OfficialKeySnapshot.ButtonToken curUnlock =
                new OfficialKeySnapshot.ButtonToken("vU", null, 5_000L, "none");
        OfficialKeySnapshot.ButtonToken fbLock =
                new OfficialKeySnapshot.ButtonToken(null, "piL", 1_000L, "service-official");
        OfficialKeySnapshot snap = new OfficialKeySnapshot(
                true, true, OfficialBrandPolicy.PKG_CONSUMER, true, false,
                curUnlock, OfficialKeySnapshot.ButtonToken.NONE,
                curUnlock, fbLock,
                "", 0L, "UNLOCKED", 6_000L,
                OfficialKeySnapshot.buildButtonCaptureDiag(true, curUnlock, curUnlock,
                        OfficialKeySnapshot.ButtonToken.NONE, fbLock),
                "PUBLIC_OK", 6_000L);

        check(snap.hasCurrentControlIntent(PassiveKeyLogic.Action.UNLOCK), "当前解锁 View 应可用");
        check(!snap.hasCurrentControlIntent(PassiveKeyLogic.Action.LOCK), "当前上锁按钮缺失");
        check(snap.hasAnyCurrentControlIntent(), "至少有一个当前按钮");
        check(!snap.hasBothCurrentTokens(), "缺少当前上锁时不应判定双按钮齐全");
        check(snap.buttonCaptureDiag.contains("通知栏状态=已连接"), "诊断应包含连接状态");
        check(snap.buttonCaptureDiag.contains("解锁按钮=View已就绪"), "诊断应反映 View 就绪");
        check(snap.buttonCaptureDiag.contains("上锁按钮=缓存可用"), "诊断应反映缓存可用");

        OfficialKeySnapshot.ControlTokenStatus lockStatus =
                snap.controlTokenStatus(PassiveKeyLogic.Action.LOCK, 8_000L, 100_000L, 95_000L);
        check(!lockStatus.currentAvailable, "上锁当前按钮不可用");
        check(lockStatus.fallbackAvailable, "上锁备用按钮可用");
        check(lockStatus.currentAgeMs == -1L, "当前上锁未捕获时年龄应为 -1");
        check(lockStatus.fallbackAgeMs == 7_000L, "备用上锁年龄应精确计算");
        check(lockStatus.notificationAgeMs == 5_000L, "通知发布年龄应精确计算");
        check(lockStatus.diagnostic().contains("notification_fallback=true"), "诊断字符串应包含备用标志");
    }

    /** 验证 withListenerConnected / withGattAuthReady 保持不可变语义。 */
    private static void immutableTransitionsDoNotMutatePrevious() {
        OfficialKeySnapshot base = OfficialKeySnapshot.EMPTY;
        OfficialKeySnapshot withListener = base.withListenerConnected(true);
        OfficialKeySnapshot withGatt = withListener.withGattAuthReady(true);

        check(!base.listenerConnected && !base.gattAuthReady, "基础快照不得被原地修改");
        check(withListener.listenerConnected && !withListener.gattAuthReady, "中间快照只应开启监听标志");
        check(withGatt.listenerConnected && withGatt.gattAuthReady, "新快照应同时包含两项更新");
        check(withGatt.withGattAuthReady(true) == withGatt, "状态未变化时应复用同一对象");
    }

    /** 断言失败时抛出带语义说明的错误。 */
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
