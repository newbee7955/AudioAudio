package com.example.snoredetector;

import android.content.Context;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import com.example.snoredetector.model.RecordingTask;

/** Live state has one writer (the recording service). The last durable session fills in after a cold start. */
final class MonitoringSession {
    enum Phase { IDLE, STARTING, LISTENING, CAPTURING, STOPPING, COMPLETED, INTERRUPTED, FAILED }

    static final class Snapshot {
        final Phase phase;
        final int taskId, clips;
        final long started, ended;
        final double dbfs;
        final String label, detail;

        Snapshot(Phase phase, int taskId, long started, long ended, int clips, double dbfs, String label, String detail) {
            this.phase = phase; this.taskId = taskId; this.started = started; this.ended = ended;
            this.clips = clips; this.dbfs = dbfs; this.label = label; this.detail = detail;
        }

        boolean running() {
            return phase == Phase.STARTING || phase == Phase.LISTENING || phase == Phase.CAPTURING || phase == Phase.STOPPING;
        }

        static Snapshot history(RecordingTask task) {
            if (task == null) return simple(Phase.IDLE, "");
            Phase phase = "interrupted".equals(task.getEndReason()) ? Phase.INTERRUPTED : Phase.COMPLETED;
            return new Snapshot(phase, task.getTaskId(), task.getStartTime().getTime(),
                    task.getEndTime() == null ? task.getLastSampleAt() : task.getEndTime().getTime(),
                    task.getRecordingCount(), Double.NaN, "", task.getDetail());
        }

        static Snapshot simple(Phase phase, String detail) {
            return new Snapshot(phase, 0, 0, 0, 0, Double.NaN, "", detail);
        }
    }

    private static MonitoringSession instance;
    static synchronized MonitoringSession get(Context context) {
        if (instance == null) instance = new MonitoringSession(context);
        return instance;
    }

    private final MutableLiveData<Snapshot> changes;
    private volatile Snapshot current;
    private Object owner;
    private final java.util.concurrent.Executor history = java.util.concurrent.Executors.newSingleThreadExecutor();
    private int historyRevision;

    private MonitoringSession(Context context) {
        current = Snapshot.simple(Phase.IDLE, "");
        changes = new MutableLiveData<>(current);
    }

    LiveData<Snapshot> changes() { return changes; }
    Snapshot current() { return current; }

    private void publish(Snapshot next) {
        current = next;
        changes.postValue(next);
    }

    synchronized boolean begin(Object token) {
        if (owner != null) return false;
        historyRevision++;
        owner = token;
        publish(Snapshot.simple(Phase.STARTING, ""));
        return true;
    }

    synchronized void report(Object token, Snapshot next) {
        if (owner == token && current.phase != Phase.STOPPING) publish(next);
    }

    synchronized void stopping(Object token) {
        if (owner == token) publish(new Snapshot(Phase.STOPPING, current.taskId, current.started, 0,
                current.clips, Double.NaN, "", ""));
    }

    synchronized void finish(Object token, Snapshot next) {
        if (owner == token) {
            owner = null;
            publish(next);
        }
    }

    synchronized void refreshHistory(Context context) {
        if (owner != null || current.phase == Phase.FAILED) return;
        int generation = ++historyRevision;
        Context app = context.getApplicationContext();
        history.execute(() -> {
            Snapshot restored;
            try {
                TaskManager tasks = TaskManager.getInstance(app);
                tasks.remindAfterRestart(false);
                restored = Snapshot.history(tasks.latestSummary());
            } catch (RuntimeException error) {
                android.util.Log.w("MonitoringSession", "Cannot load recording history", error);
                restored = Snapshot.simple(Phase.FAILED, "无法读取监测记录，请检查可用存储空间");
            }
            synchronized (this) {
                if (generation == historyRevision && owner == null) publish(restored);
            }
        });
    }
}
