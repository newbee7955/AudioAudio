package com.example.snoredetector;

import android.content.Context;
import android.content.Intent;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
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
import com.example.snoredetector.model.MediaTime;

public class AudioAnalysisActivity extends AppCompatActivity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private ImportedAudioAnalysis analysis;
    private MediaPlayer player;
    private boolean prepared;
    private long clipEnd = -1;
    private Button play;
    private SeekBar seek;
    private TextView time;

    public static void open(Context ctx, long id) {
        ctx.startActivity(new Intent(ctx,AudioAnalysisActivity.class).putExtra("analysis_id",id));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_audio_analysis);
        analysis = ImportedAudioDatabaseHelper.getInstance(this).getAnalysisById(getIntent().getLongExtra("analysis_id",-1));
        if (analysis == null) { Toast.makeText(this,"找不到这份分析记录",Toast.LENGTH_SHORT).show(); finish(); return; }
        ((TextView)findViewById(R.id.audio_name_text)).setText(analysis.getAudioFileName());
        ((TextView)findViewById(R.id.duration_text)).setText("时长 " + analysis.getFormattedDuration());
        ((TextView)findViewById(R.id.events_count_text)).setText("识别事件 " + analysis.getTotalEvents());
        RecyclerView list = findViewById(R.id.events_recycler_view);
        boolean empty = analysis.getTotalEvents() == 0;
        list.setVisibility(empty ? View.GONE : View.VISIBLE);
        findViewById(R.id.empty_view).setVisibility(empty ? View.VISIBLE : View.GONE);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(new SoundEventsAdapter(analysis.getSoundEvents(),this::playEvent));
        play = findViewById(R.id.play_pause_button);
        seek = findViewById(R.id.audio_seekbar);
        time = findViewById(R.id.current_time_text);
        play.setEnabled(false);
        seek.setEnabled(false);
        play.setOnClickListener(v -> {
            if (!prepared) return;
            clipEnd = -1;
            if (player.isPlaying()) pause(); else start();
        });
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                if (fromUser && prepared) { clipEnd = -1; player.seekTo((int)(player.getDuration()* (long)value / 100)); }
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        try {
            player = new MediaPlayer();
            String source = analysis.getAudioFilePath();
            Uri uri = Uri.parse(source);
            if (uri.getScheme() == null) player.setDataSource(source); else player.setDataSource(this,uri);
            int previous = state == null ? 0 : state.getInt("position",0);
            player.setOnPreparedListener(mp -> {
                prepared = true;
                play.setEnabled(true);
                seek.setEnabled(true);
                if (previous > 0) mp.seekTo(previous);
                updateClock(previous);
            });
            player.setOnCompletionListener(mp -> { clipEnd = -1; play.setText("播放"); handler.removeCallbacks(tick); updateClock(mp.getDuration()); });
            player.setOnErrorListener((mp,what,extra) -> { playbackUnavailable(); return true; });
            player.prepareAsync();
        } catch (IOException | RuntimeException error) { playbackUnavailable(); }
    }

    private void playbackUnavailable() {
        prepared = false;
        handler.removeCallbacks(tick);
        play.setEnabled(false);
        seek.setEnabled(false);
        time.setText("原音频无法读取");
    }

    private void playEvent(SoundEvent event) {
        if (!prepared) return;
        long center = (event.getStartTimeMs() + event.getEndTimeMs()) / 2;
        clipEnd = Math.min(player.getDuration(),center + 3000);
        int start = (int)Math.max(0,center - 3000);
        // A pending seek can still report the previous position until the decoder catches up.
        handler.removeCallbacks(tick);
        player.setOnSeekCompleteListener(mp -> { mp.setOnSeekCompleteListener(null); if (prepared && clipEnd >= 0) start(); });
        player.seekTo(start);
    }

    private void start() {
        player.start();
        play.setText("暂停");
        handler.removeCallbacks(tick);
        handler.post(tick);
    }
    private void pause() {
        if (prepared && player.isPlaying()) player.pause();
        clipEnd = -1;
        play.setText("播放");
        handler.removeCallbacks(tick);
    }
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!prepared) return;
            int position = player.getCurrentPosition();
            updateClock(position);
            if (clipEnd >= 0 && position >= clipEnd) pause();
            else if (player.isPlaying()) handler.postDelayed(this,100);
        }
    };
    private void updateClock(int position) {
        int length = player.getDuration();
        seek.setProgress(length <= 0 ? 0 : (int)(position * 100L / length));
        time.setText(MediaTime.duration(position) + " / " + MediaTime.duration(length));
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (prepared) out.putInt("position",player.getCurrentPosition());
    }
    @Override protected void onStop() { if (prepared) pause(); super.onStop(); }
    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        prepared = false;
        if (player != null) { player.release(); player = null; }
        super.onDestroy();
    }
}
