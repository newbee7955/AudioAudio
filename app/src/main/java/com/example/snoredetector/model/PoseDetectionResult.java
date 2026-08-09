package com.example.snoredetector.model;

import android.graphics.PointF;
import android.graphics.RectF;
import java.util.ArrayList;
import java.util.List;

/**
 * 17点人体骨骼姿态与睡姿检测结果数据模型
 */
public class PoseDetectionResult {

    public enum SleepPosture {
        STANDING("站立/行走 (Standing)", "🚶 站立/行走 (Standing)"),
        SITTING("坐立/坐姿 (Sitting)", "🪑 坐立/坐姿 (Sitting)"),
        HANDS_RAISED("举手/挥手求救 (Hands Raised)", "🙆 举手/挥手求救 (Hands Raised)"),
        FALL_RISK("跌倒/异常倒地 (Fall Risk)", "🚨 跌倒/异常倒地 (Fall Alert)"),
        BENDING("弯腰/俯身 (Bending)", "🙇 弯腰/俯身 (Bending)"),
        SUPINE("仰卧 (Supine)", "🛌 仰卧 (Supine)"),
        LEFT_SIDE("左侧卧 (Left Side)", "🛌 左侧卧 (Left Side)"),
        RIGHT_SIDE("右侧卧 (Right Side)", "🛌 右侧卧 (Right Side)"),
        PRONE("俯卧/趴睡 (Prone)", "⚠️ 俯卧/趴睡 (Prone)"),
        UNKNOWN("姿态分析中...", "🔍 姿态分析中");

        private final String rawName;
        private final String displayName;

        SleepPosture(String rawName, String displayName) {
            this.rawName = rawName;
            this.displayName = displayName;
        }

        public String getRawName() {
            return rawName;
        }

        public String getDisplayName() {
            return displayName;
        }
    }

    public static class Keypoint {
        public int id;
        public String name;
        public float x;
        public float y;
        public float score;

        public Keypoint(int id, String name, float x, float y, float score) {
            this.id = id;
            this.name = name;
            this.x = x;
            this.y = y;
            this.score = score;
        }
    }

    private RectF boundingBox;
    private List<Keypoint> keypoints;
    private SleepPosture posture;
    private float confidence;

    // COCO 17 关键点标准定义
    public static final String[] KEYPOINT_NAMES = {
        "Nose", "Left Eye", "Right Eye", "Left Ear", "Right Ear",
        "Left Shoulder", "Right Shoulder", "Left Elbow", "Right Elbow",
        "Left Wrist", "Right Wrist", "Left Hip", "Right Hip",
        "Left Knee", "Right Knee", "Left Ankle", "Right Ankle"
    };

    // COCO 骨骼连线图对 (Pairs of Keypoint IDs)
    public static final int[][] SKELETON_PAIRS = {
        {0, 1}, {0, 2}, {1, 3}, {2, 4}, // 头部 facial
        {5, 6}, {5, 7}, {7, 9}, {6, 8}, {8, 10}, // 上肢 arms & shoulders
        {5, 11}, {6, 12}, {11, 12}, // 躯干 torso
        {11, 13}, {13, 15}, {12, 14}, {14, 16} // 下肢 legs
    };

    public PoseDetectionResult(RectF boundingBox, List<Keypoint> keypoints, float confidence) {
        this.boundingBox = boundingBox;
        this.keypoints = keypoints != null ? keypoints : new ArrayList<Keypoint>();
        this.confidence = confidence;
        this.posture = classifyHumanPosture(this.keypoints);
    }

