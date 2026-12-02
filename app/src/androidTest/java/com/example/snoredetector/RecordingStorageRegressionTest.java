package com.example.snoredetector;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.database.DatabaseErrorHandler;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
import android.os.Environment;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.example.snoredetector.model.RecordingTask;
import com.example.snoredetector.model.SnoreRecording;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;

@RunWith(AndroidJUnit4.class)
public class RecordingStorageRegressionTest {
    private static final long LEGACY_START = 1_600_000_000_000L;
    private final Context target = InstrumentationRegistry.getInstrumentation().getTargetContext();
    @Rule public final TemporaryFolder storage = new TemporaryFolder(target.getCacheDir());

    private RecordingTestContext context;
    private TaskManager manager;

    @Before public void setUp() {
        context = new RecordingTestContext(target, storage.getRoot());
    }

    @After public void closeManager() {
        if (manager != null) {
            manager.close();
            manager = null;
        }
    }

    private void reopen() {
        closeManager();
        manager = new TaskManager(context);
    }

    @Test public void importsV8HistoryOnceAndCountsOnlyPlayableFiles() throws Exception {
        File good = legacyFile(7, 41, "Snoring", ".wav");
        byte[] audio = wav(16000, samples(32000), 32000);
        write(good, audio);
        File corrupt = legacyFile(7, 42, "Cough", ".wav");
        write(corrupt, wav(16000, samples(64), 32000));
        File missing = legacyFile(7, 43, "Breathing", ".wav");

        JSONArray records = new JSONArray()
                .put(oldClip(7, 41, good, "Snoring", LEGACY_START + 1000, LEGACY_START + 2000))
                .put(oldClip(7, 42, corrupt, "Cough", LEGACY_START + 300, LEGACY_START + 500))
                .put(oldClip(7, 43, missing, "Breathing", LEGACY_START + 600, LEGACY_START + 700));
        JSONObject index = new JSONObject().put("currentTaskId", 30).put("currentRecordingId", 80)
                .put("tasks", new JSONArray()
                        .put(oldTask(3, false, LEGACY_START - 9000, new JSONArray())
                                .put("end", LEGACY_START - 6000))
                        .put(oldTask(7, true, LEGACY_START, records)));
        writeLegacyIndex(index);
        reopen();

        assertEquals(2, manager.getAllTasks().size());
        assertEquals(7, manager.getLatestTask().getTaskId());
        RecordingTask interrupted = manager.getTask(7);
        assertEquals("interrupted", interrupted.getEndReason());
        assertFalse(interrupted.isActive());
        assertEquals(LEGACY_START + 2000, interrupted.getEndTime().getTime());
        assertEquals(1, interrupted.getRecordingCount());
        assertEquals(1, manager.getTotalRecordingCount());
        assertEquals(0, manager.getActiveTaskCount());
        List<SnoreRecording> recordings = manager.getRecordingsForTask(7);
        assertEquals(1, recordings.size());
        SnoreRecording saved = recordings.get(0);
        assertEquals(41, saved.getRecordingId());
        assertEquals(7, saved.getTaskId());
        assertEquals(LEGACY_START + 1000, saved.getStartTime().getTime());
        assertEquals(LEGACY_START + 2000, saved.getEndTime().getTime());
        assertEquals("Snoring", saved.getSoundLabel());
        assertEquals(123.5, saved.getPeakVolume(), 0.0);
        assertEquals(good.getCanonicalFile(), new File(saved.getFilePath()).getCanonicalFile());
        assertEquals(audio.length, saved.getFileSize());
        assertArrayEquals(audio, read(good));
        RecordingTask completed = manager.getTask(3);
        assertEquals("completed", completed.getEndReason());
        assertEquals(LEGACY_START - 6000, completed.getEndTime().getTime());

        assertTrue(manager.deleteTask(3));
        writeLegacyIndex(index);
        reopen();
        assertNull(manager.getTask(3));
        assertEquals(1, manager.getAllTasks().size());
        assertEquals(1, manager.getRecordingsForTask(7).size());
        RecordingTask next = manager.createNewTask();
        assertTrue(next.getTaskId() > 30);
        SnoreRecording nextClip = manager.reserveRecording(next.getTaskId(), "Speech", 16000,
                next.getStartTime().getTime());
        assertTrue(nextClip.getRecordingId() > 80);
    }

