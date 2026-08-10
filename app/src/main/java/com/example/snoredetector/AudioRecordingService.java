package com.example.snoredetector;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.AsyncTask;
import android.os.Build;
import android.os.Environment;
import android.os.IBinder;
import android.util.Log;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import androidx.core.app.NotificationCompat;

public class AudioRecordingService extends Service {

    public static final String ACTION_START = "ACTION_START";
    public static final String ACTION_STOP = "ACTION_STOP";
    public static final String ACTION_VOLUME_UPDATE = "com.example.snoredetector.VOLUME_UPDATE"; // 新增：音量更新广播
    public static final String ACTION_RELOAD_CATEGORIES = "com.example.snoredetector.RELOAD_CATEGORIES"; // 新增：重新加载类别配置
    public static final String EXTRA_VOLUME = "volume"; // 新增：音量数据
    public static final String EXTRA_IS_SNORING = "is_snoring"; // 兼容旧代码
    public static final String EXTRA_LABEL = "detected_label"; // 新增：识别出的声音标签
    
    private static final String TAG = "AudioRecordingService";
    
    private AudioRecord audioRecord;
    private android.media.audiofx.AutomaticGainControl agc; // 新增：保存 AGC 引用以便释放
    private volatile boolean isRecording = false; // 修改：使用 volatile 确保线程可见性
    private int bufferSize;
    private byte[] buffer;
    private int actualSampleRate = 16000; // 实际录音采样率（用于保存WAV）
    
    private NotificationManager notificationManager;
    
    private int taskId = 0; // 当前任务ID
    private int recordingCount = 0; // 录音计数
    
    private SnoreDetector snoreDetector;
    private PowerManagerHelper powerManagerHelper;
    private NotificationHelper notificationHelper;
    private TaskManager taskManager;
    
    private com.example.snoredetector.model.RecordingTask currentTask; // 当前任务
    
    @Override
    public void onCreate() {
        super.onCreate();
        
        // ========== 服务创建日志：使用 Log.e 级别确保可见 ==========
        Log.e(TAG, "========================================");
        Log.e(TAG, "SERVICE CREATED - AudioRecordingService.onCreate()");
        Log.e(TAG, "========================================");
        
        Log.d(TAG, "========== Service onCreate START ==========");
        Log.d(TAG, "Service created");
        notificationManager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        
        // 初始化声音检测器 - 现在统一使用16kHz
        Log.d(TAG, "Initializing SnoreDetector with 16000Hz...");
        snoreDetector = new SnoreDetector(16000, this);
        Log.d(TAG, "SnoreDetector initialized");
        
        // 初始化电源管理助手
        Log.d(TAG, "Initializing PowerManagerHelper...");
        powerManagerHelper = new PowerManagerHelper(this);
        Log.d(TAG, "PowerManagerHelper initialized");
        
        // 初始化通知助手
        Log.d(TAG, "Initializing NotificationHelper...");
        notificationHelper = new NotificationHelper(this);
        Log.d(TAG, "NotificationHelper initialized");
        
        // 初始化任务管理器
        Log.d(TAG, "Initializing TaskManager...");
        taskManager = TaskManager.getInstance(this);
        Log.d(TAG, "TaskManager initialized");
        
        Log.e(TAG, "========== SERVICE INIT COMPLETE ==========");
        Log.d(TAG, "========== Service onCreate END ==========");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Log.d(TAG, "========== onStartCommand START ==========");
        Log.d(TAG, "intent: " + intent);
        
        String action = intent != null ? intent.getAction() : null;
        Log.d(TAG, "action: " + action);
        
        if (action != null) {
            if (action.equals(ACTION_START)) {
                Log.d(TAG, "ACTION_START received, calling startRecording()");
                startRecording();
            } else if (action.equals(ACTION_STOP)) {
                Log.d(TAG, "ACTION_STOP received, calling stopRecording()");
                stopRecording();
            } else if (action.equals(ACTION_RELOAD_CATEGORIES)) {
                Log.d(TAG, "ACTION_RELOAD_CATEGORIES received, reloading target categories");
                loadTargetCategories();
                // 只有在录音正在运行且通知助手已初始化时才弹出 Toast
                if (isRecording) {
                    android.widget.Toast.makeText(this, "录音类别配置已重新加载", android.widget.Toast.LENGTH_SHORT).show();
                }
            }
        } else {
            Log.w(TAG, "No action specified in intent, intent is null (Service restarted by system?)");
            // 如果是系统重启服务（intent=null），我们不自动开始录音
            // 除非之前正在录音，但这需要更复杂的持久化状态，目前保守处理，不自动开始
        }
        
        Log.d(TAG, "========== onStartCommand END ==========");
        return START_NOT_STICKY; // 修改为 NOT_STICKY，防止意外重启导致的自动录音
    }

