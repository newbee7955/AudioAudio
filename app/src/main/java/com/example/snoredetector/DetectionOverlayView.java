package com.example.snoredetector;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 自定义视图，用于在视频上绘制检测框
 */
public class DetectionOverlayView extends View {
    
    private List<YoloV8Detector.Detection> detections;
    private Paint boxPaint;
    private Paint textPaint;
    private Paint backgroundPaint;
    
    // 视频原始尺寸
    private int videoWidth = 0;
    private int videoHeight = 0;
    
    private int[] colors = {
        Color.parseColor("#06B6D4"),    // 霓虹青 (Cyber Cyan)
        Color.parseColor("#8B5CF6"),    // 极光紫 (Aurora Purple)
        Color.parseColor("#EC4899"),    // 霓虹粉 (Neon Pink)
        Color.parseColor("#10B981"),    // 翡翠绿 (Emerald Green)
        Color.parseColor("#F59E0B"),    // 琥珀黄 (Amber Yellow)
        Color.parseColor("#3B82F6")     // 亮蓝 (Bright Blue)
    };

    public DetectionOverlayView(Context context) {
        super(context);
        init();
    }
    
    public DetectionOverlayView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }
    
    public DetectionOverlayView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }
    
    private void init() {
        detections = new ArrayList<>();
        
        // 边框画笔
        boxPaint = new Paint();
        boxPaint.setStyle(Paint.Style.STROKE);
        boxPaint.setStrokeWidth(6f);
        boxPaint.setAntiAlias(true);
        boxPaint.setStrokeCap(Paint.Cap.ROUND);
        
        // 文字画笔
        textPaint = new Paint();
        textPaint.setTextSize(36f);
        textPaint.setStyle(Paint.Style.FILL);
        textPaint.setAntiAlias(true);
        textPaint.setFakeBoldText(true);
        textPaint.setColor(Color.WHITE);
        
        // 文字背景画笔
        backgroundPaint = new Paint();
        backgroundPaint.setStyle(Paint.Style.FILL);
        backgroundPaint.setAntiAlias(true);
    }
    
    public void setVideoSize(int width, int height) {
        this.videoWidth = width;
        this.videoHeight = height;
    }
    
    public void updateDetections(List<YoloV8Detector.Detection> detections) {
        this.detections = detections != null ? new ArrayList<>(detections) : new ArrayList<>();
        invalidate();
    }
    
    public void clearDetections() {
        this.detections.clear();
        invalidate();
    }
    
    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        
        if (detections == null || detections.isEmpty()) {
            return;
        }
        
        int viewWidth = getWidth();
        int viewHeight = getHeight();
        
        if (viewWidth == 0 || viewHeight == 0) {
            return;
        }
        
        for (int i = 0; i < detections.size(); i++) {
            YoloV8Detector.Detection detection = detections.get(i);
            int color = colors[Math.abs(detection.classId) % colors.length];
            
            boxPaint.setColor(color);
            backgroundPaint.setColor(color);
            
            RectF rect = scaleBox(detection.boundingBox, viewWidth, viewHeight);
            
            // 1. 绘制半透明背景框
            Paint fillPaint = new Paint();
            fillPaint.setColor(color);
            fillPaint.setAlpha(25); // ~10% 不透明度
            fillPaint.setStyle(Paint.Style.FILL);
            canvas.drawRect(rect, fillPaint);
            
            // 2. 绘制科技感四角括号 (HUD Corner Brackets)
            float cornerLen = Math.min(rect.width(), rect.height()) * 0.2f;
            cornerLen = Math.max(16f, Math.min(40f, cornerLen));
            
            // 左上角
            canvas.drawLine(rect.left, rect.top, rect.left + cornerLen, rect.top, boxPaint);
            canvas.drawLine(rect.left, rect.top, rect.left, rect.top + cornerLen, boxPaint);
            
            // 右上角
            canvas.drawLine(rect.right - cornerLen, rect.top, rect.right, rect.top, boxPaint);
            canvas.drawLine(rect.right, rect.top, rect.right, rect.top + cornerLen, boxPaint);
            
            // 左下角
            canvas.drawLine(rect.left, rect.bottom - cornerLen, rect.left, rect.bottom, boxPaint);
            canvas.drawLine(rect.left, rect.bottom, rect.left + cornerLen, rect.bottom, boxPaint);
            
            // 右下角
            canvas.drawLine(rect.right - cornerLen, rect.bottom, rect.right, rect.bottom, boxPaint);
            canvas.drawLine(rect.right, rect.bottom - cornerLen, rect.right, rect.bottom, boxPaint);
            
            // 3. 构建并绘制 Label 标签气泡
            String label = String.format(Locale.getDefault(), "%s %.0f%%", 
                detection.label, detection.confidence * 100);
            
            // 如果检测到人 (person)，进一步计算 17 点姿态与睡姿
            if ("person".equalsIgnoreCase(detection.label) || "human".equalsIgnoreCase(detection.label)) {
                com.example.snoredetector.model.PoseDetectionResult pose = 
                    PoseEstimator.estimatePose(rect, detection.confidence);
                if (pose != null) {
                    label = String.format(Locale.getDefault(), "person %.0f%% | %s", 
                        detection.confidence * 100, pose.getPosture().getDisplayName());
                    drawSkeletonMesh(canvas, pose);
                }
            }
            
            float textWidth = textPaint.measureText(label);
            float textHeight = textPaint.descent() - textPaint.ascent();
            
            float textX = rect.left;
            float textY = rect.top - 12f;
            if (textY < textHeight) {
                textY = rect.top + textHeight + 12f;
            }
            
            float padding = 10f;
            RectF backgroundRect = new RectF(
                textX, 
                textY - textHeight - 4f, 
                textX + textWidth + padding * 2, 
                textY + padding
            );
            
            canvas.drawRoundRect(backgroundRect, 10f, 10f, backgroundPaint);
            canvas.drawText(label, textX + padding, textY - 4f, textPaint);
        }
    }

    /**
     * 在 Canvas 上绘制 17 关键点夜间极光骨骼骨架连线
     */
    private void drawSkeletonMesh(Canvas canvas, com.example.snoredetector.model.PoseDetectionResult pose) {
        if (pose == null || pose.getKeypoints() == null) return;

        Paint linePaint = new Paint();
        linePaint.setColor(Color.parseColor("#06B6D4")); // 极光青连线
        linePaint.setStrokeWidth(4f);
        linePaint.setAntiAlias(true);

        Paint nodePaint = new Paint();
        nodePaint.setColor(Color.parseColor("#EC4899")); // 霓虹粉关节节点
        nodePaint.setStyle(Paint.Style.FILL);
        nodePaint.setAntiAlias(true);

        List<com.example.snoredetector.model.PoseDetectionResult.Keypoint> pts = pose.getKeypoints();

        // 绘制骨架拓扑连线
        for (int[] pair : com.example.snoredetector.model.PoseDetectionResult.SKELETON_PAIRS) {
            int id1 = pair[0];
            int id2 = pair[1];
            if (id1 < pts.size() && id2 < pts.size()) {
                com.example.snoredetector.model.PoseDetectionResult.Keypoint kp1 = pts.get(id1);
                com.example.snoredetector.model.PoseDetectionResult.Keypoint kp2 = pts.get(id2);
                if (kp1.score >= 0.2f && kp2.score >= 0.2f) {
                    canvas.drawLine(kp1.x, kp1.y, kp2.x, kp2.y, linePaint);
                }
            }
        }

        // 绘制关键节点发光圆点
        for (com.example.snoredetector.model.PoseDetectionResult.Keypoint kp : pts) {
            if (kp.score >= 0.2f) {
                canvas.drawCircle(kp.x, kp.y, 6f, nodePaint);
            }
        }
    }
    
    private RectF scaleBox(RectF box, int viewWidth, int viewHeight) {
        if (videoWidth == 0 || videoHeight == 0) {
            return box;
        }
        
        float scaleX = (float) viewWidth / videoWidth;
        float scaleY = (float) viewHeight / videoHeight;
        
        return new RectF(
            box.left * scaleX,
            box.top * scaleY,
            box.right * scaleX,
            box.bottom * scaleY
        );
    }
}
