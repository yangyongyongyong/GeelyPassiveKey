package com.luca.geelykeyradar;

/** 验证 GATT 连接态测距与 DK1.5 鉴权观察状态机的阶段迁移、过期、回声保护与诊断标签。 */
public final class GattSessionStateTest {

    /** 运行全部 GattSessionState 单元测试。 */
    public static void main(String[] args) {
        authObserveLifecycleAndPromotion();
        rssiReadAndStallDetection();
        selfCloseEchoGuardAndFailedConnect();
        priorityAndCooldownTransitions();
        System.out.println("GattSessionStateTest passed");
    }

    /** 验证旁路鉴权观察：cmdId=5 只接受匹配地址且只消费一次，随后平滑晋升到 RSSI 轮询。 */
    private static void authObserveLifecycleAndPromotion() {
        GattSessionState state = new GattSessionState();
        int id = state.beginAuthObserve("AA:BB:CC:DD:EE:01", 1_000L);
        check(id == 1 && state.isAuthObserving(), "应进入 AUTH_OBSERVING 阶段");
        check("OBSERVING".equals(state.authObserverLabel()), "未就绪前应显示 OBSERVING");

        state.onConnected(0);
        state.onAuthNotifyReady(true);
        check("NOTIFY_READY".equals(state.authObserverLabel()), "CCCD 写入成功后应显示 NOTIFY_READY");

        check(!state.canAcceptAuthSuccess("AA:BB:CC:DD:EE:99"), "不匹配地址的 cmdId=5 不得采信");
        check(state.canAcceptAuthSuccess("aa:bb:cc:dd:ee:01"), "匹配观察地址应采信");

        state.onNotifyFrame(5, false, 2_000L);
        state.onAuthSuccess(2_000L);
        check(state.isAuthSuccessObserved() && "CMD5_OBSERVED".equals(state.authObserverLabel()),
                "收到 cmdId=5 后应标记 CMD5_OBSERVED");
        check(!state.canAcceptAuthSuccess("AA:BB:CC:DD:EE:01"), "同一会话不得重复消费 cmdId=5");

        state.promoteToRssi(2_050L);
        check(!state.isAuthObserving() && state.isConnected(), "晋升后应结束观察并维持已连接态");
        check(!state.isRssiStalled(7_999L), "晋升 6 秒内不应判定停更");
        check(state.isRssiStalled(8_051L), "超过 6 秒无新 RSSI 应判定停更");

        state.resetAuthSuccessFlag();
        check(!state.isAuthSuccessObserved(), "新唤醒会话应重置 cmdId=5 消费标记");
    }

    /** 验证 readRemoteRssi 响应分类（忽略、过期、有效样本、异常）与新鲜度窗口。 */
    private static void rssiReadAndStallDetection() {
        GattSessionState state = new GattSessionState();
        state.beginRssiConnect("AA:BB:CC:DD:EE:02", 1_000L);
        state.onConnected(0);

        state.beginReadRequest(1_500L);
        check(state.isReadPending(), "发起读请求后 readPending 应置位");
        check(state.onReadResponse(false, true, 0, -70, true, 1_600L) == GattSessionState.ReadOutcome.IGNORED,
                "旧 GATT 回调必须忽略");
        check(state.isReadPending(), "忽略旧回调不得清掉当前在途标记");

        check(state.onReadResponse(true, true, 0, -72, true, 1_700L) == GattSessionState.ReadOutcome.SUCCESS,
                "合法在途样本应返回 SUCCESS");
        check(!state.isReadPending() && state.isRssiFresh(1_700L + PassiveKeyLogic.SIGNAL_STALE_MS),
                "样本在新鲜窗口边界内应判定有效");
        check(!state.isRssiFresh(1_700L + PassiveKeyLogic.SIGNAL_STALE_MS + 1L),
                "超时后连接态 RSSI 应失效");

        state.beginReadRequest(10_000L);
        check(state.onReadResponse(true, true, 0, -70, true,
                10_000L + PassiveKeyLogic.SIGNAL_STALE_MS + 1L) == GattSessionState.ReadOutcome.STALE,
                "延迟超过新鲜窗口的读回调必须丢弃");

        state.beginReadRequest(20_000L);
        check(state.onReadResponse(true, true, 133, -70, false, 20_100L) == GattSessionState.ReadOutcome.ERROR,
                "非 GATT_SUCCESS 应归类 ERROR");

        state.beginReadRequest(21_000L);
        check(state.onReadResponse(true, true, 0, -120, true, 21_100L) == GattSessionState.ReadOutcome.ERROR,
                "超出正常范围的 RSSI 应归类 ERROR");
    }

    /** 验证自关闭 5 秒防回声保护与连接未建立即失败时的区分。 */
    private static void selfCloseEchoGuardAndFailedConnect() {
        GattSessionState state = new GattSessionState();
        state.beginRssiConnect("AA:BB:CC:DD:EE:03", 1_000L);
        state.resetToIdleWithoutCloseEcho();
        check(!state.shouldBypassSelfEcho("AA:BB:CC:DD:EE:03", 1_500L),
                "未成功建立的 connectGatt 失败不应触发自关闭回声拦截");

        state.onConnected(0);
        state.onClose(5_000L);
        check(!state.isConnected() && state.shouldBypassSelfEcho("aa:bb:cc:dd:ee:03", 9_999L),
                "主动关闭后 5 秒内同地址回声广播必须拦截");
        check(!state.shouldBypassSelfEcho("AA:BB:CC:DD:EE:03", 10_000L),
                "满 5 秒后回声保护期应解除");
        check(!state.shouldBypassSelfEcho("AA:BB:CC:DD:EE:99", 6_000L),
                "不同地址广播不得被误拦");
    }

    /** 验证连接冷却、官方断连清冷却与优先级记录。 */
    private static void priorityAndCooldownTransitions() {
        GattSessionState state = new GattSessionState();
        state.beginRssiConnect("AA:BB:CC:DD:EE:04", 10_000L);
        check(state.isConnectRetryCooling(14_499L), "4.5 秒内应处于冷却期");
        check(!state.isConnectRetryCooling(14_500L), "满 4.5 秒冷却结束");

        state.resetAttemptCooldown();
        check(!state.isConnectRetryCooling(10_500L), "官方断连清冷却后应允许立即重连");

        check("DEFAULT".equals(state.lastPriority()), "初始优先级应为 DEFAULT");
        state.setLastPriority("BALANCED");
        check("BALANCED".equals(state.lastPriority()), "应保存更新后的优先级");
        check(state.diagnostic(false, "abcd1234", 15_000L).contains("gatt_attempt=1"), "诊断文本应输出尝试号");
    }

    /** 断言失败时抛出带语义说明的错误。 */
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
