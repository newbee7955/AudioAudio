package com.example.snoredetector;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

public class ImageGalleryActivity extends AppCompatActivity {

    private RecyclerView imageRecyclerView;
    private TextView emptyView;
    private ImageAdapter adapter;
    private List<File> imageFiles;
    private String folderPath;
    private String videoName;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_image_gallery);

        folderPath = getIntent().getStringExtra("folder_path");
        videoName = getIntent().getStringExtra("video_name");

        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle(videoName != null ? videoName : "检测图片");
        }

        imageRecyclerView = findViewById(R.id.image_recycler_view);
        emptyView = findViewById(R.id.empty_view);

        // 网格布局，3列
        imageRecyclerView.setLayoutManager(new GridLayoutManager(this, 3));
        
        loadImages();
    }

    private void loadImages() {
        imageFiles = new ArrayList<>();
        
        if (folderPath != null) {
            File folder = new File(folderPath);
            if (folder.exists() && folder.isDirectory()) {
                File[] files = folder.listFiles((dir, name) -> 
                    name.toLowerCase().endsWith(".jpg") || 
                    name.toLowerCase().endsWith(".jpeg") || 
                    name.toLowerCase().endsWith(".png"));
                
                if (files != null && files.length > 0) {
                    // 按文件名排序
                    Arrays.sort(files, new Comparator<File>() {
                        @Override
                        public int compare(File f1, File f2) {
                            return f1.getName().compareTo(f2.getName());
                        }
                    });
                    
                    imageFiles.addAll(Arrays.asList(files));
                }
            }
        }
        
        if (imageFiles.isEmpty()) {
            emptyView.setVisibility(View.VISIBLE);
            imageRecyclerView.setVisibility(View.GONE);
        } else {
            emptyView.setVisibility(View.GONE);
            imageRecyclerView.setVisibility(View.VISIBLE);
            adapter = new ImageAdapter(imageFiles);
            imageRecyclerView.setAdapter(adapter);
        }
    }

    @Override
    public boolean onSupportNavigateUp() {
        finish();
        return true;
    }

    class ImageAdapter extends RecyclerView.Adapter<ImageAdapter.ViewHolder> {
        
        private List<File> images;
        
        ImageAdapter(List<File> images) {
            this.images = images;
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_detection_image, parent, false);
            return new ViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            File imageFile = images.get(position);
            
            // 加载缩略图
            loadThumbnail(imageFile, holder.imageView);
            
            // 提取文件名中的信息
            String fileName = imageFile.getName();
            String info = parseFileName(fileName);
            holder.infoText.setText(info);
            
            // 点击查看大图
            holder.itemView.setOnClickListener(v -> showFullImage(imageFile));
        }

        @Override
        public int getItemCount() {
            return images.size();
        }

        private void loadThumbnail(File imageFile, ImageView imageView) {
            try {
                // 计算缩略图尺寸
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(imageFile.getAbsolutePath(), options);
                
                int sampleSize = 1;
                int targetSize = 300; // 目标尺寸
                while (options.outWidth / sampleSize > targetSize || 
                       options.outHeight / sampleSize > targetSize) {
                    sampleSize *= 2;
                }
                
                options.inSampleSize = sampleSize;
                options.inJustDecodeBounds = false;
                
                Bitmap thumbnail = BitmapFactory.decodeFile(imageFile.getAbsolutePath(), options);
                imageView.setImageBitmap(thumbnail);
            } catch (Exception e) {
                imageView.setImageResource(android.R.drawable.ic_menu_gallery);
            }
        }

        private String parseFileName(String fileName) {
            // 文件名格式: objectType_frameXXXX_XXs.jpg
            String[] parts = fileName.replace(".jpg", "").replace(".jpeg", "").split("_");
            if (parts.length >= 3) {
                String objectType = parts[0].replace("_", " ");
                String time = parts[parts.length - 1];
                return objectType + "\n" + time;
            }
            return fileName;
        }

        private void showFullImage(File imageFile) {
            View dialogView = LayoutInflater.from(ImageGalleryActivity.this)
                .inflate(R.layout.dialog_full_image, null);
            
            ImageView fullImageView = dialogView.findViewById(R.id.full_image_view);
            TextView fileNameText = dialogView.findViewById(R.id.file_name_text);
            
            // 加载完整图片
            try {
                Bitmap fullImage = BitmapFactory.decodeFile(imageFile.getAbsolutePath());
                fullImageView.setImageBitmap(fullImage);
                fileNameText.setText(imageFile.getName());
            } catch (Exception e) {
                Toast.makeText(ImageGalleryActivity.this, 
                    "无法加载图片", Toast.LENGTH_SHORT).show();
                return;
            }
            
            new MaterialAlertDialogBuilder(ImageGalleryActivity.this)
                .setView(dialogView)
                .setPositiveButton("关闭", null)
                .setNeutralButton("删除", (dialog, which) -> {
                    deleteImage(imageFile, images.indexOf(imageFile));
                })
                .show();
        }

        private void deleteImage(File imageFile, int position) {
            if (imageFile.delete()) {
                images.remove(position);
                notifyItemRemoved(position);
                Toast.makeText(ImageGalleryActivity.this, 
                    "已删除", Toast.LENGTH_SHORT).show();
                
                if (images.isEmpty()) {
                    emptyView.setVisibility(View.VISIBLE);
                    imageRecyclerView.setVisibility(View.GONE);
                }
            } else {
                Toast.makeText(ImageGalleryActivity.this, 
                    "删除失败", Toast.LENGTH_SHORT).show();
            }
        }

        class ViewHolder extends RecyclerView.ViewHolder {
            ImageView imageView;
            TextView infoText;

            ViewHolder(View itemView) {
                super(itemView);
                imageView = itemView.findViewById(R.id.detection_image);
                infoText = itemView.findViewById(R.id.image_info_text);
            }
        }
    }
}
