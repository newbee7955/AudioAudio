package com.example.snoredetector;

import android.content.Context;
import android.util.Log;

public class SnoreDetector {
    private static final String TAG = "SnoreDetector";
    
    // YAMNet模型检测参数
    private static final float SOUND_CONFIDENCE_THRESHOLD = 0.60f;  // 提高声音置信度阈值到60%
    private static final int AUDIO_SAMPLE_RATE = 16000;            // YAMNet期望的采样率
    private static final int AUDIO_BUFFER_SIZE = 15600;            // YAMNet期望的输入大小 (约0.96秒的16kHz音频)
    private static final int HOP_SIZE = 4800;                       // 滑动窗口步长 (约0.3秒)
    
    // 时间维度决策缓存优化为 1.8 秒短窗口，防止长窗口稀释短促的打鼾声
    private static final int SCORE_HISTORY_CAPACITY = (int) (1.8 / (HOP_SIZE / (double)AUDIO_SAMPLE_RATE));
    private final java.util.Queue<Float> scoreHistory = new java.util.LinkedList<>();
    
    // EMA平滑参数
    private static final float EMA_ALPHA = 0.75f;  // 提高当前帧权重，加快响应
    
    // 80Hz - 1500Hz 带通滤波器状态 (突出打鼾共振峰，关掉空调与风噪)
    private float hpfLastIn = 0.0f;
    private float hpfLastOut = 0.0f;
    private float lpfLastOut = 0.0f;
    private static final float HPF_ALPHA = 0.97f; // 截止频率约 80Hz (削弱低频共振)
    private static final float LPF_ALPHA = 0.82f; // 截止频率约 1500Hz (削弱高频杂音)
    
    // 环境底噪动态跟踪
    private float backgroundNoiseLevel = 0.01f; // 初始背景噪声估值
    private static final float NOISE_FLOOR_EMA = 0.001f; // 缓慢跟踪背景噪声
    
    private YAMNetClassifier yamnetClassifier;
    private int sampleRate;
    
    // 环形缓冲区（大小为窗口的2倍，确保可以滑动）
    private float[] ringBuffer;
    private int ringBufferWritePos = 0;
    private int totalSamplesReceived = 0;
    private int samplesSinceLastInference = 0;  // 距离上次推理的样本数
    
    // EMA平滑状态
    private float smoothedConfidence = 0.0f;
    private String lastLabel = "";
    
    // 推理限频
    private long lastInferenceTime = 0;
    private static final long MIN_INFERENCE_INTERVAL_MS = 250;  // 加快至0.25秒推理一次

    public SnoreDetector(int sampleRate, Context context) {
        Log.d(TAG, "========== SnoreDetector Constructor START ==========");
        Log.d(TAG, "Sample rate: " + sampleRate);
        this.sampleRate = sampleRate;
        
        try {
            this.yamnetClassifier = new YAMNetClassifier(context);
        } catch (Exception e) {
            Log.e(TAG, "FATAL ERROR: Failed to create YAMNetClassifier", e);
        }
        
        this.ringBuffer = new float[AUDIO_BUFFER_SIZE * 2];
    }

    public float getBackgroundNoiseLevel() {
        return backgroundNoiseLevel;
    }
    
