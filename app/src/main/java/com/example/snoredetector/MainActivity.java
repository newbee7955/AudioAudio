package com.example.snoredetector;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.example.snoredetector.BatteryOptimizationHelper;

public class MainActivity extends AppCompatActivity {

    private static final int PERMISSION_REQUEST_CODE = 100;
    public static final String PREFS_NAME = "SnoreDetectorPrefs";
    public static final String PREF_CONFIDENCE_THRESHOLD = "confidence_threshold";
    public static final String PREF_TARGET_CATEGORIES = "target_categories";
    public static final float DEFAULT_CONFIDENCE_THRESHOLD = 0.45f; // 优化：默认降低到45%，更容易触发检测和录音
    
    // 默认的目标类别（用逗号分隔）
    public static final String DEFAULT_TARGET_CATEGORIES = 
        "Speech,Singing,Laughter,Crying,Baby cry,Infant cry,Cough,Sneeze,Snoring,Whispering," +
        "Music," +
        "Dog,Bark,Cat,Meow,Bird,Chicken," +
        "Alarm,Siren,Alarm clock,Doorbell,Ringtone,Telephone,Beep,Horn," +
        "Glass,Breaking,Explosion,Bang,Fire," +
        "Door,Knock,Tap,Clicking,Keys jangling,Water,Running water,Drip," +
        "Vehicle,Car,Engine,Motorcycle,Train,Aircraft," +
        "Rain,Thunder,Wind";
    
    private Button toggleButton;
    private TextView statusText;
    private TextView volumeText;
    private TextView taskCountText;
    private TextView recordingCountText;
    private ProgressBar progressBar;
    private Button historyButton; // 新增：查看历史记录按钮
    private Button categorySettingsButton; // 新增：录音类别设置按钮
    private SeekBar thresholdSeekBar;
    private TextView thresholdValueText;
    
    private boolean isRecording = false;
    private AudioRecordingService audioService;
    private TaskManager taskManager;
    private SharedPreferences sharedPreferences;
    
