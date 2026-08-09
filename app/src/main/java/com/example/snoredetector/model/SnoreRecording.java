package com.example.snoredetector.model;

import java.util.Date;

/**
 * 表示一次打呼噜录音记录
 */
public class SnoreRecording {
    private int recordingId;
    private int taskId;
    private Date startTime;
    private Date endTime;
    private String filePath; // 录音文件路径
    private long fileSize; // 文件大小
    private double peakVolume; // 最大音量
    private String soundLabel; // 识别出的声音类型标签
    private String audioAnalysis; // 音频分析结果

    public SnoreRecording(int recordingId, int taskId) {
        this.recordingId = recordingId;
        this.taskId = taskId;
        this.startTime = new Date();
        this.fileSize = 0;
        this.peakVolume = 0.0;
        this.soundLabel = "Unknown";
    }

    public int getRecordingId() {
        return recordingId;
    }

    public void setRecordingId(int recordingId) {
        this.recordingId = recordingId;
    }

    public int getTaskId() {
        return taskId;
    }

    public void setTaskId(int taskId) {
        this.taskId = taskId;
    }

    public Date getStartTime() {
        return startTime;
    }

    public void setStartTime(Date startTime) {
        this.startTime = startTime;
    }

    public Date getEndTime() {
        return endTime;
    }

    public void setEndTime(Date endTime) {
        this.endTime = endTime;
    }

    public String getFilePath() {
        return filePath;
    }

    public void setFilePath(String filePath) {
        this.filePath = filePath;
    }

    public long getFileSize() {
        return fileSize;
    }

    public void setFileSize(long fileSize) {
        this.fileSize = fileSize;
    }

    public double getPeakVolume() {
        return peakVolume;
    }

    public void setPeakVolume(double peakVolume) {
        this.peakVolume = peakVolume;
    }

    public String getSoundLabel() {
        return soundLabel;
    }

    public String getLabel() {
        return soundLabel != null ? soundLabel : "Unknown";
    }

    public double getVolume() {
        return peakVolume;
    }

    public float getConfidence() {
        return 0.85f;
    }

    public void setSoundLabel(String soundLabel) {
        this.soundLabel = soundLabel;
    }

    public String getAudioAnalysis() {
        return audioAnalysis;
    }

    public void setAudioAnalysis(String audioAnalysis) {
        this.audioAnalysis = audioAnalysis;
    }

    /**
     * 获取录音时长（秒）
     */
    public long getDurationSeconds() {
        if (startTime == null || endTime == null) {
            return 0;
        }
        return (endTime.getTime() - startTime.getTime()) / 1000;
    }

    /**
     * 获取格式化的时长字符串 (mm:ss)
     */
    public String getFormattedDuration() {
        long seconds = getDurationSeconds();
        long minutes = seconds / 60;
        long secs = seconds % 60;
        return String.format("%d:%02d", minutes, secs);
    }

    @Override
    public String toString() {
        return "SnoreRecording{" +
                "recordingId=" + recordingId +
                ", taskId=" + taskId +
                ", startTime=" + startTime +
                ", endTime=" + endTime +
                ", filePath='" + filePath + '\'' +
                ", fileSize=" + fileSize +
                ", peakVolume=" + peakVolume +
                ", soundLabel='" + soundLabel + '\'' +
                ", audioAnalysis='" + audioAnalysis + '\'' +
                '}';
    }
}