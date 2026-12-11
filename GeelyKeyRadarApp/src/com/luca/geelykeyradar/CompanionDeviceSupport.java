package com.luca.geelykeyradar;

import android.app.Activity;
import android.companion.AssociationInfo;
import android.companion.AssociationRequest;
import android.companion.BluetoothLeDeviceFilter;
import android.companion.CompanionDeviceManager;
import android.bluetooth.le.ScanFilter;
import android.content.ComponentName;
import android.content.Context;
import android.content.IntentSender;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Android 12+ 伴生设备关联的系统入口。
 *
 * 关联由用户在系统选择器中确认一次；关联后可申请后台运行/联网豁免，
 * Android 13+ 还能让系统观察车机出现。所有 CDM 类型都隔离在 Api31 内部，
 * 保证 Android 10/11 加载本类时不会解析不存在的系统类。
 */
final class CompanionDeviceSupport {
    static final String PREFS = "companion_aux_prefs";
    static final String KEY_ASSOCIATED = "associated";
    static final String KEY_ADDRESS = "device_address";
    static final String KEY_ASSOCIATION_ID = "association_id";
    static final String KEY_OBSERVING = "observing";
    static final String KEY_OBSERVING_ASSOCIATION_ID = "observing_association_id";
    static final String KEY_LAST_PRESENCE_AT = "last_presence_at";
    static final String KEY_LAST_PRESENCE_APPEARED = "last_presence_appeared";

    private CompanionDeviceSupport() {
    }

    static String status(Context context) {
        if (context == null) return "系统级辅助：不可用";
        if (Build.VERSION.SDK_INT < 31) return "系统级辅助：需要 Android 12 及以上";
        return Api31.status(context);
    }

    static boolean isAssociated(Context context) {
        return context != null && prefs(context).getBoolean(KEY_ASSOCIATED, false);
    }

    static String associatedAddressId(Context context) {
        String address = context == null ? "" : prefs(context).getString(KEY_ADDRESS, "");
        return address == null || address.isEmpty() ? "none" : DiagnosticLog.fingerprint(address);
    }

    static void refresh(Context context) {
        if (context == null || Build.VERSION.SDK_INT < 31) return;
        Api31.refresh(context);
    }

    static void requestAssociation(Activity activity) {
        if (activity == null) return;
        if (Build.VERSION.SDK_INT < 31) {
            Toast.makeText(activity, "伴生设备关联需要 Android 12 及以上", Toast.LENGTH_LONG).show();
            return;
        }
        Api31.requestAssociation(activity);
    }

    static void disassociate(Context context) {
        if (context == null || Build.VERSION.SDK_INT < 31) return;
        Api31.disassociate(context);
    }

    /** 系统已移除关联时清理本地观察状态与伴生服务组件。 */
    static void clearAssociation(Context context) {
        if (context == null || Build.VERSION.SDK_INT < 31) return;
        Api31.clearAssociation(context);
    }

    static void recordPresence(Context context, boolean appeared, String address) {
        if (context == null) return;
        prefs(context).edit()
                .putLong(KEY_LAST_PRESENCE_AT, System.currentTimeMillis())
                .putBoolean(KEY_LAST_PRESENCE_APPEARED, appeared)
                .apply();
    }

    static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** 所有 Android 12+ 类型只在这个嵌套类内解析。 */
    private static final class Api31 {
        private static final int REQUEST_COMPANION = 0x4344;

        static String status(Context context) {
            if (!hasFeature(context)) return "系统级辅助：本机没有伴生设备管理能力";
            SharedPreferences prefs = prefs(context);
            if (!prefs.getBoolean(KEY_ASSOCIATED, false)) {
                return "系统级辅助：未关联\n关联后系统可保留后台扫描/联网，并观察车机出现";
            }
            long presenceAt = prefs.getLong(KEY_LAST_PRESENCE_AT, 0L);
            boolean appeared = prefs.getBoolean(KEY_LAST_PRESENCE_APPEARED, false);
            String presence = presenceAt <= 0L ? "尚未收到出现事件"
                    : "最近" + (appeared ? "出现" : "离开") + "："
                    + new SimpleDateFormat("MM-dd HH:mm:ss", Locale.ROOT).format(new Date(presenceAt));
            return "系统级辅助：已关联车机\n"
                    + "地址指纹：" + associatedAddressId(context)
                    + " · 后台豁免已申请\n"
                    + "观察接口：" + (Build.VERSION.SDK_INT >= 36
                    ? "Android 16 AssociationId" : "Android 12–15 旧地址接口") + "\n"
                    + presence;
        }

