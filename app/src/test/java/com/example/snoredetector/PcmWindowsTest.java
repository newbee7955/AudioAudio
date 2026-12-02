package com.example.snoredetector;

import org.junit.Test;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import static org.junit.Assert.*;

public class PcmWindowsTest {
    private ByteBuffer pcm16(int frames, short... channels) {
        ByteBuffer bytes = ByteBuffer.allocate(frames * channels.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < frames; i++) for (short sample : channels) bytes.putShort(sample);
        bytes.flip();
        return bytes;
    }

    @Test public void stereo48kAcrossCodecBuffersKeepsSignalAndPts() {
        PcmWindows pcm = new PcmWindows(48000, 2, 2);
        pcm.accept(pcm16(12345, (short) 16384, (short) 0), 250000);
        pcm.accept(pcm16(35655, (short) 16384, (short) 0), 507187);
        PcmWindows.Window w = pcm.poll();
        assertNotNull("expected the first real decoded window", w);
        assertEquals(250000, w.startUs);
        assertEquals(1250000, w.endUs);
        assertEquals(16000, w.count);
        assertEquals(0.25f, w.samples[15999], 0.0001f);
        assertFalse(w.silent);
        assertFalse(w.contains(1250000));
    }

    @Test public void silentSamplesAndMissingMediaTimeAreDifferent() {
        PcmWindows pcm = new PcmWindows(16000, 1, 2);
        pcm.accept(pcm16(4000, (short) 0), 0);
        pcm.accept(pcm16(8000, (short) 16384), 750000);
        pcm.finish();
        PcmWindows.Window quiet = pcm.poll(), sound = pcm.poll();
        assertNotNull("a silent window still contains decoded samples", quiet);
        assertTrue(quiet.silent);
        assertEquals(250000, quiet.endUs);
        assertFalse(quiet.contains(500000));
        assertNotNull(sound);
        assertFalse(sound.contains(500000));
        assertTrue(sound.contains(750000));
        assertEquals(1250000, sound.endUs);
        assertNull(pcm.poll());
    }

    @Test public void floatSixChannelInputUsesAllChannelsAndOnlyValidBufferBytes() {
        PcmWindows pcm = new PcmWindows(8000, 6, 4);
        ByteBuffer input = ByteBuffer.allocate(40).order(ByteOrder.LITTLE_ENDIAN);
        input.position(8);
        for (int i = 0; i < 6; i++) input.putFloat(i == 5 ? 0.6f : 0f);
        input.limit(32).position(8);
        pcm.accept(input, 2000);
        pcm.finish();
        PcmWindows.Window w = pcm.poll();
        assertNotNull(w);
        assertEquals(2, w.count);
        assertEquals(0.1f, w.samples[0], 0.0001f);
        assertEquals(2125, w.endUs);
    }

    @Test public void modelWindowsKeepTheLast25msOfEachSecond() {
        PcmWindows pcm = new PcmWindows(16000, 1, 2, 15600);
        pcm.accept(pcm16(15600, (short) 0), 0);
        pcm.accept(pcm16(400, (short) 16384), 975000);
        pcm.finish();
        PcmWindows.Window first = pcm.poll(), tail = pcm.poll();
        assertNotNull(first);
        assertEquals(975000,first.endUs);
        assertTrue(first.silent);
        assertNotNull(tail);
        assertEquals(975000,tail.startUs);
        assertEquals(400,tail.count);
        assertEquals(0.5f,tail.samples[0],0.0001f);
    }

    @Test public void nonIntegralRateDoesNotAccumulateDrift() {
        PcmWindows pcm = new PcmWindows(44100, 1, 2);
        long frames = 0;
        for (int i = 0; i < 300; i++) {
            pcm.accept(pcm16(441, (short) 1000), frames * 1000000L / 44100);
            frames += 441;
        }
        pcm.finish();
        for (int i = 0; i < 3; i++) {
            PcmWindows.Window w = pcm.poll();
            assertNotNull(w);
            assertEquals(i * 1000000L, w.startUs);
            assertEquals(16000, w.count);
        }
        assertNull(pcm.poll());
    }
}
