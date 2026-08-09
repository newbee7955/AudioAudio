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
    private int currentPlayingPosition = -1;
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

            mediaPlayer = new MediaPlayer();
        } catch (Exception e) {
            Log.e(TAG, "Error in onCreate", e);
            Toast.makeText(this, "加载失败: " + e.getMessage(), Toast.LENGTH_LONG).show();
            finish();
        }
    }

    private void playAudio(final String path, final int position) {
        try {
            if (mediaPlayer.isPlaying()) {
                mediaPlayer.stop();
            }
            mediaPlayer.reset();
            mediaPlayer.setDataSource(path);
            mediaPlayer.prepare();
            mediaPlayer.start();
            currentPlayingPosition = position;
            adapter.notifyDataSetChanged();

            mediaPlayer.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer mp) {
                    currentPlayingPosition = -1;
                    adapter.notifyDataSetChanged();
                }
            });

        } catch (IOException e) {
            Log.e(TAG, "Playback failed", e);
            Toast.makeText(this, "播放失败", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (mediaPlayer != null) {
            mediaPlayer.release();
            mediaPlayer = null;
        }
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
            holder.tvSoundLabel.setText("声音类型: " + recording.getSoundLabel());
            holder.tvRecordingTime.setText("开始时间: " + (recording.getStartTime() != null ? sdf.format(recording.getStartTime()) : "未知"));
            holder.tvDuration.setText("时长: " + recording.getFormattedDuration());
            holder.tvVolume.setText(String.format(Locale.getDefault(), "峰值音量: %.1f RMS", recording.getPeakVolume()));

            if (currentPlayingPosition == position) {
                holder.btnPlay.setImageResource(android.R.drawable.ic_media_pause);
            } else {
                holder.btnPlay.setImageResource(android.R.drawable.ic_media_play);
            }

            holder.btnPlay.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (currentPlayingPosition == position && mediaPlayer.isPlaying()) {
                        mediaPlayer.pause();
                        currentPlayingPosition = -1;
                        notifyItemChanged(position);
                    } else {
                        playAudio(recording.getFilePath(), position);
                    }
                }
            });
            
            // 删除按钮
            holder.btnDelete.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showDeleteRecordingDialog(recording, position);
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
    private void showDeleteRecordingDialog(final SnoreRecording recording, final int position) {
        new AlertDialog.Builder(this)
            .setTitle("删除录音")
            .setMessage("确定要删除这条录音吗？\n\n声音类型: " + recording.getSoundLabel() + "\n\n此操作不可恢复！")
            .setPositiveButton("删除", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    deleteRecording(recording, position);
                }
            })
            .setNegativeButton("取消", null)
            .show();
    }
    
    /**
     * 执行删除录音
     */
    private void deleteRecording(SnoreRecording recording, int position) {
        // 如果正在播放这条录音，先停止
        if (currentPlayingPosition == position && mediaPlayer.isPlaying()) {
            mediaPlayer.stop();
            currentPlayingPosition = -1;
        }
        
        boolean success = taskManager.deleteRecording(taskId, recording.getRecordingId());
        if (success) {
            adapter.recordings.remove(position);
            adapter.notifyItemRemoved(position);
            adapter.notifyItemRangeChanged(position, adapter.recordings.size());
            Toast.makeText(this, "录音已删除", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "删除失败", Toast.LENGTH_SHORT).show();
        }
    }
}