    // 新增：音量更新广播接收器
    private android.content.BroadcastReceiver volumeReceiver = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(android.content.Context context, android.content.Intent intent) {
            if (AudioRecordingService.ACTION_VOLUME_UPDATE.equals(intent.getAction())) {
                final double volume = intent.getDoubleExtra(AudioRecordingService.EXTRA_VOLUME, 0.0);
                String labelExtra = intent.getStringExtra(AudioRecordingService.EXTRA_LABEL);
                final String label = (labelExtra != null) ? labelExtra : "Silence";
                
                // 调试日志：确认收到广播
                // android.util.Log.d("MainActivity", "Volume received: " + volume + ", Label: " + label);
                
                // 更新UI上的音量显示
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        // 将RMS值转换为近似的dB值
                        double dbValue = 20 * Math.log10(Math.max(volume, 0.001)); // 避免log(0)
                        volumeText.setText(String.format(java.util.Locale.getDefault(), "%.1f dB | %s", dbValue, label));
                    }
                });
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        
        // ========== 启动日志：使用 Log.e 级别确保可见 ==========
        android.util.Log.e("MainActivity", "========================================");
        android.util.Log.e("MainActivity", "APP STARTED - onCreate called");
        android.util.Log.e("MainActivity", "========================================");
        
        setContentView(R.layout.activity_main);

        // 初始化SharedPreferences
        sharedPreferences = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        
        initViews();
        checkPermissions();
        
        // 初始化任务管理器
        taskManager = TaskManager.getInstance(this);
        android.util.Log.e("MainActivity", "TaskManager initialized");
        
        // 检查服务是否正在运行，同步UI状态
        isRecording = isServiceRunning(AudioRecordingService.class);
        android.util.Log.e("MainActivity", "Service running: " + isRecording);
        
        updateUI();
        
        // 启动定时器更新任务和录音统计
        startStatsUpdater();
        
        // 启动音量更新定时器
        startVolumeUpdater();
    }
    
    @Override
    protected void onResume() {
        super.onResume();
        // 注册音量更新广播接收器
        IntentFilter filter = new IntentFilter();
        filter.addAction(AudioRecordingService.ACTION_VOLUME_UPDATE);
        
        // 根据API级别选择适当的注册方式
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Android 13+ requires specifying the exported flag
            registerReceiver(volumeReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(volumeReceiver, filter);
        }
    }
    
    @Override
    protected void onPause() {
        super.onPause();
        // 注销广播接收器
        try {
            unregisterReceiver(volumeReceiver);
        } catch (IllegalArgumentException e) {
            // 如果接收器未注册则忽略
        }
    }

    private void initViews() {
        toggleButton = findViewById(R.id.toggle_button);
        statusText = findViewById(R.id.status_text);
        volumeText = findViewById(R.id.volume_text);
        taskCountText = findViewById(R.id.task_count_text);
        recordingCountText = findViewById(R.id.recording_count_text);
        progressBar = findViewById(R.id.progress_bar);
        historyButton = findViewById(R.id.history_button); // 初始化历史记录按钮
        categorySettingsButton = findViewById(R.id.category_settings_button); // 初始化类别设置按钮
        thresholdSeekBar = findViewById(R.id.threshold_seekbar);
        thresholdValueText = findViewById(R.id.threshold_value_text);

        toggleButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleRecording();
            }
        });
        
        historyButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showRecordingHistory();
            }
        });
        
        categorySettingsButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showCategorySettings();
            }
        });
        
        // 初始化SeekBar
        setupThresholdSeekBar();
    }

    // 新增：显示录音历史记录
    private void showRecordingHistory() {
        // 启动录音历史记录Activity
        Intent intent = new Intent(this, RecordingHistoryActivity.class);
        startActivity(intent);
    }
    
    // 新增：显示录音类别设置
    private void showCategorySettings() {
        // 启动录音类别设置Activity
        Intent intent = new Intent(this, CategorySettingsActivity.class);
        startActivity(intent);
    }
    
    // 新增：设置置信度阈值SeekBar
    private void setupThresholdSeekBar() {
        // 读取保存的阈值
        float savedThreshold = sharedPreferences.getFloat(PREF_CONFIDENCE_THRESHOLD, DEFAULT_CONFIDENCE_THRESHOLD);
        
        // 将阈值转换为SeekBar的progress (50%-90% 映射到 0-40)
        int progress = (int)((savedThreshold - 0.5f) * 100);
        thresholdSeekBar.setProgress(progress);
        
        // 更新显示文本
        updateThresholdText(savedThreshold);
        
        // 设置SeekBar监听器
        thresholdSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                // 将progress (0-40) 转换为阈值 (0.50-0.90)
                float threshold = 0.5f + (progress / 100.0f);
                updateThresholdText(threshold);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                // 不需要处理
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                // 用户放开手指时保存设置
                float threshold = 0.5f + (seekBar.getProgress() / 100.0f);
                saveThreshold(threshold);
                
                // 提示用户
                if (isRecording) {
                    Toast.makeText(MainActivity.this, 
                        "新阈值将在下次检测时生效", 
                        Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(MainActivity.this, 
                        "已保存置信度阈值: " + String.format("%.0f%%", threshold * 100), 
                        Toast.LENGTH_SHORT).show();
                }
            }
        });
    }
    
    // 更新阈值显示文本
    private void updateThresholdText(float threshold) {
        int percent = (int)(threshold * 100);
        thresholdValueText.setText("置信度阈值: " + percent + "%");
    }
    
    // 保存阈值到SharedPreferences
    private void saveThreshold(float threshold) {
        SharedPreferences.Editor editor = sharedPreferences.edit();
        editor.putFloat(PREF_CONFIDENCE_THRESHOLD, threshold);
        editor.apply();
    }
    
    // 新增：启动音量更新定时器
    private void startVolumeUpdater() {
        final android.os.Handler handler = new android.os.Handler();
        Runnable runnable = new Runnable() {
            @Override
            public void run() {
                if (isRecording) {
                    // 音量现在通过广播接收器更新，这里不需要做任何事情
                }
                
                // 每500毫秒检查一次
                handler.postDelayed(this, 500);
            }
        };
        handler.post(runnable);
    }
    
    private void checkPermissions() {
        String[] permissions;
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Android 13及以上版本，音频权限和通知权限需要单独请求
            permissions = new String[]{
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.POST_NOTIFICATIONS
            };
        } else {
            // Android 12及以下版本，需要请求存储权限
            permissions = new String[]{
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
                Manifest.permission.READ_EXTERNAL_STORAGE
            };
        }

        boolean needsPermission = false;
        for (String permission : permissions) {
            if (ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED) {
                needsPermission = true;
                break;
            }
        }

        if (needsPermission) {
            ActivityCompat.requestPermissions(this, permissions, PERMISSION_REQUEST_CODE);
        }
    }

    private void toggleRecording() {
        if (!hasPermissions()) {
            // 根据Android版本请求适当的权限
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                // Android 13及以上，只需请求音频权限
                ActivityCompat.requestPermissions(this, 
                    new String[]{Manifest.permission.RECORD_AUDIO}, 
                    PERMISSION_REQUEST_CODE);
            } else {
                // Android 12及以下，需要请求所有权限
                ActivityCompat.requestPermissions(this, 
                    new String[]{
                        Manifest.permission.RECORD_AUDIO,
                        Manifest.permission.WRITE_EXTERNAL_STORAGE,
                        Manifest.permission.READ_EXTERNAL_STORAGE
                    }, 
                    PERMISSION_REQUEST_CODE);
            }
            Toast.makeText(this, "需要授予权限才能使用此应用", Toast.LENGTH_SHORT).show();
            return;
        }

        if (!isRecording) {
            startRecording();
        } else {
            stopRecording();
        }
    }

    private void startRecording() {
        // 检查是否忽略了电池优化
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            !BatteryOptimizationHelper.isIgnoringBatteryOptimizations(this)) {
            // 请求忽略电池优化
            BatteryOptimizationHelper.requestIgnoreBatteryOptimization(this);
            Toast.makeText(this, "请在电池优化设置中允许本应用无限制使用", Toast.LENGTH_LONG).show();
            return;
        }
        
        // 标记用户已经启动过服务，允许开机自启动
        SharedPreferences.Editor editor = sharedPreferences.edit();
        editor.putBoolean("auto_start_enabled", true);
        editor.apply();
        
        Intent serviceIntent = new Intent(this, AudioRecordingService.class);
        serviceIntent.setAction(AudioRecordingService.ACTION_START);
        startService(serviceIntent);
        
        isRecording = true;
        updateUI();
    }

    private void stopRecording() {
        Intent serviceIntent = new Intent(this, AudioRecordingService.class);
        serviceIntent.setAction(AudioRecordingService.ACTION_STOP);
        startService(serviceIntent);
        
        isRecording = false;
        updateUI();
    }

    private boolean hasPermissions() {
        // 检查音频录制权限
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        
        // 对于Android 13以下的设备，还需要检查存储权限
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
        }
        
        return true;
    }

    private void updateUI() {
        if (isRecording) {
            toggleButton.setText(R.string.stop_recording);
            statusText.setText(R.string.recording_status);
            statusText.setTextColor(getResources().getColor(R.color.green));
            toggleButton.setBackgroundTintList(android.content.res.ColorStateList.valueOf(getResources().getColor(R.color.red)));
            progressBar.setVisibility(View.VISIBLE);
        } else {
            toggleButton.setText(R.string.start_recording);
            statusText.setText(R.string.idle_status);
            statusText.setTextColor(getResources().getColor(R.color.text_primary));
            toggleButton.setBackgroundTintList(android.content.res.ColorStateList.valueOf(getResources().getColor(R.color.green)));
            progressBar.setVisibility(View.GONE);
        }
    }

    private void startStatsUpdater() {
        // 使用Handler定时更新统计信息
        final android.os.Handler handler = new android.os.Handler();
        Runnable runnable = new Runnable() {
            @Override
            public void run() {
                // 更新任务和录音统计
                updateStatsUI();
                
                // 每2秒更新一次
                handler.postDelayed(this, 2000);
            }
        };
        handler.post(runnable);
    }
    
    private void updateStatsUI() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                // 更新任务计数
                int activeTaskCount = taskManager.getActiveTaskCount();
                int totalRecordingCount = taskManager.getTotalRecordingCount();
                
                taskCountText.setText(String.valueOf(activeTaskCount));
                recordingCountText.setText(String.valueOf(totalRecordingCount));
            }
        });
    }
    
    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERMISSION_REQUEST_CODE) {
            boolean allGranted = true;
            for (int result : grantResults) {
                if (result != PackageManager.PERMISSION_GRANTED) {
                    allGranted = false;
                    break;
                }
            }
            if (!allGranted) {
                Toast.makeText(this, "必须授予所有权限才能使用此应用", Toast.LENGTH_LONG).show();
            }
        }
    }
    
    /**
     * 检查服务是否正在运行
     */
    private boolean isServiceRunning(Class<?> serviceClass) {
        android.app.ActivityManager manager = (android.app.ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
        if (manager != null) {
            for (android.app.ActivityManager.RunningServiceInfo service : manager.getRunningServices(Integer.MAX_VALUE)) {
                if (serviceClass.getName().equals(service.service.getClassName())) {
                    return true;
                }
            }
        }
        return false;
    }
}