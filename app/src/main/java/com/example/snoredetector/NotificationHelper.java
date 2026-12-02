package com.example.snoredetector;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import androidx.core.app.NotificationCompat;

final class NotificationHelper {
    static final int ID = 1;
    static final String REMIND_AFTER_RESTART = "remind_after_restart";
    static final int REMINDER_ID = 2;
    private static final String CHANNEL = "SoundDetectionChannel";
    private final Context context;
    private final NotificationManager manager;

    NotificationHelper(Context context) {
        this.context = context;
        manager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel channel = new NotificationChannel(CHANNEL, "后台声音监测", NotificationManager.IMPORTANCE_LOW);
            channel.setSound(null, null);
            channel.setShowBadge(false);
            manager.createNotificationChannel(channel);
        }
    }

    static boolean canShow(Context context) {
        if (!androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()) return false;
        if (Build.VERSION.SDK_INT < 26) return true;
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        NotificationChannel channel = nm.getNotificationChannel(CHANNEL);
        return channel == null || channel.getImportance() != NotificationManager.IMPORTANCE_NONE;
    }

    Notification session(String text, long started, String stopToken) {
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        Intent open = new Intent(context, MainActivityNew.class).setAction(MainActivityNew.OPEN_MONITOR)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentTitle("声音监测").setContentText(text)
                .setContentIntent(PendingIntent.getActivity(context, 0, open, flags))
                .setCategory(NotificationCompat.CATEGORY_SERVICE).setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setPriority(NotificationCompat.PRIORITY_LOW);
        if (started > 0) builder.setWhen(started).setShowWhen(true).setUsesChronometer(true);
        if (stopToken != null) {
            Intent stop = new Intent(context, AudioRecordingService.class).setAction(AudioRecordingService.ACTION_STOP_SESSION)
                    .setData(android.net.Uri.fromParts("monitor", stopToken, null));
            builder.addAction(android.R.drawable.ic_media_pause, "结束并保存", PendingIntent.getService(context, 1, stop, flags));
        }
        return builder.build();
    }

    void clearRestartReminder() { manager.cancel(REMINDER_ID); }

    void remindAfterRestart(int sessionId) {
        android.content.SharedPreferences prefs = context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(REMIND_AFTER_RESTART, false) || prefs.getInt("last_reminded_session", 0) == sessionId
                || !canShow(context)) return;
        Intent open = new Intent(context, MainActivityNew.class).setAction(MainActivityNew.OPEN_MONITOR)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        Notification notice = new NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentTitle("上次监测已中断")
                .setContentText("点击查看已保存的片段，或重新开始监测。").setAutoCancel(true).setSilent(true)
                .setContentIntent(PendingIntent.getActivity(context, 2, open,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE)).build();
        manager.notify(REMINDER_ID, notice);
        prefs.edit().putInt("last_reminded_session", sessionId).apply();
    }

    void update(String message, long started, String stopToken) {
        if (canShow(context)) manager.notify(ID, session(message, started, stopToken));
    }
}
