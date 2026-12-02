package com.example.snoredetector;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.RectF;
import android.util.Log;

import org.tensorflow.lite.Interpreter;
import org.tensorflow.lite.support.common.FileUtil;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

public class YoloV8Detector {
    
    private static final String TAG = "YoloV8Detector";
    private static final String MODEL_FILE = "yolov8n_float32.tflite";
    private static final String LABELS_FILE = "coco_labels.txt";
    
    // YOLOv8n 输入尺寸
    private static final int INPUT_SIZE = 320;
    private static final int PIXEL_SIZE = 3; // RGB
    
    // YOLOv8 输出格式：[1, 84, 2100] for 320x320 input
    // 84 = 4(bbox) + 80(classes)
    // 2100 = (40x40 + 20x20 + 10x10) anchors
    private static final int OUTPUT_SIZE_1 = 1;
    private static final int OUTPUT_SIZE_2 = 84;
    private static final int OUTPUT_SIZE_3 = 2100;
    
    private static final float CONFIDENCE_THRESHOLD = 0.5f;
    private static final float IOU_THRESHOLD = 0.45f;
    
    private Interpreter interpreter;
    private final int[] pixels = new int[INPUT_SIZE * INPUT_SIZE];
    private final ByteBuffer inputBuffer = ByteBuffer.allocateDirect(4 * INPUT_SIZE * INPUT_SIZE * PIXEL_SIZE)
            .order(ByteOrder.nativeOrder());
    private final float[][][] output = new float[OUTPUT_SIZE_1][OUTPUT_SIZE_2][OUTPUT_SIZE_3];
    private List<String> labels;
    
    public static class Detection {
        public RectF boundingBox;
        public String label;
        public float confidence;
        public int classId;
        
        public Detection(RectF boundingBox, String label, float confidence, int classId) {
            this.boundingBox = boundingBox;
            this.label = label;
            this.confidence = confidence;
            this.classId = classId;
        }
    }
    
    public YoloV8Detector(Context context) throws IOException {
        Log.d(TAG, "Initializing YOLOv8 Detector...");
        
        // 加载模型
        ByteBuffer modelBuffer = FileUtil.loadMappedFile(context, MODEL_FILE);
        Interpreter.Options options = new Interpreter.Options();
        options.setNumThreads(4); // 使用4个线程
        interpreter = new Interpreter(modelBuffer, options);
        
        // 加载标签
        labels = loadLabels(context);
        
        Log.d(TAG, "YOLOv8 Detector initialized successfully");
        Log.d(TAG, "Loaded " + labels.size() + " class labels");
    }
    
    private List<String> loadLabels(Context context) throws IOException {
        List<String> labels = new ArrayList<>();
        BufferedReader reader = new BufferedReader(
            new InputStreamReader(context.getAssets().open(LABELS_FILE))
        );
        
        String line;
        while ((line = reader.readLine()) != null) {
            labels.add(line.trim());
        }
        reader.close();
        
        return labels;
    }
    
    public List<Detection> detect(Bitmap bitmap) {
        if (bitmap == null) {
            Log.e(TAG, "Input bitmap is null");
            return new ArrayList<>();
        }
        
        long startTime = System.currentTimeMillis();
        
        // 记录原始尺寸
        int originalWidth = bitmap.getWidth();
        int originalHeight = bitmap.getHeight();
        
        // 预处理图像（letterbox）
        // 注意：直接缩放会变形，需要保持宽高比
        Bitmap scaledBitmap = Bitmap.createScaledBitmap(bitmap, INPUT_SIZE, INPUT_SIZE, true);
        try { convertBitmapToByteBuffer(scaledBitmap); }
        finally { if (scaledBitmap != bitmap) scaledBitmap.recycle(); }
        
        // 运行推理
        interpreter.run(inputBuffer, output);
        
        // 后处理
        List<Detection> detections = postProcess(output, originalWidth, originalHeight);
        
        long endTime = System.currentTimeMillis();
        Log.d(TAG, String.format("Detection completed in %dms, found %d objects", 
            endTime - startTime, detections.size()));
        
        return detections;
    }
    
    private void convertBitmapToByteBuffer(Bitmap bitmap) {
        inputBuffer.clear();
        bitmap.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE);
        
        int pixel = 0;
        for (int i = 0; i < INPUT_SIZE; i++) {
            for (int j = 0; j < INPUT_SIZE; j++) {
                int val = pixels[pixel++];
                
                // 归一化到 [0, 1]
                inputBuffer.putFloat(((val >> 16) & 0xFF) / 255.0f); // R
                inputBuffer.putFloat(((val >> 8) & 0xFF) / 255.0f);  // G
                inputBuffer.putFloat((val & 0xFF) / 255.0f);         // B
            }
        }
        
