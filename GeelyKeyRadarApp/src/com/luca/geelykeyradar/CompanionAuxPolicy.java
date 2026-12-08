package com.luca.geelykeyradar;

/** 系统级辅助扫描/伴生设备的纯逻辑边界，避免把后台冻结修复误变成主车控路径。 */
final class CompanionAuxPolicy {
    private CompanionAuxPolicy() {
    }

    /** 系统代扫只在服务本应运行、蓝牙可用、有权限且不在兼容抓包时作为第二路输入。 */
    static boolean shouldStartSystemScan(boolean serviceEnabled, boolean bluetoothOn,
                                         boolean permissionGranted, boolean compatibilityCapture) {
        return serviceEnabled && bluetoothOn && permissionGranted && !compatibilityCapture;
    }

    /** 伴生设备关联需要 Android 12+ 且系统声明支持 CDM。 */
    static boolean canAssociate(int sdkInt, boolean featureAvailable) {
        return sdkInt >= 31 && featureAvailable;
    }

    /** 只有已关联且服务开启时才请求系统观察出现事件。 */
    static boolean shouldObservePresence(int sdkInt, boolean associated, boolean serviceEnabled) {
        return sdkInt >= 31 && associated && serviceEnabled;
    }

    /** Android 16 起用 associationId 观察 presence，旧系统仍用地址字符串。 */
    static boolean usesAssociationIdObservation(int sdkInt, int associationId) {
        return sdkInt >= 36 && associationId >= 0;
    }

    /** 伴生设备出现事件只用于唤醒/恢复，不直接产生解锁或上锁。 */
    static boolean isPresenceWakeOnly(boolean associated) {
        return associated;
    }
}