    private void startRecording() {
        Log.d(TAG, "========== startRecording START ==========");
        
        if (isRecording) {
            Log.w(TAG, "Already recording, exiting");
            return;
        }
        
        // 从配置读取置信度阈值
        Log.d(TAG, "Loading confidence threshold from config...");
        loadConfidenceThreshold();
        Log.d(TAG, "Confidence threshold loaded: " + CONFIDENCE_THRESHOLD);
        
        // 从配置读取目标类别
        Log.d(TAG, "Loading target categories from config...");
        loadTargetCategories();
        Log.d(TAG, "Target categories loaded: " + targetCategories.size() + " categories");
        
        // 创建新的任务
        Log.d(TAG, "Creating new task...");
        currentTask = taskManager.createNewTask();
        taskId = currentTask.getTaskId();
        recordingCount = 0;
        Log.d(TAG, "New task created: taskId=" + taskId);
        
        Log.d(TAG, "Starting recording for task " + taskId + " with confidence threshold: " + CONFIDENCE_THRESHOLD);
        
        // 初始化音频录制参数
        // 优先尝试高质量采样率，用于保存录音；识别时会降采样到16kHz
        final int[] sampleRates = {48000, 44100, 16000, 22050, 11025, 8000};
        final int[] audioSources = {MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC, MediaRecorder.AudioSource.VOICE_COMMUNICATION};
        
        boolean initialized = false;
        int chosenSampleRate = 16000;
        
        Log.d(TAG, "Trying to initialize AudioRecord with different configurations (prioritizing high quality)...");
        for (int rate : sampleRates) {
            for (int source : audioSources) {
                try {
                    Log.d(TAG, "Trying: rate=" + rate + ", source=" + source);
                    int minBufSize = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                    if (minBufSize == AudioRecord.ERROR_BAD_VALUE) {
                        Log.w(TAG, "Bad value for rate=" + rate);
                        continue;
                    }
                    
                    bufferSize = Math.max(minBufSize, rate * 2 / 10); // 200ms buffer
                    Log.d(TAG, "Buffer size: " + bufferSize);
                    audioRecord = new AudioRecord(source, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufferSize);
                    
                    if (audioRecord.getState() == AudioRecord.STATE_INITIALIZED) {
                        chosenSampleRate = rate;
                        actualSampleRate = rate; // 保存实际采样率
                        initialized = true;
                        Log.d(TAG, "SUCCESS! Initialized AudioRecord: Source=" + source + ", Rate=" + rate);
                        break;
                    } else {
                        Log.w(TAG, "AudioRecord state not initialized: " + audioRecord.getState());
                        audioRecord.release();
                    }
                } catch (Exception e) {
                    Log.e(TAG, "Failed to init AudioRecord with rate " + rate + " and source " + source, e);
                }
            }
            if (initialized) break;
        }
        
        if (!initialized) {
            Log.e(TAG, "FATAL ERROR: Failed to initialize AudioRecord with any configuration!");
            Log.e(TAG, "========== startRecording FAILED ==========");
            return;
        }
        
        try {
            Log.d(TAG, "Starting AudioRecord recording...");
            audioRecord.startRecording();
            int recordingState = audioRecord.getRecordingState();
            Log.d(TAG, "AudioRecord recording state: " + recordingState);
            
            if (audioRecord.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                Log.e(TAG, "AudioRecord failed to start recording (state: " + recordingState + ")");
                Log.e(TAG, "========== startRecording FAILED ==========");
                return;
            }
            
            // 启用自动增益控制 (AGC)
            if (android.media.audiofx.AutomaticGainControl.isAvailable()) {
                agc = android.media.audiofx.AutomaticGainControl.create(audioRecord.getAudioSessionId());
                if (agc != null) {
                    agc.setEnabled(true);
                    Log.d(TAG, "Automatic Gain Control (AGC) enabled");
                }
            } else {
                Log.d(TAG, "Automatic Gain Control (AGC) is not available on this device");
            }
            
            isRecording = true;
            buffer = new byte[bufferSize];
            Log.d(TAG, "Recording started successfully, buffer allocated: " + bufferSize + " bytes");
            
            // 更新检测器的采样率
            // SnoreDetector 会自动将音频降采样到16kHz供YAMNet模型使用
            Log.d(TAG, "Re-initializing SnoreDetector (input: " + chosenSampleRate + "Hz, model: 16000Hz)");
            snoreDetector = new SnoreDetector(chosenSampleRate, this);
            Log.d(TAG, "SnoreDetector re-initialized");
            
            // 获取唤醒锁以保持CPU运行
            Log.d(TAG, "Acquiring wake lock...");
            powerManagerHelper.acquireWakeLock();
            Log.d(TAG, "Wake lock acquired");
            
            // 启动录制任务 - 使用普通线程替代AsyncTask以提高后台稳定性
            Log.d(TAG, "Starting recording thread...");
            startRecordingThread();
            Log.d(TAG, "Recording thread started");
            
            // 更新通知
            String contentText = "正在监测声音 (任务 " + taskId + ")";
            Log.d(TAG, "Starting foreground service with notification: " + contentText);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(1, notificationHelper.createForegroundServiceNotification(contentText), 
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
            } else {
                startForeground(1, notificationHelper.createForegroundServiceNotification(contentText));
            }
            Log.d(TAG, "Foreground service started");
            Log.d(TAG, "========== startRecording SUCCESS ==========");
            
        } catch (Exception e) {
            Log.e(TAG, "FATAL ERROR in startRecording", e);
            Log.e(TAG, "========== startRecording FAILED ==========");
        }
    }

