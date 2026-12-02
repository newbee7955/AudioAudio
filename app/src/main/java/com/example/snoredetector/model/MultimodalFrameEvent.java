package com.example.snoredetector.model;

import com.example.snoredetector.PoseEstimator;
import com.example.snoredetector.YAMNetClassifier;
import com.example.snoredetector.YoloV8Detector;

import java.util.List;

/**
 * 音视频双轨同频同步帧事件模型
 * 将同一时间戳下 YOLOv8 视觉检测结果 与 YAMNet 声音识别结果进行 100% 对齐
 */
public class MultimodalFrameEvent {

    private final long timestampMs;
    private final List<YoloV8Detector.Detection> visualDetections;
    private final YAMNetClassifier.SoundDetectionResult audioDetection;
    private final String audioStatus;
    public String getAudioStatus() { return audioStatus; }

    private String sleepPosture = "仰卧 (Supine)";

    public MultimodalFrameEvent(long timestampMs, 
                                List<YoloV8Detector.Detection> visualDetections, 
                                YAMNetClassifier.SoundDetectionResult audioDetection) {
        this(timestampMs, visualDetections, audioDetection, audioDetection == null ? "此时无音频样本" : "已解析");
    }

    public MultimodalFrameEvent(long timestampMs, List<YoloV8Detector.Detection> visualDetections,
                                YAMNetClassifier.SoundDetectionResult audioDetection, String audioStatus) {
        this.audioStatus = audioStatus;
        this.timestampMs = timestampMs;
        this.visualDetections = visualDetections;
        this.audioDetection = audioDetection;

        if (visualDetections != null) {
            for (YoloV8Detector.Detection d : visualDetections) {
                if ("person".equalsIgnoreCase(d.label) || "human".equalsIgnoreCase(d.label)) {
                    PoseDetectionResult pose = PoseEstimator.estimatePose(d.boundingBox, d.confidence);
                    if (pose != null) {
                        this.sleepPosture = pose.getPosture().getDisplayName();
                    }
                    break;
                }
            }
        }
    }

    public String getSleepPosture() {
        return sleepPosture;
    }

    public long getTimestampMs() {
        return timestampMs;
    }

    public List<YoloV8Detector.Detection> getVisualDetections() {
        return visualDetections;
    }

    public YAMNetClassifier.SoundDetectionResult getAudioDetection() {
        return audioDetection;
    }

    public boolean hasVisualTargets() {
        return visualDetections != null && !visualDetections.isEmpty();
    }

    public boolean hasAudioDetection() {
        return audioDetection != null && audioDetection.confidence >= 0.35f;
    }
}
