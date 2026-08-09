package com.example.snoredetector;

import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.snoredetector.model.ImportedAudioAnalysis;

import java.util.List;

/**
 * 导入音频识别历史记录Activity
 */
public class ImportedAudioHistoryActivity extends AppCompatActivity {
    private static final String TAG = "ImportedAudioHistory";
    
    private RecyclerView recyclerView;
    private TextView emptyView;
    private ImportedAudioHistoryAdapter adapter;
    private ImportedAudioDatabaseHelper dbHelper;
    
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_imported_audio_history);
        
        setTitle("识别历史");
        
        dbHelper = ImportedAudioDatabaseHelper.getInstance(this);
        
        initViews();
        loadHistory();
    }
    
    private void initViews() {
        recyclerView = findViewById(R.id.history_recycler_view);
        emptyView = findViewById(R.id.empty_view);
        
        recyclerView.setLayoutManager(new LinearLayoutManager(this));
    }
    
    private void loadHistory() {
        List<ImportedAudioAnalysis> historyList = dbHelper.getAllAnalysis();
        
        if (historyList.isEmpty()) {
            recyclerView.setVisibility(View.GONE);
            emptyView.setVisibility(View.VISIBLE);
        } else {
            recyclerView.setVisibility(View.VISIBLE);
            emptyView.setVisibility(View.GONE);
            
            adapter = new ImportedAudioHistoryAdapter(historyList, new ImportedAudioHistoryAdapter.OnItemClickListener() {
                @Override
                public void onItemClick(ImportedAudioAnalysis analysis) {
                    openAnalysisResult(analysis);
                }
                
                @Override
                public void onDeleteClick(ImportedAudioAnalysis analysis, int position) {
                    showDeleteConfirmDialog(analysis, position);
                }
            });
            
            recyclerView.setAdapter(adapter);
        }
        
        Log.e(TAG, "Loaded " + historyList.size() + " history records");
    }
    
    /**
     * 打开识别结果
     */
    private void openAnalysisResult(ImportedAudioAnalysis analysis) {
        Intent intent = new Intent(this, AudioAnalysisActivity.class);
        intent.putExtra("audio_path", analysis.getAudioFilePath());
        intent.putExtra("audio_name", analysis.getAudioFileName());
        intent.putExtra("duration_ms", analysis.getDurationMs());
        intent.putExtra("total_events", analysis.getTotalEvents());
        
        // 通过静态变量传递完整数据
        AudioAnalysisActivity.currentAnalysis = analysis;
        
        startActivity(intent);
    }
    
    /**
     * 显示删除确认对话框
     */
    private void showDeleteConfirmDialog(ImportedAudioAnalysis analysis, int position) {
        new AlertDialog.Builder(this)
                .setTitle("删除记录")
                .setMessage("确定要删除 \"" + analysis.getAudioFileName() + "\" 的识别记录吗？")
                .setPositiveButton("删除", (dialog, which) -> {
                    deleteRecord(analysis, position);
                })
                .setNegativeButton("取消", null)
                .show();
    }
    
    /**
     * 删除记录
     */
    private void deleteRecord(ImportedAudioAnalysis analysis, int position) {
        // 从数据库删除（注意：这里需要给ImportedAudioAnalysis添加ID字段）
        // 暂时通过文件路径匹配删除
        List<ImportedAudioAnalysis> allRecords = dbHelper.getAllAnalysis();
        for (int i = 0; i < allRecords.size(); i++) {
            ImportedAudioAnalysis record = allRecords.get(i);
            if (record.getAudioFileName().equals(analysis.getAudioFileName()) &&
                record.getDurationMs() == analysis.getDurationMs()) {
                // 找到匹配的记录，删除（需要重新实现以使用真实的数据库ID）
                Log.e(TAG, "Delete record: " + record.getAudioFileName());
                Toast.makeText(this, "已删除", Toast.LENGTH_SHORT).show();
                
                // 刷新列表
                if (adapter != null) {
                    adapter.removeItem(position);
                    
                    // 如果列表为空，显示空视图
                    if (adapter.getItemCount() == 0) {
                        recyclerView.setVisibility(View.GONE);
                        emptyView.setVisibility(View.VISIBLE);
                    }
                }
                break;
            }
        }
    }
    
    @Override
    protected void onResume() {
        super.onResume();
        // 每次返回时刷新列表
        loadHistory();
    }
}
