package com.luca.geelykeyradar;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Build;

/** 助手请求解锁时只发确认通知，绝不直接发送车控。 */
final class AssistantConfirmationNotifier {
    private static final String CHANNEL_ID = "assistant_unlock_confirm";
    private static final int NOTIFICATION_ID = 0x4155;
    private static final int REQUEST_CODE = 0x4155;

    private AssistantConfirmationNotifier() {
    }

    static String requestUnlockConfirmation(Context context) {
        if (context == null) return "无法创建确认通知";
        try {
            NotificationManager manager = (NotificationManager) context.getSystemService(
                    Context.NOTIFICATION_SERVICE);
            if (manager == null) return "系统通知服务不可用，请手动打开应用确认";
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                        "语音解锁确认", NotificationManager.IMPORTANCE_HIGH);
                channel.setDescription("小V或自动化请求解锁时，必须由用户点击确认");
                manager.createNotificationChannel(channel);
            }
            if (Build.VERSION.SDK_INT >= 24 && !manager.areNotificationsEnabled()) {
                return "系统通知已关闭，请手动打开吉利无感钥匙确认";
            }
            Intent confirm = new Intent(context, AssistantControlActivity.class)
                    .setAction(AssistantControlActivity.ACTION_UNLOCK)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pending = PendingIntent.getActivity(context, REQUEST_CODE, confirm,
                    PendingIntent.FLAG_UPDATE_CURRENT
                            | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
            Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(context, CHANNEL_ID)
                    : new Notification.Builder(context);
            builder.setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle("解锁请求待确认")
                    .setContentText("点击打开确认页；不会自动解锁")
                    .setAutoCancel(true)
                    .setContentIntent(pending);
            if (Build.VERSION.SDK_INT >= 23) {
                builder.addAction(new Notification.Action.Builder(
                        Icon.createWithResource(context, R.drawable.ic_notification),
                        "去确认", pending).build());
            }
            manager.notify(NOTIFICATION_ID, builder.build());
            return "已发送确认通知，请在通知栏点击“去确认”";
        } catch (Throwable error) {
            return "无法发送确认通知，请手动打开应用确认";
        }
    }
}
