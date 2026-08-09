package com.example.snoredetector;

import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;

import com.example.snoredetector.model.VideoDetectionResult;

import java.util.Locale;

public class DetectionResultDialog extends Dialog {
    
    private VideoDetectionResult result;
    
    public DetectionResultDialog(@NonNull Context context, VideoDetectionResult result) {
        super(context);
        this.result = result;
    }
    
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.dialog_detection_result);
        
        setTitle("检测结果");
        
        TextView summaryText = findViewById(R.id.summary_text);
        TextView detailsText = findViewById(R.id.details_text);
        View closeButton = findViewById(R.id.close_button);
        
        // 设置摘要
        String summary = String.format(Locale.getDefault(),
            "视频: %s\n处理帧数: %d\n检测到物体的帧数: %d\n发现物体种类: %d",
            result.getVideoName(),
            result.getTotalFrames(),
            result.getDetectedFrames(),
            result.getDetectedObjects().size());
        summaryText.setText(summary);
        
        // 设置详细信息
        StringBuilder details = new StringBuilder();
        if (result.getDetectedObjects().isEmpty()) {
            details.append("未检测到任何物体");
        } else {
            for (VideoDetectionResult.DetectedObject obj : result.getDetectedObjects()) {
                details.append(String.format(Locale.getDefault(),
                    "━━━━━━━━━━━━━━━━\n" +
                    "物体: %s\n" +
                    "首次出现: %d秒\n" +
                    "持续时间: %d秒\n" +
                    "出现次数: %d次\n" +
                    "保存路径: %s\n\n",
                    obj.objectType,
                    obj.firstSeenTime / 1000,
                    obj.getDuration() / 1000,
                    obj.occurrenceCount,
                    obj.savedImagePath));
            }
        }
        detailsText.setText(details.toString());
        
        View aiReportButton = findViewById(R.id.btn_ai_report);
        if (aiReportButton != null) {
            aiReportButton.setOnClickListener(v -> {
                android.widget.Toast.makeText(getContext(), "正在生成音视频多模态 AI 报告...", android.widget.Toast.LENGTH_SHORT).show();
                MultimodalAnalysisManager.getInstance(getContext())
                    .generateVideoMultimodalReport(result, new MultimodalAnalysisManager.AnalysisCallback() {
                        @Override
                        public void onSuccess(String resultMarkdown) {
                            new androidx.appcompat.app.AlertDialog.Builder(getContext())
                                .setTitle("🤖 音视频多模态 AI 分析报告")
                                .setMessage(resultMarkdown)
                                .setPositiveButton("确定", null)
                                .show();
                        }

                        @Override
                        public void onError(String errorMessage) {
                            android.widget.Toast.makeText(getContext(), errorMessage, android.widget.Toast.LENGTH_LONG).show();
                        }
                    });
            });
        }

        closeButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
            }
        });
    }
}