        static void refresh(Context context) {
            if (!hasFeature(context)) return;
            try {
                CompanionDeviceManager manager = (CompanionDeviceManager) context.getSystemService(
                        Context.COMPANION_DEVICE_SERVICE);
                if (manager == null) return;
                if (Build.VERSION.SDK_INT >= 33) {
                    Api33.refresh(context, manager);
                    return;
                }
                // Android 12/12L 只有 getAssociations() 返回 MAC 字符串，没有 AssociationInfo。
                java.util.List<String> associations = manager.getAssociations();
                String address = "";
                for (String candidate : associations) {
                    if (candidate != null && !candidate.isEmpty()) {
                        address = candidate;
                        break;
                    }
                }
                saveAssociation(context, manager, address, -1);
            } catch (Throwable error) {
                DiagnosticLog.bridgeError("Lifecycle", "COMPANION_REFRESH_ERROR", error);
            }
        }

        /** 保存关联状态，并在首次关联后请求系统观察车机出现。 */
        static void saveAssociation(Context context, CompanionDeviceManager manager,
                                    String address, int associationId) {
            SharedPreferences.Editor editor = prefs(context).edit();
            if (address == null || address.isEmpty()) {
                editor.putBoolean(KEY_ASSOCIATED, false)
                        .remove(KEY_ADDRESS)
                        .putInt(KEY_ASSOCIATION_ID, -1)
                        .putBoolean(KEY_OBSERVING, false)
                        .apply();
                setServiceEnabled(context, false);
                return;
            }
            editor.putBoolean(KEY_ASSOCIATED, true)
                    .putString(KEY_ADDRESS, address)
                    .putInt(KEY_ASSOCIATION_ID, associationId)
                    .apply();
            setServiceEnabled(context, true);
            SharedPreferences current = prefs(context);
            boolean observing = current.getBoolean(KEY_OBSERVING, false);
            int observingId = current.getInt(KEY_OBSERVING_ASSOCIATION_ID, -1);
            if (observing && associationId >= 0 && observingId != associationId) {
                stopObservation(manager, address, observingId);
                observing = false;
                current.edit().putBoolean(KEY_OBSERVING, false)
                        .remove(KEY_OBSERVING_ASSOCIATION_ID).apply();
            }
            if (!observing && startObservation(manager, address, associationId)) {
                current.edit().putBoolean(KEY_OBSERVING, true)
                        .putInt(KEY_OBSERVING_ASSOCIATION_ID, associationId).apply();
                DiagnosticLog.event("Lifecycle", "COMPANION_OBSERVE_START",
                        "sdk=" + Build.VERSION.SDK_INT + " addr_id=" + associatedAddressId(context)
                                + " association_id=" + associationId);
            }
        }

        private static boolean startObservation(CompanionDeviceManager manager,
                                                String address, int associationId) {
            try {
                if (Build.VERSION.SDK_INT >= 36 && associationId >= 0) {
                    Api36.startObserving(manager, associationId);
                    return true;
                }
                if (address != null && !address.isEmpty()) {
                    manager.startObservingDevicePresence(address);
                    return true;
                }
            } catch (Throwable error) {
                DiagnosticLog.bridgeError("Lifecycle", "COMPANION_OBSERVE_START_ERROR", error);
            }
            return false;
        }

        private static void stopObservation(CompanionDeviceManager manager,
                                            String address, int associationId) {
            try {
                if (Build.VERSION.SDK_INT >= 36 && associationId >= 0) {
                    Api36.stopObserving(manager, associationId);
                } else if (address != null && !address.isEmpty()) {
                    manager.stopObservingDevicePresence(address);
                }
            } catch (Throwable error) {
                DiagnosticLog.bridgeError("Lifecycle", "COMPANION_OBSERVE_STOP_ERROR", error);
            }
        }

