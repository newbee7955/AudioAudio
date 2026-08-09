package com.example.snoredetector;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import androidx.core.app.NotificationCompat;

public class NotificationHelper {
    private static final String CHANNEL_ID = "SoundDetectionChannel";
    private static final String CHANNEL_NAME = "声音监测服务";
    private static final String CHANNEL_DESCRIPTION = "声音监测应用后台服务通知";
    
    private Context context;
    private NotificationManager notificationManager;
    
    public NotificationHelper(Context context) {
        this.context = context;
        this.notificationManager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        createNotificationChannel();
    }
    
    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_LOW // 降低为 LOW 以避免被系统认为 noisy
            );
            channel.setDescription(CHANNEL_DESCRIPTION);
            channel.setShowBadge(false); // 不在应用图标上显示通知徽章
            channel.setSound(null, null); // 禁用声音
            channel.enableVibration(false); // 禁用震动
            
            notificationManager.createNotificationChannel(channel);
        }
    }
    
    public Notification createForegroundServiceNotification(String contentText) {
        Intent notificationIntent = new Intent(context, MainActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(
            context, 
            0, 
            notificationIntent, 
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        String appName = context.getString(R.string.app_name);

        return new NotificationCompat.Builder(context, CHANNEL_ID)
                .setContentTitle(appName)
                .setContentText(contentText)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now) // 使用更像"录音/监测"的系统图标
                .setContentIntent(pendingIntent)
                .setOngoing(true) // 设置为持续通知，不能被用户手动清除
                .setPriority(NotificationCompat.PRIORITY_LOW) // 降低优先级
                .setCategory(NotificationCompat.CATEGORY_SERVICE) // 明确标记为服务
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE) // 立即显示
                .setSound(null) // 禁用声音
                .setVibrate(null) // 禁用震动
                .setSilent(true) // 静默通知
                .build();
    }
    
    public Notification createSoundDetectedNotification(int taskId, int recordingCount, String label) {
        Intent notificationIntent = new Intent(context, MainActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(
            context, 
            0, 
            notificationIntent, 
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        
        String title = "检测到声音: " + label;
        String text = "任务 " + taskId + " - 第 " + recordingCount + " 次录音已保存";

        return new NotificationCompat.Builder(context, CHANNEL_ID)
                .setContentTitle(title)
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_dialog_info) // 使用系统图标
                .setContentIntent(pendingIntent)
                .setAutoCancel(true) // 点击后自动取消
                .setPriority(NotificationCompat.PRIORITY_DEFAULT) // 默认优先级
                .build();
    }
    
    public void showSoundDetectedNotification(int taskId, int recordingCount, String label) {
        Notification notification = createSoundDetectedNotification(taskId, recordingCount, label);
        // 使用不同的通知ID，以便显示多个通知
        int notificationId = 1000 + taskId * 100 + recordingCount; 
        notificationManager.notify(notificationId, notification);
    }
    
    public void updateForegroundServiceNotification(String contentText) {
        Notification notification = createForegroundServiceNotification(contentText);
        notificationManager.notify(1, notification); // ID为1的前台服务通知
    }
    
    public void cancelNotification(int notificationId) {
        notificationManager.cancel(notificationId);
    }
    
    public void cancelAllNotifications() {
        notificationManager.cancelAll();
    }
}