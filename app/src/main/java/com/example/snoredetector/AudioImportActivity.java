package com.example.snoredetector;

import android.content.Intent;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.example.snoredetector.model.ImportedAudioAnalysis;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * 音频导入和分析Activity
 */
public class AudioImportActivity extends AppCompatActivity {
    private static final String TAG = "AudioImportActivity";
    private static final int PICK_AUDIO_REQUEST = 1001;
    
    private Button selectFileButton;
    private Button startAnalysisButton;
    private LinearLayout fileInfoLayout;
    private LinearLayout progressLayout;
    private TextView fileNameText;
    private TextView fileDurationText;
    private TextView progressText;
    private TextView progressPercentage;
    private ProgressBar progressBar;
    
    private String selectedAudioPath;
    private AudioAnalyzer audioAnalyzer;
    
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_audio_import);
        
        initViews();
        audioAnalyzer = new AudioAnalyzer(this);
    }
    
    private void initViews() {
        selectFileButton = findViewById(R.id.select_file_button);
        startAnalysisButton = findViewById(R.id.start_analysis_button);
        fileInfoLayout = findViewById(R.id.file_info_layout);
        progressLayout = findViewById(R.id.progress_layout);
        fileNameText = findViewById(R.id.file_name_text);
        fileDurationText = findViewById(R.id.file_duration_text);
        progressText = findViewById(R.id.progress_text);
        progressPercentage = findViewById(R.id.progress_percentage);
        progressBar = findViewById(R.id.progress_bar);
        
        selectFileButton.setOnClickListener(v -> selectAudioFile());
        startAnalysisButton.setOnClickListener(v -> startAnalysis());
    }
    
    /**
     * 选择音频文件
     */
    private void selectAudioFile() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("audio/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        
        // 限制文件类型
        String[] mimeTypes = {"audio/mpeg", "audio/wav", "audio/mp4", "audio/x-m4a"};
        intent.putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes);
        
        try {
            startActivityForResult(Intent.createChooser(intent, "选择音频文件"), PICK_AUDIO_REQUEST);
        } catch (android.content.ActivityNotFoundException ex) {
            Toast.makeText(this, "请安装文件管理器", Toast.LENGTH_SHORT).show();
        }
    }
    
    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        
        if (requestCode == PICK_AUDIO_REQUEST && resultCode == RESULT_OK) {
            if (data != null && data.getData() != null) {
                Uri audioUri = data.getData();
                handleSelectedAudio(audioUri);
            }
        }
    }
    
    /**
     * 处理选中的音频文件
     */
    private void handleSelectedAudio(Uri audioUri) {
        try {
            // 复制文件到临时目录
            String fileName = getFileName(audioUri);
            File tempFile = new File(getCacheDir(), "temp_audio_" + System.currentTimeMillis() + getFileExtension(fileName));
            
            InputStream inputStream = getContentResolver().openInputStream(audioUri);
            FileOutputStream outputStream = new FileOutputStream(tempFile);
            
            byte[] buffer = new byte[4096];
            int bytesRead;
            while ((bytesRead = inputStream.read(buffer)) != -1) {
                outputStream.write(buffer, 0, bytesRead);
            }
            
            inputStream.close();
            outputStream.close();
            
            selectedAudioPath = tempFile.getAbsolutePath();
            
            // 获取音频信息
            MediaMetadataRetriever retriever = new MediaMetadataRetriever();
            retriever.setDataSource(selectedAudioPath);
            
            String durationStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            long durationMs = Long.parseLong(durationStr);
            
            retriever.release();
            
            // 显示文件信息
            fileNameText.setText(fileName);
            fileDurationText.setText("时长: " + formatDuration(durationMs));
            
            fileInfoLayout.setVisibility(View.VISIBLE);
            startAnalysisButton.setVisibility(View.VISIBLE);
            
            Log.e(TAG, "Audio file selected: " + fileName + ", duration: " + durationMs + "ms");
            
        } catch (Exception e) {
            Log.e(TAG, "Error handling selected audio", e);
            Toast.makeText(this, "文件读取失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }
    
    /**
     * 开始分析音频
     */
    private void startAnalysis() {
        if (selectedAudioPath == null) {
            Toast.makeText(this, "请先选择音频文件", Toast.LENGTH_SHORT).show();
            return;
        }
        
        // 隐藏按钮，显示进度
        selectFileButton.setEnabled(false);
        startAnalysisButton.setEnabled(false);
        progressLayout.setVisibility(View.VISIBLE);
        
        Log.e(TAG, "Starting analysis for: " + selectedAudioPath);
        
        audioAnalyzer.analyzeAudio(selectedAudioPath, new AudioAnalyzer.AnalysisCallback() {
            @Override
            public void onProgress(int progress, int total) {
                runOnUiThread(() -> {
                    int percentage = (int) ((progress * 100.0) / total);
                    progressBar.setProgress(percentage);
                    progressPercentage.setText(percentage + "%");
                    progressText.setText(String.format("正在分析... (%d/%d)", progress, total));
                });
            }
            
            @Override
            public void onComplete(ImportedAudioAnalysis result) {
                runOnUiThread(() -> {
                    Log.e(TAG, "Analysis complete: " + result.getTotalEvents() + " events found");
                    
                    // 保存到数据库
                    ImportedAudioDatabaseHelper dbHelper = ImportedAudioDatabaseHelper.getInstance(AudioImportActivity.this);
                    long savedId = dbHelper.saveAnalysis(result);
                    Log.e(TAG, "Saved to database with id=" + savedId);
                    
                    // 跳转到结果展示页面
                    Intent intent = new Intent(AudioImportActivity.this, AudioAnalysisActivity.class);
                    intent.putExtra("audio_path", result.getAudioFilePath());
                    intent.putExtra("audio_name", result.getAudioFileName());
                    intent.putExtra("duration_ms", result.getDurationMs());
                    intent.putExtra("total_events", result.getTotalEvents());
                    intent.putExtra("analysis_id", savedId);  // 传递数据库ID
                    
                    // 传递声音事件列表（简化：通过静态变量传递，避免序列化大对象）
                    AudioAnalysisActivity.currentAnalysis = result;
                    
                    startActivity(intent);
                    finish();
                });
            }
            
            @Override
            public void onError(String error) {
                runOnUiThread(() -> {
                    Log.e(TAG, "Analysis error: " + error);
                    Toast.makeText(AudioImportActivity.this, "分析失败: " + error, Toast.LENGTH_LONG).show();
                    
                    selectFileButton.setEnabled(true);
                    startAnalysisButton.setEnabled(true);
                    progressLayout.setVisibility(View.GONE);
                });
            }
        });
    }
    
    /**
     * 获取文件名
     */
    private String getFileName(Uri uri) {
        String path = uri.getPath();
        if (path != null) {
            int index = path.lastIndexOf('/');
            if (index != -1) {
                return path.substring(index + 1);
            }
        }
        return "audio_file";
    }
    
    /**
     * 获取文件扩展名
     */
    private String getFileExtension(String fileName) {
        int index = fileName.lastIndexOf('.');
        if (index != -1) {
            return fileName.substring(index);
        }
        return ".mp3";
    }
    
    /**
     * 格式化时长
     */
    private String formatDuration(long durationMs) {
        long totalSeconds = durationMs / 1000;
        long minutes = totalSeconds / 60;
        long seconds = totalSeconds % 60;
        return String.format("%02d:%02d", minutes, seconds);
    }
    
    @Override
    protected void onDestroy() {
        super.onDestroy();
        
        // 注：不要在这里 release audioAnalyzer，因为分析可能还在进行中
        // audioAnalyzer 会在分析完成后自动清理资源
        // if (audioAnalyzer != null) {
        //     audioAnalyzer.release();
        // }
        
        // 清理临时文件（延迟执行，等待分析完成）
        if (selectedAudioPath != null) {
            final String pathToDelete = selectedAudioPath;
            new android.os.Handler().postDelayed(() -> {
                File tempFile = new File(pathToDelete);
                if (tempFile.exists()) {
                    tempFile.delete();
                    Log.e(TAG, "Temp file deleted: " + pathToDelete);
                }
            }, 5000); // 延迟5秒删除
        }
    }
}
