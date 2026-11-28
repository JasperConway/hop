package com.jasper.hop;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.os.PowerManager;
import android.os.Vibrator;

/** "Get off at the next stop": buzzes, rings and lights the screen, even if the phone is asleep. */
public class GoAlarm extends BroadcastReceiver {
    static final int ONGOING_ID = 41, ALERT_ID = 42;

    @Override public void onReceive(Context c, Intent i) {
        String stop = i.getStringExtra("stop");
        fire(c, stop == null ? "your stop" : stop);
    }

    static void fire(Context c, String stop) {
        PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        PowerManager.WakeLock wl = null;
        try {
            //noinspection deprecation: the only way to switch the screen on from a receiver on 4.1
            wl = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP, "hop:getoff");
            wl.acquire(8000);
        } catch (Exception ignored) {}
        try {
            Vibrator v = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null) v.vibrate(new long[]{0, 700, 250, 700, 250, 1000}, -1);
        } catch (Exception ignored) {}
        try {
            Ringtone r = RingtoneManager.getRingtone(c, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION));
            if (r != null) r.play();
        } catch (Exception ignored) {}

        Intent open = new Intent(c, GoActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 3, open, PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n = new Notification.Builder(c)
                .setSmallIcon(R.drawable.ic_go)
                .setContentTitle("Get off at the next stop")
                .setContentText(stop)
                .setTicker("Get off at the next stop: " + stop)
                .setPriority(Notification.PRIORITY_MAX)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build();
        ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).notify(ALERT_ID, n);
    }
}
