package com.example.snoredetector;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioRecordingConfiguration;
import android.media.MediaRecorder;
import android.media.audiofx.AutomaticGainControl;
import android.os.Build;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import com.example.snoredetector.model.RecordingTask;
import com.example.snoredetector.model.SnoreRecording;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

final class CaptureRun implements Runnable {
    private static final String TAG = "AudioCapture";
    private static final java.util.List<String> BACKGROUND_LABELS =
            Arrays.asList("Silence", "Background noise", "Noise", "Wind", "Hum");
    final String token;
    private final Context context;
    private final MonitoringSession session;
    private final NotificationHelper notices;
    interface Completion { void accept(MonitoringSession.Snapshot result); }
    private final Completion onFinished;
    private final android.os.Handler timer = new android.os.Handler(android.os.Looper.getMainLooper());
    private volatile long readStarted;
    private volatile String watchdogFailure = "";
    private final Runnable checkReads = new Runnable() {
        @Override public void run() {
            if (stopping) return;
            long since = readStarted;
            if (since != 0 && SystemClock.elapsedRealtime() - since >= 8000) {
                watchdogFailure = "麦克风未返回音频";
                requestStop(true);
            } else {
                timer.postDelayed(this, 4000);
            }
        }
    };
    private final PowerManagerHelper power;
    private final SharedPreferences preferences;
    private volatile boolean stopping, serviceInterrupted;
    private final Object recorderClose = new Object();
    private volatile AudioRecord recorder;
    private SnoreDetector detector;
    private AutomaticGainControl gain;
    private TaskManager tasks;
    private RecordingTask task;
    private PreRollBuffer preRoll;
    private SnoreRecording clip;
    private WaveClip output;
    private final Set<String> clipLabels = new LinkedHashSet<>();
    private long lastSample, lastCheckpoint, lastDisplay, clipStarted, lastPositive, lastClipEnd;
    private int rate, saved, lastNotifiedCount = -1;
    private long clipRevision;
    private boolean lastNotifiedCapture;
    private double peak;
    private float threshold;
    private String label = "", categoryString = "";
    private String[] categories = {};

