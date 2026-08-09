package com.example.snoredetector.model;

/**
 * 声音事件模型：记录在音频中识别到的单个声音事件
 */
public class SoundEvent {
    private long startTimeMs;      // 事件开始时间（毫秒）
    private long endTimeMs;        // 事件结束时间（毫秒）
    private String label;          // 声音标签
    private float confidence;      // 置信度（0-1）
    private int eventId;           // 事件ID
    
    public SoundEvent() {
    }
    
    public SoundEvent(long startTimeMs, long endTimeMs, String label, float confidence) {
        this.startTimeMs = startTimeMs;
        this.endTimeMs = endTimeMs;
        this.label = label;
        this.confidence = confidence;
    }
    
    // Getters and Setters
    public long getStartTimeMs() {
        return startTimeMs;
    }
    
    public void setStartTimeMs(long startTimeMs) {
        this.startTimeMs = startTimeMs;
    }
    
    public long getEndTimeMs() {
        return endTimeMs;
    }
    
    public void setEndTimeMs(long endTimeMs) {
        this.endTimeMs = endTimeMs;
    }
    
    public String getLabel() {
        return label;
    }
    
    public void setLabel(String label) {
        this.label = label;
    }
    
    public float getConfidence() {
        return confidence;
    }
    
    public void setConfidence(float confidence) {
        this.confidence = confidence;
    }
    
    public int getEventId() {
        return eventId;
    }
    
    public void setEventId(int eventId) {
        this.eventId = eventId;
    }
    
    /**
     * 获取格式化的时间范围
     */
    public String getTimeRange() {
        return formatTime(startTimeMs) + " - " + formatTime(endTimeMs);
    }
    
    /**
     * 获取事件持续时长（秒）
     */
    public float getDurationSeconds() {
        return (endTimeMs - startTimeMs) / 1000.0f;
    }
    
    /**
     * 格式化时间：毫秒转 MM:SS 格式
     */
    private String formatTime(long timeMs) {
        long totalSeconds = timeMs / 1000;
        long minutes = totalSeconds / 60;
        long seconds = totalSeconds % 60;
        return String.format("%02d:%02d", minutes, seconds);
    }
    
    @Override
    public String toString() {
        return String.format("%s at %s (%.1f%%)", label, getTimeRange(), confidence * 100);
    }
}
