package com.example.snoredetector;

import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.snoredetector.model.ImportedAudioAnalysis;
import com.example.snoredetector.model.SoundEvent;

import java.io.IOException;

/**
 * 音频分析结果展示Activity
 */
public class AudioAnalysisActivity extends AppCompatActivity {
    private static final String TAG = "AudioAnalysisActivity";
    public static ImportedAudioAnalysis currentAnalysis; // 临时存储（避免序列化大对象）
    
    private TextView audioNameText;
    private TextView durationText;
    private TextView eventsCountText;
    private SeekBar audioSeekBar;
    private TextView currentTimeText;
    private Button playPauseButton;
    private RecyclerView eventsRecyclerView;
    private TextView emptyView;
    
    private MediaPlayer mediaPlayer;
    private Handler updateHandler;
    private boolean isPlaying = false;
    private boolean isPlayingClip = false; // 是否正在播放切片
    
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_audio_analysis);
        
        if (currentAnalysis == null) {
            Toast.makeText(this, "分析数据丢失", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        
        initViews();
        initMediaPlayer();
        displayAnalysisResults();
    }
    
    private void initViews() {
        audioNameText = findViewById(R.id.audio_name_text);
        durationText = findViewById(R.id.duration_text);
        eventsCountText = findViewById(R.id.events_count_text);
        audioSeekBar = findViewById(R.id.audio_seekbar);
        currentTimeText = findViewById(R.id.current_time_text);
        playPauseButton = findViewById(R.id.play_pause_button);
        eventsRecyclerView = findViewById(R.id.events_recycler_view);
        emptyView = findViewById(R.id.empty_view);
        
        updateHandler = new Handler();
        
        playPauseButton.setOnClickListener(v -> togglePlayPause());
        audioSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser && mediaPlayer != null) {
                    int newPosition = (int) ((progress / 100.0) * mediaPlayer.getDuration());
                    mediaPlayer.seekTo(newPosition);
                }
            }
            
            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}
            
            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {}
        });
    }
    
    private void initMediaPlayer() {
        try {
            mediaPlayer = new MediaPlayer();
            mediaPlayer.setDataSource(currentAnalysis.getAudioFilePath());
            mediaPlayer.prepare();
            
            mediaPlayer.setOnCompletionListener(mp -> {
                isPlaying = false;
                isPlayingClip = false;
                playPauseButton.setText("播放");
                updateHandler.removeCallbacks(updateProgressRunnable);
            });
            
            Log.e(TAG, "MediaPlayer initialized for: " + currentAnalysis.getAudioFilePath());
            
        } catch (IOException e) {
            Log.e(TAG, "Error initializing MediaPlayer", e);
            Toast.makeText(this, "音频加载失败", Toast.LENGTH_SHORT).show();
        }
    }
    
    private void displayAnalysisResults() {
        audioNameText.setText(currentAnalysis.getAudioFileName());
        durationText.setText("时长: " + currentAnalysis.getFormattedDuration());
        eventsCountText.setText("事件: " + currentAnalysis.getTotalEvents());
        
        if (currentAnalysis.getTotalEvents() == 0) {
            eventsRecyclerView.setVisibility(View.GONE);
            emptyView.setVisibility(View.VISIBLE);
        } else {
            eventsRecyclerView.setVisibility(View.VISIBLE);
            emptyView.setVisibility(View.GONE);
            
            SoundEventsAdapter adapter = new SoundEventsAdapter(currentAnalysis.getSoundEvents(), this::onEventClicked);
            eventsRecyclerView.setLayoutManager(new LinearLayoutManager(this));
            eventsRecyclerView.setAdapter(adapter);
        }
    }
    
    /**
     * 点击事件：播放声音切片（前后各3秒）
     */
    private void onEventClicked(SoundEvent event) {
        if (mediaPlayer == null) return;
        
        try {
            // 计算切片范围：事件中心点前后各3秒
            long eventCenterMs = (event.getStartTimeMs() + event.getEndTimeMs()) / 2;
            long clipStartMs = Math.max(0, eventCenterMs - 3000);
            long clipEndMs = Math.min(currentAnalysis.getDurationMs(), eventCenterMs + 3000);
            
            Log.e(TAG, String.format("Playing clip: %s at %d-%dms (event: %d-%dms)", 
                event.getLabel(), clipStartMs, clipEndMs, event.getStartTimeMs(), event.getEndTimeMs()));
            
            // 定位到切片开始位置
            mediaPlayer.seekTo((int) clipStartMs);
            
            // 开始播放
            if (!mediaPlayer.isPlaying()) {
                mediaPlayer.start();
                isPlaying = true;
                isPlayingClip = true;
                playPauseButton.setText("暂停");
                updateHandler.post(updateProgressRunnable);
            }
            
            // 设置定时器，在切片结束时停止播放
            long clipDuration = clipEndMs - clipStartMs;
            updateHandler.postDelayed(() -> {
                if (isPlayingClip && mediaPlayer != null && mediaPlayer.isPlaying()) {
                    mediaPlayer.pause();
                    isPlaying = false;
                    isPlayingClip = false;
                    playPauseButton.setText("播放");
                    Log.e(TAG, "Clip playback completed");
                }
            }, clipDuration);
            
            Toast.makeText(this, String.format("播放 %s (%.1f秒)", event.getLabel(), clipDuration / 1000.0f), 
                Toast.LENGTH_SHORT).show();
            
        } catch (Exception e) {
            Log.e(TAG, "Error playing clip", e);
            Toast.makeText(this, "播放失败", Toast.LENGTH_SHORT).show();
        }
    }
    
    private void togglePlayPause() {
        if (mediaPlayer == null) return;
        
        if (isPlaying) {
            mediaPlayer.pause();
            isPlaying = false;
            isPlayingClip = false;
            playPauseButton.setText("播放");
            updateHandler.removeCallbacks(updateProgressRunnable);
        } else {
            mediaPlayer.start();
            isPlaying = true;
            playPauseButton.setText("暂停");
            updateHandler.post(updateProgressRunnable);
        }
    }
    
    private final Runnable updateProgressRunnable = new Runnable() {
        @Override
        public void run() {
            if (mediaPlayer != null && isPlaying) {
                int currentPosition = mediaPlayer.getCurrentPosition();
                int duration = mediaPlayer.getDuration();
                
                int progress = (int) ((currentPosition * 100.0) / duration);
                audioSeekBar.setProgress(progress);
                
                String currentTime = formatTime(currentPosition);
                String totalTime = formatTime(duration);
                currentTimeText.setText(currentTime + " / " + totalTime);
                
                updateHandler.postDelayed(this, 100);
            }
        }
    };
    
    private String formatTime(int milliseconds) {
        int totalSeconds = milliseconds / 1000;
        int minutes = totalSeconds / 60;
        int seconds = totalSeconds % 60;
        return String.format("%02d:%02d", minutes, seconds);
    }
    
    @Override
    protected void onDestroy() {
        super.onDestroy();
        
        if (mediaPlayer != null) {
            if (mediaPlayer.isPlaying()) {
                mediaPlayer.stop();
            }
            mediaPlayer.release();
            mediaPlayer = null;
        }
        
        if (updateHandler != null) {
            updateHandler.removeCallbacks(updateProgressRunnable);
        }
        
        currentAnalysis = null; // 清理静态引用
    }
}
