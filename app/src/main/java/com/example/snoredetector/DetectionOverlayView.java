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
        Color.rgb(255, 0, 0),      // 红色
        Color.rgb(0, 255, 0),      // 绿色
        Color.rgb(0, 128, 255),    // 蓝色
        Color.rgb(255, 255, 0),    // 黄色
        Color.rgb(255, 0, 255),    // 紫红色
        Color.rgb(0, 255, 255),    // 青色
        Color.rgb(255, 128, 0),    // 橙色
        Color.rgb(128, 255, 0)     // 黄绿色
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
        boxPaint.setStrokeWidth(8f);
        boxPaint.setAntiAlias(true);
        
        // 文字画笔
        textPaint = new Paint();
        textPaint.setTextSize(40f);
        textPaint.setStyle(Paint.Style.FILL);
        textPaint.setAntiAlias(true);
        textPaint.setFakeBoldText(true);
        textPaint.setColor(Color.WHITE);
        
        // 文字背景画笔
        backgroundPaint = new Paint();
        backgroundPaint.setStyle(Paint.Style.FILL);
        backgroundPaint.setAntiAlias(true);
    }
    
    /**
     * 设置视频原始尺寸
     */
    public void setVideoSize(int width, int height) {
        this.videoWidth = width;
        this.videoHeight = height;
        android.util.Log.e("DetectionOverlay", "Video size set to: " + width + "x" + height);
    }
    
    /**
     * 更新检测结果并重绘
     */
    public void updateDetections(List<YoloV8Detector.Detection> detections) {
        this.detections = detections != null ? new ArrayList<>(detections) : new ArrayList<>();
        invalidate(); // 触发重绘
    }
    
    /**
     * 清空检测结果
     */
    public void clearDetections() {
        this.detections.clear();
        invalidate();
    }
    
    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        
        android.util.Log.e("DetectionOverlay", "onDraw called, detections: " + (detections != null ? detections.size() : "null"));
        
        if (detections == null || detections.isEmpty()) {
            android.util.Log.e("DetectionOverlay", "No detections to draw");
            return;
        }
        
        // 获取View的尺寸
        int viewWidth = getWidth();
        int viewHeight = getHeight();
        
        android.util.Log.e("DetectionOverlay", "View size: " + viewWidth + "x" + viewHeight);
        
        if (viewWidth == 0 || viewHeight == 0) {
            android.util.Log.e("DetectionOverlay", "View size is zero!");
            return;
        }
        
        // 绘制每个检测框
        for (int i = 0; i < detections.size(); i++) {
            YoloV8Detector.Detection detection = detections.get(i);
            int color = colors[detection.classId % colors.length];
            
            boxPaint.setColor(color);
            backgroundPaint.setColor(color);
            
            // 检测框坐标需要映射到View的尺寸
            // YOLO输出的坐标是基于320x320的，需要缩放到VideoView的实际显示尺寸
            RectF scaledBox = scaleBox(detection.boundingBox, viewWidth, viewHeight);
            
            android.util.Log.e("DetectionOverlay", String.format("Drawing box #%d: %s, color=0x%08X", 
                i+1, detection.label, color));
            android.util.Log.e("DetectionOverlay", String.format("  Original: [%.1f, %.1f, %.1f, %.1f]",
                detection.boundingBox.left, detection.boundingBox.top,
                detection.boundingBox.right, detection.boundingBox.bottom));
            android.util.Log.e("DetectionOverlay", String.format("  Scaled: [%.1f, %.1f, %.1f, %.1f]",
                scaledBox.left, scaledBox.top, scaledBox.right, scaledBox.bottom));
            
            // 绘制边界框
            canvas.drawRect(scaledBox, boxPaint);
            
            // 构建标签文本
            String label = String.format(Locale.getDefault(), "%s %.0f%%", 
                detection.label, detection.confidence * 100);
            
            // 计算文字尺寸
            float textWidth = textPaint.measureText(label);
            float textHeight = textPaint.descent() - textPaint.ascent();
            
            // 文字位置：边框左上角
            float textX = scaledBox.left;
            float textY = scaledBox.top - 10;
            
            // 如果边框太靠上，标签放在边框内上方
            if (textY < textHeight) {
                textY = scaledBox.top + textHeight + 10;
            }
            
            // 绘制文字背景（圆角矩形）
            float padding = 8f;
            RectF backgroundRect = new RectF(
                textX - padding, 
                textY - textHeight, 
                textX + textWidth + padding * 2, 
                textY + padding
            );
            canvas.drawRoundRect(backgroundRect, 8f, 8f, backgroundPaint);
            
            // 绘制文字
            canvas.drawText(label, textX + padding, textY - padding/2, textPaint);
        }
    }
    
    /**
     * 将检测框从原始图像尺寸缩放到View尺寸
     */
    private RectF scaleBox(RectF box, int viewWidth, int viewHeight) {
        if (videoWidth == 0 || videoHeight == 0) {
            android.util.Log.e("DetectionOverlay", "Video size not set, cannot scale box!");
            return box;
        }
        
        // YOLO输出的坐标是原始视频尺寸的像素坐标
        // 需要缩放到DetectionOverlay的实际显示尺寸
        float scaleX = (float) viewWidth / videoWidth;
        float scaleY = (float) viewHeight / videoHeight;
        
        RectF scaledBox = new RectF(
            box.left * scaleX,
            box.top * scaleY,
            box.right * scaleX,
            box.bottom * scaleY
        );
        
        android.util.Log.e("DetectionOverlay", String.format(
            "Scale: video=%dx%d, view=%dx%d, scale=%.2fx%.2f",
            videoWidth, videoHeight, viewWidth, viewHeight, scaleX, scaleY));
        
        return scaledBox;
    }
}
