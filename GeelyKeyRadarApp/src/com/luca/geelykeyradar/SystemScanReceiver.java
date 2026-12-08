package com.luca.geelykeyradar;

import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanResult;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import java.util.ArrayList;

/**
 * 系统代扫 PendingIntent 的广播入口。
 *
 * 这是主 ScanCallback 之外的第二路输入，只负责在后台把真实广播送回来；
 * 它不绕过银河鉴权、不直接生成车控，也不替代现有安全门控。
 */
public final class SystemScanReceiver extends BroadcastReceiver {
    public static final String ACTION_SYSTEM_SCAN =
            "com.luca.geelykeyradar.action.SYSTEM_SCAN";

    @Override
    @SuppressWarnings("deprecation")
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null
                || !ACTION_SYSTEM_SCAN.equals(intent.getAction())) return;
        DiagnosticLog.initialize(context);
        int errorCode = intent.getIntExtra(BluetoothLeScanner.EXTRA_ERROR_CODE, 0);
        ArrayList<ScanResult> results = intent.getParcelableArrayListExtra(
                BluetoothLeScanner.EXTRA_LIST_SCAN_RESULT);
        if (errorCode != 0) {
            DiagnosticLog.event("Scan", "SYSTEM_AUX_ERROR", "code=" + errorCode);
            return;
        }
        if (results == null || results.isEmpty()) {
            DiagnosticLog.detail("Scan", "SYSTEM_AUX_EMPTY", "results=0");
            return;
        }
        PassiveKeyService.handleSystemScanResults(context, results);
    }
}
