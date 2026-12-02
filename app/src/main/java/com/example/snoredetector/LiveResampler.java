package com.example.snoredetector;

/** Linear PCM16 mono resampling with a continuous clock across AudioRecord reads. */
final class LiveResampler {
    static final int OUTPUT_RATE = 16000;
    private final int inputRate;
    private int next;
    private float previous;
    private boolean started;

    LiveResampler(int inputRate) {
        if (inputRate <= 0) throw new IllegalArgumentException("Invalid microphone sample rate");
        this.inputRate = inputRate;
    }

    int capacity(int bytes) {
        return (int) (((long) (bytes / 2) * OUTPUT_RATE + inputRate - 1) / inputRate) + 1;
    }

    int convert(byte[] pcm, int bytes, float[] out) {
        int count = 0;
        for (int i = 0; i + 1 < bytes; i += 2) {
            float value = (short) ((pcm[i] & 255) | (pcm[i + 1] << 8)) / 32768f;
            if (!started) {
                out[count++] = value;
                next = inputRate;
                started = true;
            } else {
                while (next <= OUTPUT_RATE) {
                    out[count++] = previous + (value - previous) * ((float) next / OUTPUT_RATE);
                    next += inputRate;
                }
                next -= OUTPUT_RATE;
            }
            previous = value;
        }
        return count;
    }

    void reset() { started = false; }
}
