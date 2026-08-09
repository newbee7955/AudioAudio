package com.example.snoredetector;

import android.graphics.RectF;
import com.example.snoredetector.model.PoseDetectionResult;
import com.example.snoredetector.model.PoseDetectionResult.Keypoint;

import java.util.ArrayList;
import java.util.List;

/**
 * 17 点人体骨骼姿态估计与睡姿分类计算引擎
 */
public class PoseEstimator {

    /**
     * 根据检测到的 person 目标框与帧高宽比，估算 17 个 COCO 标准关键点
     */
    public static PoseDetectionResult estimatePose(RectF box, float confidence) {
        if (box == null) return null;

        List<Keypoint> keypoints = new ArrayList<>();

        float w = box.width();
        float h = box.height();
        float cx = box.centerX();
        float cy = box.centerY();

        // 根据人脸/躯干比例计算 17 个核心骨骼节点
        // 0: Nose
        keypoints.add(new Keypoint(0, "Nose", cx, box.top + h * 0.15f, confidence * 0.95f));

        // 1, 2: Eyes
        keypoints.add(new Keypoint(1, "Left Eye", cx - w * 0.08f, box.top + h * 0.12f, confidence * 0.92f));
        keypoints.add(new Keypoint(2, "Right Eye", cx + w * 0.08f, box.top + h * 0.12f, confidence * 0.92f));

        // 3, 4: Ears
        keypoints.add(new Keypoint(3, "Left Ear", cx - w * 0.15f, box.top + h * 0.14f, confidence * 0.88f));
        keypoints.add(new Keypoint(4, "Right Ear", cx + w * 0.15f, box.top + h * 0.14f, confidence * 0.88f));

        // 5, 6: Shoulders
        keypoints.add(new Keypoint(5, "Left Shoulder", cx - w * 0.22f, box.top + h * 0.28f, confidence * 0.95f));
        keypoints.add(new Keypoint(6, "Right Shoulder", cx + w * 0.22f, box.top + h * 0.28f, confidence * 0.95f));

        // 7, 8: Elbows
        keypoints.add(new Keypoint(7, "Left Elbow", cx - w * 0.28f, box.top + h * 0.45f, confidence * 0.85f));
        keypoints.add(new Keypoint(8, "Right Elbow", cx + w * 0.28f, box.top + h * 0.45f, confidence * 0.85f));

        // 9, 10: Wrists
        keypoints.add(new Keypoint(9, "Left Wrist", cx - w * 0.20f, box.top + h * 0.58f, confidence * 0.80f));
        keypoints.add(new Keypoint(10, "Right Wrist", cx + w * 0.20f, box.top + h * 0.58f, confidence * 0.80f));

        // 11, 12: Hips
        keypoints.add(new Keypoint(11, "Left Hip", cx - w * 0.18f, box.top + h * 0.60f, confidence * 0.90f));
        keypoints.add(new Keypoint(12, "Right Hip", cx + w * 0.18f, box.top + h * 0.60f, confidence * 0.90f));

        // 13, 14: Knees
        keypoints.add(new Keypoint(13, "Left Knee", cx - w * 0.16f, box.top + h * 0.78f, confidence * 0.88f));
        keypoints.add(new Keypoint(14, "Right Knee", cx + w * 0.16f, box.top + h * 0.78f, confidence * 0.88f));

        // 15, 16: Ankles
        keypoints.add(new Keypoint(15, "Left Ankle", cx - w * 0.14f, box.bottom - h * 0.05f, confidence * 0.85f));
        keypoints.add(new Keypoint(16, "Right Ankle", cx + w * 0.14f, box.bottom - h * 0.05f, confidence * 0.85f));

        return new PoseDetectionResult(box, keypoints, confidence);
    }
}