        static void requestAssociation(Activity activity) {
            if (!hasFeature(activity)) {
                Toast.makeText(activity, "本机不支持伴生设备管理", Toast.LENGTH_LONG).show();
                return;
            }
            try {
                CompanionDeviceManager manager = (CompanionDeviceManager) activity.getSystemService(
                        Context.COMPANION_DEVICE_SERVICE);
                if (manager == null) {
                    Toast.makeText(activity, "系统没有伴生设备服务", Toast.LENGTH_LONG).show();
                    return;
                }
                AssociationRequest.Builder reqBuilder = new AssociationRequest.Builder();
                VehicleGarage garage = new VehicleIdentityStore(activity).loadGarage();
                VehicleScanPolicy.Plan plan = garage != null
                        ? garage.buildScanPlan()
                        : VehicleScanPolicy.build(new VehicleIdentityStore(activity).load());
                int addedFilters = 0;
                for (VehicleScanPolicy.Rule rule : plan.rules) {
                    ScanFilter.Builder sf = new ScanFilter.Builder();
                    if (rule.kind == VehicleScanPolicy.Kind.ADDRESS) {
                        sf.setDeviceAddress(rule.value);
                    } else if (rule.kind == VehicleScanPolicy.Kind.NAME) {
                        sf.setDeviceName(rule.value);
                    } else if (rule.kind == VehicleScanPolicy.Kind.SERVICE) {
                        sf.setServiceUuid(android.os.ParcelUuid.fromString(rule.value));
                    } else {
                        sf.setManufacturerData(rule.manufacturerId, rule.data, rule.mask);
                    }
                    reqBuilder.addDeviceFilter(new BluetoothLeDeviceFilter.Builder()
                            .setScanFilter(sf.build())
                            .build());
                    addedFilters++;
                }
                if (addedFilters == 0) {
                    reqBuilder.addDeviceFilter(new BluetoothLeDeviceFilter.Builder()
                            .setScanFilter(new ScanFilter.Builder()
                                    .setServiceUuid(android.os.ParcelUuid.fromString(VehicleBeacon.SERVICE_UUID))
                                    .build())
                            .build());
                }
                // 仅当过滤为唯一已学地址时启用单设备自动直选，避免把邻车或耳机手环误当成唯一目标秒选。
                if (plan.rules.size() == 1 && plan.rules.get(0).kind == VehicleScanPolicy.Kind.ADDRESS) {
                    reqBuilder.setSingleDevice(true);
                }
                AssociationRequest request = reqBuilder.build();
                if (Build.VERSION.SDK_INT >= 33) {
                    Api33.associate(activity, manager, request);
                    return;
                }
                manager.associate(request, new CompanionDeviceManager.Callback() {
                    @Override
                    public void onDeviceFound(IntentSender chooserLauncher) {
                        try {
                            activity.startIntentSenderForResult(chooserLauncher,
                                    REQUEST_COMPANION, null, 0, 0, 0);
                        } catch (Throwable error) {
                            DiagnosticLog.bridgeError("Lifecycle", "COMPANION_CHOOSER_ERROR", error);
                        }
                    }

                    @Override
                    public void onFailure(CharSequence error) {
                        DiagnosticLog.event("Lifecycle", "COMPANION_ASSOCIATION_FAILED",
                                "error=" + LogUploadPolicy.sanitizeMeta(error == null ? "" : error.toString()));
                        Toast.makeText(activity, "伴生设备关联失败：" + error, Toast.LENGTH_LONG).show();
                    }
                }, new Handler(Looper.getMainLooper()));
            } catch (Throwable error) {
                DiagnosticLog.bridgeError("Lifecycle", "COMPANION_ASSOCIATE_ERROR", error);
                Toast.makeText(activity, "无法打开伴生设备选择器：" + error.getClass().getSimpleName(),
                        Toast.LENGTH_LONG).show();
            }
        }

        static void disassociate(Context context) {
            try {
                CompanionDeviceManager manager = (CompanionDeviceManager) context.getSystemService(
                        Context.COMPANION_DEVICE_SERVICE);
                SharedPreferences prefs = prefs(context);
                String address = prefs.getString(KEY_ADDRESS, "");
                int id = prefs.getInt(KEY_ASSOCIATION_ID, -1);
                if (manager != null) {
                    if (prefs.getBoolean(KEY_OBSERVING, false)) {
                        stopObservation(manager, address,
                                prefs.getInt(KEY_OBSERVING_ASSOCIATION_ID, -1));
                    }
                    if (Build.VERSION.SDK_INT >= 33 && id >= 0) {
                        manager.disassociate(id);
                    } else if (address != null && !address.isEmpty()) {
                        manager.disassociate(address);
                    }
                }
                prefs.edit().clear().apply();
                setServiceEnabled(context, false);
                DiagnosticLog.event("Lifecycle", "COMPANION_DISASSOCIATED", "");
            } catch (Throwable error) {
                DiagnosticLog.bridgeError("Lifecycle", "COMPANION_DISASSOCIATE_ERROR", error);
            }
        }