    public YAMNetClassifier.SoundDetectionResult detect(byte[] audioBuffer, int size, double rms) {
        if (yamnetClassifier == null || !yamnetClassifier.isModelLoaded()) {
            Log.e(TAG, "YAMNet模型未加载");
            return null;
        }
            
        // 1. 将字节数据转换为浮点数组
        float[] floatAudioData = AudioUtils.bytesToFloats(audioBuffer, size);
            
        // 2. 如果输入采样率不是16kHz，进行重采样以匹配YAMNet模型要求
        if (this.sampleRate != AUDIO_SAMPLE_RATE) {
            floatAudioData = AudioUtils.resampleAudio(floatAudioData, this.sampleRate, AUDIO_SAMPLE_RATE);
        }
        
        // 3. 应用 80Hz-1500Hz 带通滤波器并更新背景噪声估值
        for (int i = 0; i < floatAudioData.length; i++) {
            float in = floatAudioData[i];
            // 高通滤波 (>80Hz)
            float hpfOut = HPF_ALPHA * (hpfLastOut + in - hpfLastIn);
            hpfLastIn = in;
            hpfLastOut = hpfOut;
            
            // 低通滤波 (<1500Hz)
            float lpfOut = LPF_ALPHA * lpfLastOut + (1 - LPF_ALPHA) * hpfOut;
            lpfLastOut = lpfOut;

            floatAudioData[i] = lpfOut;
            
            // 动态低通估计背景音量底噪
            float absIn = Math.abs(lpfOut);
            if (absIn < backgroundNoiseLevel) {
                backgroundNoiseLevel = backgroundNoiseLevel * (1 - NOISE_FLOOR_EMA) + absIn * NOISE_FLOOR_EMA;
            } else {
                backgroundNoiseLevel = backgroundNoiseLevel * (1 - NOISE_FLOOR_EMA * 0.1f) + absIn * NOISE_FLOOR_EMA * 0.1f;
            }
        }
            
        // 4. 写入环形缓冲区
        for (float sample : floatAudioData) {
            ringBuffer[ringBufferWritePos] = sample;
            ringBufferWritePos = (ringBufferWritePos + 1) % ringBuffer.length;
            totalSamplesReceived++;
            samplesSinceLastInference++;
        }
            
        // 检查是否需要触发推理：
        // 1. 已累积足够样本（至少一个窗口）
        // 2. 距离上次推理至少 HOP_SIZE 个样本（宽松匹配）
        // 3. 推理限频：最快 0.4 秒一次
        long currentTime = System.currentTimeMillis();
        boolean shouldInfer = totalSamplesReceived >= AUDIO_BUFFER_SIZE && 
                             samplesSinceLastInference >= HOP_SIZE &&
                             (currentTime - lastInferenceTime) >= MIN_INFERENCE_INTERVAL_MS;
            
        if (shouldInfer) {
            long elapsedMs = currentTime - lastInferenceTime;
            lastInferenceTime = currentTime;
            samplesSinceLastInference = 0;  // 重置计数器
            Log.d(TAG, String.format("[Inference] Triggering (total=%d samples, %.2fs elapsed)", 
                totalSamplesReceived, elapsedMs / 1000.0));
            return performInference(rms);
        }
            
        return null;
    }
        
    /**
     * 执行模型推理（内部方法）
     */
    private YAMNetClassifier.SoundDetectionResult performInference(double rms) {
        // 从环形缓冲区提取窗口数据
        float[] windowData = new float[AUDIO_BUFFER_SIZE];
        int readPos = (ringBufferWritePos - AUDIO_BUFFER_SIZE + ringBuffer.length) % ringBuffer.length;
            
        for (int i = 0; i < AUDIO_BUFFER_SIZE; i++) {
            windowData[i] = ringBuffer[(readPos + i) % ringBuffer.length];
        }
            
        // 调用YAMNet模型
        YAMNetClassifier.SoundDetectionResult rawResult = yamnetClassifier.detectSound(windowData);
            
        if (rawResult == null) {
            return null;
        }
            
        // 应用EMA平滑
        float rawConfidence = rawResult.confidence;
        float currentSnoreScore = rawResult.snoreScore;
            
        // 如果标签变化，重置平滑状态
        if (!rawResult.label.equals(lastLabel)) {
            smoothedConfidence = rawConfidence;  // 新标签，从原始值开始
            lastLabel = rawResult.label;
        } else {
            // 相同标签，应用EMA
            smoothedConfidence = EMA_ALPHA * rawConfidence + (1 - EMA_ALPHA) * smoothedConfidence;
        }
        
        // 更新时间维度决策缓存 (5秒窗口)
        scoreHistory.offer(currentSnoreScore);
        if (scoreHistory.size() > SCORE_HISTORY_CAPACITY) {
            scoreHistory.poll();
        }
        
        // 计算 5 秒内的平均加权得分
        float averageSnoreScore = 0.0f;
        for (Float s : scoreHistory) {
            averageSnoreScore += s;
        }
        averageSnoreScore /= scoreHistory.size();
            
        // 日志记录平滑后的结果和时间维度平均分
        if (rawConfidence >= 0.2f || averageSnoreScore > 0.1f) {
            Log.d(TAG, String.format("[Decision] Label=%s, RawConf=%.2f, Smoothed=%.2f, SnoreScore=%.3f, AvgSnoreScore5s=%.3f, Background=%.4f", 
                rawResult.label, rawConfidence, smoothedConfidence, currentSnoreScore, averageSnoreScore, backgroundNoiseLevel));
        }
            
        // 返回综合结果：
        // label 使用原始 Top-1 标签
        // confidence 传递原始 Top-1 置信度（用于通用轨道）
        // snoreScore 传递 5s 平均加权得分（用于专项轨道）
        return new YAMNetClassifier.SoundDetectionResult(rawResult.label, rawConfidence, averageSnoreScore);
    }
    