    CaptureRun(Context context, String token, MonitoringSession session, NotificationHelper notices, Completion onFinished) {
        this.context = context; this.token = token; this.session = session; this.notices = notices; this.onFinished = onFinished;
        power = new PowerManagerHelper(context);
        preferences = context.getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE);
    }

    void requestStop(boolean interrupted) {
        synchronized (this) {
            if (stopping) return;
            serviceInterrupted = interrupted;
            stopping = true;
        }
        AudioRecord input = recorder;
        if (input == null) return;
        // A native call may wait for the audio server. Both UI controls and the watchdog stay responsive.
        new Thread(() -> {
            synchronized (recorderClose) {
                if (recorder == input) stopNative(input);
            }
        }, "InterruptAudioRead").start();
    }

    private static void stopNative(AudioRecord input) {
        try { input.stop(); } catch (RuntimeException error) { Log.d(TAG, "Microphone already stopped", error); }
    }

    @Override public void run() {
        String problem = "";
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
            tasks = TaskManager.getInstance(context);
            if (!stopping) capture();
        } catch (Exception e) {
            if (!stopping) { problem = message(e); Log.w(TAG, "Capture interrupted", e); }
        } finally {
            // File finalization stays on this thread; the UI never releases a handle the worker still uses.
            timer.removeCallbacks(checkReads);
            try { releaseAudio(); } catch (RuntimeException e) { Log.w(TAG, "Audio release failed", e); }
            try { finishClip(); } catch (Exception e) { problem = "片段尚未保存，原始数据保留待恢复"; Log.w(TAG, problem, e); }
            try { if (detector != null) detector.close(); } catch (RuntimeException e) { Log.w(TAG, "Detector release failed", e); }
            try { power.releaseWakeLock(); } catch (RuntimeException e) { Log.w(TAG, "Wake lock release failed", e); }
            if (!watchdogFailure.isEmpty()) problem = watchdogFailure;
            if (serviceInterrupted && problem.isEmpty()) problem = "系统结束了采集服务";
            MonitoringSession.Snapshot result;
            try {
                if (task != null) {
                    tasks.finishTask(task.getTaskId(), !problem.isEmpty(), problem, lastSample);
                    result = MonitoringSession.Snapshot.history(tasks.latestSummary());
                } else if (!problem.isEmpty()) {
                    result = MonitoringSession.Snapshot.simple(MonitoringSession.Phase.FAILED, problem);
                } else {
                    result = MonitoringSession.Snapshot.history(tasks != null ? tasks.latestSummary() : null);
                }
            } catch (RuntimeException e) {
                Log.e(TAG, "Cannot save session", e);
                result = MonitoringSession.Snapshot.simple(MonitoringSession.Phase.FAILED, "无法保存监测状态，请检查存储空间");
            }
            onFinished.accept(result);
        }
    }

    private static String message(Exception e) {
        if (e instanceof SecurityException) return "麦克风权限已关闭，请重新授权";
        return e.getMessage() == null ? "麦克风采集失败，请重试" : e.getMessage();
    }

    @SuppressLint("MissingPermission")
    private void capture() throws IOException {
        AudioRecord input = openRecorder();
        recorder = input;
        if (stopping) return;
        if (AutomaticGainControl.isAvailable()) {
            try {
                gain = AutomaticGainControl.create(input.getAudioSessionId());
                if (gain != null) gain.setEnabled(true);
            } catch (RuntimeException unavailable) { Log.i(TAG, "Automatic gain unavailable", unavailable); }
        }
        rate = input.getSampleRate();
        power.acquireWakeLock();
        detector = new SnoreDetector(rate, context);
        if (!detector.isReady()) throw new IOException("声音识别模型加载失败");
        preRoll = new PreRollBuffer(rate);
        threshold = preferences.getFloat(MainActivity.PREF_CONFIDENCE_THRESHOLD, MainActivity.DEFAULT_CONFIDENCE_THRESHOLD);
        byte[] pcm = new byte[2 * (rate / 20)];
        // Model initialization can take seconds after a cold start. Start native capture only
        // when the reader is ready, otherwise that interval fills the buffer with stale samples.
        if (stopping) return;
        long activation = SystemClock.elapsedRealtime();
        timer.postDelayed(checkReads, 4000);
        readStarted = SystemClock.elapsedRealtime();
        try { input.startRecording(); } finally { readStarted = 0; }
        if (stopping) return;
        if (input.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) throw new IOException("麦克风未能开始采集");
        long lastData = SystemClock.elapsedRealtime(), checkedMic = 0;
        while (!stopping) {
            readStarted = SystemClock.elapsedRealtime();
            int n;
            try { n = input.read(pcm, 0, pcm.length); } finally { readStarted = 0; }
            if (stopping) break;
            if (n < 0) throw new IOException("麦克风连接已中断");
            long now = SystemClock.elapsedRealtime();
            if (n < 2) {
                if (now - lastData >= 5000) throw new IOException("麦克风未返回音频");
                SystemClock.sleep(10);
                continue;
            }
            lastData = now;
            if (now - checkedMic >= 1000) {
                checkedMic = now;
                if (Build.VERSION.SDK_INT >= 29) {
                    AudioRecordingConfiguration config = input.getActiveRecordingConfiguration();
                    if (config != null && config.isClientSilenced()) throw new IOException("麦克风正被其他应用或系统占用");
                }
            }
            lastSample = System.currentTimeMillis();
            if (task == null) {
                task = tasks.createNewTask();
                notices.clearRestartReminder();
                lastCheckpoint = now;
                Log.i(TAG, "Listening, session " + task.getTaskId() + ", rate " + rate +
                        ", first read after " + (now - activation) + "ms");
            }
            int bytes = n & ~1;
            double rms = rms(pcm, bytes);
            preRoll.append(pcm, 0, bytes);
            if (output != null) {
                output.write(pcm, 0, bytes);
                peak = Math.max(peak, rms);
            }
            YAMNetClassifier.SoundDetectionResult result = detector.detect(pcm, bytes, rms);
            if (result != null) processResult(result, rms, now);
            if (output != null && (now - clipStarted >= 120000 ||
                    (now - clipStarted >= 3000 && now - lastPositive >= 3500))) finishClip();
            if (now - lastCheckpoint >= 5000) {
                tasks.checkpoint(task.getTaskId(), lastSample);
                lastCheckpoint = now;
            }
            if (tasks.clipRevision() != clipRevision) {
                clipRevision = tasks.clipRevision();
                saved = tasks.savedCount(task.getTaskId());
            }
            boolean capturing = output != null;
            boolean changed = saved != lastNotifiedCount || capturing != lastNotifiedCapture;
            if (changed || now - lastDisplay >= 500) {
                lastDisplay = now;
                double dbfs = Math.max(-90, 20 * Math.log10(Math.max(1, rms) / 32768.0));
                session.report(token, new MonitoringSession.Snapshot(capturing ? MonitoringSession.Phase.CAPTURING :
                        MonitoringSession.Phase.LISTENING, task.getTaskId(), task.getStartTime().getTime(), 0, saved, dbfs, label, ""));
            }
            if (changed && !stopping) {
                notices.update((capturing ? "正在保存声音片段" : "正在监听") + " · 已保存 " + saved + " 段", task.getStartTime().getTime(), token);
                lastNotifiedCount = saved; lastNotifiedCapture = capturing;
            }
        }
    }

    private void processResult(YAMNetClassifier.SoundDetectionResult result, double rms, long now) throws IOException {
        label = result.label == null ? "" : result.label;
        if ("Error".equals(label)) throw new IOException("声音模型推理失败");
        if (rms < 80 || label.isEmpty() || BACKGROUND_LABELS.contains(label)) return;
        String selected = preferences.getString(MainActivity.PREF_TARGET_CATEGORIES, MainActivity.DEFAULT_TARGET_CATEGORIES);
        if (!categoryString.equals(selected)) {
            categoryString = selected;
            categories = selected.split(",");
        }
        boolean target = false, allowSnoring = false;
        for (String value : categories) {
            String candidate = value.trim();
            boolean all = "ALL".equals(candidate) || "ALL_SOUNDS".equals(candidate);
            if (all || "Snoring".equals(candidate)) allowSnoring = true;
            if (!candidate.isEmpty() && (all || label.contains(candidate) || candidate.contains(label))) target = true;
        }
        boolean snore = allowSnoring && result.snoreScore >= 0.35f;
        if (!snore && (!target || result.confidence < threshold)) return;
        String savedLabel = snore && !target ? "Snoring" : label;
        if (output != null) {
            lastPositive = now;
            clipLabels.add(savedLabel);
            return;
        }
        double enter = threshold + (rms < 300 ? 0.05 : rms > 1000 ? -0.05 : 0);
        if ((snore ? result.snoreScore : result.confidence) < enter || (lastClipEnd != 0 && now - lastClipEnd < 1000)) return;
        long started = Math.max(task.getStartTime().getTime(), lastSample - preRoll.size() * 1000L / (rate * 2));
        clip = tasks.reserveRecording(task.getTaskId(), savedLabel, rate, started);
        output = new WaveClip(new File(clip.getFilePath()), rate);
        preRoll.writeTo(output);
        clipStarted = lastPositive = now;
        clipLabels.clear(); clipLabels.add(savedLabel); peak = rms;
    }

    private void finishClip() throws IOException {
        if (output == null) return;
        WaveClip writing = output;
        output = null;
        writing.close();
        clip.setSoundLabel(android.text.TextUtils.join(", ", clipLabels));
        if (!tasks.completeRecording(clip, peak)) throw new IOException("录音片段保存失败");
        saved = tasks.savedCount(task.getTaskId());
        lastClipEnd = SystemClock.elapsedRealtime();
        clip = null;
    }

    @SuppressLint("MissingPermission")
    private AudioRecord openRecorder() throws IOException {
        int[] rates = {48000, 44100, 16000, 22050, 11025, 8000};
        int[] sources = {MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC, MediaRecorder.AudioSource.VOICE_COMMUNICATION};
        for (int hz : rates) {
            int min = AudioRecord.getMinBufferSize(hz, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            if (min <= 0) continue;
            // Keep two seconds of native input queued through scheduling delays or a slow inference.
            // Each read still requests 50 ms. Small-memory devices can fall back to the previous size.
            int generous = Math.max(min, hz * 4), fallback = Math.max(min, hz * 2 / 5);
            int[] sizes = generous == fallback ? new int[]{generous} : new int[]{generous, fallback};
            for (int source : sources) for (int size : sizes) {
                try {
                    AudioRecord record = new AudioRecord(source, hz, AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT, size);
                    if (record.getState() == AudioRecord.STATE_INITIALIZED) return record;
                    record.release();
                } catch (IllegalArgumentException | UnsupportedOperationException unavailable) {
                    Log.d(TAG, "Unsupported microphone configuration", unavailable);
                }
            }
        }
        throw new IOException("无法打开麦克风，请检查权限和其他录音应用");
    }

    private void releaseAudio() {
        try {
            if (gain != null) gain.release();
        } finally {
            gain = null;
            synchronized (recorderClose) {
                AudioRecord input = recorder;
                recorder = null;
                if (input != null) {
                    try { stopNative(input); } finally { input.release(); }
                }
            }
        }
    }

    private static double rms(byte[] data, int size) {
        double sum = 0;
        for (int i = 0; i < size; i += 2) {
            short sample = (short) ((data[i] & 255) | (data[i + 1] << 8));
            sum += (double) sample * sample;
        }
        return Math.sqrt(sum / (size / 2));
    }
}
