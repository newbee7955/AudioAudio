package com.example.snoredetector;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        PendingResult pending = goAsync();
        Context app = context.getApplicationContext();
        new Thread(() -> {
            try {
                // v8 used this flag for unattended capture. Only repair durable session data at boot.
                app.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE).edit().remove("auto_start_enabled").apply();
                TaskManager.getInstance(app).remindAfterRestart(true);
            } catch (RuntimeException error) {
                Log.w("BootReceiver", "历史记录将在打开应用时再恢复", error);
            } finally { pending.finish(); }
        }, "RecordingRecovery").start();
    }
}
