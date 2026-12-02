package com.example.snoredetector;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.os.Environment;
import android.util.Log;

import com.example.snoredetector.model.RecordingTask;
import com.example.snoredetector.model.SnoreRecording;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

public final class TaskManager {
    private static TaskManager instance;
    private final Context context;
    private final SQLiteDatabase db;
    private volatile long clipRevision;
    private int interruptedOnOpen;

    private int bootCount() {
        if (android.os.Build.VERSION.SDK_INT < 24) return -1;
        return android.provider.Settings.Global.getInt(context.getContentResolver(), android.provider.Settings.Global.BOOT_COUNT, -1);
    }

    synchronized int restartReminderCandidate(int boot, boolean receivedBoot) {
        try (Cursor c = db.rawQuery("SELECT id,state,boot FROM sessions WHERE state!='deleting' ORDER BY id DESC LIMIT 1", null)) {
            if (!c.moveToFirst() || !"interrupted".equals(c.getString(1)) || c.isNull(2)) return 0;
            int id = c.getInt(0), previous = c.getInt(2);
            if (boot >= 0 && previous >= 0) {
                if (boot != previous) return id;
                // The same boot already recovered a stopped process. A later boot is unrelated.
                acknowledgeRestart(id);
            } else if (receivedBoot && interruptedOnOpen == id) return id;
            return 0;
        }
    }

    synchronized void acknowledgeRestart(int sessionId) {
        db.execSQL("UPDATE sessions SET boot=NULL WHERE id=? AND state='interrupted'", new Object[]{sessionId});
    }

    synchronized void remindAfterRestart(boolean receivedBoot) {
        int id = restartReminderCandidate(bootCount(), receivedBoot);
        if (id == 0) return;
        try {
            new NotificationHelper(context).remindAfterRestart(id);
        } catch (RuntimeException error) {
            Log.w("TaskManager", "重启提醒暂未送达", error);
            return;
        }
        acknowledgeRestart(id);
    }

    long clipRevision() { return clipRevision; }

    public static synchronized TaskManager getInstance(Context context) {
        if (instance == null) instance = new TaskManager(context.getApplicationContext());
        return instance;
    }

    TaskManager(Context context) {
        this.context = context;
        db = new RecordingDatabase(context).getWritableDatabase();
        recoverAfterProcessExit();
    }

    synchronized void close() { db.close(); }

    private void recoverAfterProcessExit() {
        finishDeletions();
        try (Cursor c = db.rawQuery("SELECT id,session,started,label,path,rate FROM clips WHERE state='pending'", null)) {
            while (c.moveToNext()) {
                File file = new File(c.getString(4));
                try {
                    if (WaveClip.recover(file, c.getInt(5))) {
                        publishClip(c.getInt(0), c.getInt(1), c.getLong(2), c.getString(3), file, c.getInt(5), 0);
                    } else if (file.getParentFile() != null && file.getParentFile().canRead() && !file.exists() && WaveClip.partial(file).length() <= 44) {
                        db.delete("clips", "id=?", id(c.getInt(0)));
                        removeFile(WaveClip.partial(file));
                    }
                } catch (IOException e) {
                    Log.w("TaskManager", "保留未完成片段，稍后重试", e);
                }
            }
        }
        try (Cursor c = db.rawQuery("SELECT id,path FROM clips WHERE state='unavailable'", null)) {
            while (c.moveToNext()) {
                File file = new File(c.getString(1));
                if (file.getName().endsWith(".pcm")) {
                    file = new File(file.getParentFile(), file.getName().substring(0, file.getName().length() - 4) + ".wav");
                }
                if (WaveClip.isPlayable(file)) db.execSQL("UPDATE clips SET state='saved',size=?,path=? WHERE id=?",
                        new Object[]{file.length(), file.getPath(), c.getInt(0)});
            }
        }
        interruptedOnOpen = (int) DatabaseUtils.longForQuery(db,
                "SELECT COALESCE(MAX(id),0) FROM sessions WHERE state='active'", null);
        int boot = bootCount();
        db.execSQL("UPDATE sessions SET state='interrupted', ended=sampled, detail='采集进程已结束', " +
                "boot=CASE WHEN boot=? AND ?>=0 THEN NULL ELSE boot END WHERE state='active'", new Object[]{boot, boot});
    }