    /**
     * 使用原始方法进行检测（作为备份）
     */
    private boolean detectUsingOriginalMethod(byte[] audioBuffer, int bufferSize, double rms) {
        // 使用原来的简单阈值检测方法作为备份
        // 检测音量是否超过阈值
        if (rms > 500.0) {  // 原来的音量阈值
            // 进行简化的频率分析
            return analyzeFrequencyPattern(audioBuffer, bufferSize);
        }
        return false;
    }
    
    /**
     * 分析音频的频率模式（原方法，作为备份）
     */
    private boolean analyzeFrequencyPattern(byte[] audioBuffer, int bufferSize) {
        int sampleCount = bufferSize / 2; // 每个样本占2个字节（16位）
        
        if (sampleCount < 2) {
            return false;
        }
        
        // 计算样本之间的变化频率（简单估算）
        int zeroCrossings = 0;
        short lastSample = 0;
        
        for (int i = 0; i < bufferSize - 1; i += 2) {
            short sample = (short) ((audioBuffer[i + 1] << 8) | (audioBuffer[i] & 0xFF));
            
            if (i > 0) {
                // 检查是否过零点
                if ((lastSample >= 0 && sample < 0) || (lastSample < 0 && sample >= 0)) {
                    zeroCrossings++;
                }
            }
            
            lastSample = sample;
        }
        
        // 根据采样率计算估计频率
        double estimatedFreq = (double) zeroCrossings / 2.0 * ((double) sampleRate / (double) sampleCount);
        
        // 打呼噜通常在低频范围（50-200Hz），检查频率是否在此范围内
        boolean isInSnoreRange = estimatedFreq >= 100.0 && estimatedFreq <= 500.0;
        
        return isInSnoreRange;
    }
    
    /**
     * 获取当前是否在检测到打呼噜状态
     */
    public boolean isCurrentlySnoring() {
        // YAMNet模型实时检测，此方法主要用于兼容性
        return false;
    }
    
    /**
     * 重置检测器状态
     */
    public void reset() {
        // 清空环形缓冲区
        for (int i = 0; i < ringBuffer.length; i++) {
            ringBuffer[i] = 0.0f;
        }
        ringBufferWritePos = 0;
        totalSamplesReceived = 0;
        samplesSinceLastInference = 0;
        
        // 重置EMA状态
        smoothedConfidence = 0.0f;
        lastLabel = "";
        lastInferenceTime = 0;
        
        Log.d(TAG, "Detector reset (ring buffer + EMA state cleared)");
    }
    
    /**
     * 释放资源
     */
    public void close() {
        if (yamnetClassifier != null) {
            yamnetClassifier.close();
            yamnetClassifier = null;
        }
    }
    
    /**
     * 计算音频的RMS值
     */
    public static double calculateRMS(byte[] buffer, int size) {
        return AudioUtils.calculateRMS(buffer, size);
    }
}