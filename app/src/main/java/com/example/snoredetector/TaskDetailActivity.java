package com.example.snoredetector;

import android.content.DialogInterface;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.example.snoredetector.model.SnoreRecording;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.List;
import java.util.Locale;

public class TaskDetailActivity extends AppCompatActivity {
    private static final String TAG = "TaskDetailActivity";
    private TaskManager taskManager;
    private RecyclerView rvRecordings;
    private RecordingAdapter adapter;
    private MediaPlayer mediaPlayer;
    private int selectedClip = -1;
    private boolean preparing, paused;
    private int taskId = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            setContentView(R.layout.activity_task_detail);

            taskId = getIntent().getIntExtra("task_id", -1);
            taskManager = TaskManager.getInstance(this);

            Toolbar toolbar = findViewById(R.id.toolbarDetail);
            if (toolbar != null) {
                setSupportActionBar(toolbar);
                if (getSupportActionBar() != null) {
                    getSupportActionBar().setTitle("任务详情 #" + taskId);
                    getSupportActionBar().setDisplayHomeAsUpEnabled(true);
                }
                toolbar.setNavigationOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        finish();
                    }
                });
            }

            rvRecordings = findViewById(R.id.rvRecordings);
            final List<SnoreRecording> recordings;
            if (rvRecordings != null) {
                rvRecordings.setLayoutManager(new LinearLayoutManager(this));
                recordings = taskManager.getRecordingsForTask(taskId);
                adapter = new RecordingAdapter(recordings);
                rvRecordings.setAdapter(adapter);
            } else {
                recordings = java.util.Collections.emptyList();
            }

            // AI 多模态健康报告生成
            Button btnAiReport = findViewById(R.id.btn_generate_ai_report);
            if (btnAiReport != null) {
                btnAiReport.setOnClickListener(v -> {
                    com.example.snoredetector.model.RecordingTask task = taskManager.getTask(taskId);
                    if (task == null) {
                        Toast.makeText(TaskDetailActivity.this, "无法获取任务信息", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    Toast.makeText(TaskDetailActivity.this, "正在生成 AI 健康分析报告...", Toast.LENGTH_SHORT).show();
                    MultimodalAnalysisManager.getInstance(TaskDetailActivity.this)
                        .generateSleepHealthReport(task, recordings, new MultimodalAnalysisManager.AnalysisCallback() {
                            @Override
                            public void onSuccess(String resultMarkdown) {
                                if (isFinishing() || isDestroyed()) return;
                                new AlertDialog.Builder(TaskDetailActivity.this)
                                    .setTitle("🤖 AI 睡眠健康诊断报告")
                                    .setMessage(resultMarkdown)
                                    .setPositiveButton("确定", null)
                                    .show();
                            }

                            @Override
                            public void onError(String errorMessage) {
                                Toast.makeText(TaskDetailActivity.this, errorMessage, Toast.LENGTH_LONG).show();
                            }
                        });
                });
            }

            updateEmptyState();
            MonitoringSession.get(this).changes().observe(this, state -> {
                if (adapter == null || state.taskId != taskId || state.clips == adapter.getItemCount()) return;
                List<SnoreRecording> updated = taskManager.getRecordingsForTask(taskId);
                adapter.recordings.clear();
                adapter.recordings.addAll(updated);
                adapter.notifyDataSetChanged();
                updateEmptyState();
            });
        } catch (Exception e) {
            Log.e(TAG, "Error in onCreate", e);
            Toast.makeText(this, "加载失败: " + e.getMessage(), Toast.LENGTH_LONG).show();
            finish();
        }
    }

    private void updateEmptyState() {
        findViewById(R.id.no_recordings).setVisibility(adapter == null || adapter.getItemCount() == 0 ? View.VISIBLE : View.GONE);
    }

    private void togglePlayback(SnoreRecording clip) {
        int id = clip.getRecordingId();
        try {
            if (selectedClip == id && mediaPlayer != null) {
                if (preparing) releasePlayback();
                else if (paused) { mediaPlayer.start(); paused = false; }
                else { mediaPlayer.pause(); paused = true; }
            } else {
                releasePlayback();
                MediaPlayer player = new MediaPlayer();
                mediaPlayer = player;
                selectedClip = id;
                preparing = true;
                player.setOnPreparedListener(mp -> {
                    if (mp != mediaPlayer) return;
                    preparing = false;
                    try { mp.start(); } catch (IllegalStateException error) { playbackFailed(); }
                    adapter.notifyDataSetChanged();
                });
                player.setOnCompletionListener(mp -> {
                    if (mp == mediaPlayer) {
                        releasePlayback();
                        adapter.notifyDataSetChanged();
                    }
                });
                player.setOnErrorListener((mp, what, extra) -> {
                    if (mp == mediaPlayer) playbackFailed();
                    return true;
                });
                player.setDataSource(clip.getFilePath());
                player.prepareAsync();
            }
            adapter.notifyDataSetChanged();
        } catch (IOException | RuntimeException error) {
            Log.w(TAG, "Playback failed", error);
            playbackFailed();
        }
    }

    private void playbackFailed() {
        releasePlayback();
        adapter.notifyDataSetChanged();
        Toast.makeText(this, "无法播放这段录音，请检查文件是否可用", Toast.LENGTH_SHORT).show();
    }

    private void releasePlayback() {
        MediaPlayer player = mediaPlayer;
        mediaPlayer = null;
        selectedClip = -1;
        preparing = paused = false;
        if (player != null) player.release();
    }

    @Override protected void onDestroy() {
        releasePlayback();
        super.onDestroy();
    }

    private class RecordingAdapter extends RecyclerView.Adapter<RecordingAdapter.ViewHolder> {
        private List<SnoreRecording> recordings;
        private SimpleDateFormat sdf = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());

        RecordingAdapter(List<SnoreRecording> recordings) {
            this.recordings = recordings;
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_recording_detail, parent, false);
            return new ViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, final int position) {
            final SnoreRecording recording = recordings.get(position);
            holder.tvSoundLabel.setText(SoundLabels.display(recording.getSoundLabel()));
            holder.tvRecordingTime.setText("开始时间: " + (recording.getStartTime() != null ? sdf.format(recording.getStartTime()) : "未知"));
            holder.tvDuration.setText("时长: " + recording.getFormattedDuration());
            holder.tvVolume.setText(String.format(Locale.getDefault(), "峰值音量: %.1f RMS", recording.getPeakVolume()));

            boolean selected = selectedClip == recording.getRecordingId();
            holder.btnPlay.setImageResource(selected && !paused ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play);
            holder.btnPlay.setContentDescription(selected ? (preparing ? "取消加载" : paused ? "继续播放" : "暂停播放") : "播放录音");
            holder.btnPlay.setOnClickListener(v -> togglePlayback(recording));

            // 删除按钮
            holder.btnDelete.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showDeleteRecordingDialog(recording);
                }
            });
        }

        @Override
        public int getItemCount() {
            return recordings.size();
        }

        class ViewHolder extends RecyclerView.ViewHolder {
            TextView tvSoundLabel, tvRecordingTime, tvDuration, tvVolume;
            ImageButton btnPlay;
            Button btnDelete;

            ViewHolder(View itemView) {
                super(itemView);
                tvSoundLabel = itemView.findViewById(R.id.tvSoundLabel);
                tvRecordingTime = itemView.findViewById(R.id.tvRecordingTime);
                tvDuration = itemView.findViewById(R.id.tvDuration);
                tvVolume = itemView.findViewById(R.id.tvVolume);
                btnPlay = itemView.findViewById(R.id.btnPlay);
                btnDelete = itemView.findViewById(R.id.btnDeleteRecording);
            }
        }
    }
    
    /**
     * 显示删除录音确认对话框
     */
    private void showDeleteRecordingDialog(final SnoreRecording recording) {
        new AlertDialog.Builder(this)
            .setTitle("删除录音")
            .setMessage("确定要删除这条录音吗？\n\n声音类型: " + recording.getSoundLabel() + "\n\n此操作不可恢复！")
            .setPositiveButton("删除", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    deleteRecording(recording);
                }
            })
            .setNegativeButton("取消", null)
            .show();
    }
    
    /**
     * 执行删除录音
     */
    private void deleteRecording(SnoreRecording recording) {
        if (selectedClip == recording.getRecordingId()) releasePlayback();
        if (taskManager.deleteRecording(taskId, recording.getRecordingId())) {
            adapter.recordings.clear();
            adapter.recordings.addAll(taskManager.getRecordingsForTask(taskId));
            updateEmptyState();
            Toast.makeText(this, "录音已删除", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "删除失败", Toast.LENGTH_SHORT).show();
        }
        adapter.notifyDataSetChanged();
    }
}
