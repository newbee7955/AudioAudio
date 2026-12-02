package com.example.snoredetector;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class LiveResamplerTest {
    @Test public void doesNotLoseFractionalSamplesAcrossShortReads() {
        LiveResampler converter = new LiveResampler(44100);
        byte[] chunk = new byte[882];
        float[] out = new float[converter.capacity(chunk.length)];
        int total = 0;
        for (int i = 0; i < 1000; i++) {
            total += converter.convert(chunk, 440, out);
            total += converter.convert(chunk, 442, out);
        }
        assertEquals(160000, total);
    }

    @Test public void interpolatesBetweenAdjacentReads() {
        LiveResampler converter = new LiveResampler(8000);
        float[] out = new float[converter.capacity(2)];
        assertEquals(1, converter.convert(new byte[]{0, 0}, 2, out));
        assertEquals(2, converter.convert(new byte[]{0, 64}, 2, out));
        assertEquals(0.25f, out[0], 0);
        assertEquals(0.5f, out[1], 0);
    }
}