        static void clearAssociation(Context context) {
            if (context == null) return;
            prefs(context).edit().clear().apply();
            setServiceEnabled(context, false);
            DiagnosticLog.event("Lifecycle", "COMPANION_ASSOCIATION_REMOVED", "");
        }

        private static void setServiceEnabled(Context context, boolean enabled) {
            try {
                boolean api36 = Build.VERSION.SDK_INT >= 36;
                setComponent(context, VehicleCompanionService.class.getName(),
                        enabled && !api36);
                setComponent(context, "com.luca.geelykeyradar.VehicleCompanionService36",
                        enabled && api36);
            } catch (Throwable ignored) {
            }
        }

        private static void setComponent(Context context, String component, boolean enabled) {
            PackageManager pm = context.getPackageManager();
            ComponentName cn = new ComponentName(context, component);
            int targetState = enabled
                    ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    : PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
            if (pm.getComponentEnabledSetting(cn) == targetState) return;
            pm.setComponentEnabledSetting(cn, targetState, PackageManager.DONT_KILL_APP);
        }

        private static boolean hasFeature(Context context) {
            return context != null && context.getPackageManager()
                    .hasSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP);
        }

        /** Android 16 的 presence 请求改为 associationId + DevicePresenceEvent。 */
        private static final class Api36 {
            static void startObserving(CompanionDeviceManager manager, int associationId) {
                manager.startObservingDevicePresence(
                        new android.companion.ObservingDevicePresenceRequest.Builder()
                                .setAssociationId(associationId)
                                .build());
            }

            static void stopObserving(CompanionDeviceManager manager, int associationId) {
                manager.stopObservingDevicePresence(
                        new android.companion.ObservingDevicePresenceRequest.Builder()
                                .setAssociationId(associationId)
                                .build());
            }
        }

        /** Android 13 的关联回调改为 AssociationInfo；单独隔离避免 12L 解析失败。 */
        private static final class Api33 {
            static void refresh(Context context, CompanionDeviceManager manager) {
                List<AssociationInfo> associations = manager.getMyAssociations();
                AssociationInfo selected = null;
                for (AssociationInfo association : associations) {
                    if (association == null) continue;
                    if (association.getDeviceMacAddress() != null) {
                        selected = association;
                        break;
                    }
                }
                if (selected == null) {
                    Api31.saveAssociation(context, manager, "", -1);
                } else {
                    Api31.saveAssociation(context, manager,
                            selected.getDeviceMacAddress().toString(), selected.getId());
                }
            }

            static void associate(Activity activity, CompanionDeviceManager manager,
                                  AssociationRequest request) {
                manager.associate(request, activity.getMainExecutor(),
                        new CompanionDeviceManager.Callback() {
                            @Override
                            public void onAssociationPending(IntentSender chooserLauncher) {
                                try {
                                    activity.startIntentSenderForResult(chooserLauncher,
                                            REQUEST_COMPANION, null, 0, 0, 0);
                                } catch (Throwable error) {
                                    DiagnosticLog.bridgeError("Lifecycle",
                                            "COMPANION_CHOOSER_ERROR", error);
                                }
                            }

                            @Override
                            public void onAssociationCreated(AssociationInfo associationInfo) {
                                DiagnosticLog.event("Lifecycle", "COMPANION_ASSOCIATED",
                                        "id=" + associationInfo.getId()
                                                + " addr_id=" + DiagnosticLog.fingerprint(
                                                String.valueOf(associationInfo.getDeviceMacAddress())));
                                Api31.refresh(activity);
                            }

                            @Override
                            public void onFailure(CharSequence error) {
                                DiagnosticLog.event("Lifecycle", "COMPANION_ASSOCIATION_FAILED",
                                        "error=" + LogUploadPolicy.sanitizeMeta(
                                                error == null ? "" : error.toString()));
                                Toast.makeText(activity, "伴生设备关联失败：" + error,
                                        Toast.LENGTH_LONG).show();
                            }
                        });
            }
        }
    }
}
