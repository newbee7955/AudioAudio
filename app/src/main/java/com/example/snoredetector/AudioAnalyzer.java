package com.example.snoredetector;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.util.Log;

import com.example.snoredetector.model.ImportedAudioAnalysis;
import com.example.snoredetector.model.SoundEvent;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 音频分析器：解码音频文件并进行声音识别（支持多线程并行）
 */
public class AudioAnalyzer {
    private static final String TAG = "AudioAnalyzer";
    private static final float MIN_CONFIDENCE = 0.50f;  // 最小置信度阈值
    private static final int SEGMENT_DURATION_MS = 1000; // 每段分析1秒
    private static final int SAMPLE_RATE = 16000;        // YAMNet需要16kHz采样率
    private static final int THREAD_COUNT = 4;           // 并行线程数
    
    private Context context;
    private AnalysisCallback callback;
    private ExecutorService executorService;
    
    public interface AnalysisCallback {
        void onProgress(int progress, int total);
        void onComplete(ImportedAudioAnalysis result);
        void onError(String error);
    }
    
    public AudioAnalyzer(Context context) {
        this.context = context;
        this.executorService = Executors.newFixedThreadPool(THREAD_COUNT);
    }
    
    /**
     * 分析音频文件（多线程版本）
     */
    public void analyzeAudio(String audioFilePath, AnalysisCallback callback) {
        this.callback = callback;
        
        new Thread(() -> {
            try {
                Log.e(TAG, "Starting multi-threaded audio analysis: " + audioFilePath);
                
                // 1. 提取音频信息
                MediaExtractor extractor = new MediaExtractor();
                extractor.setDataSource(audioFilePath);
                
                // 查找音频轨道
                int audioTrackIndex = -1;
                MediaFormat format = null;
                for (int i = 0; i < extractor.getTrackCount(); i++) {
                    MediaFormat fmt = extractor.getTrackFormat(i);
                    String mime = fmt.getString(MediaFormat.KEY_MIME);
                    if (mime != null && mime.startsWith("audio/")) {
                        audioTrackIndex = i;
                        format = fmt;
                        break;
                    }
                }
                
                if (audioTrackIndex == -1) {
                    callback.onError("未找到音频轨道");
                    return;
                }
                
                extractor.selectTrack(audioTrackIndex);
                
                // 获取音频时长和采样率
                long durationUs = format.getLong(MediaFormat.KEY_DURATION);
                long durationMs = durationUs / 1000;
                int originalSampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                int channelCount = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                
                Log.e(TAG, String.format("Audio info: duration=%dms, sampleRate=%d, channels=%d", 
                    durationMs, originalSampleRate, channelCount));
                
                // 创建分析结果对象
                String fileName = audioFilePath.substring(audioFilePath.lastIndexOf("/") + 1);
                ImportedAudioAnalysis analysis = new ImportedAudioAnalysis(audioFilePath, fileName, durationMs);
                
                // 2. 先完整解码音频到内存
                Log.e(TAG, "Step 1/2: Decoding audio to memory...");
                List<AudioSegment> segments = decodeAudioToSegments(audioFilePath, format, 
                    originalSampleRate, channelCount, durationMs);
                
                if (segments.isEmpty()) {
                    callback.onError("音频解码失败");
                    return;
                }
                
                Log.e(TAG, String.format("Step 2/2: Analyzing %d segments with %d threads...", 
                    segments.size(), THREAD_COUNT));
                
                // 3. 多线程并行识别
                analyzeSegmentsParallel(analysis, segments, durationMs);
                
                extractor.release();
                
                Log.e(TAG, String.format("Analysis complete: %d events found in %d segments", 
                    analysis.getTotalEvents(), segments.size()));
                callback.onComplete(analysis);
                
            } catch (Exception e) {
                Log.e(TAG, "Error analyzing audio", e);
                callback.onError("分析失败: " + e.getMessage());
            }
        }).start();
    }
    
