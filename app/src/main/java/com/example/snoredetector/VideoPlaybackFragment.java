package com.example.snoredetector;

import android.app.Dialog;
import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.MediaController;
import android.widget.TextView;
import android.widget.VideoView;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentManager;

/** Reopen this report's persisted document, even when another file is selected in the video tab. */
public final class VideoPlaybackFragment extends DialogFragment {
    private VideoView video;
    private MediaController controls;
    private boolean prepared, playOnResume = true;
    private int position;

    static void openPlayer(FragmentManager manager, String jobId) {
        if (manager.isStateSaved() || manager.findFragmentByTag("original-video") != null) return;
        VideoPlaybackFragment player = new VideoPlaybackFragment();
        Bundle args = new Bundle();
        args.putString(MediaJobs.EXTRA_JOB_ID,jobId);
        player.setArguments(args);
        player.show(manager,"original-video");
    }

    @NonNull @Override public Dialog onCreateDialog(Bundle saved) {
        MediaJobs.Job job = MediaJobs.find(requireContext(),requireArguments().getString(MediaJobs.EXTRA_JOB_ID));
        AlertDialog.Builder dialog = new AlertDialog.Builder(requireContext()).setPositiveButton("返回分析结果",null);
        if (job == null || !job.done()) return dialog.setMessage("找不到这份视频分析记录").create();
        if (saved != null) {
            position = saved.getInt("position");
            playOnResume = saved.getBoolean("playing",true);
        }
        FrameLayout frame = new FrameLayout(requireContext());
        int height = (int) (240 * getResources().getDisplayMetrics().density);
        frame.setMinimumHeight(height);
        video = new VideoView(requireContext());
        video.setId(R.id.result_video_player);
        frame.addView(video,new FrameLayout.LayoutParams(-1,height,android.view.Gravity.CENTER));
        TextView error = new TextView(requireContext());
        error.setGravity(android.view.Gravity.CENTER);
        error.setVisibility(View.GONE);
        frame.addView(error,new FrameLayout.LayoutParams(-1,height));
        controls = new MediaController(requireContext());
        video.setMediaController(controls);
        controls.setAnchorView(video);
        video.setOnPreparedListener(mp -> {
            if (video == null) return;
            prepared = true;
            video.seekTo(position);
            if (isResumed() && playOnResume) video.start();
            controls.show(3000);
        });
        video.setOnErrorListener((mp,what,extra) -> {
            prepared = false;
            if (video != null) {
                video.setVisibility(View.GONE);
                error.setText("无法播放原视频，请确认文件仍在原位置且可读取");
                error.setVisibility(View.VISIBLE);
            }
            return true;
        });
        try { video.setVideoURI(job.uri); }
        catch (RuntimeException unavailable) {
            video.setVisibility(View.GONE);
            error.setText("无法读取原视频");
            error.setVisibility(View.VISIBLE);
        }
        return dialog.setTitle(job.name).setView(frame).create();
    }

    @Override public void onResume() {
        super.onResume();
        if (prepared && playOnResume) video.start();
    }
    @Override public void onPause() {
        if (video != null && prepared) {
            playOnResume = video.isPlaying();
            position = video.getCurrentPosition();
            video.pause();
        }
        super.onPause();
    }
    @Override public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("position",prepared && video != null ? video.getCurrentPosition() : position);
        out.putBoolean("playing",prepared && video != null && isResumed() ? video.isPlaying() : playOnResume);
    }
    @Override public void onDestroyView() {
        prepared = false;
        if (controls != null) { controls.hide(); controls = null; }
        if (video != null) {
            video.setOnPreparedListener(null);
            video.setOnErrorListener(null);
            video.stopPlayback();
            video = null;
        }
        super.onDestroyView();
    }
}
