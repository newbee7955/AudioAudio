package com.example.snoredetector;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;

/** Converts interleaved codec PCM into timestamped, mono 16 kHz windows. */
final class PcmWindows {
    static final int RATE = 16000;
    static final class Window {
        final long startUs, endUs;
        final float[] samples;
        final int count;
        final boolean silent;

        Window(long start, long end, float[] data, int count, boolean silent) {
            this.startUs = start;
            this.endUs = end;
            this.samples = data;
            this.count = count;
            this.silent = silent;
        }

        boolean contains(long timeUs) { return timeUs >= startUs && timeUs < endUs; }
    }

    private final int rate, channels, encoding, bytesPerSample;
    private final ArrayDeque<Window> ready = new ArrayDeque<>();
    private long originUs, inputFrames, outputSamples;
    private boolean started, silent = true;
    private int count, weight;
    private double weightedSum;
    private float[] buffer;

    PcmWindows(int rate, int channels, int encoding) { this(rate, channels, encoding, RATE); }

    PcmWindows(int rate, int channels, int encoding, int windowSamples) {
        if (windowSamples <= 0) throw new IllegalArgumentException("无效的采样窗长度");
        buffer = new float[windowSamples];
        if (rate <= 0 || channels <= 0) throw new IllegalArgumentException("无效的 PCM 格式");
        this.rate = rate;
        this.channels = channels;
        this.encoding = encoding;
        switch (encoding) {
            case 3: bytesPerSample = 1; break; // unsigned 8-bit
            case 2: bytesPerSample = 2; break; // signed 16-bit
            case 21: bytesPerSample = 3; break; // packed 24-bit
            case 4: case 22: bytesPerSample = 4; break; // float / signed 32-bit
            default: throw new IllegalArgumentException("不支持的 PCM 编码 " + encoding);
        }
    }

    void acceptFrom(ByteBuffer bytes, long ptsUs, long firstUs) {
        if (ptsUs < firstUs) {
            int frameSize = channels * bytesPerSample;
            long frames = ((firstUs - ptsUs) * rate + 999999L) / 1000000L;
            if (frames >= bytes.remaining() / frameSize) return;
            bytes.position(bytes.position() + (int) frames * frameSize);
            ptsUs += frames * 1000000L / rate;
        }
        accept(bytes, ptsUs);
    }

    void accept(ByteBuffer bytes, long ptsUs) {
        bytes.order(ByteOrder.LITTLE_ENDIAN);
        if (bytes.remaining() % (channels * bytesPerSample) != 0) {
            throw new IllegalArgumentException("PCM 数据帧不完整");
        }
        if (!started || Math.abs(ptsUs - (originUs + inputFrames * 1000000L / rate)) > 2000) {
            finish();
            started = true;
            originUs = ptsUs;
            inputFrames = outputSamples = 0;
        }
        while (bytes.hasRemaining()) {
            float sum = 0;
            for (int channel = 0; channel < channels; channel++) sum += readSample(bytes);
            double sample = sum / channels;
            // Integrate the source over each output sample, retaining phase between codec buffers.
            int remaining = RATE;
            while (remaining > 0) {
                int share = Math.min(remaining, rate - weight);
                weightedSum += sample * share;
                weight += share;
                remaining -= share;
                if (weight == rate) {
                    append((float) (weightedSum / rate));
                    weightedSum = 0;
                    weight = 0;
                }
            }
            inputFrames++;
        }
    }

    private float readSample(ByteBuffer data) {
        switch (encoding) {
            case 2: return data.getShort() / 32768f;
            case 3: return ((data.get() & 255) - 128) / 128f;
            case 4: return data.getFloat();
            case 21: return ((data.get() & 255) | ((data.get() & 255) << 8) | (data.get() << 16)) / 8388608f;
            case 22: return data.getInt() / 2147483648f;
            default: throw new AssertionError(encoding);
        }
    }

    void finish() {
        if (!started) return;
        if (weight > 0) {
            // The final fraction comes from decoded data, even for a clip shorter than one sample.
            append((float) (weightedSum / weight));
            weight = 0;
            weightedSum = 0;
        }
        if (count > 0) emit(originUs + inputFrames * 1000000L / rate);
        started = false;
    }

    private void append(float value) {
        buffer[count++] = value;
        if (Math.abs(value) > 1f / 32768) silent = false;
        if (count == buffer.length) emit(originUs + (outputSamples + count) * 1000000L / RATE);
    }

    private void emit(long endUs) {
        ready.add(new Window(originUs + outputSamples * 1000000L / RATE, endUs, buffer, count, silent));
        outputSamples += count;
        buffer = new float[buffer.length];
        count = 0;
        silent = true;
    }

    Window poll() { return ready.poll(); }
}
