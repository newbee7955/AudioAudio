package com.example.snoredetector;

import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import com.example.snoredetector.model.MultimodalFrameEvent;
import com.example.snoredetector.model.VideoDetectionResult;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class DetectionResultDialog extends Dialog {
    private final VideoDetectionResult result;
    private final MediaJobs.Job job;
    private final Runnable playOriginal;
    private AlertDialog child;

    DetectionResultDialog(Context ctx, VideoDetectionResult result, MediaJobs.Job job, Runnable playOriginal) {
        super(ctx);
        this.result = result;
        this.job = job;
        this.playOriginal = playOriginal;
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.dialog_detection_result);
        setTitle("视频分析结果");
        TextView summary = findViewById(R.id.summary_text);
        summary.setText(String.format(Locale.getDefault(),"%s\n已处理 %d 帧，其中 %d 帧检测到物体\n音轨 · %s",
                result.getVideoName(),result.getTotalFrames(),result.getDetectedFrames(),result.getAudioStatus()));
        StringBuilder details = new StringBuilder();
        for (VideoDetectionResult.DetectedObject o : result.getDetectedObjects()) {
            details.append(String.format(Locale.getDefault(),"%s · %d 次 · %.1f–%.1f 秒\n",o.objectType,
                    o.occurrenceCount,o.firstSeenTime / 1000.0,o.lastSeenTime / 1000.0));
        }
        ((TextView)findViewById(R.id.details_text)).setText(details.length() == 0 ? "未检测到可保存的物体" : details.toString());
        findViewById(R.id.video_play_button).setOnClickListener(v -> playOriginal.run());
        findViewById(R.id.video_timeline_button).setOnClickListener(v -> timeline());
        findViewById(R.id.video_gallery_button).setOnClickListener(v -> getContext().startActivity(
                new Intent(getContext(),ImageGalleryActivity.class).putExtra("folder_path",job.resultDir).putExtra("video_name",job.name)));
        findViewById(R.id.btn_ai_report).setOnClickListener(v -> MultimodalAnalysisManager.getInstance(getContext())
                .generateVideoMultimodalReport(result,new MultimodalAnalysisManager.AnalysisCallback() {
                    @Override public void onSuccess(String report) {
                        if (isShowing()) child = new AlertDialog.Builder(getContext()).setTitle("音视频分析报告")
                                .setMessage(report).setPositiveButton("关闭",null).show();
                    }
                    @Override public void onError(String message) {
                        if (isShowing()) android.widget.Toast.makeText(getContext(),message,android.widget.Toast.LENGTH_SHORT).show();
                    }
                }));
        findViewById(R.id.close_button).setOnClickListener(v -> dismiss());
    }

    private void timeline() {
        ArrayList<Long> pages = new ArrayList<>();
        pages.add(-1L);
        child = new AlertDialog.Builder(getContext()).setTitle("音视频时间线").setMessage("")
                .setNegativeButton("上一页",null).setPositiveButton("下一页",null).setNeutralButton("关闭",null).show();
        showPage(pages);
    }

    private void showPage(ArrayList<Long> pages) {
        try {
            List<MultimodalFrameEvent> frames = VideoResultArchive.frames(getContext(),job.id,pages.get(pages.size()-1),21,false);
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < Math.min(20,frames.size()); i++) {
                MultimodalFrameEvent e = frames.get(i);
                text.append(String.format(Locale.getDefault(),"%.1f 秒  ",e.getTimestampMs() / 1000.0));
                if (e.getAudioDetection() == null) text.append(e.getAudioStatus());
                else text.append(String.format(Locale.getDefault(),"%s %.0f%%",e.getAudioDetection().label,e.getAudioDetection().confidence * 100));
                for (YoloV8Detector.Detection d : e.getVisualDetections()) text.append(" · ").append(d.label);
                text.append("\n");
            }
            child.setMessage(text.length() == 0 ? "没有时间窗记录" : text.toString());
            android.widget.Button previous = child.getButton(AlertDialog.BUTTON_NEGATIVE), next = child.getButton(AlertDialog.BUTTON_POSITIVE);
            previous.setEnabled(pages.size() > 1);
            next.setEnabled(frames.size() > 20);
            previous.setOnClickListener(v -> { pages.remove(pages.size()-1); showPage(pages); });
            next.setOnClickListener(v -> { pages.add(frames.get(19).getTimestampMs()); showPage(pages); });
        } catch (org.json.JSONException error) { child.setMessage("无法读取此页记录"); }
    }
    @Override public void dismiss() {
        if (child != null) child.dismiss();
        super.dismiss();
    }
}
