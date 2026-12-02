package com.example.snoredetector;

import android.content.Context;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import java.io.Closeable;
import java.io.IOException;
import java.util.PriorityQueue;

/** Finds the picture actually displayed at a sampling time, including held and reordered frames. */
final class VideoFrameClock implements Closeable {
    private final MediaExtractor extractor = new MediaExtractor();
    private final PriorityQueue<Long> group = new PriorityQueue<>();
    private final DecodedAudio.StopCheck stop;
    private long displayed = -1;
    private boolean exhausted;

    VideoFrameClock(Context context, Uri source, long resumeUs, DecodedAudio.StopCheck stop) throws IOException {
        this.stop = stop;
        try {
            extractor.setDataSource(context, source, null);
            int track = 0;
            while (track < extractor.getTrackCount()) {
                String mime = extractor.getTrackFormat(track).getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("video/")) break;
                track++;
            }
            if (track == extractor.getTrackCount()) throw new IOException("未找到视频画面");
            extractor.selectTrack(track);
            if (resumeUs > 0) extractor.seekTo(resumeUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
        } catch (IOException | RuntimeException error) {
            extractor.release();
            throw error;
        }
    }

    long frameAt(long timeUs) {
        for (;;) {
            if (group.isEmpty() && !exhausted) {
                // Within a GOP, B frames may arrive in decode order rather than presentation order.
                do {
                    stop.check();
                    long pts = extractor.getSampleTime();
                    if (pts == -1) { exhausted = true; break; }
                    group.add(pts);
                    exhausted = !extractor.advance();
                } while (!exhausted && (extractor.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) == 0);
            }
            if (group.isEmpty() || group.peek() > timeUs) return displayed;
            displayed = group.remove();
        }
    }

    @Override public void close() { extractor.release(); }
}
