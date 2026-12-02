package com.example.snoredetector;

import android.content.Intent;
import android.os.Bundle;
import android.os.Environment;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import com.example.snoredetector.model.ImportedAudioAnalysis;
import com.example.snoredetector.model.RecordingTask;
import com.google.android.material.tabs.TabLayout;
import java.io.File;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class HistoryActivity extends AppCompatActivity {
    private static final String[] SOURCES = {"现场监测", "导入音频", "视频"};
    private static final class Entry {
        final long time;
        final String title, detail;
        final Runnable open;
        final Callable<Boolean> delete;
        Entry(long time, String title, String detail, Runnable open, Callable<Boolean> delete) {
            this.time = time; this.title = title; this.detail = detail; this.open = open; this.delete = delete;
        }
    }

    private final ExecutorService disk = Executors.newSingleThreadExecutor();
    private List<Entry> entries = Collections.emptyList();
    private int source, revision, observedId = -1, observedCount = -1;
    private boolean observedRunning;
    private TextView empty;
    private View manage;
    private String watchedAttempt;
    private Runnable detachJob = () -> {};
    private final BaseAdapter adapter = new BaseAdapter() {
        public int getCount() { return entries.size(); }
        public Entry getItem(int i) { return entries.get(i); }
        public long getItemId(int i) { return i; }
        public View getView(int i, View view, ViewGroup parent) {
            if (view == null) view = getLayoutInflater().inflate(R.layout.item_history_entry, parent, false);
            Entry e = getItem(i);
            ((TextView) view.findViewById(R.id.entry_title)).setText(e.title);
            ((TextView) view.findViewById(R.id.entry_detail)).setText(e.detail);
            view.setOnClickListener(v -> e.open.run());
            View delete = view.findViewById(R.id.delete_entry);
            delete.setVisibility(e.delete == null ? View.GONE : View.VISIBLE);
            delete.setContentDescription("删除" + e.title);
            delete.setOnClickListener(v -> new AlertDialog.Builder(HistoryActivity.this).setTitle("删除记录")
                    .setMessage("删除“" + e.title + "”及其已保存的结果？").setNegativeButton("保留", null)
                    .setPositiveButton("删除", (d, which) -> remove(e)).show());
            return view;
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_history);
        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        empty = findViewById(R.id.history_empty);
        ((ListView) findViewById(R.id.history_entries)).setAdapter(adapter);
        manage = findViewById(R.id.manage_history);
        manage.setOnClickListener(v -> startActivity(new Intent(this, RecordingHistoryActivity.class)));
        String from = getIntent().getStringExtra("source");
        source = state != null ? state.getInt("filter") : "audio".equals(from) ? 1 : "video".equals(from) ? 2 : 0;
        TabLayout tabs = findViewById(R.id.history_sources);
        for (int i = 0; i < SOURCES.length; i++) tabs.addTab(tabs.newTab().setText(SOURCES[i]), i == source);
        MonitoringSession.get(this).changes().observe(this, stateUpdate -> {
            boolean running = stateUpdate.running();
            if (stateUpdate.taskId == observedId && stateUpdate.clips == observedCount && running == observedRunning) return;
            observedId = stateUpdate.taskId; observedCount = stateUpdate.clips; observedRunning = running;
            if (source == 0) reload();
        });
        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            public void onTabSelected(TabLayout.Tab tab) { source = tab.getPosition(); reload(); }
            public void onTabUnselected(TabLayout.Tab tab) { }
            public void onTabReselected(TabLayout.Tab tab) { reload(); }
        });
    }
    @Override protected void onResume() { super.onResume(); reload(); }
    @Override protected void onSaveInstanceState(Bundle s) { super.onSaveInstanceState(s); s.putInt("filter", source); }
    @Override protected void onDestroy() { revision++; detachJob.run(); disk.shutdown(); super.onDestroy(); }

    private void reload() {
        final int type = source, generation = ++revision;
        manage.setVisibility(type == 0 ? View.VISIBLE : View.GONE);
        entries = Collections.emptyList();
        adapter.notifyDataSetChanged();
        empty.setText("正在读取记录"); empty.setVisibility(View.VISIBLE);
        disk.execute(() -> {
            try {
                List<MediaJobs.Job> unfinished = type == 0 ? Collections.emptyList()
                        : MediaJobs.unfinishedJobs(this, type == 1 ? "audio" : "video");
                List<Entry> loaded = read(type, unfinished);
                runOnUiThread(() -> {
                    if (generation != revision || isDestroyed()) return;
                    entries = loaded; adapter.notifyDataSetChanged();
                    watchActiveJob(unfinished);
                    empty.setVisibility(loaded.isEmpty() ? View.VISIBLE : View.GONE);
                    empty.setText("还没有" + SOURCES[type] + "记录");
                });
            } catch (RuntimeException error) {
                runOnUiThread(() -> { if (generation == revision) empty.setText("读取失败，请重新选择此分类重试"); });
            }
        });
    }

    private void watchActiveJob(List<MediaJobs.Job> jobs) {
        MediaJobs.Job active = null;
        for (MediaJobs.Job job : jobs) {
            if (job.active()) { active = job; break; }
        }
        String attempt = active == null ? null : active.attempt;
        if (android.text.TextUtils.equals(watchedAttempt, attempt)) return;
        detachJob.run();
        watchedAttempt = attempt;
        detachJob = active == null ? () -> {} : MediaJobs.observe(this, this, active, current -> {
            if (!current.active() && !isDestroyed()) reload();
        });
    }

    private List<Entry> read(int type, List<MediaJobs.Job> unfinished) {
        List<Entry> rows = new ArrayList<>();
        DateFormat fmt = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT);
        if (type == 0) {
            TaskManager tasks = TaskManager.getInstance(this);
            for (RecordingTask task : tasks.getTaskSummaries()) {
                int id = task.getTaskId();
                String status = task.isActive() ? "正在监测" : "interrupted".equals(task.getEndReason()) ? "已中断" : "已结束";
                rows.add(new Entry(task.getStartTime().getTime(), fmt.format(task.getStartTime()) + " 的监测",
                        status + " · 已保存 " + task.getRecordingCount() + " 段",
                        () -> startActivity(new Intent(this, TaskDetailActivity.class).putExtra("task_id", id)),
                        task.isActive() ? null : () -> tasks.deleteTask(id)));
            }
        } else if (type == 1) {
            ImportedAudioDatabaseHelper db = ImportedAudioDatabaseHelper.getInstance(this);
            for (ImportedAudioAnalysis audio : db.getAllAnalysis()) {
                long id = audio.getDatabaseId();
                rows.add(new Entry(audio.getAnalyzeTime(), audio.getAudioFileName(),
                        fmt.format(new Date(audio.getAnalyzeTime())) + " · " + audio.getTotalEvents() + " 个声音事件",
                        () -> AudioAnalysisActivity.open(this, id), () -> db.deleteAnalysis(id)));
            }
        } else {
            for (MediaJobs.Job video : MediaJobs.completedVideos(this)) {
                rows.add(new Entry(video.updated, video.name, fmt.format(new Date(video.updated)) + " · 视频分析",
                        () -> MediaJobs.openVideoResult(this, video.id), () -> MediaJobs.deleteVideo(this, video.id)));
            }
            File old = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "SnoreDetector/VideoDetections");
            File[] dirs = old.listFiles(File::isDirectory);
            if (dirs != null) for (File dir : dirs) {
                String[] images = dir.list((d, n) -> n.endsWith(".jpg") || n.endsWith(".png"));
                rows.add(new Entry(dir.lastModified(), dir.getName(), "旧版画廊 · " + (images == null ? 0 : images.length) + " 张图片",
                        () -> startActivity(new Intent(this, ImageGalleryActivity.class).putExtra("folder_path", dir.getAbsolutePath())
                                .putExtra("video_name", dir.getName())), () -> deleteGallery(dir)));
            }
        }
        for (MediaJobs.Job job : unfinished) {
            String status;
            switch (job.state) {
                case "queued": status = "等待分析 · 查看进度"; break;
                case "running": status = "正在后台分析 · 查看进度"; break;
                case "cancelled": status = "已取消 · 可重新分析"; break;
                default: status = job.detail.isEmpty() ? "分析失败 · 可重新分析" : job.detail; break;
            }
            rows.add(new Entry(job.updated, job.name, status,
                    () -> MediaJobs.openJob(this, job.id), job.active() ? null : () -> MediaJobs.deleteJob(this, job.id)));
        }
        Collections.sort(rows, (a, b) -> Long.compare(b.time, a.time));
        return rows;
    }

    private static boolean deleteGallery(File dir) {
        File[] files = dir.listFiles();
        if (files == null) return false;
        for (File file : files) if (!file.isFile() || !file.delete()) return false;
        return dir.delete();
    }

    private void remove(Entry entry) {
        disk.execute(() -> {
            boolean success;
            try { success = Boolean.TRUE.equals(entry.delete.call()); } catch (Exception error) { success = false; }
            final boolean done = success;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (!done) Toast.makeText(this, "记录未能删除，请重试", Toast.LENGTH_SHORT).show();
                reload();
            });
        });
    }
}
