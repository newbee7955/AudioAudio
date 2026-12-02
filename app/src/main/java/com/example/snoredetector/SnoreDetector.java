package com.example.snoredetector;

import android.content.Context;
import android.os.SystemClock;
import java.util.Arrays;

/** Live YAMNet inference on overlapping windows of band-pass filtered microphone audio. */
public class SnoreDetector {
    private static final int WINDOW = 15600;
    private static final int HOP = 4800;
    private static final float HPF = 0.97f;
    private static final float LPF = 0.82f;
    private final LiveResampler resampler;
    private final float[] ring = new float[WINDOW];
    private final float[] window = new float[WINDOW];
    private final float[] recentScores = new float[6];
    private float[] converted = new float[0];
    private float previousInput, previousHigh, previousLow, backgroundNoiseLevel = 0.01f;
    private long received, lastInference;
    private int writePos, sinceInference, nextScore, scoreCount;
    private YAMNetClassifier classifier;

    public SnoreDetector(int sampleRate, Context context) {
        resampler = new LiveResampler(sampleRate);
        classifier = new YAMNetClassifier(context);
    }

    boolean isReady() { return classifier != null && classifier.isModelLoaded(); }
    public float getBackgroundNoiseLevel() { return backgroundNoiseLevel; }

    public YAMNetClassifier.SoundDetectionResult detect(byte[] audioBuffer, int size, double rms) {
        if (!isReady()) return null;
        int capacity = resampler.capacity(size);
        if (converted.length < capacity) converted = new float[capacity];
        int count = resampler.convert(audioBuffer, size, converted);
        for (int i = 0; i < count; i++) {
            float input = converted[i];
            float high = HPF * (previousHigh + input - previousInput);
            float low = LPF * previousLow + (1 - LPF) * high;
            previousInput = input;
            previousHigh = high;
            previousLow = low;
            float absolute = Math.abs(low);
            backgroundNoiseLevel += (absolute < backgroundNoiseLevel ? 0.001f : 0.0001f) * (absolute - backgroundNoiseLevel);
            ring[writePos++] = low;
            if (writePos == WINDOW) writePos = 0;
        }
        received += count;
        sinceInference += count;
        long now = SystemClock.elapsedRealtime();
        if (received < WINDOW || sinceInference < HOP || now - lastInference < 250) return null;
        lastInference = now;
        sinceInference = 0;
        System.arraycopy(ring, writePos, window, 0, WINDOW - writePos);
        System.arraycopy(ring, 0, window, WINDOW - writePos, writePos);
        YAMNetClassifier.SoundDetectionResult result = classifier.detectSound(window);
        if (result == null) return null;
        recentScores[nextScore++] = result.snoreScore;
        if (nextScore == recentScores.length) nextScore = 0;
        if (scoreCount < recentScores.length) scoreCount++;
        float sum = 0;
        for (int i = 0; i < scoreCount; i++) sum += recentScores[i];
        return new YAMNetClassifier.SoundDetectionResult(result.label, result.confidence, sum / scoreCount);
    }

    public boolean isCurrentlySnoring() {
        if (scoreCount == 0) return false;
        float sum = 0;
        for (int i = 0; i < scoreCount; i++) sum += recentScores[i];
        return sum / scoreCount >= 0.35f;
    }

    public void reset() {
        resampler.reset();
        Arrays.fill(ring, 0);
        received = lastInference = 0;
        sinceInference = writePos = nextScore = scoreCount = 0;
        previousInput = previousHigh = previousLow = 0;
        backgroundNoiseLevel = 0.01f;
    }

    public void close() {
        if (classifier != null) {
            classifier.close();
            classifier = null;
        }
    }

    public static double calculateRMS(byte[] buffer, int size) { return AudioUtils.calculateRMS(buffer, size); }
}
