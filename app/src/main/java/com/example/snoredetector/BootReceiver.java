package com.example.snoredetector;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.Log;

public class BootReceiver extends BroadcastReceiver {
    private static final String TAG = "BootReceiver";
    private static final String PREFS_NAME = "SnoreDetectorPrefs";
    private static final String PREF_AUTO_START = "auto_start_enabled";

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        
        if (Intent.ACTION_BOOT_COMPLETED.equals(action) || 
            "android.intent.action.QUICKBOOT_POWERON".equals(action) ||
            "com.htc.intent.action.QUICKBOOT_POWERON".equals(action)) {
            
            Log.d(TAG, "Device boot completed, checking if auto-start is enabled");
            
            // 检查用户是否启用了开机自启动
            SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            boolean autoStartEnabled = prefs.getBoolean(PREF_AUTO_START, false);
            
            if (autoStartEnabled) {
                Log.d(TAG, "Auto-start is enabled, starting service");
                Intent serviceIntent = new Intent(context, AudioRecordingService.class);
                serviceIntent.setAction(AudioRecordingService.ACTION_START);
                context.startForegroundService(serviceIntent);
            } else {
                Log.d(TAG, "Auto-start is disabled, not starting service");
            }
        }
    }
}