    @Test public void findsConvertedLegacyWavWhenIndexStillPointsToPcm() throws Exception {
        File pcm = legacyFile(4, 16, "Cough", ".pcm");
        File converted = legacyFile(4, 16, "Cough", ".wav");
        byte[] data = samples(200);
        write(pcm, data);
        write(converted, wav(44100, data, data.length));
        JSONObject recording = oldClip(4, 16, pcm, "Cough", LEGACY_START, LEGACY_START + 20);
        writeLegacyIndex(new JSONObject().put("currentTaskId", 4).put("currentRecordingId", 16)
                .put("tasks", new JSONArray().put(oldTask(4, true, LEGACY_START,
                        new JSONArray().put(recording)))));
        reopen();

        List<SnoreRecording> recordings = manager.getRecordingsForTask(4);
        assertEquals(1, recordings.size());
        assertEquals(converted.getCanonicalFile(),
                new File(recordings.get(0).getFilePath()).getCanonicalFile());
        assertArrayEquals(wav(44100, data, data.length), read(converted));
        assertTrue(manager.deleteTask(4));
        assertFalse(converted.exists());
        assertFalse(pcm.exists());
    }

    @Test public void commitsCompletedClipOnceAndProtectsActiveTaskFromDeletion() throws Exception {
        reopen();
        RecordingTask task = manager.createNewTask();
        int taskId = task.getTaskId();
        long started = task.getStartTime().getTime();
        assertEquals("active", manager.getLatestTask().getEndReason());
        assertNull(task.getEndTime());
        SnoreRecording clip = manager.reserveRecording(taskId, "Cough", 16000, started);
        File wavFile = new File(clip.getFilePath());
        File partial = new File(wavFile.getPath() + ".part");
        byte[] data = samples(16000);
        write(partial, wav(16000, data, 0));

        assertFalse(manager.deleteTask(taskId));
        assertTrue(partial.isFile());
        assertEquals(1, manager.getActiveTaskCount());
        assertEquals(0, manager.getTask(taskId).getRecordingCount());
        assertTrue(manager.getRecordingsForTask(taskId).isEmpty());
        assertTrue(manager.completeRecording(clip, 75.0));
        assertTrue(manager.completeRecording(clip, 75.0));
        assertFalse(manager.deleteTask(taskId));
        assertArrayEquals(wav(16000, data, data.length), read(wavFile));
        assertFalse(partial.exists());
        assertEquals(1, manager.getTask(taskId).getRecordingCount());
        SnoreRecording saved = manager.getRecordingsForTask(taskId).get(0);
        assertEquals(started + 500, saved.getEndTime().getTime());
        assertEquals(75.0, saved.getPeakVolume(), 0.0);

        manager.finishTask(taskId);
        manager.finishTask(taskId);
        reopen();
        assertEquals("completed", manager.getTask(taskId).getEndReason());
        assertNotNull(manager.getTask(taskId).getEndTime());
        assertEquals(0, manager.getActiveTaskCount());
        assertEquals(1, manager.getTask(taskId).getRecordingCount());
        assertTrue(manager.deleteTask(taskId));
        assertNull(manager.getLatestTask());
        assertFalse(wavFile.exists());
    }