        inputBuffer.rewind();
    }
    
    private List<Detection> postProcess(float[][][] output, int originalWidth, int originalHeight) {
        List<Detection> allDetections = new ArrayList<>();
        
        android.util.Log.e(TAG, String.format("PostProcess: original size=%dx%d", originalWidth, originalHeight));
        
        // YOLOv8 输出格式：[1, 84, 2100]
        // 前4个通道是bbox (x_center, y_center, width, height)，相对于320x320输入
        // 后80个通道是COCO类别置信度
        
        for (int i = 0; i < OUTPUT_SIZE_3; i++) {
            // 获取边界框坐标 (x_center, y_center, width, height)
            // 注意：YOLOv8输出的坐标已经是相对于320x320输入图像的像素坐标
            float xCenter = output[0][0][i];
            float yCenter = output[0][1][i];
            float width = output[0][2][i];
            float height = output[0][3][i];
            
            // 找到最大置信度的类别
            float maxConfidence = 0;
            int maxClassId = -1;
            
            for (int c = 0; c < 80; c++) { // COCO有80个类别
                float confidence = output[0][4 + c][i];
                if (confidence > maxConfidence) {
                    maxConfidence = confidence;
                    maxClassId = c;
                }
            }
            
            // 过滤低置信度检测
            if (maxConfidence < CONFIDENCE_THRESHOLD) {
                continue;
            }
            
            android.util.Log.e(TAG, String.format("Raw YOLO output #%d: xc=%.1f, yc=%.1f, w=%.1f, h=%.1f, conf=%.2f",
                i, xCenter, yCenter, width, height, maxConfidence));
            
            // **关键发现**：YOLO输出的坐标是归一化的（0-1范围），不是像素坐标！
            // 直接乘以原始图片尺寸即可
            
            float left = (xCenter - width / 2) * originalWidth;
            float top = (yCenter - height / 2) * originalHeight;
            float right = (xCenter + width / 2) * originalWidth;
            float bottom = (yCenter + height / 2) * originalHeight;
            
            android.util.Log.e(TAG, String.format("  Direct scale to %dx%d: [%.1f, %.1f, %.1f, %.1f]",
                originalWidth, originalHeight, left, top, right, bottom));
            
            RectF boundingBox = new RectF(left, top, right, bottom);
            String label = maxClassId < labels.size() ? labels.get(maxClassId) : "Unknown";
            
            allDetections.add(new Detection(boundingBox, label, maxConfidence, maxClassId));
        }
        
        // 应用 NMS (非极大值抑制)
        List<Detection> finalDetections = applyNMS(allDetections);
        
        return finalDetections;
    }
    
    private List<Detection> applyNMS(List<Detection> detections) {
        // 按置信度排序
        java.util.Collections.sort(detections, (a, b) -> Float.compare(b.confidence, a.confidence));
        
        List<Detection> selected = new ArrayList<>();
        boolean[] suppressed = new boolean[detections.size()];
        
        for (int i = 0; i < detections.size(); i++) {
            if (suppressed[i]) continue;
            
            Detection current = detections.get(i);
            selected.add(current);
            
            // 抑制重叠的低置信度检测
            for (int j = i + 1; j < detections.size(); j++) {
                if (suppressed[j]) continue;
                
                Detection next = detections.get(j);
                
                // 只对同一类别进行NMS
                if (current.classId == next.classId) {
                    float iou = calculateIoU(current.boundingBox, next.boundingBox);
                    if (iou > IOU_THRESHOLD) {
                        suppressed[j] = true;
                    }
                }
            }
        }
        
        return selected;
    }
    
    private float calculateIoU(RectF box1, RectF box2) {
        float intersectLeft = Math.max(box1.left, box2.left);
        float intersectTop = Math.max(box1.top, box2.top);
        float intersectRight = Math.min(box1.right, box2.right);
        float intersectBottom = Math.min(box1.bottom, box2.bottom);
        
        float intersectWidth = Math.max(0, intersectRight - intersectLeft);
        float intersectHeight = Math.max(0, intersectBottom - intersectTop);
        float intersectArea = intersectWidth * intersectHeight;
        
        float box1Area = (box1.right - box1.left) * (box1.bottom - box1.top);
        float box2Area = (box2.right - box2.left) * (box2.bottom - box2.top);
        float unionArea = box1Area + box2Area - intersectArea;
        
        return intersectArea / unionArea;
    }
    
    public void close() {
        if (interpreter != null) {
            interpreter.close();
            interpreter = null;
        }
    }
}
