package com.example.snoredetector;

import android.content.Context;
import android.net.Uri;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class VideoSoundTest {
    private final Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();

    private File fixture(String name) throws Exception {
        File out = File.createTempFile("media-fixture",".mp4",app.getCacheDir());
        try (InputStream in = InstrumentationRegistry.getInstrumentation().getContext().getAssets().open(name);
             FileOutputStream dest = new FileOutputStream(out)) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = in.read(buffer)) != -1) dest.write(buffer,0,count);
        }
        return out;
    }

    @Test public void spokenAudioOnSecondTrackIsMatchedToTheVideoTimeline() throws Exception {
        File movie = fixture("speech.mp4"); // 0–2 seconds quiet, 2–7 speech, then quiet.
        try (VideoProcessor.VideoSound sound = new VideoProcessor.VideoSound(app,Uri.fromFile(movie),() -> {})) {
            sound.at(500000);
            assertEquals("静音",sound.status);
            boolean recognized = false;
            for (long time = 2500000; time <= 6000000; time += 500000) {
                sound.at(time);
                if (sound.result != null && !"Silence".equals(sound.result.label) && sound.result.confidence > 0.20f) recognized = true;
            }
            assertTrue("expected the actual spoken track to produce a non-silence prediction",recognized);
            sound.at(8500000);
            assertEquals("静音",sound.status);
        } finally { movie.delete(); }
    }

    @Test public void real44100HzStereoAacDecodesToEnd() throws Exception {
        File source = fixture("stereo.m4a");
        int windows = 0, audible = 0;
        long end = 0;
        try (DecodedAudio decoded = new DecodedAudio(app,Uri.fromFile(source),() -> {})) {
            PcmWindows.Window w;
            while ((w = decoded.next()) != null) {
                assertTrue(w.endUs > w.startUs);
                end = w.endUs;
                windows++;
                if (!w.silent) audible++;
            }
            assertTrue(windows >= 9);
            assertTrue(audible > 0);
            assertEquals(9000000L,end,60000L);
        } finally { source.delete(); }
    }

    @Test public void decodedSilenceAndVideoWithoutAudioHaveDifferentStates() throws Exception {
        assertSoundState("silence.mp4","静音");
        assertSoundState("no-track.mp4","无音轨");
    }

    @Test public void frameForPlaybackTimeNeverSelectsAFuturePicture() throws Exception {
        File movie = fixture("no-track.mp4"); // 2 fps: the first frame remains on screen until 500 ms.
        try (VideoFrameClock clock = new VideoFrameClock(app, Uri.fromFile(movie), 0, () -> {})) {
            assertEquals(0, clock.frameAt(400000));
            assertEquals(500000, clock.frameAt(500000));
            assertEquals(1500000, clock.frameAt(1900000));
        } finally { movie.delete(); }
    }

    @Test public void resumesStereoAudioAtTheCommittedSampleWindow() throws Exception {
        File source = fixture("stereo.m4a");
        try {
            long committed = 0;
            try (DecodedAudio full = new DecodedAudio(app, Uri.fromFile(source), () -> {})) {
                for (int i = 0; i < 4; i++) committed = full.next().endUs;
            }
            try (DecodedAudio resumed = new DecodedAudio(app, Uri.fromFile(source), () -> {}, committed, false)) {
                PcmWindows.Window first = resumed.next();
                assertNotNull(first);
                assertEquals(committed, first.startUs, 50);
                assertEquals(15600, first.count);
                assertTrue(first.endUs > committed);
            }
        } finally { source.delete(); }
    }

    private void assertSoundState(String name, String state) throws Exception {
        File movie = fixture(name);
        try (VideoProcessor.VideoSound sound = new VideoProcessor.VideoSound(app,Uri.fromFile(movie),() -> {})) {
            sound.at(1000000);
            assertEquals(state,sound.status);
            assertNull(sound.result);
        } finally { movie.delete(); }
    }
}
