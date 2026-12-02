package com.example.snoredetector;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import androidx.core.content.ContextCompat;

public class AudioRecordingService extends Service {
    static final String ACTION_START = "ACTION_START";
    static final String ACTION_STOP = "ACTION_STOP";
    static final String ACTION_STOP_SESSION = "ACTION_STOP_SESSION";
    private final Handler main = new Handler(Looper.getMainLooper());
    private NotificationHelper notifications;
    private CaptureRun active;
    private int latestStartId;
    private boolean destroyed;

    static void start(Context context) {
        ContextCompat.startForegroundService(context, new Intent(context, AudioRecordingService.class).setAction(ACTION_START));
    }

    static void stop(Context context) {
        context.startService(new Intent(context, AudioRecordingService.class).setAction(ACTION_STOP));
    }

    @Override public void onCreate() {
        super.onCreate();
        notifications = new NotificationHelper(this);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        latestStartId = startId;
        String action = intent == null ? null : intent.getAction();
        if (ACTION_START.equals(action) && active == null) startCapture();
        else if (ACTION_STOP.equals(action) && active != null) requestStop(false);
        else if (ACTION_STOP_SESSION.equals(action) && active != null && intent.getData() != null
                && active.token.equals(intent.getData().getSchemeSpecificPart())) requestStop(false);
        else if (active == null) stopSelfResult(startId);
        return START_NOT_STICKY;
    }

    private void startCapture() {
        String token = java.util.UUID.randomUUID().toString();
        try {
            notifications.clearRestartReminder();
            android.app.Notification notice = notifications.session("正在启动麦克风", 0, token);
            if (Build.VERSION.SDK_INT >= 30) startForeground(NotificationHelper.ID, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            else startForeground(NotificationHelper.ID, notice);
        } catch (RuntimeException e) {
            MonitoringSession state = MonitoringSession.get(this);
            if (state.begin(token)) state.finish(token, MonitoringSession.Snapshot.simple(MonitoringSession.Phase.FAILED,
                    "无法启动麦克风，请返回首页检查权限后重试"));
            Log.w("AudioRecordingService", "Cannot start microphone foreground service", e);
            stopSelfResult(latestStartId);
            return;
        }
        MonitoringSession state = MonitoringSession.get(this);
        if (!state.begin(token)) {
            stopForeground(true);
            stopSelfResult(latestStartId);
            return;
        }
        active = new CaptureRun(getApplicationContext(), token, state, notifications, result -> main.post(() -> {
            if (!destroyed && active != null && active.token == token) {
                active = null;
                stopForeground(true);
                stopSelfResult(latestStartId);
            }
            state.finish(token, result);
        }));
        new Thread(active, "AudioCapture").start();
    }

    private void requestStop(boolean interrupted) {
        CaptureRun run = active;
        MonitoringSession state = MonitoringSession.get(this);
        state.stopping(run.token);
        if (!destroyed) notifications.update("正在结束并保存", state.current().started, null);
        run.requestStop(interrupted);
    }

    @Override public void onDestroy() {
        destroyed = true;
        if (active != null) requestStop(true);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
