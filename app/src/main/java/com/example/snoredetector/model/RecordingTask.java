package com.example.snoredetector.model;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * 表示一个录音任务
 */
public class RecordingTask {
    private int taskId;
    private Date startTime;
    private Date endTime;
    private String endReason = "active";
    private String detail = "";
    private long lastSampleAt;

    public String getEndReason() { return endReason; }
    public void setEndReason(String value) { endReason = value; }
    public String getDetail() { return detail; }
    public void setDetail(String value) { detail = value; }
    public long getLastSampleAt() { return lastSampleAt; }
    public void setLastSampleAt(long value) { lastSampleAt = value; }
    private List<SnoreRecording> recordings; // 此任务下的所有录音记录
    private boolean isActive; // 是否正在运行

    public RecordingTask(int taskId) {
        this.taskId = taskId;
        this.startTime = new Date();
        this.recordings = new ArrayList<>();
        this.isActive = true;
        this.endTime = null;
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

    public List<SnoreRecording> getRecordings() {
        return recordings;
    }

    public void addRecording(SnoreRecording recording) {
        this.recordings.add(recording);
    }
    
    public void removeRecording(SnoreRecording recording) {
        this.recordings.remove(recording);
    }

    public boolean isActive() {
        return isActive;
    }

    public void setActive(boolean active) {
        isActive = active;
        if (!active && endTime == null) {
            endTime = new Date();
        }
    }

    public long getDuration() {
        long start = startTime != null ? startTime.getTime() : System.currentTimeMillis();
        long end = endTime != null ? endTime.getTime() : System.currentTimeMillis();
        return Math.max(0, end - start);
    }

    private Integer summaryRecordingCount;

    /** History lists read the saved count directly from SQLite. */
    public void setSummaryRecordingCount(int count) { summaryRecordingCount = count; }

    public int getRecordingCount() {
        return summaryRecordingCount != null ? summaryRecordingCount : recordings.size();
    }

    @Override
    public String toString() {
        return "RecordingTask{" +
                "taskId=" + taskId +
                ", startTime=" + startTime +
                ", endTime=" + endTime +
                ", recordingCount=" + recordings.size() +
                ", isActive=" + isActive +
                '}';
    }
}
