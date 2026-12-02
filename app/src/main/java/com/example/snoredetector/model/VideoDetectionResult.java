package com.example.snoredetector.model;

import java.util.ArrayList;
import java.util.List;

public class VideoDetectionResult {
    private String videoPath;
    private String videoName;
    private long detectionTime;
    private int totalFrames;
    private int detectedFrames;
    private List<DetectedObject> detectedObjects;
    private List<MultimodalFrameEvent> multimodalEvents;
    
    public VideoDetectionResult(String videoPath, String videoName) {
        this.videoPath = videoPath;
        this.videoName = videoName;
        this.detectionTime = System.currentTimeMillis();
        this.totalFrames = 0;
        this.detectedFrames = 0;
        this.detectedObjects = new ArrayList<>();
        this.multimodalEvents = new ArrayList<>();
    }

    private String audioStatus = "尚无对应音频样本";
    public String getAudioStatus() { return audioStatus; }
    public void setAudioStatus(String status) { audioStatus = status; }
    public void restoreCounts(int total, int detected, long time) {
        totalFrames = total;
        detectedFrames = detected;
        detectionTime = time;
    }

    public void addMultimodalFrameEvent(MultimodalFrameEvent event) {
        if (event != null) {
            this.multimodalEvents.add(event);
        }
    }
    
    public List<MultimodalFrameEvent> getMultimodalEvents() {
        return multimodalEvents;
    }
    
    public static class DetectedObject {
        public String objectType;
        public long firstSeenTime;  // 首次出现时间戳（毫秒）
        public long lastSeenTime;   // 最后出现时间戳（毫秒）
        public String savedImagePath; // 保存的图片路径
        public int occurrenceCount;   // 出现次数
        
        public DetectedObject(String objectType, long timestamp, String imagePath) {
            this.objectType = objectType;
            this.firstSeenTime = timestamp;
            this.lastSeenTime = timestamp;
            this.savedImagePath = imagePath;
            this.occurrenceCount = 1;
        }
        
        public void updateOccurrence(long timestamp) {
            this.lastSeenTime = timestamp;
            this.occurrenceCount++;
        }
        
        public long getDuration() {
            return lastSeenTime - firstSeenTime;
        }
    }
    
    public void addDetectedObject(String objectType, long timestamp, String imagePath) {
        // 检查是否已存在该物体类型
        DetectedObject existing = findObjectByType(objectType);
        if (existing != null) {
            existing.updateOccurrence(timestamp);
        } else {
            detectedObjects.add(new DetectedObject(objectType, timestamp, imagePath));
        }
    }
    
    private DetectedObject findObjectByType(String objectType) {
        for (DetectedObject obj : detectedObjects) {
            if (obj.objectType.equals(objectType)) {
                return obj;
            }
        }
        return null;
    }
    
    public void incrementTotalFrames() {
        totalFrames++;
    }
    
    public void incrementDetectedFrames() {
        detectedFrames++;
    }
    
    // Getters and Setters
    public String getVideoPath() { return videoPath; }
    public String getVideoName() { return videoName; }
    public long getDetectionTime() { return detectionTime; }
    public int getTotalFrames() { return totalFrames; }
    public int getDetectedFrames() { return detectedFrames; }
    public List<DetectedObject> getDetectedObjects() { return detectedObjects; }
}