    public synchronized RecordingTask createNewTask() {
        long now = System.currentTimeMillis();
        ContentValues v = new ContentValues();
        v.put("started", now); v.put("sampled", now); v.put("state", "active"); v.put("boot", bootCount());
        db.beginTransaction();
        try {
            // A previous stop may have failed to commit (e.g. storage full). The service owns the sole capture slot.
            db.execSQL("UPDATE sessions SET state='interrupted',ended=sampled,boot=NULL,detail='上次保存被中断' WHERE state='active'");
            int id = (int) db.insertOrThrow("sessions", null, v);
            db.setTransactionSuccessful();
            return getTask(id);
        } finally { db.endTransaction(); }
    }

    synchronized void checkpoint(int taskId, long sampled) {
        db.execSQL("UPDATE sessions SET sampled=MAX(sampled,?) WHERE id=? AND state='active'", new Object[]{sampled, taskId});
    }

    public synchronized void finishTask(int taskId) { finishTask(taskId, false, "", System.currentTimeMillis()); }

    synchronized void finishTask(int taskId, boolean interrupted, String detail, long sampled) {
        db.execSQL("UPDATE sessions SET sampled=MAX(sampled,?),ended=MAX(sampled,?),state=?,detail=?,boot=NULL WHERE id=? AND state='active'",
                new Object[]{sampled, sampled, interrupted ? "interrupted" : "completed", detail, taskId});
    }

    public synchronized SnoreRecording reserveRecording(int taskId, String label, int rate, long started) throws IOException {
        if (rate <= 0 || !active(taskId)) throw new IOException("监测已结束");
        File dir = new File(recordingsDir(), "task_" + taskId);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("无法创建录音目录");
        db.beginTransaction();
        try {
            ContentValues v = new ContentValues();
            v.put("session", taskId); v.put("started", started); v.put("label", label);
            v.put("rate", rate); v.put("state", "pending"); v.put("path", "");
            int clipId = (int) db.insertOrThrow("clips", null, v);
            File wav = new File(dir, "clip_" + clipId + ".wav");
            v.clear(); v.put("path", wav.getPath()); db.update("clips", v, "id=?", id(clipId));
            SnoreRecording clip = new SnoreRecording(clipId, taskId);
            clip.setFilePath(wav.getPath()); clip.setStartTime(new Date(started)); clip.setSoundLabel(label);
            db.setTransactionSuccessful();
            return clip;
        } finally { db.endTransaction(); }
    }

    public synchronized boolean completeRecording(SnoreRecording clip, double peak) throws IOException {
        try (Cursor c = db.rawQuery("SELECT rate,state FROM clips WHERE id=?", id(clip.getRecordingId()))) {
            if (!c.moveToFirst()) return false;
            if ("saved".equals(c.getString(1))) return true;
            if (!"pending".equals(c.getString(1))) return false;
            int rate = c.getInt(0);
            File file = new File(clip.getFilePath());
            if (!WaveClip.recover(file, rate)) return false;
            publishClip(clip.getRecordingId(), clip.getTaskId(), clip.getStartTime().getTime(), clip.getSoundLabel(), file, rate, peak);
            clipRevision++;
            return true;
        }
    }

