package com.example.snoredetector;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.util.Log;

/**
 * 音频处理工具类
 * 集成了多种成熟的音频质量检测算法
 */
public class AudioUtils {
    private static final String TAG = "AudioUtils";
    
    // 音频质量检测阈值 - 调整为更宽松的参数
    private static final double MIN_SNR_DB = 3.0;            // 最小信噪比 3dB (降低)
    private static final double MAX_CLIPPING_RATIO = 0.15;   // 最大允许的削波比例 15% (放宽)
    private static final double MIN_ENERGY_THRESHOLD = 0.0001; // 最小能量阈值 (降低10倍)
    private static final int MIN_ZCR = 10;                    // 最小零交叉率 (降低)
    private static final int MAX_ZCR = 5000;                  // 最大零交叉率 (提高)
    
    /**
     * 音频质量检测结果
     */
    public static class AudioQualityResult {
        public boolean isValid;           // 是否有效
        public boolean hasVoiceActivity;  // 是否有语音活动
        public double snr;                // 信噪比(dB)
        public double energy;             // 能量
        public int zeroCrossingRate;      // 零交叉率
        public double clippingRatio;      // 削波比例
        public String failReason;         // 失败原因
        
        public AudioQualityResult() {
            this.isValid = true;
            this.hasVoiceActivity = false;
            this.failReason = "";
        }
    }
    
    /**
     * 将字节数组转换为浮点数组（用于YAMNet模型输入）
     * @param audioBytes 输入的字节数据（16位PCM）
     * @param size 要转换的字节数
     * @return 浮点数组，值范围[-1, 1]
     */
    public static float[] bytesToFloats(byte[] audioBytes, int size) {
        int shortSizeInBytes = Short.SIZE / Byte.SIZE;
        int sampleCount = size / shortSizeInBytes;
        float[] samples = new float[sampleCount];
        
        for (int i = 0; i < sampleCount; i++) {
            int byteIndex = i * shortSizeInBytes;
            // 16位PCM数据，低位字节在前
            short rawSample = (short) (((audioBytes[byteIndex + 1] & 0xFF) << 8) | (audioBytes[byteIndex] & 0xFF));
            // 转换到[-1, 1]范围
            samples[i] = rawSample / 32768.0f;
        }
        
        return samples;
    }
    
    /**
     * 过渡方法，兼容旧代码
     */
    public static float[] bytesToFloats(byte[] audioBytes) {
        return bytesToFloats(audioBytes, audioBytes.length);
    }
    
    /**
     * 重新采样音频数据到目标采样率
     * @param input 输入音频数据
     * @param inputSampleRate 输入采样率
     * @param targetSampleRate 目标采样率
     * @return 重新采样后的音频数据
     */
    public static float[] resampleAudio(float[] input, int inputSampleRate, int targetSampleRate) {
        if (input == null || input.length == 0 || inputSampleRate <= 0 || targetSampleRate <= 0) {
            return input != null ? input : new float[0];
        }
        
        if (inputSampleRate == targetSampleRate) {
            return input;
        }
        
        // 计算输出长度
        long longLength = ((long) input.length * targetSampleRate) / inputSampleRate;
        if (longLength > 10 * 1024 * 1024) { // 防御性限制：单次重采样不超过 10M 样本
            Log.e(TAG, "Resample request too large: " + longLength);
            return input;
        }
        
        int outputLength = (int) longLength;
        float[] output = new float[outputLength];
        
        // 简单的线性插值
        for (int i = 0; i < outputLength; i++) {
            double inputIndex = (double) i * inputSampleRate / targetSampleRate;
            int leftIndex = (int) Math.floor(inputIndex);
            int rightIndex = Math.min(leftIndex + 1, input.length - 1);
            
            if (leftIndex >= input.length) {
                output[i] = 0.0f;
            } else if (leftIndex == rightIndex) {
                output[i] = input[leftIndex];
            } else {
                // 线性插值
                double fraction = inputIndex - leftIndex;
                output[i] = (float) (input[leftIndex] * (1.0 - fraction) + input[rightIndex] * fraction);
            }
        }
        
        return output;
    }
    
