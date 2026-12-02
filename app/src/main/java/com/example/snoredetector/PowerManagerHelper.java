package com.example.snoredetector;

import android.content.Context;
import android.os.PowerManager;

import androidx.annotation.NonNull;

public class PowerManagerHelper {
    private static final String WAKE_LOCK_TAG = "SnoreDetector::WakeLock";
    private PowerManager.WakeLock wakeLock;
    
    public PowerManagerHelper(@NonNull Context context) {
        PowerManager powerManager = (PowerManager) context.getSystemService(Context.POWER_SERVICE);
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK, 
            WAKE_LOCK_TAG
        );
    }
    
    public void acquireWakeLock() {
        if (wakeLock != null && !wakeLock.isHeld()) {
            // CaptureRun releases this session-scoped lock when capture finishes.
            wakeLock.acquire();
        }
    }
    
    public void releaseWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
    }
}