package com.example.snoredetector;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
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
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import com.google.android.material.button.MaterialButton;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class VideoDetectionFragment extends Fragment {
    private MediaJobControls controls;
    private boolean prepared, wantsPlayback = true;
    private int position, generation;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ActivityResultLauncher<Intent> picker = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                Intent selected = result.getData();
                if (result.getResultCode() == Activity.RESULT_OK && selected != null && selected.getData() != null && controls != null) {
                    wantsPlayback = true;
                    position = 0;
                    controls.select(selected.getData());
                }
            });
    private Uri previewUri;
    private VideoView video;
    private DetectionOverlayView overlay;
    private ImageView play;
    private View root;
    private PreviewSession session;

    @Override public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle state) {
        return inflater.inflate(R.layout.fragment_video_detection,container,false);
    }

    @Override public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        super.onViewCreated(view,state);
        root = view;
        video = view.findViewById(R.id.video_preview);
        overlay = view.findViewById(R.id.detection_overlay);
        play = view.findViewById(R.id.play_pause_button);
        if (state != null) {
            position = state.getInt("preview_position",0);
            wantsPlayback = state.getBoolean("preview_play",true);
        }
        controls = new MediaJobControls(requireContext(),getViewLifecycleOwner(),"video",this::render);
        view.findViewById(R.id.select_video_button).setOnClickListener(v -> {
            try { picker.launch(MediaJobs.picker(true)); }
            catch (android.content.ActivityNotFoundException error) { Toast.makeText(requireContext(),"未找到系统文件选择器",Toast.LENGTH_SHORT).show(); }
        });
        view.findViewById(R.id.start_detection_button).setOnClickListener(v -> controls.act());
        view.findViewById(R.id.view_history_button).setOnClickListener(v -> controls.history());
        play.setOnClickListener(v -> toggle());
        video.setOnClickListener(v -> toggle());
        controls.restore(state);
        getParentFragmentManager().setFragmentResultListener(MediaJobs.VIDEO_JOB_REQUEST,getViewLifecycleOwner(),
                (key,args) -> controls.open(args.getString(MediaJobs.EXTRA_JOB_ID)));
    }

    private void render() {
        MediaJobs.Job job = controls.job;
        boolean active = job != null && job.active();
        root.findViewById(R.id.select_video_button).setEnabled(!active);
        MaterialButton action = root.findViewById(R.id.start_detection_button);
        action.setEnabled(controls.uri != null);
        action.setText(controls.actionLabel());
        ProgressBar bar = root.findViewById(R.id.detection_progress);
        bar.setVisibility(active ? View.VISIBLE : View.GONE);
        if (job != null) bar.setProgress(job.progress);
        TextView status = root.findViewById(R.id.status_text);
        if (job != null) status.setText(job.name + " · " + job.detail + (active ? " " + job.progress + "%" : ""));
        else status.setText(controls.uri == null ? "等待选择视频文件" : "已选择 " + controls.name);
        if (controls.uri == null ? previewUri != null : !controls.uri.equals(previewUri)) showPreview(controls.uri);
    }

    private void showPreview(Uri uri) {
        stopOverlay();
        final int token = ++generation;
        prepared = false;
        video.stopPlayback();
        previewUri = uri;
        int visible = uri == null ? View.GONE : View.VISIBLE;
        root.findViewById(R.id.empty_preview_hint).setVisibility(uri == null ? View.VISIBLE : View.GONE);
        video.setVisibility(visible);
        overlay.setVisibility(visible);
        play.setVisibility(visible);
        if (uri == null) return;
        video.setOnPreparedListener(mp -> {
            if (video == null || generation != token) return;
            prepared = true;
            int w = mp.getVideoWidth(), h = mp.getVideoHeight();
            if (w > 0 && h > 0) {
                View container = root.findViewById(R.id.video_container);
                float density = getResources().getDisplayMetrics().density;
                ViewGroup.LayoutParams params = container.getLayoutParams();
                params.height = (int)Math.max(240 * density,Math.min(800 * density,container.getWidth() * (h / (float)w)));
                container.setLayoutParams(params);
                overlay.setVideoSize(w,h);
            }
            mp.setLooping(true);
            video.seekTo(position);
            updatePlayback();
        });
        video.setOnErrorListener((mp,what,extra) -> {
            if (video != null && generation == token) {
                prepared = false;
                stopOverlay();
                Toast.makeText(requireContext(),"无法预览这段视频",Toast.LENGTH_SHORT).show();
            }
            return true;
        });
        video.setVideoURI(uri);
    }

    private void toggle() { if (prepared) { wantsPlayback = !wantsPlayback; updatePlayback(); } }

    private void updatePlayback() {
        if (!prepared || video == null) return;
        if (isResumed() && wantsPlayback) {
            video.start();
            play.setImageResource(android.R.drawable.ic_media_pause);
            if (session == null) {
                session = new PreviewSession(requireContext().getApplicationContext(),previewUri);
                main.post(tick);
            }
        } else {
            video.pause();
            play.setImageResource(android.R.drawable.ic_media_play);
            stopOverlay();
        }
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            PreviewSession current = session;
            if (video == null || current == null) return;
            int timeMs = video.getCurrentPosition(); // VideoView belongs to the main thread.
            current.request(timeMs, detections -> {
                if (session == current && overlay != null) overlay.updateDetections(detections);
            });
            main.postDelayed(this,200);
        }
    };

    private void stopOverlay() {
        main.removeCallbacks(tick);
        if (session != null) { session.close(); session = null; }
        if (overlay != null) overlay.clearDetections();
    }

    @Override public void onResume() { super.onResume(); if (controls != null) { controls.refresh(); updatePlayback(); } }
    @Override public void onPause() {
        if (video != null && prepared) { position = video.getCurrentPosition(); video.pause(); }
        stopOverlay();
        super.onPause();
    }
    @Override public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        if (controls != null) controls.save(out);
        out.putInt("preview_position",video != null && prepared ? video.getCurrentPosition() : position);
        out.putBoolean("preview_play",wantsPlayback);
    }
    @Override public void onDestroyView() {
        ++generation;
        stopOverlay();
        controls.close();
        controls = null;
        video.setOnPreparedListener(null);
        video.setOnErrorListener(null);
        video.stopPlayback();
        prepared = false;
        previewUri = null;
        root = null; video = null; play = null; overlay = null;
        super.onDestroyView();
    }

    /** Both initialization and release are queued on the same executor as the native inference. */
    private static final class PreviewSession {
        interface Sink { void display(List<YoloV8Detector.Detection> detections); }
        private final ExecutorService thread = Executors.newSingleThreadExecutor();
        private final Handler main = new Handler(Looper.getMainLooper());
        private final Context ctx;
        private final Uri uri;
        private MediaMetadataRetriever retriever;
        private YoloV8Detector detector;
        private volatile boolean closed;
        private boolean busy, failed;

        PreviewSession(Context ctx, Uri uri) { this.ctx = ctx; this.uri = uri; }
        void request(long ms, Sink sink) {
            if (closed || busy || failed) return;
            busy = true;
            thread.execute(() -> {
                Bitmap frame = null;
                try {
                    if (closed) return;
                    if (retriever == null) {
                        retriever = new MediaMetadataRetriever();
                        retriever.setDataSource(ctx,uri);
                        detector = new YoloV8Detector(ctx);
                    }
                    frame = retriever.getFrameAtTime(ms*1000,MediaMetadataRetriever.OPTION_CLOSEST);
                    List<YoloV8Detector.Detection> result = frame == null ? Collections.emptyList() : detector.detect(frame);
                    main.post(() -> { if (!closed) sink.display(result); });
                } catch (Exception e) {
                    android.util.Log.w("VideoPreview","无法检测预览画面",e);
                    main.post(() -> failed = true);
                } finally {
                    if (frame != null) frame.recycle();
                    main.post(() -> busy = false);
                }
            });
        }
        void close() {
            closed = true;
            thread.execute(() -> {
                if (detector != null) detector.close();
                if (retriever != null) {
                    try { retriever.release(); } catch (Exception ignored) {}
                }
            });
            thread.shutdown();
        }
    }
}
