package com.example.snoredetector;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.*;
import java.util.Arrays;
import static org.junit.Assert.*;

public class CaptureFilesTest {
    @Rule public TemporaryFolder directory = new TemporaryFolder();

    @Test public void prerollRetainsLastOneAndAHalfSecondsAtHardwareRate() throws Exception {
        int rate = 48000;
        PreRollBuffer ring = new PreRollBuffer(rate);
        byte[] pcm = new byte[rate * 4];
        for (int i = 0; i < pcm.length; i++) pcm[i] = (byte) (i % 127);
        ring.append(pcm, 0, 67000);
        ring.append(pcm, 67000, pcm.length - 67000);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ring.writeTo(output);
        assertArrayEquals(Arrays.copyOfRange(pcm, pcm.length - rate * 3, pcm.length), output.toByteArray());
    }

    @Test public void oddHardwareRateKeepsWholePcmFrames() throws Exception {
        PreRollBuffer ring = new PreRollBuffer(11025);
        byte[] input = new byte[44098];
        for (int i = 0; i < input.length; i++) input[i] = (byte)i;
        ring.append(input, 0, input.length);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ring.writeTo(out);
        assertArrayEquals(Arrays.copyOfRange(input, input.length - 33074, input.length), out.toByteArray());
    }

    @Test public void stoppedMidClipCanBeRecoveredWithTheActualRate() throws Exception {
        File finalFile = new File(directory.getRoot(), "event.wav");
        WaveClip pending = new WaveClip(finalFile, 48000);
        pending.write(new byte[96000], 0, 96000);
        pending.close();
        assertFalse(finalFile.exists());
        assertTrue(WaveClip.recover(finalFile, 48000));
        assertTrue(WaveClip.isPlayable(finalFile));
        assertEquals(96044, finalFile.length());
        assertEquals(48000, WaveClip.sampleRate(finalFile));
        assertTrue(WaveClip.recover(finalFile, 48000));
        assertFalse(WaveClip.partial(finalFile).exists());
    }

    @Test public void missingOrEmptySamplesNeverPublishAPlayableClip() throws Exception {
        File file = new File(directory.getRoot(), "empty.wav");
        assertFalse(WaveClip.recover(file, 16000));
        new WaveClip(file, 16000).close();
        assertFalse(WaveClip.recover(file, 16000));
        assertFalse(WaveClip.isPlayable(file));
        assertFalse(file.exists());
    }

    @Test public void malformedPayloadIsNeverCountedAsSaved() throws Exception {
        File file = directory.newFile("invalid.wav");
        try (FileOutputStream out = new FileOutputStream(file)) { out.write(new byte[128]); }
        assertFalse(WaveClip.isPlayable(file));
    }
}
