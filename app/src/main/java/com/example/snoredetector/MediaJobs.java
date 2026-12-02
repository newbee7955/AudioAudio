package com.example.snoredetector;

import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.provider.OpenableColumns;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;
import com.example.snoredetector.model.SoundEvent;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CancellationException;

/** A media job and its partial results share one transaction at every durable checkpoint. */
public final class MediaJobs {
    public static final String EXTRA_JOB_ID = "media_job_id";
    public static final String VIDEO_JOB_REQUEST = "open-video-analysis";
    public static final class Job {
        public final String id, kind, name, state, detail, resultDir;
        final String attempt, summary;
        public final Uri uri;
        public final int progress;
        public final long updated, nextUs, audioId;

        Job(Cursor c) {
            id = string(c, "id"); kind = string(c, "kind"); name = string(c, "name");
            uri = Uri.parse(string(c, "uri")); attempt = string(c, "attempt");
            state = string(c, "state"); detail = string(c, "detail"); summary = string(c, "summary");
            resultDir = string(c, "result_dir"); progress = (int) number(c, "progress");
            nextUs = number(c, "next_us"); audioId = number(c, "audio_id"); updated = number(c, "updated");
        }
        private static String string(Cursor c, String column) { return c.getString(c.getColumnIndexOrThrow(column)); }
        private static long number(Cursor c, String column) { return c.getLong(c.getColumnIndexOrThrow(column)); }
        public boolean active() { return "queued".equals(state) || "running".equals(state); }
        public boolean done() { return "done".equals(state); }
    }

    private MediaJobs() {}
    private static boolean recovering;
    private static final java.util.concurrent.ExecutorService scheduler =
            java.util.concurrent.Executors.newSingleThreadExecutor();

    /** Reconcile a killed submission on normal app launch, including the DB-to-WorkManager enqueue gap. */
    private static final java.util.concurrent.ExecutorService cleanup =
            java.util.concurrent.Executors.newSingleThreadExecutor();

