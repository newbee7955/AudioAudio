package com.example.snoredetector;

import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.SeekBar;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;

public class MonitoringSettingsActivity extends AppCompatActivity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_monitoring_settings);
        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        SharedPreferences prefs = getSharedPreferences(MainActivity.PREFS_NAME, MODE_PRIVATE);
        android.widget.CheckBox reminder = findViewById(R.id.reboot_reminder);
        reminder.setChecked(prefs.getBoolean(NotificationHelper.REMIND_AFTER_RESTART, false));
        reminder.setOnCheckedChangeListener((button, checked) ->
                prefs.edit().putBoolean(NotificationHelper.REMIND_AFTER_RESTART, checked).apply());
        SeekBar slider = findViewById(R.id.threshold_seekbar);
        TextView value = findViewById(R.id.threshold_value_text);
        int threshold = Math.max(45, Math.min(90, Math.round(prefs.getFloat(MainActivity.PREF_CONFIDENCE_THRESHOLD,
                MainActivity.DEFAULT_CONFIDENCE_THRESHOLD) * 100)));
        slider.setProgress(threshold - 45);
        value.setText("识别置信度  " + threshold + "%");
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int progress, boolean user) {
                value.setText("识别置信度  " + (45 + progress) + "%");
                if (user) prefs.edit().putFloat(MainActivity.PREF_CONFIDENCE_THRESHOLD, (45 + progress) / 100f).apply();
            }
            public void onStartTrackingTouch(SeekBar bar) { }
            public void onStopTrackingTouch(SeekBar bar) { }
        });
        findViewById(R.id.sound_categories).setOnClickListener(v -> startActivity(new Intent(this, CategorySettingsActivity.class)));
        findViewById(R.id.battery_settings).setOnClickListener(v -> {
            if (Build.VERSION.SDK_INT >= 23 && !BatteryOptimizationHelper.isIgnoringBatteryOptimizations(this)) {
                try { BatteryOptimizationHelper.requestIgnoreBatteryOptimization(this); return; }
                catch (android.content.ActivityNotFoundException ignored) { }
            }
            appSettings();
        });
        findViewById(R.id.notification_settings).setOnClickListener(v -> openNotifications(this));
    }

    static void openNotifications(android.content.Context context) {
        if (Build.VERSION.SDK_INT >= 26) context.startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.getPackageName()));
        else context.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + context.getPackageName())));
    }

    private void appSettings() {
        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
    }
}
