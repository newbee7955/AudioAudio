package com.example.snoredetector;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

public class AudioImportActivity extends AppCompatActivity {
    private MediaJobControls controls;
    private final java.util.concurrent.ExecutorService metadata = java.util.concurrent.Executors.newSingleThreadExecutor();
    private android.net.Uri metadataUri;
    private final ActivityResultLauncher<Intent> picker = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                Intent selected = result.getData();
                if (result.getResultCode() == Activity.RESULT_OK && selected != null && selected.getData() != null)
                    controls.select(selected.getData());
            });

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_audio_import);
        controls = new MediaJobControls(this,this,"audio",this::render);
        findViewById(R.id.select_file_button).setOnClickListener(v -> {
            try { picker.launch(MediaJobs.picker(false)); }
            catch (android.content.ActivityNotFoundException e) { Toast.makeText(this,"未找到系统文件选择器",Toast.LENGTH_SHORT).show(); }
        });
        findViewById(R.id.start_analysis_button).setOnClickListener(v -> controls.act());
        findViewById(R.id.audio_history_button).setOnClickListener(v -> controls.history());
        if (state != null || !controls.open(getIntent().getStringExtra(MediaJobs.EXTRA_JOB_ID))) controls.restore(state);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        controls.open(intent.getStringExtra(MediaJobs.EXTRA_JOB_ID));
    }

    private void render() {
        MediaJobs.Job job = controls.job;
        boolean selected = controls.uri != null, active = job != null && job.active();
        findViewById(R.id.select_file_button).setEnabled(!active);
        findViewById(R.id.file_info_layout).setVisibility(selected ? View.VISIBLE : View.GONE);
        ((TextView)findViewById(R.id.file_name_text)).setText(controls.name);
        if (selected && !controls.uri.equals(metadataUri)) showDuration(controls.uri);
        Button action = findViewById(R.id.start_analysis_button);
        action.setVisibility(selected ? View.VISIBLE : View.GONE);
        action.setText(controls.actionLabel());
        findViewById(R.id.progress_layout).setVisibility(job != null ? View.VISIBLE : View.GONE);
        if (job != null) {
            ((TextView)findViewById(R.id.progress_text)).setText(job.detail);
            ((TextView)findViewById(R.id.progress_percentage)).setText(job.progress+"%");
            ((ProgressBar)findViewById(R.id.progress_bar)).setProgress(job.progress);
        }
    }
    private void showDuration(android.net.Uri uri) {
        metadataUri = uri;
        TextView duration = findViewById(R.id.file_duration_text);
        duration.setText("正在读取时长…");
        metadata.execute(() -> {
            android.media.MediaMetadataRetriever retriever = new android.media.MediaMetadataRetriever();
            String text = "时长未知";
            try {
                retriever.setDataSource(this,uri);
                long ms = Long.parseLong(retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION));
                text = "时长 " + com.example.snoredetector.model.MediaTime.duration(ms);
            } catch (RuntimeException ignored) {
            } finally {
                try { retriever.release(); } catch (Exception ignored) {}
            }
            String label = text;
            runOnUiThread(() -> { if (!isDestroyed() && uri.equals(controls.uri)) duration.setText(label); });
        });
    }
    @Override protected void onResume() { super.onResume(); controls.refresh(); }
    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); controls.save(out); }
    @Override protected void onDestroy() { controls.close(); metadata.shutdownNow(); super.onDestroy(); }
}
