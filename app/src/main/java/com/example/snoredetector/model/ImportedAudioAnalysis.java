package com.example.snoredetector.model;

import java.util.ArrayList;
import java.util.List;

/**
 * 导入音频分析结果模型
 */
public class ImportedAudioAnalysis {
    private long databaseId;
    public long getDatabaseId() { return databaseId; }
    public void setDatabaseId(long id) { databaseId = id; }
    private String audioFilePath;           // 音频文件路径
    private String audioFileName;           // 音频文件名
    private long durationMs;                // 音频总时长（毫秒）
    private long analyzeTime;               // 分析时间戳
    private List<SoundEvent> soundEvents;   // 识别到的声音事件列表
    private int totalEvents;                // 总事件数
    private String analysisId;              // 分析ID（用于缓存）
    
    public ImportedAudioAnalysis() {
        soundEvents = new ArrayList<>();
    }
    
    public ImportedAudioAnalysis(String audioFilePath, String audioFileName, long durationMs) {
        this.audioFilePath = audioFilePath;
        this.audioFileName = audioFileName;
        this.durationMs = durationMs;
        this.analyzeTime = System.currentTimeMillis();
        this.soundEvents = new ArrayList<>();
        this.analysisId = generateAnalysisId();
    }
    
    /**
     * 生成唯一分析ID
     */
    private String generateAnalysisId() {
        return "analysis_" + System.currentTimeMillis();
    }
    
    /**
     * 添加声音事件
     */
    public void addSoundEvent(SoundEvent event) {
        soundEvents.add(event);
        event.setEventId(soundEvents.size());
        totalEvents = soundEvents.size();
    }
    
    /**
     * 获取格式化的音频时长
     */
    public String getFormattedDuration() {
        return MediaTime.duration(durationMs);
    }
    
    /**
     * 获取不同类别的声音统计
     */
    public String getCategorySummary() {
        if (soundEvents.isEmpty()) {
            return "未识别到声音";
        }
        
        // 统计各类别数量
        java.util.Map<String, Integer> categoryCount = new java.util.HashMap<>();
        for (SoundEvent event : soundEvents) {
            String label = event.getLabel();
            Integer count = categoryCount.get(label);
            categoryCount.put(label, count == null ? 1 : count + 1);
        }
        
        // 按数量排序，取前3个
        List<java.util.Map.Entry<String, Integer>> sortedList = new ArrayList<>(categoryCount.entrySet());
        java.util.Collections.sort(sortedList, (a, b) -> b.getValue().compareTo(a.getValue()));
        
        StringBuilder summary = new StringBuilder();
        int count = Math.min(3, sortedList.size());
        for (int i = 0; i < count; i++) {
            if (i > 0) summary.append(", ");
            java.util.Map.Entry<String, Integer> entry = sortedList.get(i);
            summary.append(entry.getKey()).append("(").append(entry.getValue()).append(")");
        }
        
        return summary.toString();
    }
    
    // Getters and Setters
    public String getAudioFilePath() {
        return audioFilePath;
    }
    
    public void setAudioFilePath(String audioFilePath) {
        this.audioFilePath = audioFilePath;
    }
    
    public String getAudioFileName() {
        return audioFileName;
    }
    
    public void setAudioFileName(String audioFileName) {
        this.audioFileName = audioFileName;
    }
    
    public long getDurationMs() {
        return durationMs;
    }
    
    public void setDurationMs(long durationMs) {
        this.durationMs = durationMs;
    }
    
    public long getAnalyzeTime() {
        return analyzeTime;
    }
    
    public void setAnalyzeTime(long analyzeTime) {
        this.analyzeTime = analyzeTime;
    }
    
    public List<SoundEvent> getSoundEvents() {
        return soundEvents;
    }
    
    public void setSoundEvents(List<SoundEvent> soundEvents) {
        this.soundEvents = soundEvents;
        this.totalEvents = soundEvents.size();
    }
    
    public int getTotalEvents() {
        return totalEvents;
    }
    
    public String getAnalysisId() {
        return analysisId;
    }
    
    public void setAnalysisId(String analysisId) {
        this.analysisId = analysisId;
    }
}