    /**
     * 解码音频到内存分段
     */
    private List<AudioSegment> decodeAudioToSegments(String audioFilePath, MediaFormat format,
                                                      int originalSampleRate, int channelCount, long durationMs) {
        List<AudioSegment> segments = new ArrayList<>();
        MediaExtractor extractor = new MediaExtractor();
        
        try {
            extractor.setDataSource(audioFilePath);
            extractor.selectTrack(0);
            
            MediaCodec decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
            decoder.configure(format, null, null, 0);
            decoder.start();
            
            ByteBuffer[] inputBuffers = decoder.getInputBuffers();
            ByteBuffer[] outputBuffers = decoder.getOutputBuffers();
            MediaCodec.BufferInfo bufferInfo = new MediaCodec.BufferInfo();
            
            boolean inputDone = false;
            boolean outputDone = false;
            
            List<Short> audioSamples = new ArrayList<>();
            int samplesPerSegment = originalSampleRate * channelCount;
            int segmentIndex = 0;
            
            while (!outputDone) {
                if (!inputDone) {
                    int inputBufferIndex = decoder.dequeueInputBuffer(10000);
                    if (inputBufferIndex >= 0) {
                        ByteBuffer inputBuffer = inputBuffers[inputBufferIndex];
                        int sampleSize = extractor.readSampleData(inputBuffer, 0);
                        
                        if (sampleSize < 0) {
                            decoder.queueInputBuffer(inputBufferIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            long presentationTimeUs = extractor.getSampleTime();
                            decoder.queueInputBuffer(inputBufferIndex, 0, sampleSize, presentationTimeUs, 0);
                            extractor.advance();
                        }
                    }
                }
                
                int outputBufferIndex = decoder.dequeueOutputBuffer(bufferInfo, 10000);
                if (outputBufferIndex >= 0) {
                    ByteBuffer outputBuffer = outputBuffers[outputBufferIndex];
                    
                    while (outputBuffer.hasRemaining()) {
                        short sample = outputBuffer.getShort();
                        audioSamples.add(sample);
                    }
                    
                    decoder.releaseOutputBuffer(outputBufferIndex, false);
                    
                    if ((bufferInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true;
                    }
                    
                    // 积累足够样本后保存为一个段
                    if (audioSamples.size() >= samplesPerSegment || outputDone) {
                        if (!audioSamples.isEmpty()) {
                            byte[] pcmData = convertSamplesToBytes(audioSamples, originalSampleRate, channelCount);
                            if (pcmData.length > 0) {
                                long startTimeMs = (long) (segmentIndex * 1000.0);
                                if (startTimeMs < durationMs) {
                                    segments.add(new AudioSegment(segmentIndex, startTimeMs, pcmData));
                                    segmentIndex++;
                                }
                            }
                        }
                        audioSamples.clear();
                    }
                } else if (outputBufferIndex == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED) {
                    outputBuffers = decoder.getOutputBuffers();
                }
            }
            
            decoder.stop();
            decoder.release();
            extractor.release();
            
            Log.e(TAG, String.format("Decoded %d segments from audio", segments.size()));
            
        } catch (Exception e) {
            Log.e(TAG, "Error decoding audio", e);
        }
        
        return segments;
    }
    
    /**
     * 多线程并行分析音频段
     */
    private void analyzeSegmentsParallel(ImportedAudioAnalysis analysis, List<AudioSegment> segments, long totalDurationMs) {
        int totalSegments = segments.size();
        AtomicInteger processedCount = new AtomicInteger(0);
        CountDownLatch latch = new CountDownLatch(totalSegments);
        
        // 关键修复：检查 ExecutorService 是否已关闭，如果关闭则重建
        if (executorService == null || executorService.isShutdown() || executorService.isTerminated()) {
            Log.e(TAG, "ExecutorService is shutdown/terminated, recreating...");
            executorService = Executors.newFixedThreadPool(THREAD_COUNT);
        }
        
        // 用于线程安全地收集结果
        List<SoundEvent> allEvents = Collections.synchronizedList(new ArrayList<>());
        
        for (AudioSegment segment : segments) {
            executorService.submit(() -> {
                try {
                    // 每个线程创建自己的检测器实例
                    SnoreDetector detector = new SnoreDetector(SAMPLE_RATE, context);
                    
                    double rms = calculateRMS(segment.pcmData);
                    YAMNetClassifier.SoundDetectionResult result = detector.detect(
                        segment.pcmData, segment.pcmData.length, rms);
                    
                    if (result != null && result.confidence >= MIN_CONFIDENCE) {
                        long endTimeMs = Math.min(segment.startTimeMs + SEGMENT_DURATION_MS, totalDurationMs);
                        SoundEvent event = new SoundEvent(segment.startTimeMs, endTimeMs, 
                            result.label, result.confidence);
                        allEvents.add(event);
                        
                        Log.e(TAG, String.format("[Thread-%d] Detected: %s at %d-%dms (%.1f%%)", 
                            segment.index, result.label, segment.startTimeMs, endTimeMs, result.confidence * 100));
                    }
                    
                    detector.close();
                    
                    // 更新进度
                    int processed = processedCount.incrementAndGet();
                    if (processed % 5 == 0 || processed == totalSegments) {
                        callback.onProgress(processed, totalSegments);
                    }
                    
                } catch (Exception e) {
                    Log.e(TAG, "Error analyzing segment " + segment.index, e);
                } finally {
                    latch.countDown();
                }
            });
        }
        
        // 等待所有线程完成
        try {
            latch.await();
            
            // 按时间顺序排序并添加到结果中
            allEvents.sort((e1, e2) -> Long.compare(e1.getStartTimeMs(), e2.getStartTimeMs()));
            for (SoundEvent event : allEvents) {
                analysis.addSoundEvent(event);
            }
            
            Log.e(TAG, String.format("All %d threads completed, found %d events", 
                totalSegments, allEvents.size()));
            
        } catch (InterruptedException e) {
            Log.e(TAG, "Analysis interrupted", e);
        }
    }
    
    /**
     * 音频段数据类
     */
    private static class AudioSegment {
        int index;
        long startTimeMs;
        byte[] pcmData;
        
        AudioSegment(int index, long startTimeMs, byte[] pcmData) {
            this.index = index;
            this.startTimeMs = startTimeMs;
            this.pcmData = pcmData;
        }
    }
    
    /**
     * 对音频片段进行声音识别（已废弃，改用多线程版本）
     * 保留仅用于兼容性
     */
    @Deprecated
    private void detectSoundInSegment(ImportedAudioAnalysis analysis, byte[] pcmData, long startTimeMs, long totalDurationMs) {
        // 此方法已废弃，请使用 analyzeSegmentsParallel
        Log.w(TAG, "detectSoundInSegment is deprecated, use analyzeSegmentsParallel instead");
    }
    
    /**
     * 将样本列表转换为字节数组，并进行重采样（如果需要）
     */
    private byte[] convertSamplesToBytes(List<Short> samples, int originalSampleRate, int channelCount) {
        if (samples.isEmpty()) {
            return new byte[0];
        }
        
        List<Short> processedSamples = samples;
        
        // 如果是立体声，转为单声道（取平均）
        if (channelCount == 2) {
            processedSamples = new ArrayList<>();
            for (int i = 0; i < samples.size() - 1; i += 2) {
                int avg = (samples.get(i) + samples.get(i + 1)) / 2;
                processedSamples.add((short) avg);
            }
        }
        
        // 如果采样率不是16kHz，进行重采样
        List<Short> resampledSamples = processedSamples;
        if (originalSampleRate != SAMPLE_RATE) {
            double ratio = (double) originalSampleRate / SAMPLE_RATE;
            int targetSampleCount = (int) (processedSamples.size() / ratio);
            resampledSamples = new ArrayList<>(targetSampleCount);
            
            for (int i = 0; i < targetSampleCount; i++) {
                int srcIndex = (int) (i * ratio);
                if (srcIndex < processedSamples.size()) {
                    resampledSamples.add(processedSamples.get(srcIndex));
                }
            }
            
            Log.d(TAG, String.format("Resampled: %d -> %d samples (ratio=%.2f)", 
                processedSamples.size(), resampledSamples.size(), ratio));
        }
        
        // 转换为字节数组
        byte[] bytes = new byte[resampledSamples.size() * 2];
        for (int i = 0; i < resampledSamples.size(); i++) {
            short sample = resampledSamples.get(i);
            bytes[i * 2] = (byte) (sample & 0xFF);
            bytes[i * 2 + 1] = (byte) ((sample >> 8) & 0xFF);
        }
        
        return bytes;
    }
    
    /**
     * 计算音频RMS值
     */
    private double calculateRMS(byte[] buffer) {
        if (buffer.length <= 0) return 0.0;
        double sum = 0;
        for (int i = 0; i < buffer.length; i += 2) {
            if (i + 1 >= buffer.length) break;
            short sample = (short) (((buffer[i + 1] & 0xFF) << 8) | (buffer[i] & 0xFF));
            sum += (double) sample * sample;
        }
        return Math.sqrt(sum / (buffer.length / 2.0));
    }
    
    /**
     * 释放资源
     */
    public void release() {
        if (executorService != null && !executorService.isShutdown()) {
            executorService.shutdown();
        }
    }
}