    /**
     * 计算音频的RMS值 (float数组)
     */
    public static double calculateRMS(float[] audioData) {
        if (audioData == null || audioData.length == 0) {
            return 0.0;
        }
        
        double sum = 0.0;
        for (float sample : audioData) {
            sum += sample * sample;
        }
        
        return Math.sqrt(sum / audioData.length);
    }

    /**
     * 计算音频的RMS值 (byte数组)
     */
    public static double calculateRMS(byte[] buffer, int size) {
        if (size <= 0) return 0.0;
        double sum = 0;
        for (int i = 0; i < size; i += 2) {
            if (i + 1 >= size) break;
            short sample = (short) (((buffer[i + 1] & 0xFF) << 8) | (buffer[i] & 0xFF));
            sum += (double) sample * sample;
        }
        return Math.sqrt(sum / (size / 2.0));
    }
    
    /**
     * 综合音频质量检测 - 基于WebRTC VAD和多种音频特征分析
     * 优化版本: 减少计算量，提高性能
     * @param audioData 音频浮点数据 [-1, 1]
     * @param sampleRate 采样率
     * @return 音频质量检测结果
     */
    public static AudioQualityResult analyzeAudioQuality(float[] audioData, int sampleRate) {
        AudioQualityResult result = new AudioQualityResult();
        
        if (audioData == null || audioData.length == 0) {
            result.isValid = false;
            result.failReason = "音频数据为空";
            return result;
        }
        
        // 1. 计算能量 (RMS) - 快速检测
        result.energy = calculateRMS(audioData);
        if (result.energy < MIN_ENERGY_THRESHOLD) {
            result.isValid = false;
            result.failReason = "能量过低";
            return result;
        }
        
        // 2. 快速削波检测 - 采样检测
        result.clippingRatio = detectClippingFast(audioData);
        if (result.clippingRatio > MAX_CLIPPING_RATIO) {
            result.isValid = false;
            result.failReason = "削波严重";
            return result;
        }
        
        // 3. 简化的零交叉率 - 采样计算
        result.zeroCrossingRate = calculateZeroCrossingRateFast(audioData);
        if (result.zeroCrossingRate < MIN_ZCR || result.zeroCrossingRate > MAX_ZCR) {
            result.isValid = false;
            result.failReason = "ZCR异常";
            return result;
        }
        
        // 4. 简化的SNR估算
        result.snr = estimateSNRFast(audioData);
        if (result.snr < MIN_SNR_DB) {
            result.isValid = false;
            result.failReason = "SNR过低";
            return result;
        }
        
        // 5. 简化的VAD
        result.hasVoiceActivity = detectVoiceActivityFast(audioData, result.energy, result.zeroCrossingRate);
        
        result.isValid = true;
        return result;
    }
    
    /**
     * 检测音频削波 - 检查是否有过多样本接近最大值
     * @param audioData 音频数据 [-1, 1]
     * @return 削波比例 [0, 1]
     */
    private static double detectClipping(float[] audioData) {
        int clippedSamples = 0;
        float threshold = 0.95f; // 接近95%就认为削波
        
        for (float sample : audioData) {
            if (Math.abs(sample) > threshold) {
                clippedSamples++;
            }
        }
        
        return (double) clippedSamples / audioData.length;
    }
    
    /**
     * 快速削波检测 - 采样检测
     */
    private static double detectClippingFast(float[] audioData) {
        int clippedSamples = 0;
        float threshold = 0.95f;
        int step = Math.max(1, audioData.length / 1000); // 每1000个点采样一次
        
        for (int i = 0; i < audioData.length; i += step) {
            if (Math.abs(audioData[i]) > threshold) {
                clippedSamples++;
            }
        }
        
        return (double) clippedSamples / (audioData.length / step);
    }
    