    private void stopRecording() {
        Log.d(TAG, "Stopping recording");
        
        if (!isRecording) {
            Log.w(TAG, "Not recording, nothing to stop");
            return;
        }
        
        isRecording = false;
        
        if (audioRecord != null) {
            try {
                audioRecord.stop();
            } catch (Exception e) {
                Log.e(TAG, "Error stopping AudioRecord", e);
            }
            audioRecord.release();
            audioRecord = null;
        }
        
        // 释放 AGC 资源
        if (agc != null) {
            try {
                agc.setEnabled(false);
                agc.release();
            } catch (Exception e) {
                Log.e(TAG, "Error releasing AGC", e);
            }
            agc = null;
        }
        
        // 释放唤醒锁
        powerManagerHelper.releaseWakeLock();
        
        // 关键修复：停止时完全移除通知，不保留
        stopForeground(true); // true = 移除通知
        
        Log.e(TAG, "[NOTIFICATION] Service stopped, notification removed");
    }
    
    // 从配置读取置信度阈值
    private void loadConfidenceThreshold() {
        SharedPreferences prefs = getSharedPreferences(MainActivity.PREFS_NAME, MODE_PRIVATE);
        CONFIDENCE_THRESHOLD = prefs.getFloat(MainActivity.PREF_CONFIDENCE_THRESHOLD, MainActivity.DEFAULT_CONFIDENCE_THRESHOLD);
        Log.d(TAG, "Loaded confidence threshold: " + CONFIDENCE_THRESHOLD);
    }
    
    // 从配置读取目标类别
    private void loadTargetCategories() {
        SharedPreferences prefs = getSharedPreferences(MainActivity.PREFS_NAME, MODE_PRIVATE);
        String categoriesStr = prefs.getString(MainActivity.PREF_TARGET_CATEGORIES, MainActivity.DEFAULT_TARGET_CATEGORIES);
        
        // 解析逗号分隔的字符串
        targetCategories.clear();
        if (categoriesStr != null && !categoriesStr.isEmpty()) {
            String[] categories = categoriesStr.split(",");
            for (String category : categories) {
                String trimmed = category.trim();
                if (!trimmed.isEmpty()) {
                    targetCategories.add(trimmed);
                }
            }
        }
        
        // 如果没有配置或配置为空，使用默认值
        if (targetCategories.isEmpty()) {
            targetCategories.addAll(DEFAULT_TARGET_CATEGORIES);
        }
        
        Log.d(TAG, "Loaded " + targetCategories.size() + " target categories: " + targetCategories.toString());
    }

    private long lastBroadcastTime = 0;
    private static final long BROADCAST_THROTTLE_MS = 150; // 150ms 防抖节流，防止高频广播拖垮主线程

    private void sendVolumeUpdate(double rms, String label) {
        long now = System.currentTimeMillis();
        if (now - lastBroadcastTime < BROADCAST_THROTTLE_MS) {
            return; // 节流跳过，降低 IPC 与 UI 渲染开销
        }
        lastBroadcastTime = now;

        Intent volumeIntent = new Intent(ACTION_VOLUME_UPDATE);
        volumeIntent.setPackage(getPackageName()); // 明确指定包名，防止被系统拦截
        volumeIntent.putExtra(EXTRA_VOLUME, rms);
        volumeIntent.putExtra(EXTRA_IS_SNORING, label.toLowerCase().contains("snore"));
        volumeIntent.putExtra(EXTRA_LABEL, label);
        sendBroadcast(volumeIntent);
    }

