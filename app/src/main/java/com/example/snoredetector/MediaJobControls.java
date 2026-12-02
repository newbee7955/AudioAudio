package com.example.snoredetector;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;
import androidx.lifecycle.LifecycleOwner;

/** A recreated page reattaches to its latest durable job, even after WorkManager prunes old work. */
final class MediaJobControls {
    private final Context ctx;
    private final LifecycleOwner owner;
    final String kind;
    private final Runnable render;
    Uri uri;
    String name;
    MediaJobs.Job job;
    private Runnable detach = () -> {};

    MediaJobControls(Context ctx, LifecycleOwner owner, String kind, Runnable render) {
        this.ctx = ctx;
        this.owner = owner;
        this.kind = kind;
        this.render = render;
    }

    void restore(Bundle state) {
        String draft = state == null ? null : state.getString("media_draft");
        String shown = state == null ? null : state.getString("shown_media_job");
        if (draft != null) select(Uri.parse(draft));
        else if (shown == null || !open(shown)) bind(MediaJobs.latest(ctx,kind));
    }

    boolean open(String id) {
        if (id == null) return false;
        MediaJobs.Job target = MediaJobs.find(ctx,id);
        if (target == null || "deleting".equals(target.state) || !kind.equals(target.kind)) return false;
        bind(target);
        return true;
    }

    void refresh() {
        if (job == null && uri != null) return;
        MediaJobs.Job target = job == null ? MediaJobs.latest(ctx,kind) : MediaJobs.find(ctx,job.id);
        bind(target != null && "deleting".equals(target.state) ? null : target);
    }

    void save(Bundle state) {
        if (job != null) state.putString("shown_media_job",job.id);
        else if (uri != null) state.putString("media_draft",uri.toString());
    }

    void select(Uri selected) {
        close();
        job = null;
        uri = selected;
        name = MediaJobs.name(ctx,uri);
        render.run();
    }

    private void bind(MediaJobs.Job target) {
        close();
        job = target;
        uri = target == null ? null : target.uri;
        name = target == null ? null : target.name;
        if (target != null) {
            detach = MediaJobs.observe(ctx,owner,target,updated -> {
                job = updated;
                render.run();
            });
        } else render.run();
    }

    void act() {
        if (uri == null) return;
        try {
            if (job == null) bind(MediaJobs.submit(ctx,kind,uri,name));
            else if (job.active()) {
                MediaJobs.cancel(ctx,job);
                bind(MediaJobs.find(ctx,job.id));
            } else if (job.done()) {
                if ("audio".equals(kind)) AudioAnalysisActivity.open(ctx,job.audioId);
                else MediaJobs.openVideoResult(ctx,job.id);
            } else bind(MediaJobs.retryJob(ctx,job.id));
        } catch (SecurityException error) {
            Toast.makeText(ctx,"无法保留文件读取权限，请重新选择本机或支持文档访问的文件",Toast.LENGTH_LONG).show();
        } catch (RuntimeException error) {
            Toast.makeText(ctx,"无法提交任务：" + error.getMessage(),Toast.LENGTH_LONG).show();
        }
    }

    String actionLabel() {
        if (job == null) return "audio".equals(kind) ? "开始分析" : "开始视频检测";
        if (job.active()) return "取消分析";
        return job.done() ? "查看分析结果" : "重新分析";
    }

    void history() {
        ctx.startActivity(new Intent().setClassName(ctx,ctx.getPackageName()+".HistoryActivity").putExtra("source",kind));
    }

    void close() { detach.run(); detach = () -> {}; }
}