    /**
     * 计算零交叉率 (ZCR) - 用于区分清音/浊音和噪音
     * @param audioData 音频数据
     * @return 零交叉次数
     */
    private static int calculateZeroCrossingRate(float[] audioData) {
        int zcr = 0;
        for (int i = 1; i < audioData.length; i++) {
            if ((audioData[i] >= 0 && audioData[i - 1] < 0) || 
                (audioData[i] < 0 && audioData[i - 1] >= 0)) {
                zcr++;
            }
        }
        return zcr;
    }
    
    /**
     * 快速零交叉率 - 采样计算
     */
    private static int calculateZeroCrossingRateFast(float[] audioData) {
        int zcr = 0;
        int step = Math.max(1, audioData.length / 500);
        
        for (int i = step; i < audioData.length; i += step) {
            if ((audioData[i] >= 0 && audioData[i - step] < 0) || 
                (audioData[i] < 0 && audioData[i - step] >= 0)) {
                zcr++;
            }
        }
        
        return zcr * step;
    }
    
    /**
     * 估算信噪比 (SNR) - 基于短时能量变化
     * @param audioData 音频数据
     * @return 信噪比 (dB)
     */
    private static double estimateSNR(float[] audioData) {
        // 分帧计算能量
        int frameSize = 512;
        int numFrames = audioData.length / frameSize;
        if (numFrames < 2) return 0.0;
        
        double[] frameEnergies = new double[numFrames];
        for (int i = 0; i < numFrames; i++) {
            double sum = 0;
            for (int j = 0; j < frameSize; j++) {
                int index = i * frameSize + j;
                if (index < audioData.length) {
                    sum += audioData[index] * audioData[index];
                }
            }
            frameEnergies[i] = sum / frameSize;
        }
        
        // 排序找到低能量帧(噪声)和高能量帧(信号)
        java.util.Arrays.sort(frameEnergies);
        double noiseEnergy = frameEnergies[numFrames / 4];  // 25%分位数
        double signalEnergy = frameEnergies[numFrames * 3 / 4]; // 75%分位数
        
        if (noiseEnergy <= 0) noiseEnergy = 1e-10;
        double snr = 10 * Math.log10(signalEnergy / noiseEnergy);
        return snr;
    }
    
    /**
     * 快速SNR估算 - 采样计算
     */
    private static double estimateSNRFast(float[] audioData) {
        int frameSize = 1024; // 更大的帧
        int numFrames = Math.max(2, audioData.length / frameSize);
        
        double[] frameEnergies = new double[numFrames];
        for (int i = 0; i < numFrames; i++) {
            double sum = 0;
            int count = 0;
            for (int j = 0; j < frameSize && i * frameSize + j < audioData.length; j++) {
                int index = i * frameSize + j;
                sum += audioData[index] * audioData[index];
                count++;
            }
            frameEnergies[i] = count > 0 ? sum / count : 0;
        }
        
        java.util.Arrays.sort(frameEnergies);
        double noiseEnergy = frameEnergies[numFrames / 4];
        double signalEnergy = frameEnergies[numFrames * 3 / 4];
        
        if (noiseEnergy <= 0) noiseEnergy = 1e-10;
        return 10 * Math.log10(signalEnergy / noiseEnergy);
    }
    
