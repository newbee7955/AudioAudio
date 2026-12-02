package com.example.snoredetector;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.media.MediaMetadataRetriever;
import com.example.snoredetector.model.MultimodalFrameEvent;
import com.example.snoredetector.model.VideoDetectionResult;
import java.io.Closeable;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class VideoProcessor {
    private static final long STEP_US = 500000;
    private static final double[][] COSINE = buildCosines();

    private static double[][] buildCosines() {
        double[][] values = new double[8][32];
        for (int i = 0; i < 8; i++)
            for (int x = 0; x < 32; x++) values[i][x] = Math.cos((2 * x + 1) * i * Math.PI / 64);
        return values;
    }

    private VideoProcessor() {}

    static void analyze(Context ctx, MediaJobs.Job job, String runner, MediaAnalysisWorker work) throws Exception {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(ctx, job.uri);
            String length = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            long durationUs = length == null ? 0 : Long.parseLong(length) * 1000;
            if (durationUs <= 0) throw new IOException("无法取得视频时长");
            File folder = MediaJobs.framesDir(ctx, job);
            if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("无法保存检测图片");
            Map<String,String> hashes = new HashMap<>();
            VideoDetectionResult result = VideoResultArchive.restore(job, hashes);
            YoloV8Detector detector = new YoloV8Detector(ctx);
            try (VideoFrameClock clock = new VideoFrameClock(ctx, job.uri, job.nextUs, work::check);
                 VideoSound sound = new VideoSound(ctx, job.uri, work::check, job.nextUs)) {
                for (long t = job.nextUs; t < durationUs; t += STEP_US) {
                    work.check();
                    long displayedPts = clock.frameAt(t);
                    Bitmap frame = displayedPts < 0 ? null : retriever.getFrameAtTime(displayedPts, MediaMetadataRetriever.OPTION_CLOSEST);
                    String event = null;
                    boolean notable = false;
                    if (frame != null) {
                        try {
                            List<YoloV8Detector.Detection> detections = detector.detect(frame);
                            sound.at(t);
                            result.incrementTotalFrames();
                            sound.updateSummary(result);
                            MultimodalFrameEvent joined = new MultimodalFrameEvent(t / 1000, detections, sound.result, sound.status);
                            event = VideoResultArchive.encode(joined);
                            notable = joined.hasVisualTargets() || joined.hasAudioDetection();
                            if (!detections.isEmpty()) {
                                result.incrementDetectedFrames();
                                saveDetections(frame, detections, folder, t, result, hashes, runner);
                            }
                        } finally { frame.recycle(); }
                    }
                    long next = t + STEP_US;
                    int progress = MediaAnalysisWorker.percent(next, durationUs);
                    MediaJobs.videoFrame(ctx,job,runner,t / 1000,next,progress,VideoResultArchive.summary(result,hashes),event,notable);
                    work.progress(job,progress);
                }
                if (result.getTotalFrames() == 0) throw new IOException("视频没有可解码的画面");
                work.check();
                MediaJobs.finishVideo(ctx, job, runner, VideoResultArchive.summary(result,hashes));
            } finally { detector.close(); }
        } finally { retriever.release(); }
    }

    /** Advance the audio decoder on demand and classify each matching real time window once. */
    static final class VideoSound implements Closeable {
        private DecodedAudio decoder;
        private YAMNetClassifier model;
        private PcmWindows.Window window;
        private boolean eof, everDecoded;
        private final boolean resumed;
        private String missingTrack;
        String status;
        YAMNetClassifier.SoundDetectionResult result;

        VideoSound(Context ctx, android.net.Uri uri, DecodedAudio.StopCheck stop) throws IOException {
            this(ctx, uri, stop, 0);
        }

        VideoSound(Context ctx, android.net.Uri uri, DecodedAudio.StopCheck stop, long resumeUs) throws IOException {
            resumed = resumeUs > 0;
            try {
                decoder = new DecodedAudio(ctx, uri, stop, resumeUs, true);
                model = new YAMNetClassifier(ctx);
                if (!model.isModelLoaded()) throw new IOException("声音模型加载失败");
            } catch (DecodedAudio.NoTrack missing) {
                missingTrack = "无音轨";
            } catch (IOException | RuntimeException failure) {
                close();
                throw failure;
            }
        }

        void at(long timeUs) throws IOException {
            if (missingTrack != null) { status = missingTrack; result = null; return; }
            while (!eof && (window == null || window.endUs <= timeUs)) {
                window = decoder.next();
                eof = window == null;
                if (window != null) everDecoded = true;
                result = null;
            }
            if (window == null || !window.contains(timeUs)) {
                if (eof && !everDecoded && !resumed) throw new IOException("音轨没有可解码的采样");
                status = "此时无音频样本";
                result = null;
            } else if (window.silent) {
                status = "静音";
            } else {
                if (result == null) result = model.detectSound(window.samples);
                if ("Error".equals(result.label) || "Unknown".equals(result.label)) throw new IOException("音轨识别失败");
                status = "已解析";
            }
        }

        void updateSummary(VideoDetectionResult r) {
            if (missingTrack != null) r.setAudioStatus(missingTrack);
            else if ("已解析".equals(status)) r.setAudioStatus("已解析（含声音）");
            else if ("静音".equals(status) && !"已解析（含声音）".equals(r.getAudioStatus())) r.setAudioStatus("已解析（静音）");
        }
        @Override public void close() {
            if (decoder != null) decoder.close();
            if (model != null) model.close();
        }
    }

    private static void saveDetections(Bitmap frame, List<YoloV8Detector.Detection> detections, File folder,
                                       long t, VideoDetectionResult result, Map<String,String> hashes, String runner) throws IOException {
        Set<String> types = new HashSet<>();
        for (YoloV8Detector.Detection d : detections) if (d.confidence >= 0.6f) types.add(d.label);
        if (types.isEmpty()) return;
        Bitmap marked = frame.copy(Bitmap.Config.ARGB_8888, true);
        try {
            Canvas canvas = new Canvas(marked);
            Paint box = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
            box.setStyle(Paint.Style.STROKE);
            box.setStrokeWidth(Math.max(3,frame.getWidth() / 150f));
            text.setColor(Color.WHITE);
            text.setTextSize(Math.max(16,frame.getWidth() / 34f));
            for (YoloV8Detector.Detection d : detections) {
                box.setColor(Color.HSVToColor(new float[]{d.classId * 47 % 360, 1, 1}));
                canvas.drawRect(d.boundingBox,box);
                String label = String.format(Locale.getDefault(), "%s %.0f%%", d.label, d.confidence * 100);
                float y = Math.max(text.getTextSize(),d.boundingBox.top);
                Paint background = new Paint(box);
                background.setStyle(Paint.Style.FILL);
                canvas.drawRect(new RectF(d.boundingBox.left,y-text.getTextSize(),d.boundingBox.left+text.measureText(label)+6,y+3),background);
                canvas.drawText(label,d.boundingBox.left+3,y,text);
            }
            String hash = calculatePerceptualHash(marked);
            for (String type : types) {
                if (hammingDistance(hash,hashes.get(type)) < 10) continue;
                String name = String.format(Locale.ROOT,"%s_frame%04d_%ds.jpg",type.replaceAll("[^a-zA-Z0-9_-]","_"),
                        t / STEP_US + 1,t / 1000000);
                File image = new File(folder,name);
                File temp = new File(folder,name+"."+runner+".tmp");
                try {
                    try (FileOutputStream stream = new FileOutputStream(temp)) {
                        if (!marked.compress(Bitmap.CompressFormat.JPEG,90,stream)) throw new IOException("无法编码检测图片");
                    }
                    if (!temp.renameTo(image)) throw new IOException("无法保存检测图片");
                } finally { if (temp.exists()) temp.delete(); }
                hashes.put(type, hash);
                result.addDetectedObject(type,t / 1000,image.getAbsolutePath());
            }
        } finally { marked.recycle(); }
    }

    /**
     * 计算图像的感知哈希（pHash）
     * 使用 8x8 DCT 简化版本
     */
    private static String calculatePerceptualHash(Bitmap bitmap) {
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
        if (resized != bitmap) resized.recycle();
        
        // 3. 计算 DCT（简化版，只取左上 8x8）
        double[][] dct = new double[8][8];
        for (int v = 0; v < 8; v++) {
            for (int u = 0; u < 8; u++) {
                double sum = 0.0;
                for (int y = 0; y < 32; y++) {
                    for (int x = 0; x < 32; x++) {
                        sum += grayPixels[y][x] * COSINE[u][x] * COSINE[v][y];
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
    private static int hammingDistance(String hash1, String hash2) {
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
    

}