    private void publishClip(int clipId, int taskId, long started, String label, File file, int rate, double peak) {
        long end = started + (file.length() - 44) * 1000L / (2L * rate);
        ContentValues v = new ContentValues();
        v.put("ended", end); v.put("label", label); v.put("size", file.length()); v.put("peak", peak); v.put("state", "saved");
        db.beginTransaction();
        try {
            db.update("clips", v, "id=? AND state='pending'", id(clipId));
            db.execSQL("UPDATE sessions SET sampled=MAX(sampled,?), " +
                    "ended=CASE WHEN state='interrupted' THEN MAX(COALESCE(ended,sampled),?) ELSE ended END WHERE id=?",
                    new Object[]{end, end, taskId});
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    private File recordingsDir() {
        File music = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC);
        return new File(music != null ? music : context.getFilesDir(), "SoundRecordings");
    }

    private static String[] id(int id) { return new String[]{String.valueOf(id)}; }

    private boolean active(int taskId) {
        return DatabaseUtils.longForQuery(db, "SELECT COUNT(*) FROM sessions WHERE id=? AND state='active'", id(taskId)) != 0;
    }

    public synchronized int getActiveTaskCount() {
        return (int) DatabaseUtils.longForQuery(db, "SELECT COUNT(*) FROM sessions WHERE state='active'", null);
    }

    public synchronized int getTotalRecordingCount() {
        return (int) DatabaseUtils.longForQuery(db, "SELECT COUNT(*) FROM clips WHERE state='saved'", null);
    }

    synchronized int savedCount(int taskId) {
        return (int) DatabaseUtils.longForQuery(db, "SELECT COUNT(*) FROM clips WHERE state='saved' AND session=?", id(taskId));
    }

    public synchronized List<SnoreRecording> getRecordingsForTask(int taskId) {
        List<SnoreRecording> out = new ArrayList<>();
        try (Cursor c = db.rawQuery("SELECT id,started,ended,label,path,size,peak FROM clips WHERE session=? AND state='saved' ORDER BY started", id(taskId))) {
            while (c.moveToNext()) {
                SnoreRecording r = new SnoreRecording(c.getInt(0), taskId);
                r.setStartTime(new Date(c.getLong(1))); r.setEndTime(new Date(c.getLong(2))); r.setSoundLabel(c.getString(3));
                r.setFilePath(c.getString(4)); r.setFileSize(c.getLong(5)); r.setPeakVolume(c.getDouble(6));
                out.add(r);
            }
        }
        return out;
    }

    private RecordingTask readTask(Cursor c, boolean includeClips) {
        RecordingTask t = new RecordingTask(c.getInt(0));
        t.setStartTime(new Date(c.getLong(1))); t.setLastSampleAt(c.getLong(2));
        if (!c.isNull(3)) t.setEndTime(new Date(c.getLong(3)));
        t.setEndReason(c.getString(4)); t.setActive("active".equals(t.getEndReason())); t.setDetail(c.getString(5));
        if (includeClips) {
            for (SnoreRecording r : getRecordingsForTask(t.getTaskId())) t.addRecording(r);
        } else t.setSummaryRecordingCount(c.getInt(6));
        return t;
    }

    private static final String SESSIONS = " FROM sessions s WHERE s.state!='deleting'";
    private static final String FIELDS = "SELECT s.id,s.started,s.sampled,s.ended,s.state,s.detail";
    private static final String SUMMARY = FIELDS +
            ",(SELECT COUNT(*) FROM clips c WHERE c.session=s.id AND c.state='saved')" + SESSIONS;

    public synchronized RecordingTask getTask(int taskId) {
        try (Cursor c = db.rawQuery(FIELDS + SESSIONS + " AND s.id=?", id(taskId))) {
            return c.moveToFirst() ? readTask(c, true) : null;
        }
    }

    public synchronized RecordingTask getLatestTask() {
        try (Cursor c = db.rawQuery(FIELDS + SESSIONS + " ORDER BY s.id DESC LIMIT 1", null)) {
            return c.moveToFirst() ? readTask(c, true) : null;
        }
    }

    synchronized RecordingTask latestSummary() {
        try (Cursor c = db.rawQuery(SUMMARY + " ORDER BY s.id DESC LIMIT 1", null)) {
            return c.moveToFirst() ? readTask(c, false) : null;
        }
    }

    public synchronized List<RecordingTask> getAllTasks() { return listTasks(true); }

    synchronized List<RecordingTask> getTaskSummaries() { return listTasks(false); }

    private List<RecordingTask> listTasks(boolean includeClips) {
        List<RecordingTask> out = new ArrayList<>();
        String query = includeClips ? FIELDS + SESSIONS : SUMMARY;
        try (Cursor c = db.rawQuery(query + " ORDER BY s.started DESC,s.id DESC", null)) {
            while (c.moveToNext()) out.add(readTask(c, includeClips));
        }
        return out;
    }

    // Commit logical deletion first so an unavailable volume or process death only delays cleanup.
    public boolean deleteTask(int taskId) {
        ContentValues deleted = new ContentValues();
        deleted.put("state", "deleting");
        db.beginTransaction();
        try {
            if (db.update("sessions", deleted, "id=? AND state!='active'", id(taskId)) == 0) return false;
            db.update("clips", deleted, "session=?", id(taskId));
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
        synchronized (this) { clipRevision++; }
        finishDeletions();
        return true;
    }

    public boolean deleteRecording(int taskId, int recordingId) {
        ContentValues deleted = new ContentValues();
        deleted.put("state", "deleting");
        String[] ids = {String.valueOf(taskId), String.valueOf(recordingId)};
        if (db.update("clips", deleted, "session=? AND id=? AND state='saved'", ids) == 0) return false;
        synchronized (this) { clipRevision++; }
        finishDeletions();
        return true;
    }

    private void finishDeletions() {
        try (Cursor c = db.rawQuery("SELECT c.id,c.path,s.state FROM clips c JOIN sessions s ON s.id=c.session WHERE c.state='deleting'", null)) {
            while (c.moveToNext()) {
                if (deleteAudioFiles(new File(c.getString(1)), "deleting".equals(c.getString(2)))) db.delete("clips", "id=? AND state='deleting'", id(c.getInt(0)));
            }
        }
        db.execSQL("DELETE FROM sessions WHERE state='deleting' AND NOT EXISTS " +
                "(SELECT 1 FROM clips WHERE clips.session=sessions.id)");
    }

    private boolean deleteAudioFiles(File file, boolean removeDirectory) {
        try {
            String path = file.getCanonicalPath();
            List<File> roots = new ArrayList<>();
            roots.add(context.getFilesDir());
            File[] volumes = context.getExternalFilesDirs(Environment.DIRECTORY_MUSIC);
            if (volumes != null) for (File volume : volumes) if (volume != null) roots.add(volume);
            for (File root : roots) {
                File recordings = new File(root, "SoundRecordings");
                if (!path.startsWith(recordings.getCanonicalPath() + File.separator)) continue;
                if (!root.canRead()) return false;
                File dir = file.getParentFile();
                if (dir != null && dir.exists() && !dir.canRead()) return false;
                if (!removeFile(file) || !removeFile(WaveClip.partial(file))) return false;
                String name = file.getName();
                if (name.endsWith(".wav") || name.endsWith(".pcm")) {
                    String other = name.endsWith(".wav") ? ".pcm" : ".wav";
                    if (!removeFile(new File(dir, name.substring(0, name.length() - 4) + other))) return false;
                }
                if (removeDirectory && dir != null && recordings.equals(dir.getParentFile())) {
                    String[] remaining = dir.list();
                    if (remaining != null && remaining.length == 0) removeFile(dir);
                }
                return true;
            }
        } catch (IOException | SecurityException e) {
            Log.w("TaskManager", "录音存储暂时不可用", e);
        }
        return false;
    }

    private static boolean removeFile(File file) { return !file.exists() || file.delete(); }
}
