package com.example.snoredetector;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;
import android.view.ViewGroup;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.example.snoredetector.model.VideoDetectionResult;
import com.google.android.material.button.MaterialButton;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

public class VideoDetectionFragment extends Fragment {

    private static final int REQUEST_VIDEO_PICK = 101;
    
    private MaterialButton selectVideoButton;
    private MaterialButton startDetectionButton;
    private MaterialButton viewHistoryButton;
    private TextView statusText;
    private ProgressBar detectionProgress;
    private View videoPreviewContainer;
    private View videoContainer;
    private VideoView videoPreview;
    private View emptyPreviewHint;
    private ImageView playPauseButton;
    private DetectionOverlayView detectionOverlay;
    
    private Uri selectedVideoUri;
    private ActivityResultLauncher<Intent> videoPickerLauncher;
    private VideoProcessor videoProcessor;
    private YoloV8Detector realtimeDetector; // 实时检测器
    private MediaMetadataRetriever frameRetriever; // 提取视频帧
    private Handler detectionHandler;
    private Runnable detectionRunnable;
    private boolean isProcessing = false;
    private boolean isVideoPlaying = false;
    private boolean isRealtimeDetectionEnabled = false; // 实时检测开关
    private volatile boolean isDetectionRunning = false; // 标记是否有检测任务正在执行
    private static final long DETECTION_INTERVAL_MS = 200; // 每200ms检测一次，减少延迟

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_video_detection, container, false);
        
        initViews(view);
        setupVideoPickerLauncher();
        checkPermissions();
        
        return view;
    }

    private void initViews(View view) {
        selectVideoButton = view.findViewById(R.id.select_video_button);
        startDetectionButton = view.findViewById(R.id.start_detection_button);
        viewHistoryButton = view.findViewById(R.id.view_history_button);
        statusText = view.findViewById(R.id.status_text);
        videoPreviewContainer = view.findViewById(R.id.video_preview_container);
        videoContainer = view.findViewById(R.id.video_container);
        detectionProgress = view.findViewById(R.id.detection_progress);
        videoPreview = view.findViewById(R.id.video_preview);
        emptyPreviewHint = view.findViewById(R.id.empty_preview_hint);
        playPauseButton = view.findViewById(R.id.play_pause_button);
        detectionOverlay = view.findViewById(R.id.detection_overlay);
        
        startDetectionButton.setEnabled(false);
        
        // 初始化实时检测相关组件
        detectionHandler = new Handler(Looper.getMainLooper());
        frameRetriever = new MediaMetadataRetriever();
        
        android.util.Log.e("VideoDetection", "Initializing realtime detector...");
        
        // 初始化YOLO检测器
        try {
            realtimeDetector = new YoloV8Detector(requireContext());
            android.util.Log.e("VideoDetection", "Realtime detector initialized successfully");
        } catch (IOException e) {
            android.util.Log.e("VideoDetection", "Failed to initialize detector", e);
            Toast.makeText(requireContext(), "初始化检测模型失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
        
        selectVideoButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selectVideo();
            }
        });
        
        startDetectionButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startDetection();
            }
        });
        
        viewHistoryButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                viewDetectionHistory();
            }
        });
        
        // 视频播放/暂停控制
        playPauseButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleVideoPlayback();
            }
        });
        
        // 视频点击控制
        videoPreview.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleVideoPlayback();
            }
        });
    }

    private void setupVideoPickerLauncher() {
        videoPickerLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                    selectedVideoUri = result.getData().getData();
                    if (selectedVideoUri != null) {
                        onVideoSelected(selectedVideoUri);
                    }
                }
            }
        );
    }

    private void checkPermissions() {
        if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.READ_EXTERNAL_STORAGE) 
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            }, 100);
        }
    }

    private void selectVideo() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("video/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        videoPickerLauncher.launch(Intent.createChooser(intent, "选择视频文件"));
    }

    private void onVideoSelected(Uri videoUri) {
        statusText.setText("视频已选择: " + videoUri.getLastPathSegment());
        startDetectionButton.setEnabled(true);
        
        // 显示视频预览
        showVideoPreview(videoUri);
        
        Toast.makeText(requireContext(), "视频已选择，点击开始检测", Toast.LENGTH_SHORT).show();
    }
    
    private void showVideoPreview(Uri videoUri) {
        try {
            // 清除之前的检测框
            if (detectionOverlay != null) {
                detectionOverlay.clearDetections();
            }
            
            // 隐藏空状态提示，显示视频
            emptyPreviewHint.setVisibility(View.GONE);
            videoPreview.setVisibility(View.VISIBLE);
            playPauseButton.setVisibility(View.VISIBLE);
            detectionOverlay.setVisibility(View.VISIBLE); // 显示检测层
            
            // 设置视频源
            videoPreview.setVideoURI(videoUri);
            
            // 设置完成监听
            videoPreview.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override
                public void onPrepared(MediaPlayer mp) {
                    // 获取视频尺寸
                    int videoWidth = mp.getVideoWidth();
                    int videoHeight = mp.getVideoHeight();
                    
                    android.util.Log.e("VideoDetection", "Video size: " + videoWidth + "x" + videoHeight);
                    
                    // 计算合适的容器高度
                    int containerWidth = videoContainer.getWidth();
                    float videoAspectRatio = (float) videoWidth / videoHeight;
                    int containerHeight = (int) (containerWidth / videoAspectRatio);
                    
                    // 限制最大高度为800dp，最小高度为240dp
                    float density = getResources().getDisplayMetrics().density;
                    int maxHeight = (int) (800 * density);
                    int minHeight = (int) (240 * density);
                    containerHeight = Math.max(minHeight, Math.min(maxHeight, containerHeight));
                    
                    android.util.Log.e("VideoDetection", "Container height: " + containerHeight);
                    
                    // 设置容器高度
                    ViewGroup.LayoutParams params = videoContainer.getLayoutParams();
                    params.height = containerHeight;
                    videoContainer.setLayoutParams(params);
                    
                    // 设置DetectionOverlay的视频尺寸，用于坐标缩放
                    if (detectionOverlay != null) {
                        detectionOverlay.setVideoSize(videoWidth, videoHeight);
                    }
                    
                    mp.setLooping(true); // 循环播放
                    videoPreview.start();
                    isVideoPlaying = true;
                    playPauseButton.setImageResource(android.R.drawable.ic_media_pause);
                    
                    // 清除之前的检测框
                    if (detectionOverlay != null) {
                        detectionOverlay.clearDetections();
                    }
                    
                    // 启动实时检测
                    startRealtimeDetection(videoUri);
                }
            });
            
            // 错误处理
            videoPreview.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer mp, int what, int extra) {
                    Toast.makeText(requireContext(), "视频加载失败", Toast.LENGTH_SHORT).show();
                    return true;
                }
            });
            
        } catch (Exception e) {
            Toast.makeText(requireContext(), "无法播放视频: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }
    
    private void toggleVideoPlayback() {
        if (videoPreview.getVisibility() != View.VISIBLE) {
            return;
        }
        
        if (isVideoPlaying) {
            videoPreview.pause();
            isVideoPlaying = false;
            playPauseButton.setImageResource(android.R.drawable.ic_media_play);
            // 暂停实时检测
            isRealtimeDetectionEnabled = false;
            // 清除检测框，避免暂停时保留旧框
            if (detectionOverlay != null) {
                detectionOverlay.clearDetections();
            }
        } else {
            videoPreview.start();
            isVideoPlaying = true;
            playPauseButton.setImageResource(android.R.drawable.ic_media_pause);
            // 恢复实时检测
            isRealtimeDetectionEnabled = true;
            if (detectionRunnable != null) {
                detectionHandler.postDelayed(detectionRunnable, DETECTION_INTERVAL_MS);
            }
        }
    }

    private void startDetection() {
        if (selectedVideoUri == null) {
            Toast.makeText(requireContext(), "请先选择视频", Toast.LENGTH_SHORT).show();
            return;
        }
        
        if (isProcessing) {
            Toast.makeText(requireContext(), "正在处理中，请稍候", Toast.LENGTH_SHORT).show();
            return;
        }
        
        // 初始化视频处理器
        try {
            if (videoProcessor == null) {
                videoProcessor = new VideoProcessor(requireContext());
            }
            
            isProcessing = true;
            statusText.setText("正在处理视频...");
            startDetectionButton.setEnabled(false);
            selectVideoButton.setEnabled(false);
            detectionProgress.setVisibility(View.VISIBLE);
            detectionProgress.setProgress(0);
            
            videoProcessor.processVideo(selectedVideoUri, new VideoProcessor.ProgressCallback() {
                @Override
                public void onProgress(int current, int total, String status) {
                    if (getActivity() != null) {
                        getActivity().runOnUiThread(() -> {
                            detectionProgress.setProgress(current);
                            statusText.setText(status);
                        });
                    }
                }

                @Override
                public void onComplete(VideoDetectionResult result) {
                    if (getActivity() != null) {
                        getActivity().runOnUiThread(() -> {
                            isProcessing = false;
                            detectionProgress.setVisibility(View.GONE);
                            selectVideoButton.setEnabled(true);
                            
                            String summary = String.format(Locale.getDefault(),
                                "检测完成！共处理 %d 帧，检测到 %d 种物体",
                                result.getTotalFrames(),
                                result.getDetectedObjects().size());
                            
                            statusText.setText(summary);
                            Toast.makeText(requireContext(), summary, Toast.LENGTH_LONG).show();
                            
                            // 显示检测结果详情
                            showDetectionResults(result);
                        });
                    }
                }

                @Override
                public void onError(String error) {
                    if (getActivity() != null) {
                        getActivity().runOnUiThread(() -> {
                            isProcessing = false;
                            detectionProgress.setVisibility(View.GONE);
                            selectVideoButton.setEnabled(true);
                            startDetectionButton.setEnabled(true);
                            
                            statusText.setText("检测失败: " + error);
                            Toast.makeText(requireContext(), error, Toast.LENGTH_LONG).show();
                        });
                    }
                }
            });
            
        } catch (IOException e) {
            isProcessing = false;
            Toast.makeText(requireContext(), "初始化检测模型失败: " + e.getMessage(), Toast.LENGTH_LONG).show();
            selectVideoButton.setEnabled(true);
            startDetectionButton.setEnabled(true);
        }
    }
    
    private void showDetectionResults(VideoDetectionResult result) {
        // 显示结果对话框
        DetectionResultDialog dialog = new DetectionResultDialog(requireContext(), result);
        dialog.show();
    }

    private void viewDetectionHistory() {
        Intent intent = new Intent(requireContext(), VideoDetectionHistoryActivity.class);
        startActivity(intent);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 100) {
            boolean allGranted = true;
            for (int result : grantResults) {
                if (result != PackageManager.PERMISSION_GRANTED) {
                    allGranted = false;
                    break;
                }
            }
            if (!allGranted) {
                Toast.makeText(requireContext(), "需要存储权限才能选择视频", Toast.LENGTH_LONG).show();
            }
        }
    }
    
    /**
     * 启动实时检测
     */
    private void startRealtimeDetection(Uri videoUri) {
        android.util.Log.e("VideoDetection", "========== startRealtimeDetection called ==========");
        android.util.Log.e("VideoDetection", "realtimeDetector is null? " + (realtimeDetector == null));
        
        if (realtimeDetector == null) {
            android.util.Log.e("VideoDetection", "realtimeDetector is null, cannot start detection!");
            return;
        }
        
        isRealtimeDetectionEnabled = true;
        android.util.Log.e("VideoDetection", "isRealtimeDetectionEnabled set to true");
        
        try {
            frameRetriever.setDataSource(requireContext(), videoUri);
            android.util.Log.e("VideoDetection", "frameRetriever.setDataSource success");
        } catch (Exception e) {
            android.util.Log.e("VideoDetection", "frameRetriever.setDataSource failed", e);
            Toast.makeText(requireContext(), "无法读取视频: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            return;
        }
        
        // 创建周期性检测任务
        android.util.Log.e("VideoDetection", "Creating detection runnable...");
        
        detectionRunnable = new Runnable() {
            @Override
            public void run() {
                if (!isRealtimeDetectionEnabled || !isVideoPlaying) {
                    return;
                }
                
                // 如果上一次检测还在运行，跳过本次检测
                if (isDetectionRunning) {
                    android.util.Log.e("VideoDetection", "Previous detection still running, skipping this frame");
                    // 继续调度下一次检测
                    if (isRealtimeDetectionEnabled) {
                        detectionHandler.postDelayed(this, DETECTION_INTERVAL_MS);
                    }
                    return;
                }
                
                // 标记检测任务开始
                isDetectionRunning = true;
                
                // 在后台线程执行检测
                new Thread(() -> {
                    try {
                        android.util.Log.e("VideoDetection", "========== Starting realtime detection ==========");
                        
                        // 获取当前播放位置
                        long currentPositionMs = videoPreview.getCurrentPosition();
                        long currentPositionUs = currentPositionMs * 1000;
                        
                        android.util.Log.e("VideoDetection", "Current position: " + currentPositionMs + "ms");
                        
                        // 提取当前帧
                        Bitmap frame = frameRetriever.getFrameAtTime(
                            currentPositionUs, 
                            MediaMetadataRetriever.OPTION_CLOSEST
                        );
                        
                        if (frame != null) {
                            android.util.Log.e("VideoDetection", "Frame extracted: " + frame.getWidth() + "x" + frame.getHeight());
                            
                            // 运行YOLO检测
                            List<YoloV8Detector.Detection> detections = realtimeDetector.detect(frame);
                            
                            android.util.Log.e("VideoDetection", "Detections found: " + detections.size());
                            
                            for (YoloV8Detector.Detection d : detections) {
                                android.util.Log.e("VideoDetection", String.format("  - %s (%.2f%%) at [%.1f, %.1f, %.1f, %.1f]",
                                    d.label, d.confidence * 100,
                                    d.boundingBox.left, d.boundingBox.top,
                                    d.boundingBox.right, d.boundingBox.bottom));
                            }
                            
                            // 在主线程更新UI
                            if (getActivity() != null) {
                                getActivity().runOnUiThread(() -> {
                                    android.util.Log.e("VideoDetection", "Updating overlay with " + detections.size() + " detections");
                                    // 无论是否有检测结果，都更新overlay（没有检测到时会清空旧框）
                                    detectionOverlay.updateDetections(detections);
                                });
                            }
                            
                            frame.recycle();
                        } else {
                            android.util.Log.e("VideoDetection", "Failed to extract frame at " + currentPositionMs + "ms");
                            // 提取帧失败时，清除旧的检测框
                            if (getActivity() != null) {
                                getActivity().runOnUiThread(() -> {
                                    detectionOverlay.clearDetections();
                                });
                            }
                        }
                    } catch (Exception e) {
                        android.util.Log.e("VideoDetection", "Realtime detection error", e);
                    } finally {
                        // 标记检测任务结束
                        isDetectionRunning = false;
                        android.util.Log.e("VideoDetection", "Detection task completed, isDetectionRunning=false");
                    }
                }).start();
                
                // 继续下一次检测
                if (isRealtimeDetectionEnabled) {
                    detectionHandler.postDelayed(this, DETECTION_INTERVAL_MS);
                }
            }
        };
        
        // 开始第一次检测
        android.util.Log.e("VideoDetection", "Posting first detection task with delay " + DETECTION_INTERVAL_MS + "ms");
        detectionHandler.postDelayed(detectionRunnable, DETECTION_INTERVAL_MS);
        android.util.Log.e("VideoDetection", "startRealtimeDetection completed");
    }
    
    /**
     * 停止实时检测
     */
    private void stopRealtimeDetection() {
        isRealtimeDetectionEnabled = false;
        if (detectionRunnable != null) {
            detectionHandler.removeCallbacks(detectionRunnable);
        }
        if (detectionOverlay != null) {
            detectionOverlay.clearDetections();
        }
    }
    
    @Override
    public void onDestroyView() {
        super.onDestroyView();
        
        // 停止实时检测
        stopRealtimeDetection();
        
        // 释放资源
        if (frameRetriever != null) {
            try {
                frameRetriever.release();
            } catch (Exception e) {
                android.util.Log.e("VideoDetectionFragment", "Error releasing retriever", e);
            }
        }
        
        // YoloV8Detector不需要释放，置空null即可
        realtimeDetector = null;
        
        if (videoProcessor != null) {
            videoProcessor.release();
            videoProcessor = null;
        }
    }
}