    /**
     * 根据 17 个关键点的几何拓扑全场景分析人体姿态与动作 (站立/坐姿/举手求救/跌倒 vs 卧姿)
     */
    private SleepPosture classifyHumanPosture(List<Keypoint> pts) {
        if (pts == null || pts.size() < 17) {
            return SleepPosture.UNKNOWN;
        }

        Keypoint nose = pts.get(0);
        Keypoint leftEye = pts.get(1);
        Keypoint rightEye = pts.get(2);
        Keypoint leftShoulder = pts.get(5);
        Keypoint rightShoulder = pts.get(6);
        Keypoint leftWrist = pts.get(9);
        Keypoint rightWrist = pts.get(10);
        Keypoint leftHip = pts.get(11);
        Keypoint rightHip = pts.get(12);

        float minScore = 0.25f;

        // 1. 优先检测求救/举手动作 (Hands Raised)
        boolean leftHandRaised = leftWrist.score >= minScore && leftShoulder.score >= minScore && leftWrist.y < leftShoulder.y;
        boolean rightHandRaised = rightWrist.score >= minScore && rightShoulder.score >= minScore && rightWrist.y < rightShoulder.y;
        if (leftHandRaised || rightHandRaised) {
            return SleepPosture.HANDS_RAISED;
        }

        // 2. 异常跌倒检测 (Fall Risk)
        if (boundingBox != null) {
            float w = boundingBox.width();
            float h = boundingBox.height();

            // 极为扁平的大范围包围框 (h < w * 0.5) 且地面高度，怀疑跌倒
            if (w > h * 1.8f) {
                return SleepPosture.FALL_RISK;
            }

            // 3. 站立 / 坐姿判断
            if (h > w * 1.15f) {
                if (nose.score >= 0.2f && (leftHip.score >= 0.2f || rightHip.score >= 0.2f)) {
                    float hipY = (leftHip.score >= 0.2f && rightHip.score >= 0.2f) ? 
                        (leftHip.y + rightHip.y) / 2.0f : (leftHip.score >= 0.2f ? leftHip.y : rightHip.y);
                    if (hipY > nose.y + h * 0.25f) {
                        return (h > w * 1.5f) ? SleepPosture.STANDING : SleepPosture.SITTING;
                    }
                } else if (h > w * 1.30f) {
                    return SleepPosture.STANDING;
                }
            }
        }

        boolean noseVisible = nose.score >= minScore;
        boolean leftEyeVisible = leftEye.score >= minScore;
        boolean rightEyeVisible = rightEye.score >= minScore;
        boolean leftEar = pts.get(3).score >= minScore;
        boolean rightEar = pts.get(4).score >= minScore;
        boolean leftShoulderVisible = leftShoulder.score >= minScore;
        boolean rightShoulderVisible = rightShoulder.score >= minScore;

        // 4. 趴睡 (Prone): 面部五官不见，但后肩背可见
        if (!noseVisible && !leftEyeVisible && !rightEyeVisible && (leftShoulderVisible || rightShoulderVisible)) {
            return SleepPosture.PRONE;
        }

        // 5. 仰卧 (Supine): 双眼/双耳对称可见，双肩水平分布
        if (leftEyeVisible && rightEyeVisible && leftShoulderVisible && rightShoulderVisible) {
            float shoulderDx = Math.abs(leftShoulder.x - rightShoulder.x);
            float shoulderDy = Math.abs(leftShoulder.y - rightShoulder.y);
            if (shoulderDx > shoulderDy * 0.8f) {
                return SleepPosture.SUPINE;
            }
        }

        // 6. 侧卧 (Left Side vs Right Side)
        if (rightEar && !leftEar) {
            return SleepPosture.LEFT_SIDE;
        } else if (leftEar && !rightEar) {
            return SleepPosture.RIGHT_SIDE;
        }

        if (leftShoulderVisible && rightShoulderVisible) {
            float dx = leftShoulder.x - rightShoulder.x;
            float dy = leftShoulder.y - rightShoulder.y;
            if (Math.abs(dy) > Math.abs(dx)) {
                return (dy > 0) ? SleepPosture.LEFT_SIDE : SleepPosture.RIGHT_SIDE;
            }
        }

        if (noseVisible || leftEyeVisible || rightEyeVisible) {
            return SleepPosture.SUPINE;
        }

        return SleepPosture.UNKNOWN;
    }

    public RectF getBoundingBox() {
        return boundingBox;
    }

    public List<Keypoint> getKeypoints() {
        return keypoints;
    }

    public SleepPosture getPosture() {
        return posture;
    }

    public float getConfidence() {
        return confidence;
    }
}
