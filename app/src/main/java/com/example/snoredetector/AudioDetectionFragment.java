package com.example.snoredetector;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Chronometer;
import android.widget.TextView;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import com.google.android.material.button.MaterialButton;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class AudioDetectionFragment extends Fragment {
    private View root;
    private MonitoringSession session;
    private boolean permissionPending, startWhenResumed;
    private boolean notificationsAvailable = true;
    private String permissionProblem = "";
    private final ActivityResultLauncher<String[]> permissionRequest = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                if (!permissionPending || !isAdded()) return;
                permissionPending = false;
                notificationsAvailable = NotificationHelper.canShow(requireContext());
                if (granted(Manifest.permission.RECORD_AUDIO)) {
                    startWhenResumed = true;
                    if (isResumed()) startIfReady();
                } else {
                    permissionProblem = "需要麦克风权限才能监听声音";
                    render();
                }
            });

    @Nullable @Override public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup parent, @Nullable Bundle state) {
        return inflater.inflate(R.layout.fragment_audio_detection, parent, false);
    }

    @Override public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        root = view;
        session = MonitoringSession.get(requireContext());
        if (state != null) {
            permissionPending = state.getBoolean("permission_pending");
            startWhenResumed = state.getBoolean("start_after_grant");
        }
        view.findViewById(R.id.toggle_button).setOnClickListener(v -> {
            if (session.current().running()) AudioRecordingService.stop(requireContext());
            else requestStart();
        });
        view.findViewById(R.id.history_button).setOnClickListener(v -> startActivity(new Intent(requireContext(), HistoryActivity.class)));
        view.findViewById(R.id.import_audio_button).setOnClickListener(v -> startActivity(new Intent(requireContext(), AudioImportActivity.class)));
        view.findViewById(R.id.category_settings_button).setOnClickListener(v -> startActivity(new Intent(requireContext(), MonitoringSettingsActivity.class)));
        view.findViewById(R.id.session_detail_button).setOnClickListener(v -> {
            int id = session.current().taskId;
            if (id > 0) startActivity(new Intent(requireContext(), TaskDetailActivity.class).putExtra("task_id", id));
        });
        view.findViewById(R.id.notification_hint).setOnClickListener(v -> MonitoringSettingsActivity.openNotifications(requireContext()));
        view.findViewById(R.id.permission_settings).setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", requireContext().getPackageName(), null))));
        session.changes().observe(getViewLifecycleOwner(), snapshot -> render());
        render();
    }

    @Override public void onResume() {
        super.onResume();
        if (session != null) {
            if (granted(Manifest.permission.RECORD_AUDIO)) permissionProblem = "";
            notificationsAvailable = NotificationHelper.canShow(requireContext());
            session.refreshHistory(requireContext());
            startIfReady();
            render();
        }
    }

    @Override public void onSaveInstanceState(@NonNull Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("permission_pending", permissionPending);
        state.putBoolean("start_after_grant", startWhenResumed);
    }

    private boolean granted(String permission) {
        return ContextCompat.checkSelfPermission(requireContext(), permission) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestStart() {
        if (permissionPending || session.current().running()) return;
        List<String> need = new ArrayList<>();
        if (!granted(Manifest.permission.RECORD_AUDIO)) need.add(Manifest.permission.RECORD_AUDIO);
        android.content.SharedPreferences prefs = requireContext().getSharedPreferences(MainActivity.PREFS_NAME, Context.MODE_PRIVATE);
        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS) && !prefs.getBoolean("notification_asked", false)) {
            need.add(Manifest.permission.POST_NOTIFICATIONS);
            prefs.edit().putBoolean("notification_asked", true).apply();
        }
        permissionProblem = "";
        if (need.isEmpty()) { startWhenResumed = true; startIfReady(); }
        else { permissionPending = true; permissionRequest.launch(need.toArray(new String[0])); }
    }

    private void startIfReady() {
        if (!startWhenResumed || !isResumed()) return;
        startWhenResumed = false;
        if (session.current().running()) return;
        try { AudioRecordingService.start(requireContext()); }
        catch (RuntimeException e) { permissionProblem = "无法启动监测，请检查麦克风权限后重试"; render(); }
    }

    private void render() {
        if (root == null) return;
        MonitoringSession.Snapshot s = session.current();
        TextView status = root.findViewById(R.id.status_text);
        MaterialButton toggle = root.findViewById(R.id.toggle_button);
        String title, action;
        switch (s.phase) {
            case STARTING: title = "正在启动麦克风"; action = "取消启动"; break;
            case LISTENING: title = "正在监听"; action = "结束并保存"; break;
            case CAPTURING: title = "正在保存声音片段"; action = "结束并保存"; break;
            case STOPPING: title = "正在结束并保存"; action = "正在保存"; break;
            case COMPLETED: title = "本次监测已结束"; action = "开始新监测"; break;
            case INTERRUPTED: title = "上次监测中断"; action = "重新开始监测"; break;
            case FAILED: title = "监测未能启动"; action = "重试"; break;
            default: title = "准备监测"; action = "开始监测";
        }
        root.findViewById(R.id.notification_hint).setVisibility(s.running() && !notificationsAvailable ? View.VISIBLE : View.GONE);
        if (!android.text.TextUtils.equals(status.getText(), title)) status.setText(title);
        toggle.setText(action);
        toggle.setEnabled(s.phase != MonitoringSession.Phase.STOPPING && !permissionPending);
        toggle.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(requireContext(), s.running() ? R.color.capture_stop : R.color.capture_action)));
        Chronometer clock = root.findViewById(R.id.session_duration);
        long now = System.currentTimeMillis();
        long elapsed = s.started == 0 ? 0 : Math.max(0, (s.ended == 0 ? now : s.ended) - s.started);
        clock.setBase(SystemClock.elapsedRealtime() - elapsed);
        if (s.running() && s.started > 0) clock.start(); else clock.stop();
        ((TextView) root.findViewById(R.id.recording_count_text)).setText("已保存 " + s.clips + " 段");
        boolean input = s.phase == MonitoringSession.Phase.LISTENING || s.phase == MonitoringSession.Phase.CAPTURING;
        ((TextView) root.findViewById(R.id.volume_text)).setText(input && !Double.isNaN(s.dbfs)
                ? String.format(Locale.getDefault(), "输入电平  %.0f dBFS", s.dbfs) : "输入电平  —");
        TextView event = root.findViewById(R.id.detected_label_text);
        String detail = !permissionProblem.isEmpty() ? permissionProblem : s.detail;
        if (detail.isEmpty() && input && !s.label.isEmpty()) detail = "最近识别  " + SoundLabels.display(s.label);
        event.setVisibility(detail.isEmpty() ? View.GONE : View.VISIBLE);
        event.setText(detail);
        root.findViewById(R.id.session_detail_button).setVisibility(s.taskId > 0 ? View.VISIBLE : View.GONE);
        root.findViewById(R.id.permission_settings).setVisibility(!permissionProblem.isEmpty() &&
                !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) ? View.VISIBLE : View.GONE);
    }

    @Override public void onDestroyView() {
        ((Chronometer) root.findViewById(R.id.session_duration)).stop();
        root = null;
        super.onDestroyView();
    }
}
