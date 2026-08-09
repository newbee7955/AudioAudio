package com.example.snoredetector;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.google.android.material.button.MaterialButton;

public class AudioDetectionFragment extends Fragment {

    private static final int PERMISSION_REQUEST_CODE = 100;
    
    private MaterialButton toggleButton;
    private TextView statusText;
    private TextView volumeText;
    private TextView taskCountText;
    private TextView recordingCountText;
    private ProgressBar progressBar;
    private MaterialButton historyButton;
    private MaterialButton categorySettingsButton;
    private MaterialButton importAudioButton; // 新增：导入音频按钮
    private MaterialButton importHistoryButton; // 新增：识别历史按钮
    private SeekBar thresholdSeekBar;
    private TextView thresholdValueText;
    
    private TextView detectedLabelText;

    private boolean isRecording = false;
    private TaskManager taskManager;
    private SharedPreferences sharedPreferences;

    private BroadcastReceiver volumeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (AudioRecordingService.ACTION_VOLUME_UPDATE.equals(intent.getAction())) {
                final double volume = intent.getDoubleExtra(AudioRecordingService.EXTRA_VOLUME, 0.0);
                String labelExtra = intent.getStringExtra(AudioRecordingService.EXTRA_LABEL);
                final String label = (labelExtra != null) ? labelExtra : "Detecting...";
                
                if (getActivity() != null) {
                    getActivity().runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            double dbValue = 20 * Math.log10(Math.max(volume, 0.001));
                            volumeText.setText(String.format(java.util.Locale.getDefault(), "%.1f dB", dbValue));
                            if (detectedLabelText != null) {
                                detectedLabelText.setText("检测到: " + label);
                            }
                        }
                    });
                }
            }
        }
    };

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_audio_detection, container, false);
        
        sharedPreferences = requireContext().getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE);
        taskManager = TaskManager.getInstance(requireContext());
        
        initViews(view);
        checkPermissions();
        
        // 检查服务是否在运行
        isRecording = isServiceRunning(AudioRecordingService.class);
        
        // 如果服务在运行，但用户没有启用自动启动，则停止服务（防止遗留进程）
        if (isRecording && !sharedPreferences.getBoolean("auto_start_enabled", false)) {
            android.util.Log.w("AudioDetectionFragment", "Service is running but auto_start not enabled, stopping service");
            Intent serviceIntent = new Intent(requireContext(), AudioRecordingService.class);
            serviceIntent.setAction(AudioRecordingService.ACTION_STOP);
            requireContext().startService(serviceIntent);
            isRecording = false;
        }
        
        updateUI();
        startStatsUpdater();
        
        return view;
    }

    private void initViews(View view) {
        toggleButton = view.findViewById(R.id.toggle_button);
        statusText = view.findViewById(R.id.status_text);
        volumeText = view.findViewById(R.id.volume_text);
        detectedLabelText = view.findViewById(R.id.detected_label_text);
        taskCountText = view.findViewById(R.id.task_count_text);
        recordingCountText = view.findViewById(R.id.recording_count_text);
        progressBar = view.findViewById(R.id.progress_bar);
        historyButton = view.findViewById(R.id.history_button);
        categorySettingsButton = view.findViewById(R.id.category_settings_button);
        importAudioButton = view.findViewById(R.id.import_audio_button); // 新增
        importHistoryButton = view.findViewById(R.id.import_history_button); // 新增
        thresholdSeekBar = view.findViewById(R.id.threshold_seekbar);
        thresholdValueText = view.findViewById(R.id.threshold_value_text);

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
        
        importAudioButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showAudioImport();
            }
        });
        
        importHistoryButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showImportHistory();
            }
        });
        
        setupThresholdSeekBar();
    }

    private void setupThresholdSeekBar() {
        float savedThreshold = sharedPreferences.getFloat(MainActivity.PREF_CONFIDENCE_THRESHOLD, MainActivity.DEFAULT_CONFIDENCE_THRESHOLD);
        int progress = (int)((savedThreshold - 0.5f) * 100);
        thresholdSeekBar.setProgress(progress);
        updateThresholdText(savedThreshold);
        
        thresholdSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                float threshold = 0.5f + (progress / 100.0f);
                updateThresholdText(threshold);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                float threshold = 0.5f + (seekBar.getProgress() / 100.0f);
                saveThreshold(threshold);
                
                if (isRecording) {
                    Toast.makeText(requireContext(), "新阈值将在下次检测时生效", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(requireContext(), 
                        "已保存置信度阈值: " + String.format("%.0f%%", threshold * 100), 
                        Toast.LENGTH_SHORT).show();
                }
            }
        });
    }

    private void updateThresholdText(float threshold) {
        int percent = (int)(threshold * 100);
        thresholdValueText.setText("置信度阈值: " + percent + "%");
    }

    private void saveThreshold(float threshold) {
        SharedPreferences.Editor editor = sharedPreferences.edit();
        editor.putFloat(MainActivity.PREF_CONFIDENCE_THRESHOLD, threshold);
        editor.apply();
    }

    private void showRecordingHistory() {
        Intent intent = new Intent(requireContext(), RecordingHistoryActivity.class);
        startActivity(intent);
    }

    private void showCategorySettings() {
        Intent intent = new Intent(requireContext(), CategorySettingsActivity.class);
        startActivity(intent);
    }
    
    private void showAudioImport() {
        Intent intent = new Intent(requireContext(), AudioImportActivity.class);
        startActivity(intent);
    }
    
    private void showImportHistory() {
        Intent intent = new Intent(requireContext(), ImportedAudioHistoryActivity.class);
        startActivity(intent);
    }

    private void checkPermissions() {
        String[] permissions;
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions = new String[]{
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.POST_NOTIFICATIONS
            };
        } else {
            permissions = new String[]{
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
                Manifest.permission.READ_EXTERNAL_STORAGE
            };
        }

        boolean needsPermission = false;
        for (String permission : permissions) {
            if (ContextCompat.checkSelfPermission(requireContext(), permission) != PackageManager.PERMISSION_GRANTED) {
                needsPermission = true;
                break;
            }
        }

        if (needsPermission) {
            ActivityCompat.requestPermissions(requireActivity(), permissions, PERMISSION_REQUEST_CODE);
        }
    }

    private void toggleRecording() {
        if (!hasPermissions()) {
            checkPermissions();
            Toast.makeText(requireContext(), "需要授予权限才能使用此应用", Toast.LENGTH_SHORT).show();
            return;
        }

        if (!isRecording) {
            startRecording();
        } else {
            stopRecording();
        }
    }

    private void startRecording() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            !BatteryOptimizationHelper.isIgnoringBatteryOptimizations(requireContext())) {
            BatteryOptimizationHelper.requestIgnoreBatteryOptimization(requireActivity());
            Toast.makeText(requireContext(), "请在电池优化设置中允许本应用无限制使用", Toast.LENGTH_LONG).show();
            return;
        }
        
        SharedPreferences.Editor editor = sharedPreferences.edit();
        editor.putBoolean("auto_start_enabled", true);
        editor.apply();
        
        Intent serviceIntent = new Intent(requireContext(), AudioRecordingService.class);
        serviceIntent.setAction(AudioRecordingService.ACTION_START);
        requireContext().startService(serviceIntent);
        
        isRecording = true;
        updateUI();
    }

    private void stopRecording() {
        Intent serviceIntent = new Intent(requireContext(), AudioRecordingService.class);
        serviceIntent.setAction(AudioRecordingService.ACTION_STOP);
        requireContext().startService(serviceIntent);
        
        isRecording = false;
        updateUI();
    }

    private boolean hasPermissions() {
        if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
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
        final android.os.Handler handler = new android.os.Handler();
        Runnable runnable = new Runnable() {
            @Override
            public void run() {
                updateStatsUI();
                handler.postDelayed(this, 2000);
            }
        };
        handler.post(runnable);
    }

    private void updateStatsUI() {
        if (getActivity() != null) {
            getActivity().runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    int activeTaskCount = taskManager.getActiveTaskCount();
                    int totalRecordingCount = taskManager.getTotalRecordingCount();
                    
                    taskCountText.setText(String.valueOf(activeTaskCount));
                    recordingCountText.setText(String.valueOf(totalRecordingCount));
                }
            });
        }
    }

    private boolean isServiceRunning(Class<?> serviceClass) {
        android.app.ActivityManager manager = (android.app.ActivityManager) requireContext().getSystemService(Context.ACTIVITY_SERVICE);
        if (manager != null) {
            for (android.app.ActivityManager.RunningServiceInfo service : manager.getRunningServices(Integer.MAX_VALUE)) {
                if (serviceClass.getName().equals(service.service.getClassName())) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public void onResume() {
        super.onResume();
        IntentFilter filter = new IntentFilter();
        filter.addAction(AudioRecordingService.ACTION_VOLUME_UPDATE);
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requireContext().registerReceiver(volumeReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            requireContext().registerReceiver(volumeReceiver, filter);
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        try {
            requireContext().unregisterReceiver(volumeReceiver);
        } catch (IllegalArgumentException e) {
            // Receiver not registered
        }
    }
}
