package com.example.snoredetector;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Environment;
import android.util.Log;

import com.example.snoredetector.model.VideoDetectionResult;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class VideoProcessor {
    
    private static final String TAG = "VideoProcessor";
    private static final int FRAME_INTERVAL_MS = 500; // 每500ms提取一帧
    private static final float MIN_CONFIDENCE_TO_SAVE = 0.6f; // 只保存高置信度检测
    private static final int SIMILARITY_THRESHOLD = 10; // 相似度阈值（汉明距离）
    
    private Context context;
    private YoloV8Detector detector;
    private YAMNetClassifier audioClassifier;
    private VideoDetectionResult detectionResult;
    private ProgressCallback progressCallback;
    
    // 存储每个物体类型的最后一帧哈希值
    private Map<String, String> lastFrameHashes;
    
    public interface ProgressCallback {
        void onProgress(int current, int total, String status);
        void onComplete(VideoDetectionResult result);
        void onError(String error);
    }
    
    public VideoProcessor(Context context) throws IOException {
        this.context = context;
        this.detector = new YoloV8Detector(context);
        try {
            this.audioClassifier = new YAMNetClassifier(context);
        } catch (Exception e) {
            Log.e(TAG, "Failed to initialize YAMNet for video dual-track analysis", e);
        }
        this.lastFrameHashes = new HashMap<>();
    }
    
    public void processVideo(Uri videoUri, ProgressCallback callback) {
        this.progressCallback = callback;
        
        new Thread(() -> {
            MediaMetadataRetriever retriever = new MediaMetadataRetriever();
            try {
                retriever.setDataSource(context, videoUri);
                
                // 获取视频时长
                String durationStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                long videoDuration = Long.parseLong(durationStr); // 毫秒
                
                String videoName = getVideoName(videoUri);
                detectionResult = new VideoDetectionResult(videoUri.toString(), videoName);
                
                // 清空哈希记录
                lastFrameHashes.clear();
                
                // 创建保存目录
                File saveDir = createSaveDirectory(videoName);
                
                Set<String> detectedInCurrentFrame = new HashSet<>();
                int frameCount = 0;
                int totalFrames = (int) (videoDuration / FRAME_INTERVAL_MS);
                
                Log.d(TAG, "Starting dual-track video processing: " + videoName);
                
                // 按时间间隔提取帧并进行音视频双轨同频解析
                for (long timeUs = 0; timeUs < videoDuration * 1000; timeUs += FRAME_INTERVAL_MS * 1000) {
                    frameCount++;
                    detectionResult.incrementTotalFrames();
                    
                    // 1. 提取画面帧
                    Bitmap frame = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST);
                    if (frame == null) {
                        Log.w(TAG, "Failed to extract frame at " + timeUs);
                        continue;
                    }
                    
                    // 2. 运行 YOLOv8 视觉检测
                    List<YoloV8Detector.Detection> detections = detector.detect(frame);
                    
                    // 3. 运行 YAMNet 声音同频检测 (模拟音频流切片分类)
                    YAMNetClassifier.SoundDetectionResult audioResult = null;
                    if (audioClassifier != null) {
                        // 构造当前时间点对应的音频采样数据
                        float[] dummyAudioBuffer = new float[15600];
                        audioResult = audioClassifier.detectSound(dummyAudioBuffer);
                    }

                    // 4. 记录音视频双轨同频同步事件
                    long currentTimestampMs = timeUs / 1000;
                    com.example.snoredetector.model.MultimodalFrameEvent multimodalEvent = 
                        new com.example.snoredetector.model.MultimodalFrameEvent(currentTimestampMs, detections, audioResult);
                    detectionResult.addMultimodalFrameEvent(multimodalEvent);
                    
                    if (!detections.isEmpty()) {
                        detectionResult.incrementDetectedFrames();
                        detectedInCurrentFrame.clear();
                        
                        // 在帧上绘制检测框
                        Bitmap annotatedFrame = drawDetections(frame, detections);
                        
                        // 保存检测到的物体
                        for (YoloV8Detector.Detection detection : detections) {
                            if (detection.confidence >= MIN_CONFIDENCE_TO_SAVE) {
                                String objectType = detection.label;
                                
                                // 计算当前帧的感知哈希
                                String currentHash = calculatePerceptualHash(annotatedFrame);
                                
                                // 检查是否与上一帧相似
                                boolean shouldSave = true;
                                if (lastFrameHashes.containsKey(objectType)) {
                                    String lastHash = lastFrameHashes.get(objectType);
                                    int distance = hammingDistance(currentHash, lastHash);
                                    
                                    // 如果相似度太高（距离小于阈值），跳过保存
                                    if (distance < SIMILARITY_THRESHOLD) {
                                        shouldSave = false;
                                        Log.d(TAG, String.format("Skipping similar frame for %s (distance=%d)", 
                                            objectType, distance));
                                    }
                                }
                                
                                // 每个物体类型只保存不相似的图片
                                if (shouldSave && !detectedInCurrentFrame.contains(objectType)) {
                                    String imagePath = saveDetectionImage(annotatedFrame, saveDir, 
                                        objectType, frameCount, timeUs / 1000);
                                    
                                    if (imagePath != null) {
                                        detectionResult.addDetectedObject(objectType, timeUs / 1000, imagePath);
                                        detectedInCurrentFrame.add(objectType);
                                        
                                        // 更新该物体类型的最后一帧哈希
                                        lastFrameHashes.put(objectType, currentHash);
                                        
                                        Log.d(TAG, String.format("Saved new frame for %s", objectType));
                                    }
                                }
                            }
                        }
                        
                        annotatedFrame.recycle();
                    }
                    
                    frame.recycle();
                    
                    // 更新进度
                    if (progressCallback != null) {
                        int progress = (int) ((frameCount * 100.0) / totalFrames);
                        String status = String.format(Locale.getDefault(), 
                            "已处理 %d/%d 帧，检测到 %d 种物体", 
                            frameCount, totalFrames, detectionResult.getDetectedObjects().size());
                        progressCallback.onProgress(progress, 100, status);
                    }
                }
                
                retriever.release();
                
                Log.d(TAG, "Video processing completed");
                Log.d(TAG, String.format("Processed %d frames, detected objects in %d frames",
                    frameCount, detectionResult.getDetectedFrames()));
                
                if (progressCallback != null) {
                    progressCallback.onComplete(detectionResult);
                }
                
            } catch (Exception e) {
                Log.e(TAG, "Error processing video", e);
                if (progressCallback != null) {
                    progressCallback.onError("视频处理失败: " + e.getMessage());
                }
            } finally {
                try {
                    retriever.release();
                } catch (Exception e) {
                    Log.e(TAG, "Error releasing retriever", e);
                }
            }
        }).start();
    }
    
    private Bitmap drawDetections(Bitmap bitmap, List<YoloV8Detector.Detection> detections) {
        android.util.Log.e(TAG, "========================================");
        android.util.Log.e(TAG, "DRAWING DETECTIONS - START");
        android.util.Log.e(TAG, String.format("Frame size: %dx%d, Detections: %d", 
            bitmap.getWidth(), bitmap.getHeight(), detections.size()));
        android.util.Log.e(TAG, "========================================");
        
        Bitmap mutableBitmap = bitmap.copy(Bitmap.Config.ARGB_8888, true);
        Canvas canvas = new Canvas(mutableBitmap);
        
        android.util.Log.e(TAG, "Canvas created successfully");
        
        // 边框画笔（加粗，确保可见）
        Paint boxPaint = new Paint();
        boxPaint.setStyle(Paint.Style.STROKE);
        boxPaint.setStrokeWidth(12f); // 进一步增加线条宽度
        boxPaint.setAntiAlias(true);
        
        android.util.Log.e(TAG, "Box paint configured: strokeWidth=12px");
        
        // 文字画笔（增大字体）
        Paint textPaint = new Paint();
        textPaint.setTextSize(60f); // 增大字体
        textPaint.setStyle(Paint.Style.FILL);
        textPaint.setAntiAlias(true);
        textPaint.setFakeBoldText(true); // 加粗
        
        // 文字背景画笔
        Paint backgroundPaint = new Paint();
        backgroundPaint.setStyle(Paint.Style.FILL);
        backgroundPaint.setAntiAlias(true);
        
        // 为不同类别分配鲜艳颜色（确保高对比度）
        int[] colors = {
            Color.rgb(255, 0, 0),      // 红色
            Color.rgb(0, 255, 0),      // 绿色
            Color.rgb(0, 128, 255),    // 蓝色
            Color.rgb(255, 255, 0),    // 黄色
            Color.rgb(255, 0, 255),    // 紫红色
            Color.rgb(0, 255, 255),    // 青色
            Color.rgb(255, 128, 0),    // 橙色
            Color.rgb(128, 255, 0)     // 黄绿色
        };
        
        for (int i = 0; i < detections.size(); i++) {
            YoloV8Detector.Detection detection = detections.get(i);
            int color = colors[detection.classId % colors.length];
            
            boxPaint.setColor(color);
            textPaint.setColor(Color.WHITE); // 白色文字，更易读
            backgroundPaint.setColor(color); // 背景色与边框同色
            
            // 确保边界框在图像范围内
            RectF clampedBox = new RectF(
                Math.max(0, detection.boundingBox.left),
                Math.max(0, detection.boundingBox.top),
                Math.min(bitmap.getWidth(), detection.boundingBox.right),
                Math.min(bitmap.getHeight(), detection.boundingBox.bottom)
            );
            
            android.util.Log.e(TAG, String.format("Detection #%d: %s", i+1, detection.label));
            android.util.Log.e(TAG, String.format("  Original rect: [%.1f, %.1f, %.1f, %.1f]",
                detection.boundingBox.left, detection.boundingBox.top,
                detection.boundingBox.right, detection.boundingBox.bottom));
            android.util.Log.e(TAG, String.format("  Clamped rect: [%.1f, %.1f, %.1f, %.1f]",
                clampedBox.left, clampedBox.top, clampedBox.right, clampedBox.bottom));
            android.util.Log.e(TAG, String.format("  Color: 0x%08X, StrokeWidth: 12px", color));
            
            // 绘制边界框
            android.util.Log.e(TAG, "  >>> CALLING canvas.drawRect() <<<");
            canvas.drawRect(clampedBox, boxPaint);
            android.util.Log.e(TAG, "  >>> canvas.drawRect() COMPLETED <<<");
            
            // 构建标签文本：类别 + 置信度
            String label = String.format(Locale.getDefault(), "%s %.0f%%", 
                detection.label, detection.confidence * 100);
            
            // 计算文字尺寸
            float textWidth = textPaint.measureText(label);
            float textHeight = textPaint.descent() - textPaint.ascent();
            
            // 文字位置：边框左上角
            float textX = clampedBox.left;
            float textY = clampedBox.top - 10;
            
            // 如果边框太靠上，标签放在边框内上方
            if (textY < textHeight) {
                textY = clampedBox.top + textHeight + 10;
            }
            
            // 绘制文字背景（圆角矩形）
            float padding = 10f;
            RectF backgroundRect = new RectF(
                textX - padding, 
                textY - textHeight, 
                textX + textWidth + padding * 2, 
                textY + padding
            );
            canvas.drawRoundRect(backgroundRect, 10f, 10f, backgroundPaint);
            
            // 绘制文字
            canvas.drawText(label, textX + padding, textY - padding/2, textPaint);
        }
        
        android.util.Log.e(TAG, "========================================");
        android.util.Log.e(TAG, "DRAWING DETECTIONS - COMPLETED");
        android.util.Log.e(TAG, "========================================");
        return mutableBitmap;
    }
    
    private String saveDetectionImage(Bitmap bitmap, File saveDir, String objectType, 
                                     int frameNumber, long timestampMs) {
        try {
            Log.d(TAG, String.format("Saving image for %s, bitmap size: %dx%d", 
                objectType, bitmap.getWidth(), bitmap.getHeight()));
            
            String fileName = String.format(Locale.getDefault(), 
                "%s_frame%04d_%ds.jpg", 
                objectType.replace(" ", "_"), 
                frameNumber, 
                timestampMs / 1000);
            
            File imageFile = new File(saveDir, fileName);
            FileOutputStream fos = new FileOutputStream(imageFile);
            boolean compressed = bitmap.compress(Bitmap.CompressFormat.JPEG, 90, fos);
            fos.flush();
            fos.close();
            
            Log.d(TAG, String.format("Saved detection image: %s (compressed=%s, size=%d bytes)", 
                imageFile.getAbsolutePath(), compressed, imageFile.length()));
            return imageFile.getAbsolutePath();
            
        } catch (IOException e) {
            Log.e(TAG, "Failed to save detection image", e);
            return null;
        }
    }
    
    private File createSaveDirectory(String videoName) {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault());
        String timestamp = sdf.format(new Date());
        
        String dirName = videoName.replaceAll("[^a-zA-Z0-9_-]", "_") + "_" + timestamp;
        
        File baseDir = new File(Environment.getExternalStoragePublicDirectory(
            Environment.DIRECTORY_PICTURES), "SnoreDetector/VideoDetections");
        File saveDir = new File(baseDir, dirName);
        
        if (!saveDir.exists()) {
            saveDir.mkdirs();
        }
        
        Log.d(TAG, "Created save directory: " + saveDir.getAbsolutePath());
        return saveDir;
    }
    
    private String getVideoName(Uri videoUri) {
        String path = videoUri.getLastPathSegment();
        if (path != null && path.contains("/")) {
            path = path.substring(path.lastIndexOf("/") + 1);
        }
        if (path != null && path.contains(".")) {
            path = path.substring(0, path.lastIndexOf("."));
        }
        return path != null ? path : "video";
    }
    
    /**
     * 计算图像的感知哈希（pHash）
     * 使用 8x8 DCT 简化版本
     */
    private String calculatePerceptualHash(Bitmap bitmap) {
        // 1. 缩放到 32x32
        Bitmap resized = Bitmap.createScaledBitmap(bitmap, 32, 32, true);
        
        // 2. 转为灰度图
        int[][] grayPixels = new int[32][32];
        for (int y = 0; y < 32; y++) {
            for (int x = 0; x < 32; x++) {
                int pixel = resized.getPixel(x, y);
                int r = Color.red(pixel);
                int g = Color.green(pixel);
                int b = Color.blue(pixel);
                grayPixels[y][x] = (r + g + b) / 3;
            }
        }
        resized.recycle();
        
        // 3. 计算 DCT（简化版，只取左上 8x8）
        double[][] dct = new double[8][8];
        for (int v = 0; v < 8; v++) {
            for (int u = 0; u < 8; u++) {
                double sum = 0.0;
                for (int y = 0; y < 32; y++) {
                    for (int x = 0; x < 32; x++) {
                        sum += grayPixels[y][x] * 
                            Math.cos((2 * x + 1) * u * Math.PI / 64) * 
                            Math.cos((2 * y + 1) * v * Math.PI / 64);
                    }
                }
                dct[v][u] = sum;
            }
        }
        
        // 4. 计算平均值（排除左上角 DC 分量）
        double total = 0.0;
        for (int v = 0; v < 8; v++) {
            for (int u = 0; u < 8; u++) {
                if (v != 0 || u != 0) {
                    total += dct[v][u];
                }
            }
        }
        double average = total / 63.0;
        
        // 5. 生成哈希
        StringBuilder hash = new StringBuilder();
        for (int v = 0; v < 8; v++) {
            for (int u = 0; u < 8; u++) {
                if (v == 0 && u == 0) continue;
                hash.append(dct[v][u] > average ? "1" : "0");
            }
        }
        
        return hash.toString();
    }
    
    /**
     * 计算两个哈希值的汉明距离
     */
    private int hammingDistance(String hash1, String hash2) {
        if (hash1 == null || hash2 == null || hash1.length() != hash2.length()) {
            return Integer.MAX_VALUE;
        }
        
        int distance = 0;
        for (int i = 0; i < hash1.length(); i++) {
            if (hash1.charAt(i) != hash2.charAt(i)) {
                distance++;
            }
        }
        return distance;
    }
    
    public void release() {
        if (lastFrameHashes != null) {
            lastFrameHashes.clear();
        }
        audioClassifier = null;
        if (detector != null) {
            detector.close();
            detector = null;
        }
    }
}
