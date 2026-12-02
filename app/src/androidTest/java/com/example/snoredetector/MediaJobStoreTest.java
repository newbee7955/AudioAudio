package com.example.snoredetector;

import android.content.Context;
import android.net.Uri;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.example.snoredetector.model.SoundEvent;
import java.util.UUID;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class MediaJobStoreTest {
    @Test public void cancellationFencesOldWriterAndRetryCommitsOnlyOneHistoryRow() {
        Context context = ApplicationProvider.getApplicationContext();
        MediaJobs.Job first = MediaJobs.create(context, "test-" + UUID.randomUUID(), Uri.parse("file:///test-fixture.wav"), "fixture.wav");
        String oldRunner = UUID.randomUUID().toString();
        assertTrue(MediaJobs.begin(context, first, oldRunner));
        MediaJobs.cancel(context, first);
        assertFalse(MediaJobs.finishAudio(context, first, oldRunner, 1000));
        MediaJobs.Job retry = MediaJobs.prepareRetry(context, first.id);
        assertEquals(first.id, retry.id);
        assertNotEquals(first.attempt, retry.attempt);
        String runner = UUID.randomUUID().toString();
        assertTrue(MediaJobs.begin(context, retry, runner));
        MediaJobs.audioWindow(context, retry, runner, 1000000, 90,
                new SoundEvent(0, 1000, "Speech", 0.9f));
        assertTrue(MediaJobs.finishAudio(context, retry, runner, 1000));
        assertFalse(MediaJobs.finishAudio(context, retry, runner, 1000));
        MediaJobs.Job completed = MediaJobs.find(context, retry.id);
        assertTrue(completed.audioId > 0);
        ImportedAudioDatabaseHelper helper = ImportedAudioDatabaseHelper.getInstance(context);
        assertEquals(1, helper.getAnalysisById(completed.audioId).getTotalEvents());
        assertTrue(helper.deleteAnalysis(completed.audioId));
        assertNull(helper.getAnalysisById(completed.audioId));
    }

    @Test public void cancelledAIsStillAddressableAfterSubmittingBAndRetriesItsOwnUri() {
        Context context = ApplicationProvider.getApplicationContext();
        String kind = "test-" + UUID.randomUUID();
        MediaJobs.Job a = MediaJobs.create(context,kind,Uri.parse("file:///media-a.wav"),"a.wav");
        MediaJobs.cancel(context,a);
        MediaJobs.Job b = MediaJobs.create(context,kind,Uri.parse("file:///media-b.wav"),"b.wav");
        assertTrue(MediaJobs.begin(context,b,"runner-b"));
        assertEquals(2,MediaJobs.unfinishedJobs(context,kind).size());
        MediaJobs.Job retried = MediaJobs.prepareRetry(context,a.id);
        assertEquals(a.id,retried.id);
        assertEquals(a.uri,retried.uri);
        assertNotEquals(a.attempt,retried.attempt);
        assertFalse(MediaJobs.begin(context,retried,"runner-a"));
        MediaJobs.cancel(context,b);
        assertTrue(MediaJobs.deleteJob(context,b.id));
        assertTrue(MediaJobs.begin(context,retried,"runner-a"));
        MediaJobs.cancel(context,retried);
        assertTrue(MediaJobs.deleteJob(context,a.id));
        assertTrue(MediaJobs.unfinishedJobs(context,kind).isEmpty());
    }

    @Test public void normalRecoveryFinishesDeletionAfterAProcessDiesAtTheTombstone() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        MediaJobs.Job job = MediaJobs.create(context,"video",Uri.parse("file:///deletion-"+UUID.randomUUID()),"video");
        java.io.File directory = MediaJobs.framesDir(context,job);
        assertTrue(directory.mkdirs());
        assertTrue(new java.io.File(directory,"saved-frame.jpg").createNewFile());
        MediaJobs.db(context).execSQL("UPDATE media_jobs SET state='deleting' WHERE id=?",new Object[]{job.id});
        for (MediaJobs.Job item : MediaJobs.unfinishedJobs(context,"video")) assertNotEquals(job.id,item.id);
        for (int attempt=0; attempt<100 && MediaJobs.find(context,job.id)!=null; attempt++) {
            MediaJobs.recover(context);
            Thread.sleep(30);
        }
        assertNull(MediaJobs.find(context,job.id));
        assertFalse(directory.exists());
    }

    @Test public void restartedWorkerResumesCheckpointAndFencesPreviousRunner() {
        Context context = ApplicationProvider.getApplicationContext();
        MediaJobs.Job job = MediaJobs.create(context, "test-" + UUID.randomUUID(), Uri.parse("file:///restart.wav"), "restart.wav");
        assertTrue(MediaJobs.begin(context, job, "runner1"));
        MediaJobs.audioWindow(context, job, "runner1", 1000000, 25, null);
        MediaJobs.Job recovered = MediaJobs.find(context, job.id);
        assertEquals(1000000, recovered.nextUs);
        assertTrue(MediaJobs.begin(context, recovered, "runner2"));
        assertFalse(MediaJobs.finishAudio(context, recovered, "runner1", 1000));
        assertTrue(MediaJobs.finishAudio(context, recovered, "runner2", 1000));
        ImportedAudioDatabaseHelper.getInstance(context).deleteAnalysis(MediaJobs.find(context, job.id).audioId);
    }
}
