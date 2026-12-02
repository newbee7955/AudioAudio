package com.example.snoredetector;

import android.os.Bundle;
import android.os.Environment;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class VideoDetectionHistoryActivity extends AppCompatActivity {

    private RecyclerView historyRecyclerView;
    private TextView emptyView;
    private HistoryAdapter adapter;
    private List<HistoryItem> historyItems;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_video_detection_history);

        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle("检测历史");
        }

        historyRecyclerView = findViewById(R.id.history_recycler_view);
        emptyView = findViewById(R.id.empty_view);

        historyRecyclerView.setLayoutManager(new LinearLayoutManager(this));
        
        loadHistory();
    }

    private void loadHistory() {
        historyItems = new ArrayList<>();
        
        // 获取保存目录
        File picturesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES);
        File detectionDir = new File(picturesDir, "SnoreDetector/VideoDetections");
        
        if (detectionDir.exists() && detectionDir.isDirectory()) {
            File[] videoDirs = detectionDir.listFiles();
            if (videoDirs != null && videoDirs.length > 0) {
                // 按修改时间排序
                Arrays.sort(videoDirs, new Comparator<File>() {
                    @Override
                    public int compare(File f1, File f2) {
                        return Long.compare(f2.lastModified(), f1.lastModified());
                    }
                });
                
                for (File videoDir : videoDirs) {
                    if (videoDir.isDirectory()) {
                        int imageCount = 0;
                        File[] images = videoDir.listFiles();
                        if (images != null) {
                            imageCount = images.length;
                        }
                        
                        HistoryItem item = new HistoryItem();
                        item.videoName = videoDir.getName();
                        item.detectionTime = new Date(videoDir.lastModified());
                        item.imageCount = imageCount;
                        item.folderPath = videoDir.getAbsolutePath();
                        
                        historyItems.add(item);
                    }
                }
            }
        }
        
        if (historyItems.isEmpty()) {
            emptyView.setVisibility(View.VISIBLE);
            historyRecyclerView.setVisibility(View.GONE);
        } else {
            emptyView.setVisibility(View.GONE);
            historyRecyclerView.setVisibility(View.VISIBLE);
            adapter = new HistoryAdapter(historyItems);
            historyRecyclerView.setAdapter(adapter);
        }
    }

    @Override
    public boolean onSupportNavigateUp() {
        finish();
        return true;
    }

    static class HistoryItem {
        String videoName;
        Date detectionTime;
        int imageCount;
        String folderPath;
    }

    class HistoryAdapter extends RecyclerView.Adapter<HistoryAdapter.ViewHolder> {
        
        private List<HistoryItem> items;
        private SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault());
        
        HistoryAdapter(List<HistoryItem> items) {
            this.items = items;
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_video_detection_history, parent, false);
            return new ViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            HistoryItem item = items.get(position);
            
            holder.videoNameText.setText(item.videoName);
            holder.detectionTimeText.setText("检测时间: " + dateFormat.format(item.detectionTime));
            holder.imageCountText.setText("检测图片: " + item.imageCount + " 张");
            
            holder.viewButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    // 打开图片画廊
                    android.content.Intent intent = new android.content.Intent(v.getContext(), ImageGalleryActivity.class);
                    intent.putExtra("folder_path", item.folderPath);
                    intent.putExtra("video_name", item.videoName);
                    v.getContext().startActivity(intent);
                }
            });
            
            holder.deleteButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    deleteHistoryItem(item);
                }
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        class ViewHolder extends RecyclerView.ViewHolder {
            TextView videoNameText;
            TextView detectionTimeText;
            TextView imageCountText;
            MaterialButton viewButton;
            MaterialButton deleteButton;

            ViewHolder(View itemView) {
                super(itemView);
                videoNameText = itemView.findViewById(R.id.video_name_text);
                detectionTimeText = itemView.findViewById(R.id.detection_time_text);
                imageCountText = itemView.findViewById(R.id.image_count_text);
                viewButton = itemView.findViewById(R.id.view_button);
                deleteButton = itemView.findViewById(R.id.delete_button);
            }
        }
    }

    private void deleteHistoryItem(HistoryItem item) {
        new androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("删除确认")
            .setMessage("确定要删除这条检测记录吗？")
            .setPositiveButton("删除", (dialog, which) -> {
                // 删除文件夹
                File folder = new File(item.folderPath);
                if (deleteRecursive(folder)) {
                    int position = historyItems.indexOf(item);
                    if (position >= 0) {
                        historyItems.remove(position);
                        adapter.notifyItemRemoved(position);
                    }
                    
                    if (historyItems.isEmpty()) {
                        emptyView.setVisibility(View.VISIBLE);
                        historyRecyclerView.setVisibility(View.GONE);
                    }
                    
                    android.widget.Toast.makeText(this, "已删除", android.widget.Toast.LENGTH_SHORT).show();
                } else {
                    android.widget.Toast.makeText(this, "删除失败", android.widget.Toast.LENGTH_SHORT).show();
                }
            })
            .setNegativeButton("取消", null)
            .show();
    }

    private boolean deleteRecursive(File fileOrDirectory) {
        android.util.Log.e("VideoHistory", "Deleting: " + fileOrDirectory.getAbsolutePath() + ", isDir: " + fileOrDirectory.isDirectory());
            
        if (fileOrDirectory.isDirectory()) {
            File[] files = fileOrDirectory.listFiles();
            if (files != null) {
                android.util.Log.e("VideoHistory", "  Contains " + files.length + " items");
                for (File child : files) {
                    if (!deleteRecursive(child)) {
                        android.util.Log.e("VideoHistory", "Failed to delete child: " + child.getName());
                        // 继续删除其他文件
                    }
                }
            } else {
                android.util.Log.e("VideoHistory", "  listFiles() returned null");
            }
        }
            
        boolean deleted = fileOrDirectory.delete();
        android.util.Log.e("VideoHistory", "  Delete result: " + deleted);
        return deleted;
    }
}