    @Test public void reopensPendingClipsBeforeAndAfterRenameAndExcludesDamagedFile() throws Exception {
        reopen();
        RecordingTask task = manager.createNewTask();
        int taskId = task.getTaskId();
        long started = task.getStartTime().getTime();
        SnoreRecording duringWrite = manager.reserveRecording(taskId, "Snoring", 48000, started);
        SnoreRecording afterRename = manager.reserveRecording(taskId, "Cough", 16000, started + 2000);
        SnoreRecording damaged = manager.reserveRecording(taskId, "Other", 16000, started + 3100);
        SnoreRecording wrongRate = manager.reserveRecording(taskId, "Speech", 48000, started + 3200);
        byte[] first = samples(96000);
        byte[] second = samples(32000);
        File finalFirst = new File(duringWrite.getFilePath());
        File partial = new File(finalFirst.getPath() + ".part");
        File finalSecond = new File(afterRename.getFilePath());
        write(partial, wav(48000, first, 0));
        write(finalSecond, wav(16000, second, second.length));
        write(new File(damaged.getFilePath()), wav(16000, samples(14), 16000));
        write(new File(wrongRate.getFilePath()), wav(16000, second, second.length));
        assertEquals(0, manager.getTotalRecordingCount());

        reopen();
        RecordingTask recovered = manager.getTask(taskId);
        assertEquals("interrupted", recovered.getEndReason());
        assertEquals(started + 3000, recovered.getEndTime().getTime());
        assertEquals(0, manager.getActiveTaskCount());
        assertEquals(2, recovered.getRecordingCount());
        assertEquals(2, manager.getRecordingsForTask(taskId).size());
        assertArrayEquals(wav(48000, first, first.length), read(finalFirst));
        assertFalse(partial.exists());
        assertArrayEquals(wav(16000, second, second.length), read(finalSecond));

        reopen();
        assertEquals(1, manager.getAllTasks().size());
        assertEquals(2, manager.getTotalRecordingCount());
        assertEquals(started + 3000, manager.getTask(taskId).getEndTime().getTime());
    }

    @Test public void startsOneSessionAfterAnEarlierStopCouldNotCommit() {
        reopen();
        RecordingTask first = manager.createNewTask();
        long sampled = first.getStartTime().getTime() + 600;
        manager.checkpoint(first.getTaskId(), sampled);
        // Fail one completed-state write on the sandbox database without filling the device's storage.
        try (SQLiteDatabase fault = context.openOrCreateDatabase("live_recordings.db", Context.MODE_PRIVATE, null)) {
            fault.execSQL("CREATE TRIGGER fail_stop BEFORE UPDATE OF state ON sessions WHEN NEW.state='completed' "
                    + "BEGIN SELECT RAISE(ABORT,'test stop write failed'); END");
            try {
                manager.finishTask(first.getTaskId());
                fail("Expected the stop write to fail");
            } catch (SQLiteException expected) {
                assertEquals("active", manager.getTask(first.getTaskId()).getEndReason());
            } finally {
                fault.execSQL("DROP TRIGGER fail_stop");
            }
        }
        RecordingTask next = manager.createNewTask();
        assertEquals(1, manager.getActiveTaskCount());
        assertEquals("active", next.getEndReason());
        RecordingTask previous = manager.getTask(first.getTaskId());
        assertEquals("interrupted", previous.getEndReason());
        assertEquals(sampled, previous.getEndTime().getTime());
        manager.finishTask(next.getTaskId());
        assertEquals(0, manager.getActiveTaskCount());
    }

    @Test public void keepsPendingClipWhenItsVolumeIsTemporarilyUnavailable() throws Exception {
        reopen();
        RecordingTask task = manager.createNewTask();
        int id = task.getTaskId();
        long started = task.getStartTime().getTime();
        SnoreRecording clip = manager.reserveRecording(id, "Snoring", 16000, started);
        byte[] data = samples(32000);
        File file = new File(clip.getFilePath());
        write(new File(file.getPath() + ".part"), wav(16000, data, 0));
        manager.checkpoint(id, started + 250);
        closeManager();

        File volume = context.getExternalFilesDir(null);
        File offline = new File(storage.getRoot(), "temporarily-offline");
        assertTrue(volume.renameTo(offline));
        context.externalAvailable = false;
        reopen();
        assertEquals("interrupted", manager.getTask(id).getEndReason());
        assertEquals(started + 250, manager.getTask(id).getEndTime().getTime());
        assertEquals(0, manager.getTotalRecordingCount());
        closeManager();

        assertTrue(offline.renameTo(volume));
        context.externalAvailable = true;
        reopen();
        assertEquals(1, manager.getTask(id).getRecordingCount());
        assertEquals(started + 1000, manager.getTask(id).getEndTime().getTime());
        assertEquals("interrupted", manager.getTask(id).getEndReason());
        assertArrayEquals(wav(16000, data, data.length), read(file));
    }

