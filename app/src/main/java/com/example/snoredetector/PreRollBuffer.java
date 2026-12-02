package com.example.snoredetector;

import java.io.IOException;
import java.io.OutputStream;

/** The last 1.5 seconds of mono, signed 16-bit PCM at the actual capture rate. */
final class PreRollBuffer {
    private final byte[] data;
    private int next;
    private int length;

    PreRollBuffer(int sampleRate) {
        data = new byte[(sampleRate * 3 / 2) * 2];
    }

    void append(byte[] input, int offset, int count) {
        if (count >= data.length) {
            System.arraycopy(input, offset + count - data.length, data, 0, data.length);
            next = 0;
            length = data.length;
            return;
        }
        int first = Math.min(count, data.length - next);
        System.arraycopy(input, offset, data, next, first);
        System.arraycopy(input, offset + first, data, 0, count - first);
        next = (next + count) % data.length;
        length = Math.min(data.length, length + count);
    }

    int size() { return length; }

    void writeTo(OutputStream output) throws IOException {
        int start = (next - length + data.length) % data.length;
        int first = Math.min(length, data.length - start);
        output.write(data, start, first);
        if (length > first) output.write(data, 0, length - first);
    }
}