    public static synchronized void recover(Context context) {
        if (recovering) return;
        recovering = true;
        Context ctx = context.getApplicationContext();
        new Thread(() -> {
            try {
                List<Job> active = new ArrayList<>();
                try (Cursor c = db(ctx).query("media_jobs", null, "state IN ('queued','running','deleting')", null, null, null, null)) {
                    while (c.moveToNext()) active.add(new Job(c));
                }
                for (Job job : active) {
                    if ("deleting".equals(job.state)) { finishDeleting(ctx,job); continue; }
                    WorkInfo info = WorkManager.getInstance(ctx).getWorkInfoById(UUID.fromString(job.attempt)).get();
                    reconcile(ctx,job,info);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                android.util.Log.w("MediaJobs","无法核对后台任务",e);
            } finally {
                synchronized (MediaJobs.class) { recovering = false; }
            }
        },"media-work-recovery").start();
    }

    private static void reconcile(Context ctx, Job job, WorkInfo info) {
        if (!job.active()) return;
        if (info == null) enqueue(ctx,job);
        else if (info.getState().isFinished()) markFailure(ctx,job,null,"后台任务已停止，可重新分析");
    }

    static void createTables(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE media_jobs (id TEXT PRIMARY KEY, kind TEXT NOT NULL, uri TEXT NOT NULL," +
                "name TEXT NOT NULL, attempt TEXT NOT NULL, runner TEXT, state TEXT NOT NULL, detail TEXT NOT NULL," +
                "progress INTEGER DEFAULT 0, next_us INTEGER DEFAULT 0, summary TEXT, result_dir TEXT," +
                "audio_id INTEGER, updated INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX media_kind ON media_jobs(kind,state)");
        db.execSQL("CREATE TABLE media_audio (job_id TEXT NOT NULL,start_ms INTEGER NOT NULL,end_ms INTEGER NOT NULL," +
                "label TEXT NOT NULL,confidence REAL NOT NULL,PRIMARY KEY(job_id,start_ms))");
        db.execSQL("CREATE TABLE media_video (job_id TEXT NOT NULL,time_ms INTEGER NOT NULL,event TEXT NOT NULL,notable INTEGER NOT NULL," +
                "PRIMARY KEY(job_id,time_ms))");
    }

    static SQLiteDatabase db(Context ctx) { return ImportedAudioDatabaseHelper.getInstance(ctx).getWritableDatabase(); }

    public static Job latest(Context ctx, String kind) {
        try (Cursor c = db(ctx).query("media_jobs",null,"kind=? AND state!='deleting'",new String[]{kind},null,null,
                "CASE state WHEN 'running' THEN 0 WHEN 'queued' THEN 1 ELSE 2 END, updated DESC, rowid DESC","1")) {
            return c.moveToFirst() ? new Job(c) : null;
        }
    }
    public static Job find(Context ctx, String id) { return one(db(ctx), "id=?", id); }
    private static Job one(SQLiteDatabase db, String where, String... args) {
        try (Cursor c = db.query("media_jobs", null, where, args, null, null, "rowid DESC", "1")) {
            return c.moveToFirst() ? new Job(c) : null;
        }
    }

    public static List<Job> unfinishedJobs(Context ctx, String kind) {
        List<Job> jobs = new ArrayList<>();
        try (Cursor c = db(ctx).query("media_jobs",null,"kind=? AND state IN ('queued','running','failed','cancelled')",new String[]{kind},null,null,
                "updated DESC,rowid DESC")) {
            while (c.moveToNext()) jobs.add(new Job(c));
        }
        return jobs;
    }

    public static void openJob(Context ctx, String id) {
        Job job = find(ctx,id);
        if (job == null || "deleting".equals(job.state)) return;
        if (job.done()) {
            if ("audio".equals(job.kind)) AudioAnalysisActivity.open(ctx,job.audioId);
            else openVideoResult(ctx,id);
            return;
        }
        Intent target = new Intent(ctx,"video".equals(job.kind) ? MainActivityNew.class : AudioImportActivity.class);
        target.putExtra("source",job.kind).putExtra(EXTRA_JOB_ID,job.id);
        // Keep the history screen on the back stack when returning from this specific job.
        ctx.startActivity(target);
    }

    public static List<Job> completedVideos(Context ctx) {
        List<Job> result = new ArrayList<>();
        try (Cursor c = db(ctx).query("media_jobs", null, "kind='video' AND state='done'", null, null, null, "updated DESC")) {
            while (c.moveToNext()) result.add(new Job(c));
        }
        return result;
    }

    static Intent picker(boolean video) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        if (video) return intent.setType("video/*");
        return intent.setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"audio/*", "video/*"});
    }

    static String name(Context ctx, Uri uri) {
        try (Cursor c = ctx.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) return c.getString(0);
        } catch (RuntimeException ignored) {}
        return uri.getLastPathSegment() == null ? "媒体文件" : uri.getLastPathSegment();
    }

    static synchronized Job submit(Context ctx, String kind, Uri uri, String name) {
        ctx.getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Job job = create(ctx, kind, uri, name);
        if (!uri.equals(job.uri)) releaseIfUnused(ctx,uri);
        enqueue(ctx, job);
        return job;
    }

    static Job create(Context ctx, String kind, Uri uri, String name) {
        SQLiteDatabase db = db(ctx);
        db.beginTransaction();
        try {
            Job existing = one(db, "kind=? AND uri=? AND state IN ('queued','running')", kind,uri.toString());
            if (existing != null) return existing;
            String id = UUID.randomUUID().toString();
            ContentValues v = new ContentValues();
            v.put("id", id); v.put("kind", kind); v.put("uri", uri.toString()); v.put("name", name);
            v.put("state", "queued"); v.put("detail", "已加入后台队列");
            v.put("attempt", UUID.randomUUID().toString()); v.put("updated", System.currentTimeMillis());
            db.insertOrThrow("media_jobs", null, v);
            db.setTransactionSuccessful();
            return one(db, "id=?", id);
        } finally { db.endTransaction(); }
    }

    private static void enqueue(Context context, Job submitted) {
        if (!submitted.active()) return;
        Context ctx = context.getApplicationContext();
        // Database insertion may be recovered by both the launcher and a restored page. Check and
        // append serially, waiting for WorkManager's commit before accepting a second scheduling call.
        scheduler.execute(() -> {
            try {
                Job job = find(ctx,submitted.id);
                if (job == null || !job.active() || !submitted.attempt.equals(job.attempt)) return;
                UUID requestId = UUID.fromString(job.attempt);
                WorkManager manager = WorkManager.getInstance(ctx);
                if (manager.getWorkInfoById(requestId).get() != null) return;
                OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(MediaAnalysisWorker.class)
                        .setId(requestId).setInputData(new Data.Builder().putString("job",job.id).build())
                        .setBackoffCriteria(androidx.work.BackoffPolicy.LINEAR,10,java.util.concurrent.TimeUnit.SECONDS).build();
                manager.enqueueUniqueWork("media-chain-"+job.kind,ExistingWorkPolicy.APPEND_OR_REPLACE,request)
                        .getResult().get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                android.util.Log.e("MediaJobs","任务入队失败",e);
                markFailure(ctx,submitted,null,"任务未能入队，可重新分析");
            }
        });
    }

    /** WorkManager provides lifecycle-aware change delivery. SQLite also keeps results after work pruning. */
    static Runnable observe(Context context, LifecycleOwner owner, Job job, Observer<Job> listener) {
        Context ctx = context.getApplicationContext();
        listener.onChanged(job);
        if (!job.active()) return () -> {};
        LiveData<WorkInfo> stream = WorkManager.getInstance(ctx).getWorkInfoByIdLiveData(UUID.fromString(job.attempt));
        Observer<WorkInfo> observer = info -> {
            Job current = find(ctx, job.id);
            if (current != null && current.attempt.equals(job.attempt)) {
                reconcile(ctx,current,info);
                Job updated = find(ctx, job.id);
                if (updated != null) listener.onChanged(updated);
            }
        };
        stream.observe(owner, observer);
        return () -> stream.removeObserver(observer);
    }

    public static Job retryJob(Context ctx, String id) {
        Job updated = prepareRetry(ctx,id);
        if (updated != null) enqueue(ctx, updated);
        return updated;
    }

    static Job prepareRetry(Context ctx, String id) {
        SQLiteDatabase db = db(ctx);
        db.beginTransaction();
        try {
            Job job = find(ctx,id);
            if (job == null || "deleting".equals(job.state)) return null;
            db.execSQL("UPDATE media_jobs SET attempt=?,runner=NULL,state='queued',detail='等待重新分析',progress=0," +
                "next_us=0,summary=NULL,result_dir=NULL,updated=? WHERE id=? AND state IN ('cancelled','failed')",
                new Object[]{UUID.randomUUID().toString(), System.currentTimeMillis(), id});
            db.setTransactionSuccessful();
            return find(ctx, id);
        } finally { db.endTransaction(); }
    }

    static void cancel(Context ctx, Job job) {
        // Cancelling a WorkManager prerequisite would also cancel unrelated queued files.
        // The worker observes this exact attempt's committed state and lets the chain continue.
        terminate(ctx, job, null, "cancelled", "已取消");
    }

    static void markFailure(Context ctx, Job job, String runner, String detail) {
        terminate(ctx, job, runner, "failed", detail);
    }

    private static boolean terminate(Context ctx, Job job, String runner, String state, String detail) {
        SQLiteDatabase db = db(ctx);
        ContentValues v = new ContentValues();
        v.put("state", state); v.put("detail", detail); v.put("updated", System.currentTimeMillis());
        String where = "id=? AND attempt=? AND state IN ('queued','running')";
        boolean changed = db.update("media_jobs",v,runner == null ? where : where+" AND runner=?",
                runner == null ? new String[]{job.id,job.attempt} : new String[]{job.id,job.attempt,runner}) == 1;
        if (changed) {
            Context app = ctx.getApplicationContext();
            cleanup.execute(() -> {
                if ("video".equals(job.kind)) deleteFrames(framesDir(app,job));
                SQLiteDatabase store = db(app);
                store.beginTransaction();
                try {
                    Job old = one(store,"id=? AND attempt=? AND state IN ('failed','cancelled')",job.id,job.attempt);
                    if (old != null) clearEvents(store,job.id);
                    store.setTransactionSuccessful();
                } finally { store.endTransaction(); }
            });
        }
        return changed;
    }

    static boolean begin(Context ctx, Job job, String runner) { return claim(ctx,job,runner) != null; }

    static Job claim(Context ctx, Job request, String runner) {
        SQLiteDatabase db = db(ctx);
        db.beginTransaction();
        try {
            ContentValues v = new ContentValues();
            v.put("state","running"); v.put("runner",runner); v.put("detail","正在后台分析");
            int changed = db.update("media_jobs", v, "id=? AND attempt=? AND state IN ('queued','running') " +
                    "AND NOT EXISTS (SELECT 1 FROM media_jobs other WHERE other.kind=? AND other.id!=? AND other.state='running')",
                    new String[]{request.id,request.attempt,request.kind,request.id});
            if (changed == 0) return null;
            Job owned = one(db,"id=? AND attempt=? AND runner=? AND state='running'",request.id,request.attempt,runner);
            // An explicit retry uses new files and clears old event rows here, on the worker thread.
            if (owned != null && owned.nextUs == 0) clearEvents(db,owned.id);
            db.setTransactionSuccessful();
            return owned;
        } finally { db.endTransaction(); }
    }

    static boolean owns(Context ctx, Job job, String runner) {
        return DatabaseUtils.queryNumEntries(db(ctx),"media_jobs","id=? AND attempt=? AND runner=? AND state='running'",
                new String[]{job.id,job.attempt,runner}) == 1;
    }

    private static void checkpoint(SQLiteDatabase db, Job job, String runner, ContentValues fields) {
        fields.put("updated", System.currentTimeMillis());
        if (db.update("media_jobs", fields, "id=? AND attempt=? AND runner=? AND state='running'",
                new String[]{job.id,job.attempt,runner}) != 1) throw new CancellationException();
    }

    static void audioWindow(Context ctx, Job job, String runner, long endUs, int progress, SoundEvent e) {
        SQLiteDatabase db = db(ctx);
        db.beginTransaction();
        try {
            ContentValues v = new ContentValues();
            v.put("next_us", endUs); v.put("progress", progress);
            checkpoint(db, job, runner, v);
            if (e != null) {
                db.execSQL("INSERT OR REPLACE INTO media_audio VALUES (?,?,?,?,?)", new Object[]{job.id,
                        e.getStartTimeMs(), e.getEndTimeMs(), e.getLabel(), e.getConfidence()});
            }
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    static void videoFrame(Context ctx, Job job, String runner, long timeMs, long nextUs, int progress,
                           String summary, String event, boolean notable) {
        SQLiteDatabase db = db(ctx);
        db.beginTransaction();
        try {
            ContentValues v = new ContentValues();
            v.put("next_us", nextUs); v.put("progress", progress); v.put("summary", summary);
            checkpoint(db, job, runner, v);
            if (event != null) db.execSQL("INSERT OR REPLACE INTO media_video VALUES (?,?,?,?)", new Object[]{job.id,timeMs,event,notable ? 1 : 0});
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    static boolean finishAudio(Context ctx, Job job, String runner, long durationMs) {
        SQLiteDatabase db = db(ctx);
        db.beginTransaction();
        try {
            ContentValues finished = completion();
            checkpoint(db, job, runner, finished);
            ContentValues audio = new ContentValues();
            audio.put("job_id", job.id); audio.put("file_name", job.name); audio.put("file_path", job.uri.toString());
            audio.put("duration_ms", durationMs); audio.put("analyze_time", System.currentTimeMillis());
            audio.put("total_events", DatabaseUtils.queryNumEntries(db, "media_audio", "job_id=?", new String[]{job.id}));
            long id = db.insertOrThrow("audio_analysis", null, audio);
            db.execSQL("UPDATE media_jobs SET audio_id=? WHERE id=?", new Object[]{id,job.id});
            db.setTransactionSuccessful();
            return true;
        } catch (CancellationException stopped) { return false; }
        finally { db.endTransaction(); }
    }

    static void finishVideo(Context ctx, Job job, String runner, String summary) {
        ContentValues v = completion();
        v.put("summary", summary); v.put("result_dir", framesDir(ctx, job).getAbsolutePath());
        checkpoint(db(ctx), job, runner, v);
    }

    private static ContentValues completion() {
        ContentValues v = new ContentValues();
        v.put("state", "done"); v.put("progress", 100); v.put("detail", "分析已完成");
        return v;
    }

    static File framesDir(Context ctx, Job job) {
        return new File(new File(ctx.getFilesDir(), "video_frames"), UUID.fromString(job.attempt).toString());
    }

    static void deleteFrames(File folder) {
        File[] files = folder.listFiles();
        if (files != null) for (File frame : files) if (frame.isFile()) frame.delete();
        folder.delete();
    }

    public static void openVideoResult(Context context, String id) {
        Job job = find(context, id);
        if (job != null && job.done()) VideoResultArchive.show(context, job);
    }

    public static boolean deleteJob(Context ctx, String id) { return markForDeletion(ctx,id,null); }

    public static boolean deleteVideo(Context ctx, String id) { return markForDeletion(ctx,id,"video"); }

    static boolean deleteAudio(Context ctx, String id) { return markForDeletion(ctx,id,"audio"); }

    /** The committed tombstone hides the report before touching files or releasing its source grant. */
    private static boolean markForDeletion(Context ctx, String id, String completedKind) {
        SQLiteDatabase db = db(ctx);
        Job job;
        db.beginTransaction();
        try {
            job = find(ctx,id);
            if (job == null) return false;
            if (!"deleting".equals(job.state)) {
                boolean eligible = completedKind == null
                        ? "failed".equals(job.state) || "cancelled".equals(job.state)
                        : job.done() && ("audio".equals(completedKind) ? job.audioId > 0 : completedKind.equals(job.kind));
                if (!eligible) return false;
                db.execSQL("UPDATE media_jobs SET state='deleting',detail='正在删除' WHERE id=?",new Object[]{id});
            }
            if (job.audioId > 0)
                db.delete("audio_analysis","id=? AND job_id=?",new String[]{Long.toString(job.audioId),id});
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
        Context app = ctx.getApplicationContext();
        cleanup.execute(() -> finishDeleting(app,job));
        return true;
    }

    private static void finishDeleting(Context ctx, Job job) {
        try {
            if ("video".equals(job.kind)) {
                File folder = framesDir(ctx,job);
                deleteFrames(folder);
                if (folder.exists()) return;
            }
            // Keep the tombstone until the permission has been released or another record owns it.
            // Killing the process at any point simply repeats these idempotent operations.
            releaseIfUnused(ctx,job.uri);
            SQLiteDatabase db = db(ctx);
            db.beginTransaction();
            try {
                if (db.delete("media_jobs","id=? AND state='deleting'",new String[]{job.id}) != 0) clearEvents(db,job.id);
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
        } catch (RuntimeException error) { android.util.Log.w("MediaJobs","稍后重试清理媒体记录",error); }
    }

    static synchronized void releaseIfUnused(Context ctx, Uri uri) {
        if (uri == null || !"content".equals(uri.getScheme())) return;
        String[] arg = {uri.toString()};
        if (DatabaseUtils.queryNumEntries(db(ctx),"media_jobs","uri=? AND state!='deleting'",arg) > 0 ||
                DatabaseUtils.queryNumEntries(db(ctx),"audio_analysis","file_path=?",arg) > 0) return;
        try { ctx.getContentResolver().releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
        catch (SecurityException ignored) { /* Legacy rows may only have temporary grants. */ }
    }

    private static void clearEvents(SQLiteDatabase db, String id) {
        db.delete("media_audio", "job_id=?", new String[]{id});
        db.delete("media_video", "job_id=?", new String[]{id});
    }
}
