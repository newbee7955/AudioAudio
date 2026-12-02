package com.example.snoredetector;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.work.Data;
import androidx.work.ForegroundInfo;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;

public final class MediaAnalysisWorker extends Worker {
    private static final String CHANNEL = "offline_analysis";
    private final Context ctx;
    private long lastUpdate;
    private int sentPercent = -1;
    private boolean foreground;
    private MediaJobs.Job activeJob;
    private String activeRunner;
    private long lastStopCheck;

    public MediaAnalysisWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
        ctx = context.getApplicationContext();
    }

    @NonNull @Override public Result doWork() {
        String id = getInputData().getString("job");
        MediaJobs.Job requested = id == null ? null : MediaJobs.find(ctx,id);
        if (requested == null || !requested.active() || !getId().toString().equals(requested.attempt)) return Result.success();
        String runner = UUID.randomUUID().toString();
        final MediaJobs.Job job = MediaJobs.claim(ctx,requested,runner);
        if (job == null) {
            // A retry of A can queue while B of the same type owns the codec/model.
            MediaJobs.Job current = MediaJobs.find(ctx,id);
            return current != null && current.active() && current.attempt.equals(requested.attempt) ? Result.retry() : Result.success();
        }
        activeJob = job;
        activeRunner = runner;
        try {
            try {
                setForegroundAsync(notification(job, job.progress)).get();
                foreground = true;
            } catch (ExecutionException unavailable) {
                // A background relaunch may be denied promotion. Ordinary WorkManager execution
                // still checkpoints every window/frame and can continue on the next system run.
                Log.w("MediaAnalysisWorker", "后台任务使用系统调度窗口", unavailable.getCause());
            }
            if ("audio".equals(job.kind)) AudioAnalyzer.analyze(ctx, job, runner, this);
            else VideoProcessor.analyze(ctx, job, runner, this);
            return Result.success();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return Result.retry();
        } catch (CancellationException stopped) {
            // App cancellation belongs only to this logical file. Complete its prerequisite
            // so the next independent analysis in the same WorkManager chain can start.
            return MediaJobs.owns(ctx,job,runner) ? Result.retry() : Result.success();
        } catch (Exception error) {
            if (isStopped() || Thread.currentThread().isInterrupted()) return Result.retry();
            Log.e("MediaAnalysisWorker", "分析失败", error);
            MediaJobs.markFailure(ctx, job, runner, "分析失败 · " + CodecStartup.reason(error,"无法读取媒体"));
            return Result.success(); // Failure is stored in this job's history; successors may still run.
        } finally {
            if ("video".equals(job.kind)) {
                MediaJobs.Job current = MediaJobs.find(ctx, id);
                if (current == null || !current.attempt.equals(job.attempt)
                        || "cancelled".equals(current.state) || "failed".equals(current.state) || "deleting".equals(current.state)) {
                    MediaJobs.deleteFrames(MediaJobs.framesDir(ctx, job));
                }
            }
        }
    }

    void check() {
        if (isStopped() || Thread.currentThread().isInterrupted()) throw new CancellationException();
        long now = SystemClock.elapsedRealtime();
        if (activeJob != null && now-lastStopCheck >= 250) {
            lastStopCheck = now;
            if (!MediaJobs.owns(ctx,activeJob,activeRunner)) throw new CancellationException();
        }
    }

    static int percent(long end, long duration) {
        return duration <= 0 ? 0 : (int) Math.min(99, Math.max(0, end * 100 / duration));
    }

    void progress(MediaJobs.Job job, int percent) {
        check();
        long now = SystemClock.elapsedRealtime();
        if (sentPercent >= 0 && (percent == sentPercent || now - lastUpdate < 700)) return;
        setProgressAsync(new Data.Builder().putInt("progress", percent).build());
        if (foreground && (sentPercent < 0 || now - lastNotification >= 5000)) {
            NotificationManager manager = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            ForegroundInfo info = notification(job, percent);
            manager.notify(info.getNotificationId(), info.getNotification());
            lastNotification = now;
        }
        sentPercent = percent;
        lastUpdate = now;
    }
    private long lastNotification;

    private ForegroundInfo notification(MediaJobs.Job job, int progress) {
        NotificationManager manager = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
                new NotificationChannel(CHANNEL, "文件分析", NotificationManager.IMPORTANCE_LOW));
        boolean video = "video".equals(job.kind);
        int id = video ? 3912 : 3911;
        Intent open = new Intent(ctx, video ? MainActivityNew.class : AudioImportActivity.class);
        open.putExtra("source", job.kind).putExtra(MediaJobs.EXTRA_JOB_ID,job.id).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent action = PendingIntent.getActivity(ctx, id, open, PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
        android.app.Notification notification = new NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(video ? "正在分析视频" : "正在分析音频").setContentText(job.name)
                .setProgress(100, progress, false).setOnlyAlertOnce(true).setOngoing(true)
                .setContentIntent(action).build();
        return Build.VERSION.SDK_INT >= 29
                ? new ForegroundInfo(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                : new ForegroundInfo(id, notification);
    }
}