    @Test public void deletesInternalFallbackWavWhenExternalStorageReturns() throws Exception {
        context.externalAvailable = false;
        reopen();
        RecordingTask task = manager.createNewTask();
        int id = task.getTaskId();
        SnoreRecording clip = manager.reserveRecording(id, "Snoring", 16000,
                task.getStartTime().getTime());
        File file = new File(clip.getFilePath());
        assertTrue(file.getCanonicalPath().startsWith(context.getFilesDir().getCanonicalPath() + File.separator));
        byte[] pcm = samples(128);
        write(new File(file.getPath() + ".part"), wav(16000, pcm, 0));
        assertTrue(manager.completeRecording(clip, 1.0));
        manager.finishTask(id);

        context.externalAvailable = true;
        reopen();
        assertTrue(file.exists());
        assertTrue(manager.deleteTask(id));
        assertFalse(file.exists());
    }

    @Test public void finishesOfflineTaskDeletionWhenVolumeReturnsAndLeavesOtherTaskIntact() throws Exception {
        reopen();
        RecordingTask removed = manager.createNewTask();
        File removedWav = saveClip(removed, samples(256));
        manager.finishTask(removed.getTaskId());
        RecordingTask kept = manager.createNewTask();
        byte[] other = samples(512);
        File keptWav = saveClip(kept, other);
        manager.finishTask(kept.getTaskId());
        closeManager();

        File volume = context.getExternalFilesDir(null);
        File offline = new File(storage.getRoot(), "offline-during-deletion");
        assertTrue(volume.renameTo(offline));
        context.externalAvailable = false;
        reopen();
        assertTrue(manager.deleteTask(removed.getTaskId()));
        assertNull(manager.getTask(removed.getTaskId()));
        assertTrue(manager.getRecordingsForTask(removed.getTaskId()).isEmpty());
        assertEquals(1, manager.getAllTasks().size());
        assertEquals(kept.getTaskId(), manager.getLatestTask().getTaskId());
        closeManager();

        assertTrue(offline.renameTo(volume));
        context.externalAvailable = true;
        assertTrue(removedWav.isFile());
        reopen();
        assertFalse(removedWav.exists());
        assertArrayEquals(wav(16000, other, other.length), read(keptWav));
        reopen();
        assertEquals(1, manager.getAllTasks().size());
        assertEquals(1, manager.getTask(kept.getTaskId()).getRecordingCount());
        assertNull(manager.getTask(removed.getTaskId()));
        assertArrayEquals(wav(16000, other, other.length), read(keptWav));
    }

    private File saveClip(RecordingTask task, byte[] data) throws IOException {
        SnoreRecording clip = manager.reserveRecording(task.getTaskId(), "Snoring", 16000,
                task.getStartTime().getTime());
        File file = new File(clip.getFilePath());
        write(new File(file.getPath() + ".part"), wav(16000, data, 0));
        assertTrue(manager.completeRecording(clip, 1.0));
        return file;
    }

    @Test public void delayedBootBroadcastCanRecoverReminderAfterProcessWasClosed() throws Exception {
        reopen();
        int interrupted = manager.createNewTask().getTaskId();
        int currentBoot = android.provider.Settings.Global.getInt(context.getContentResolver(), "boot_count", 15);
        int previousBoot = currentBoot == 0 ? 1 : currentBoot - 1;
        // Reproduce a receiver killed after repairing the active session but before posting the reminder.
        try (SQLiteDatabase fixture = context.openOrCreateDatabase("live_recordings.db", Context.MODE_PRIVATE, null)) {
            fixture.execSQL("UPDATE sessions SET boot=? WHERE id=?", new Object[]{previousBoot, interrupted});
        }
        reopen();
        reopen();
        assertEquals(interrupted, manager.restartReminderCandidate(currentBoot, false));
        manager.acknowledgeRestart(interrupted);
        assertEquals(0, manager.restartReminderCandidate(currentBoot, true));
        assertEquals(0, manager.getActiveTaskCount());
    }