    /**
     * 语音活动检测 (VAD) - 基于WebRTC的简化版本
     * @param audioData 音频数据
     * @param sampleRate 采样率
     * @param energy 已计算的能量
     * @param zcr 已计算的零交叉率
     * @return 是否检测到语音活动
     */
    private static boolean detectVoiceActivity(float[] audioData, int sampleRate, 
                                               double energy, int zcr) {
        // 简单的基于特征的VAD
        // 1. 能量要足够高
        if (energy < 0.01) return false;
        
        // 2. 零交叉率在合理范围 (语音通常在50-2000)
        if (zcr < 50 || zcr > 2000) return false;
        
        // 3. 计算短时平均过零率 (STZCR)
        int frameSize = sampleRate / 100; // 10ms帧
        int numFrames = audioData.length / frameSize;
        if (numFrames < 5) return false;
        
        int activeFrames = 0;
        for (int i = 0; i < numFrames; i++) {
            double frameEnergy = 0;
            int frameZcr = 0;
            
            for (int j = 0; j < frameSize && i * frameSize + j < audioData.length - 1; j++) {
                int idx = i * frameSize + j;
                frameEnergy += audioData[idx] * audioData[idx];
                if ((audioData[idx] >= 0 && audioData[idx + 1] < 0) ||
                    (audioData[idx] < 0 && audioData[idx + 1] >= 0)) {
                    frameZcr++;
                }
            }
            frameEnergy = Math.sqrt(frameEnergy / frameSize);
            
            // 活动帧的标准
            if (frameEnergy > 0.02 && frameZcr > 5 && frameZcr < 200) {
                activeFrames++;
            }
        }
        
        // 如果超过40%的帧是活动帧，则认为有语音活动
        return (double) activeFrames / numFrames > 0.4;
    }
    
    /**
     * 快速VAD检测 - 简化版本
     */
    private static boolean detectVoiceActivityFast(float[] audioData, double energy, int zcr) {
        // 简化: 只要能量足够就通过
        if (energy < 0.0005) return false; // 降低能量要求
        // 移除ZCR限制，让更多声音通过
        return true;
    }
    
    /**
     * 将 PCM 文件转换为 WAV 文件
     */
    public static void pcmToWav(String pcmPath, String wavPath, int sampleRate) {
        java.io.File pcmFile = new java.io.File(pcmPath);
        if (!pcmFile.exists()) return;

        try (java.io.FileInputStream fis = new java.io.FileInputStream(pcmFile);
             java.io.FileOutputStream fos = new java.io.FileOutputStream(wavPath)) {
            
            long pcmLength = pcmFile.length();
            long wavLength = pcmLength + 36;
            int channels = 1;
            long byteRate = sampleRate * channels * 2;

            // WAV Header
            byte[] header = new byte[44];
            header[0] = 'R'; header[1] = 'I'; header[2] = 'F'; header[3] = 'F';
            header[4] = (byte) (wavLength & 0xff);
            header[5] = (byte) ((wavLength >> 8) & 0xff);
            header[6] = (byte) ((wavLength >> 16) & 0xff);
            header[7] = (byte) ((wavLength >> 24) & 0xff);
            header[8] = 'W'; header[9] = 'A'; header[10] = 'V'; header[11] = 'E';
            header[12] = 'f'; header[13] = 'm'; header[14] = 't'; header[15] = ' ';
            header[16] = 16; header[17] = 0; header[18] = 0; header[19] = 0;
            header[20] = 1; header[21] = 0; // PCM format
            header[22] = (byte) channels; header[23] = 0;
            header[24] = (byte) (sampleRate & 0xff);
            header[25] = (byte) ((sampleRate >> 8) & 0xff);
            header[26] = (byte) ((sampleRate >> 16) & 0xff);
            header[27] = (byte) ((sampleRate >> 24) & 0xff);
            header[28] = (byte) (byteRate & 0xff);
            header[29] = (byte) ((byteRate >> 8) & 0xff);
            header[30] = (byte) ((byteRate >> 16) & 0xff);
            header[31] = (byte) ((byteRate >> 24) & 0xff);
            header[32] = (byte) (channels * 2); header[33] = 0;
            header[34] = 16; header[35] = 0; // 16 bits per sample
            header[36] = 'd'; header[37] = 'a'; header[38] = 't'; header[39] = 'a';
            header[40] = (byte) (pcmLength & 0xff);
            header[41] = (byte) ((pcmLength >> 8) & 0xff);
            header[42] = (byte) ((pcmLength >> 16) & 0xff);
            header[43] = (byte) ((pcmLength >> 24) & 0xff);

            fos.write(header, 0, 44);
            byte[] buffer = new byte[1024];
            int len;
            while ((len = fis.read(buffer)) != -1) {
                fos.write(buffer, 0, len);
            }
        } catch (java.io.IOException e) {
            e.printStackTrace();
        }
    }
}