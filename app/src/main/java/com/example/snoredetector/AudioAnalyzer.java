package com.example.snoredetector;

import android.content.Context;
import com.example.snoredetector.model.SoundEvent;
import java.io.IOException;

final class AudioAnalyzer {
    private AudioAnalyzer() {}

    static void analyze(Context ctx, MediaJobs.Job job, String runner, MediaAnalysisWorker work) throws IOException {
        try (DecodedAudio audio = new DecodedAudio(ctx, job.uri, work::check, job.nextUs, false)) {
            YAMNetClassifier model = new YAMNetClassifier(ctx);
            try {
                if (!model.isModelLoaded()) throw new IOException("声音模型加载失败");
                long lastEnd = job.nextUs;
                PcmWindows.Window window;
                while ((window = audio.next()) != null) {
                    lastEnd = Math.max(lastEnd, window.endUs);
                    if (window.endUs <= job.nextUs) continue;
                    YAMNetClassifier.SoundDetectionResult sound = model.detectSound(window.samples);
                    if ("Error".equals(sound.label) || "Unknown".equals(sound.label)) throw new IOException("声音识别不可用");
                    SoundEvent event = sound.confidence >= 0.50f
                            ? new SoundEvent(Math.max(0, window.startUs / 1000), window.endUs / 1000,
                                    sound.label, sound.confidence) : null;
                    int progress = MediaAnalysisWorker.percent(window.endUs, audio.durationUs);
                    MediaJobs.audioWindow(ctx, job, runner, window.endUs, progress, event);
                    work.progress(job, progress);
                }
                if (lastEnd <= 0) throw new IOException("音轨没有可解码的采样");
                work.check();
                MediaJobs.finishAudio(ctx, job, runner, Math.max(lastEnd, audio.durationUs) / 1000);
            } finally { model.close(); }
        }
    }
}