    @Test public void sameBootHistoryOnlyRecoveryDoesNotNotifyOnNextBoot() {
        int currentBoot = android.provider.Settings.Global.getInt(context.getContentResolver(), "boot_count", -1);
        org.junit.Assume.assumeTrue(android.os.Build.VERSION.SDK_INT >= 24 && currentBoot >= 0);
        reopen();
        manager.createNewTask();
        // A history/detail screen can cold-open storage without first opening the monitoring screen.
        reopen();
        assertEquals(0, manager.restartReminderCandidate(currentBoot + 1, true));
    }

    private File legacyFile(int taskId, int clipId, String label, String suffix) {
        File music = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC);
        return new File(music, "SoundRecordings/task_" + taskId + "/sound_" + label + "_"
                + clipId + "_2020-09-13_12-26-40" + suffix);
    }

    private void writeLegacyIndex(JSONObject index) throws IOException {
        write(new File(context.getFilesDir(), "tasks_metadata.json"),
                index.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static JSONObject oldTask(int id, boolean active, long start, JSONArray clips) throws JSONException {
        return new JSONObject().put("id", id).put("start", start).put("active", active).put("recordings", clips);
    }

    private static JSONObject oldClip(int task, int id, File file, String label, long start, long end)
            throws JSONException {
        return new JSONObject().put("id", id).put("tid", task).put("start", start).put("end", end)
                .put("path", file.getPath()).put("size", file.length()).put("vol", 123.5).put("label", label);
    }

    private static byte[] samples(int bytes) {
        byte[] data = new byte[bytes];
        for (int i = 0; i < data.length; i++) data[i] = (byte) (i % 127);
        return data;
    }

    // Build the v8 mono PCM WAV independently of the new capture writer. A .part header initially declares zero data.
    private static byte[] wav(int rate, byte[] data, int declaredSize) {
        return ByteBuffer.allocate(44 + data.length).order(ByteOrder.LITTLE_ENDIAN)
                .put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + declaredSize)
                .put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16)
                .putShort((short) 1).putShort((short) 1).putInt(rate).putInt(rate * 2)
                .putShort((short) 2).putShort((short) 16)
                .put("data".getBytes(StandardCharsets.US_ASCII)).putInt(declaredSize).put(data).array();
    }

    private static void write(File file, byte[] bytes) throws IOException {
        File directory = file.getParentFile();
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Cannot create " + directory);
        try (FileOutputStream out = new FileOutputStream(file)) { out.write(bytes); }
    }

    private static byte[] read(File file) throws IOException {
        byte[] result = new byte[(int) file.length()];
        try (DataInputStream in = new DataInputStream(new FileInputStream(file))) { in.readFully(result); }
        return result;
    }

    private static final class RecordingTestContext extends ContextWrapper {
        private final File root;
        private boolean externalAvailable = true;

        RecordingTestContext(Context base, File root) {
            super(base);
            this.root = root;
        }

        private File directory(String child) {
            File dir = new File(root, child);
            if (!dir.isDirectory() && !dir.mkdirs()) throw new AssertionError("Cannot create " + dir);
            return dir;
        }

        @Override public Context getApplicationContext() { return this; }
        @Override public File getFilesDir() { return directory("files"); }
        @Override public File getExternalFilesDir(String type) {
            if (!externalAvailable) return null;
            return directory(type == null ? "external" : "external/" + type);
        }
        @Override public File[] getExternalFilesDirs(String type) { return new File[]{getExternalFilesDir(type)}; }
        @Override public File getDatabasePath(String name) { return new File(directory("databases"), name); }
        @Override public SharedPreferences getSharedPreferences(String name, int mode) {
            return super.getSharedPreferences(root.getName() + "_" + name, mode);
        }

        // Older SQLiteOpenHelper versions open through Context rather than the path-based API.
        @Override public SQLiteDatabase openOrCreateDatabase(String name, int mode, SQLiteDatabase.CursorFactory factory) {
            return openOrCreateDatabase(name, mode, factory, null);
        }
        @Override public SQLiteDatabase openOrCreateDatabase(String name, int mode, SQLiteDatabase.CursorFactory factory,
                                                            DatabaseErrorHandler handler) {
            return SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name).getPath(), factory, handler);
        }
    }
}
