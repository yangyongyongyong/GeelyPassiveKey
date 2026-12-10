package com.luca.geelykeyradar;

/** 官方接受唤醒但零 ACL 的提示门槛与冷却回归。 */
public final class WakeDeliveryPolicyTest {
    public static void main(String[] args) {
        warnsOnlyAfterEnoughAcceptedWakes();
        noticeIsRateLimited();
        hintIsActionable();
        System.out.println("WakeDeliveryPolicyTest passed");
    }

    private static void warnsOnlyAfterEnoughAcceptedWakes() {
        check(!WakeDeliveryPolicy.shouldWarn(0), "没有唤醒时不提示");
        check(!WakeDeliveryPolicy.shouldWarn(WakeDeliveryPolicy.NO_ACL_THRESHOLD - 1),
                "未达阈值不提示");
        check(WakeDeliveryPolicy.shouldWarn(WakeDeliveryPolicy.NO_ACL_THRESHOLD),
                "达到阈值应提示");
        check(WakeDeliveryPolicy.diagnostic(10).contains("NO_ACL"), "零 ACL 应标记 NO_ACL");
        check(WakeDeliveryPolicy.diagnostic(0).contains("OK"), "有 ACL 后应为 OK");
    }

    private static void noticeIsRateLimited() {
        check(WakeDeliveryPolicy.canNotify(0L, 1_000L), "首次提示不受冷却限制");
        check(!WakeDeliveryPolicy.canNotify(1_000L, 1_000L + 60_000L), "一分钟后不得重复提示");
        check(WakeDeliveryPolicy.canNotify(1_000L,
                1_000L + WakeDeliveryPolicy.NOTICE_COOLDOWN_MS), "冷却结束可再次提示");
    }

    private static void hintIsActionable() {
        String hint = WakeDeliveryPolicy.hint();
        check(hint.contains("断开") && hint.contains("小组件"), "提示必须给出可执行动作");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
