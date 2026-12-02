package com.example.snoredetector;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.SystemClock;
import android.widget.VideoView;
import androidx.appcompat.app.AlertDialog;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.example.snoredetector.model.VideoDetectionResult;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class VideoHistoryPlaybackTest {
    @Test public void playOriginalUsesReportAAfterBWasAnalyzedAndReturnsToA() throws Exception {
        Context ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File source = File.createTempFile("report-a",".mp4",ctx.getCacheDir());
        try (InputStream in = InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("no-track.mp4");
             FileOutputStream out = new FileOutputStream(source)) {
            byte[] bytes = new byte[8192]; int length;
            while ((length = in.read(bytes)) != -1) out.write(bytes,0,length);
        }
        MediaJobs.Job a = report(ctx,Uri.fromFile(source),"视频 A");
        // The newer result's original was moved. Only opening A's own URI can play nine seconds.
        MediaJobs.Job b = report(ctx,Uri.fromFile(new File(ctx.getCacheDir(),UUID.randomUUID()+".mp4")),"视频 B");
        try (ActivityScenario<HistoryActivity> ui = ActivityScenario.launch(
                new Intent(ctx,HistoryActivity.class).putExtra("source","video").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) {
            ui.onActivity(history -> {
                MediaJobs.openVideoResult(history,a.id);
                history.getSupportFragmentManager().executePendingTransactions();
                VideoResultFragment result = result(history);
                assertTrue(result.requireDialog().findViewById(R.id.video_play_button).performClick());
                result.getChildFragmentManager().executePendingTransactions();
            });
            AtomicBoolean played = new AtomicBoolean();
            long deadline = SystemClock.elapsedRealtime() + 30000;
            while (!played.get() && SystemClock.elapsedRealtime() < deadline) {
                ui.onActivity(history -> {
                    VideoPlaybackFragment player = player(result(history));
                    VideoView video = player.requireDialog().findViewById(R.id.result_video_player);
                    played.set(video.getDuration() >= 8500 && video.getCurrentPosition() > 0);
                });
                if (!played.get()) Thread.sleep(100);
            }
            assertTrue("the older report's playable video must advance",played.get());
            ui.onActivity(history -> {
                VideoResultFragment result = result(history);
                ((AlertDialog)player(result).requireDialog()).getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            ui.onActivity(history -> {
                VideoResultFragment result = result(history);
                assertNull(player(result));
                android.widget.TextView summary = result.requireDialog().findViewById(R.id.summary_text);
                assertTrue(summary.getText().toString().contains("视频 A"));
            });
        } finally {
            MediaJobs.deleteVideo(ctx,a.id);
            MediaJobs.deleteVideo(ctx,b.id);
            source.delete();
        }
    }

    private static VideoResultFragment result(HistoryActivity history) {
        return (VideoResultFragment) history.getSupportFragmentManager().findFragmentByTag("video-result");
    }
    private static VideoPlaybackFragment player(VideoResultFragment result) {
        return (VideoPlaybackFragment)result.getChildFragmentManager().findFragmentByTag("original-video");
    }
    private MediaJobs.Job report(Context ctx, Uri source, String name) throws Exception {
        MediaJobs.Job job = MediaJobs.create(ctx,"fixture-"+UUID.randomUUID(),source,name);
        String runner = UUID.randomUUID().toString();
        assertTrue(MediaJobs.begin(ctx,job,runner));
        VideoDetectionResult result = new VideoDetectionResult(source.toString(),name);
        MediaJobs.finishVideo(ctx,job,runner,VideoResultArchive.summary(result,new HashMap<>()));
        MediaJobs.db(ctx).execSQL("UPDATE media_jobs SET kind='video' WHERE id=?",new Object[]{job.id});
        return MediaJobs.find(ctx,job.id);
    }
}