    private double calculateRMS(byte[] buffer, int size) {
        if (size <= 0) return 0.0;
        double sum = 0;
        for (int i = 0; i < size; i += 2) {
            if (i + 1 >= size) break;
            short sample = (short) (((buffer[i + 1] & 0xFF) << 8) | (buffer[i] & 0xFF));
            sum += (double) sample * sample;
        }
        return Math.sqrt(sum / (size / 2.0));
    }

    private void startRecordingThread() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                recordingLoop();
            }
        }, "RecordingThread").start();
    }

    private long recordingStartTime = 0;
    private long lastRecordingEndTime = 0;
    private long lastPositiveSoundTime = 0; // 最近一次检测到有效声音的时间
    private boolean isCurrentlyRecordingAudio = false;
    private com.example.snoredetector.model.SnoreRecording currentSnoreRecording = null;
    private File currentRecordingFile = null;
    private double maxVolumeDuringRecording = 0.0;
    private String bestLabelDuringRecording = "Unknown";
    private float maxConfidenceDuringRecording = 0.0f;
    private java.util.Set<String> detectedLabelsDuringRecording = new java.util.LinkedHashSet<>();
    
    // 录音控制参数
    private static final long MIN_RECORDING_MS = 3000;        // 最短录音3秒
    private static final long MAX_RECORDING_MS = 120000;      // 最长录音120秒
    private static final long MIN_INTERVAL_MS = 1000;         // 录音间隔1秒
    private static final long QUIET_STOP_THRESHOLD_MS = 3500; // 精准切断：3.5秒检测不到目标声音即自动切断保存
    
    // 识别准确度控制（使用 MainActivity 中定义的默认值，确保一致性）
    private static float CONFIDENCE_THRESHOLD = MainActivity.DEFAULT_CONFIDENCE_THRESHOLD;  // 将从配置读取，默认45%
    private static final double MIN_VOLUME_THRESHOLD = 80.0; // 进一步降低：最低音量阈值(防止环境太静无法触发)
    
    // ==================== 双阈值状态机参数 ====================
    private enum DetectionState { IDLE, ACTIVE }
    private DetectionState detectionState = DetectionState.IDLE;
    
    // 双阈值状态机参数（使用 MainActivity 配置的阈值作为基础）
    private static final float ENTER_THRESHOLD_BASE = MainActivity.DEFAULT_CONFIDENCE_THRESHOLD; // 使用用户设置的阈值作为进入阈值
    private static final float EXIT_THRESHOLD = 0.30f;     // 退出阈值
    private static final int ENTER_FRAMES = 1;             // 优化：连续1帧触发，只要识别到就立即录音
    private static final int EXIT_FRAMES = 5;              // 增加到5帧：防止状态机切换太频繁导致录音过短
    
    private String currentDetectedCategory = null;
    private int consecutiveHighFrames = 0;
    private int consecutiveLowFrames = 0;
    
    // ==================== 目标类别定义 ====================
    // 默认值：扩展到30+个常见声音类别，涵盖日常生活中的重要声音事件
    // 会从 SharedPreferences 动态读取，支持运行时配置
    private static final java.util.Set<String> DEFAULT_TARGET_CATEGORIES = new java.util.HashSet<>(java.util.Arrays.asList(
        // 人声类（10个）
        "Speech", "Singing", "Laughter", "Crying", "Baby cry", "Infant cry",
        "Cough", "Sneeze", "Snoring", "Whispering",
        
        // 音乐类（1个）
        "Music",
        
        // 动物类（6个）
        "Dog", "Bark", "Cat", "Meow", "Bird", "Chicken",
        
        // 警报/通知类（8个）
        "Alarm", "Siren", "Alarm clock", "Doorbell", "Ringtone", 
        "Telephone", "Beep", "Horn",
        
        // 危险/异常声音类（5个）
        "Glass", "Breaking", "Explosion", "Bang", "Fire",
        
        // 家居/日常类（8个）
        "Door", "Knock", "Tap", "Clicking", "Keys jangling",
        "Water", "Running water", "Drip",
        
        // 交通/车辆类（6个）
        "Vehicle", "Car", "Engine", "Motorcycle", "Train", "Aircraft",
        
        // 天气/自然类（3个）
        "Rain", "Thunder", "Wind"
    ));
    
    // 当前使用的目标类别（从配置读取）
    private java.util.Set<String> targetCategories = new java.util.HashSet<>(DEFAULT_TARGET_CATEGORIES);

    private void recordingLoop() {
        Log.d(TAG, "Recording loop started");
        long lastVolumeUpdate = System.currentTimeMillis();
        long lastNotificationUpdate = System.currentTimeMillis();
        String lastNotificationText = "";
        
        try {
            while (isRecording) {
                if (audioRecord == null || audioRecord.getState() != AudioRecord.STATE_INITIALIZED) {
                    Log.e(TAG, "AudioRecord is not initialized in loop");
                    break;
                }

                int bytesRead = audioRecord.read(buffer, 0, bufferSize);
                
                if (bytesRead > 0) {
                    // 更新 1.5 秒预录切片池
                    updatePreRollBuffer(buffer, bytesRead);

                    double rms = calculateRMS(buffer, bytesRead);
                    
                    // 1. 始终保存音频（如果正在录制中）
                    if (isCurrentlyRecordingAudio) {
                        saveAudioData(buffer, bytesRead);
                    }

                    // 2. 声音识别逻辑
                    YAMNetClassifier.SoundDetectionResult detectionResult = snoreDetector.detect(buffer, bytesRead, rms);
                    
                    if (detectionResult != null) {
                        String label = detectionResult.label;
                        float snoreScore = detectionResult.snoreScore; // 加权后的打鼾得分
                        float rawConfidence = detectionResult.confidence; // 原始 Top-1 置信度
                        
                        // 综合决策逻辑：
                        // 1. 打鼾路径：检查加权分
                        boolean isSnoringDetected = snoreScore >= 0.35f; 
                        
                        // 2. 通用路径：检查是否在用户勾选的目标类别中
                        boolean isOtherTargetDetected = isTargetCategory(label) && rawConfidence >= CONFIDENCE_THRESHOLD;
                        
                        boolean passFilter = true;
                        String filterReason = "";
                        
                        // 第一层：静音门控 (Silence Gate)
                        if (rms < MIN_VOLUME_THRESHOLD) {
                            passFilter = false;
                            filterReason = String.format("[SILENCE-GATE] RMS=%.1f", rms);
                        }
                        // 第二层：双轨判定 (只要满足一个就通过)
                        else if (!isSnoringDetected && !isOtherTargetDetected) {
                            passFilter = false;
                            filterReason = String.format("[NOT-TARGET] Label=%s(%.2f), SnoreScore=%.2f", 
                                label, rawConfidence, snoreScore);
                        }
                        
                        boolean isIgnorableNoise = "Silence".equalsIgnoreCase(label) 
                            || "Background noise".equalsIgnoreCase(label) 
                            || "Noise".equalsIgnoreCase(label) 
                            || "Wind".equalsIgnoreCase(label)
                            || "Hum".equalsIgnoreCase(label);

                        // 关键修复：只有在检测到强目标事件且非环境背景杂音时，才刷新最后发声时间延长录音
                        if (passFilter && !isIgnorableNoise && isCurrentlyRecordingAudio) {
                            lastPositiveSoundTime = System.currentTimeMillis();
                        }
                        
                        // 只有通过过滤的声音才真正驱动状态机
                        float finalDecisionScore = 0.0f;
                        if (passFilter) {
                            // 如果是打鼾，使用 snoreScore；如果是其他声音，使用其原始置信度
                            finalDecisionScore = isSnoringDetected ? snoreScore : rawConfidence;
                            
                            Log.d(TAG, String.format("[PASS-FILTER] Type=%s, Label=%s, Score=%.2f, RMS=%.1f", 
                                isSnoringDetected ? "SNORE" : "OTHER", label, finalDecisionScore, rms));
                        }
                        
                        // 双阈值状态机处理
                        processStateMachine(label, finalDecisionScore, rms);
                    }

                    // 3. 录音停止状态机（优化：智能延续录音）
                    if (isCurrentlyRecordingAudio) {
                        long duration = System.currentTimeMillis() - recordingStartTime;
                        long quietDuration = System.currentTimeMillis() - lastPositiveSoundTime;
                        
                        // 详细日志：每100ms输出一次录音状态
                        if (duration % 100 < 20) {
                            Log.e(TAG, String.format("[REC-STATUS] duration=%.1fs, quiet=%.1fs, RMS=%.1f, threshold=%.1f, willStop=%b",
                                duration/1000.0, quietDuration/1000.0, rms, MIN_VOLUME_THRESHOLD,
                                (duration >= MIN_RECORDING_MS && quietDuration >= QUIET_STOP_THRESHOLD_MS)));
                        }
                                            
                        // 停止条件：
                        // a. 超过120秒（强制停止）
                        // b. 已满3秒 且 最近5秒内没有检测到有效声音（RMS < 80）
                        if (duration >= MAX_RECORDING_MS) {
                            Log.e(TAG, "Recording max duration reached (" + (MAX_RECORDING_MS/1000) + "s), forcing stop");
                            // 添加Toast提示：达到最大时长
                            showToast("录音达到最大时长120秒，停止录制");
                            stopCurrentRecording();
                        } else if (duration >= MIN_RECORDING_MS && quietDuration >= QUIET_STOP_THRESHOLD_MS) {
                            Log.e(TAG, String.format("Sound stopped for %.1fs, ending recording (total: %.1fs)",
                                quietDuration/1000.0, duration/1000.0));
                            // 添加Toast提示：静音时长超过阈值
                            showToast(String.format("录音停止：静音%.1f秒，总时长%.1f秒", 
                                quietDuration/1000.0, duration/1000.0));
                            stopCurrentRecording();
                        } else if (isCurrentlyRecordingAudio) {
                            // 添加调试日志：显示当前状态（每2秒输出一次）
                            if (duration % 2000 < 100) {
                                Log.d(TAG, String.format("Recording in progress: duration=%.1fs, quiet=%.1fs", 
                                    duration/1000.0, quietDuration/1000.0));
                            }
                        }
                        // 注：只要有声音能量（RMS >= 80），录音就会持续，直到达到120秒或真正静音5秒
                    }

                    // 4. UI与广播更新
                    if (System.currentTimeMillis() - lastVolumeUpdate >= 500) {
                        String displayLabel = (detectionResult != null) ? detectionResult.label : "Detecting...";
                        sendVolumeUpdate(rms, displayLabel);
                        lastVolumeUpdate = System.currentTimeMillis();
                    }
                    
                    // 通知更新频率：每5秒更新一次，且只在内容有变化时更新（防止通知爆炸）
                    long now = System.currentTimeMillis();
                    if (now - lastNotificationUpdate >= 5000) {
                        String statusText = isCurrentlyRecordingAudio ? 
                            "录音中: " + (now - recordingStartTime)/1000 + "s" : 
                            "正在监测中... (已录制: " + recordingCount + ")";
                        
                        // 只在文本变化时才更新通知
                        if (!statusText.equals(lastNotificationText)) {
                            notificationHelper.updateForegroundServiceNotification(statusText);
                            lastNotificationText = statusText;
                            lastNotificationUpdate = now;
                        }
                    }
                }
                
                try { Thread.sleep(10); } catch (InterruptedException e) { break; }
            }
        } catch (Exception e) {
            Log.e(TAG, "Exception in recording loop", e);
        } finally {
            if (isCurrentlyRecordingAudio) stopCurrentRecording();
            Log.d(TAG, "Recording loop stopped");
        }
    }

    // 1.5 秒环形预录缓冲区 (16000Hz * 2 bytes * 1.5s = 48000 bytes)
    private static final int PRE_ROLL_CAPACITY = 48000;
    private final byte[] preRollBuffer = new byte[PRE_ROLL_CAPACITY];
    private int preRollWritePos = 0;
    private boolean preRollFull = false;

    private void updatePreRollBuffer(byte[] data, int length) {
        for (int i = 0; i < length; i++) {
            preRollBuffer[preRollWritePos] = data[i];
            preRollWritePos = (preRollWritePos + 1) % PRE_ROLL_CAPACITY;
            if (preRollWritePos == 0) preRollFull = true;
        }
    }

    private void writePreRollToOutputStream(FileOutputStream os) throws IOException {
        if (os == null) return;
        if (preRollFull) {
            os.write(preRollBuffer, preRollWritePos, PRE_ROLL_CAPACITY - preRollWritePos);
            os.write(preRollBuffer, 0, preRollWritePos);
        } else {
            os.write(preRollBuffer, 0, preRollWritePos);
        }
    }

    private FileOutputStream recordingOutputStream = null;

    private void startNewRecording(String label) {
        try {
            stopCurrentRecording(); // 确保清理旧的
            
            recordingStartTime = System.currentTimeMillis();
            lastPositiveSoundTime = System.currentTimeMillis(); // 初始化最后有效声音时间
            
            detectedLabelsDuringRecording.clear();
            if (label != null && !label.equals("Unknown")) {
                detectedLabelsDuringRecording.add(label);
            }
            
            currentSnoreRecording = taskManager.createNewRecording(taskId, label);
            currentRecordingFile = new File(currentSnoreRecording.getFilePath());
            
            File parentDir = currentRecordingFile.getParentFile();
            if (parentDir != null && !parentDir.exists()) parentDir.mkdirs();
            
            recordingOutputStream = new FileOutputStream(currentRecordingFile);
            
            // 关键优化：将前 1.5 秒预录切片率先写入文件，确保录音不丢失前奏
            writePreRollToOutputStream(recordingOutputStream);
            
            isCurrentlyRecordingAudio = true;
            recordingCount = currentSnoreRecording.getRecordingId();
            maxVolumeDuringRecording = 0.0;
            
            Log.e(TAG, "Started recording sound: " + label + " at " + currentRecordingFile.getAbsolutePath());
            Log.e(TAG, "Recording initialized: startTime=" + recordingStartTime + ", lastPositiveTime=" + lastPositiveSoundTime);
            
            // 添加Toast提示：录音开始
            showToast("开始录音: " + label);
        } catch (IOException e) {
            Log.e(TAG, "Error starting new recording", e);
            isCurrentlyRecordingAudio = false;
            showToast("录音启动失败: " + e.getMessage());
        }
    }

    private void stopCurrentRecording() {
        if (isCurrentlyRecordingAudio) {
            try {
                if (recordingOutputStream != null) {
                    recordingOutputStream.close();
                    recordingOutputStream = null;
                }
            } catch (IOException e) {
                Log.e(TAG, "Error closing stream", e);
            }
            
            if (currentSnoreRecording != null) {
                // 使用录制过程中收集的所有标签更新记录
                if (!detectedLabelsDuringRecording.isEmpty()) {
                    StringBuilder sb = new StringBuilder();
                    for (String label : detectedLabelsDuringRecording) {
                        if (sb.length() > 0) sb.append(", ");
                        sb.append(label);
                    }
                    currentSnoreRecording.setSoundLabel(sb.toString());
                    Log.d(TAG, "Recording labels updated: " + sb.toString());
                } else if (!bestLabelDuringRecording.equals("Unknown")) {
                    currentSnoreRecording.setSoundLabel(bestLabelDuringRecording);
                }
                
                String pcmPath = currentSnoreRecording.getFilePath();
                String wavPath = pcmPath.replace(".pcm", ".wav");
                // 使用实际的录音采样率转换WAV
                AudioUtils.pcmToWav(pcmPath, wavPath, actualSampleRate);
                currentSnoreRecording.setFilePath(wavPath); // 更新为wav路径
                
                taskManager.finishRecording(currentSnoreRecording, maxVolumeDuringRecording);
                
                Log.d(TAG, "Stopped and saved recording: " + bestLabelDuringRecording + 
                    " (confidence: " + maxConfidenceDuringRecording + 
                    ", volume: " + maxVolumeDuringRecording + 
                    ", sampleRate: " + actualSampleRate + "Hz)");
            }
            
            isCurrentlyRecordingAudio = false;
            lastRecordingEndTime = System.currentTimeMillis();
            currentRecordingFile = null;
            currentSnoreRecording = null;
        }
    }

    private void saveAudioData(byte[] data, int size) {
        if (isCurrentlyRecordingAudio && recordingOutputStream != null) {
            try {
                recordingOutputStream.write(data, 0, size);
                
                double rms = calculateRMS(data, size);
                if (rms > maxVolumeDuringRecording) {
                    maxVolumeDuringRecording = rms;
                }
            } catch (IOException e) {
                Log.e(TAG, "Error writing audio data", e);
                stopCurrentRecording();
            }
        }
    }
    
    
    private YAMNetClassifier.SoundDetectionResult detectSound(double rms) {
        // 使用YAMNet模型进行声音检测
        return snoreDetector.detect(buffer, bufferSize, rms);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        Log.d(TAG, "Service destroyed");
        
        if (isRecording) {
            stopRecording();
        }
        
        // 释放打呼噶检测器资源
        if (snoreDetector != null) {
            snoreDetector.close();
        }
        
        // 完成当前任务（如果存在）
        if (currentTask != null) {
            taskManager.finishTask(currentTask.getTaskId());
        }
    }
    
    /**
     * 判断是否为目标类别
     */
    private boolean isTargetCategory(String label) {
        if (label == null || label.isEmpty() || "Silence".equalsIgnoreCase(label)) {
            return false;
        }
        
        // 全支持模式：只要识别到有效声音事件（非纯静音），全量支持检测与捕获！
        if (targetCategories.contains("ALL_SOUNDS") || targetCategories.contains("ALL")) {
            return true;
        }
        
        // 支持部分匹配
        for (String target : targetCategories) {
            if (label.contains(target) || target.contains(label)) {
                return true;
            }
        }
        return false;
    }
    
    /**
     * 双阈值状态机处理
     */
    private void processStateMachine(String label, float smoothedConf, double rms) {
        long currentTime = System.currentTimeMillis();
        
        // 动态调整进入阈值：基础分 + 音量相关修正 (音量越大，对置信度要求越低)
        float dynamicEnterThreshold = ENTER_THRESHOLD_BASE;
        if (rms > 1000.0) dynamicEnterThreshold -= 0.05f; // 大声时放宽
        if (rms < 300.0) dynamicEnterThreshold += 0.05f;  // 小声时严格
        
        switch (detectionState) {
            case IDLE:
                // 空闲状态：检查是否满足进入条件
                if (smoothedConf >= dynamicEnterThreshold) {
                    consecutiveHighFrames++;
                    
                    Log.d(TAG, String.format("[StateMachine] IDLE: SnoreScore=%.3f, threshold=%.2f, frames=%d/%d", 
                        smoothedConf, dynamicEnterThreshold, consecutiveHighFrames, ENTER_FRAMES));
                    
                    // 满足进入条件
                    if (consecutiveHighFrames >= ENTER_FRAMES) {
                        // 关键修复：只有在没有录音时才启动新录音
                        if (isCurrentlyRecordingAudio) {
                            Log.e(TAG, "[StateMachine] IDLE: Already recording, skip new recording start");
                            consecutiveHighFrames = 0; // 重置计数，防止频繁触发
                            return;
                        }
                        
                        // 检查冷却时间
                        if (currentTime - lastRecordingEndTime >= MIN_INTERVAL_MS) {
                            detectionState = DetectionState.ACTIVE;
                            consecutiveLowFrames = 0;
                            lastPositiveSoundTime = currentTime;
                            
                            // 开始录音
                            bestLabelDuringRecording = label;
                            maxConfidenceDuringRecording = smoothedConf;
                            startNewRecording(label);
                            // 注释掉声音检测通知，防止通知爆炸（已发送2049个通知导致系统限制）
                            // notificationHelper.showSoundDetectedNotification(taskId, recordingCount, label);
                            
                            Log.d(TAG, String.format("[StateMachine] IDLE -> ACTIVE: %s (%.2f)", label, smoothedConf));
                        } else {
                            long waitTime = MIN_INTERVAL_MS - (currentTime - lastRecordingEndTime);
                            Log.d(TAG, "[StateMachine] In cooldown, waiting " + waitTime + "ms");
                        }
                    }
                } else {
                    // 重置计数
                    consecutiveHighFrames = 0;
                    currentDetectedCategory = null;
                }
                break;
                
            case ACTIVE:
                // 激活状态：检查是否满足退出条件
                // 注：lastPositiveSoundTime 已在主循环中通过 RMS 判断更新，这里不再重复更新
                
                // 收集检测到的所有不同类型的声音标签
                if (smoothedConf >= EXIT_THRESHOLD) {
                    if (label != null && !label.equals("Unknown") && !label.isEmpty()) {
                        detectedLabelsDuringRecording.add(label);
                    }
                }
                
                // 更新最佳标签（用于后台日志，最终保存时会合并所有标签）
                if (isCurrentlyRecordingAudio && smoothedConf > maxConfidenceDuringRecording) {
                    maxConfidenceDuringRecording = smoothedConf;
                    bestLabelDuringRecording = label;
                    Log.d(TAG, String.format("[StateMachine] Label updated: %s (%.2f)", label, smoothedConf));
                }
                
                if (smoothedConf < EXIT_THRESHOLD) {
                    consecutiveLowFrames++;
                    consecutiveHighFrames = 0;
                    
                    Log.d(TAG, String.format("[StateMachine] ACTIVE: %s (%.2f) lowFrames=%d/%d", 
                        label, smoothedConf, consecutiveLowFrames, EXIT_FRAMES));
                    
                    // 满足退出条件
                    if (consecutiveLowFrames >= EXIT_FRAMES) {
                        detectionState = DetectionState.IDLE;
                        currentDetectedCategory = null;
                        consecutiveLowFrames = 0;
                        
                        Log.d(TAG, String.format("[StateMachine] ACTIVE -> IDLE: ending event"));
                        // 注：录音由 recordingLoop 中的超时逻辑处理
                    }
                } else {
                    // 持续高置信度
                    consecutiveHighFrames++;
                    consecutiveLowFrames = 0;
                }
                break;
        }
    }
    
    /**
     * 显示Toast提示（用于调试）
     */
    private void showToast(final String message) {
        android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
        handler.post(new Runnable() {
            @Override
            public void run() {
                android.widget.Toast.makeText(AudioRecordingService.this, message, android.widget.Toast.LENGTH_SHORT).show();
            }
        });
    }
}