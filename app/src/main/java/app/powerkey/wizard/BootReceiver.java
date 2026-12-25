package app.powerkey.wizard;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * Some OEM ROMs (HyperOS in particular) reset the long-press-power
 * behaviour back to the power menu after a reboot. Remind the user to
 * redo step 2 instead of silently losing the setup.
 */
public class BootReceiver extends BroadcastReceiver {

    static final String CHANNEL_ID = "power_key_reset";
    static final String EXTRA_STEP = "step";
    static final int STEP_POWER_PAGE = 2;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;

        NotificationManager nm =
                (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "电源键唤醒提醒", NotificationManager.IMPORTANCE_DEFAULT);
            channel.setDescription("重启后提醒重设长按电源键行为");
            nm.createNotificationChannel(channel);
        }

        Intent open = new Intent(context, MainActivity.class);
        open.putExtra(EXTRA_STEP, STEP_POWER_PAGE);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pending = PendingIntent.getActivity(
                context, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(context, CHANNEL_ID)
                : new Notification.Builder(context);
        Notification notification = builder
                .setSmallIcon(android.R.drawable.ic_lock_power_off)
                .setContentTitle("电源键唤醒可能已失效")
                .setContentText("重启后系统可能重置了长按电源键行为，点此重设")
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build();
        try {
            nm.notify(1, notification);
        } catch (SecurityException ignored) {
            // Notification permission not granted; nothing else we can do.
        }
    }
}
