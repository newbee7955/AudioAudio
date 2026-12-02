package com.example.snoredetector;

import android.content.Context;
import android.database.Cursor;
import android.graphics.RectF;
import android.widget.Toast;
import com.example.snoredetector.model.MultimodalFrameEvent;
import com.example.snoredetector.model.VideoDetectionResult;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/** The compact summary doubles as a checkpoint. Full frame data stays on disk, paged by media time. */
final class VideoResultArchive {
    private VideoResultArchive() {}

    static String summary(VideoDetectionResult r, Map<String,String> hashes) throws JSONException {
        JSONArray objects = new JSONArray();
        for (VideoDetectionResult.DetectedObject o : r.getDetectedObjects()) {
            objects.put(new JSONObject().put("type",o.objectType).put("first",o.firstSeenTime)
                    .put("last",o.lastSeenTime).put("count",o.occurrenceCount).put("path",o.savedImagePath));
        }
        return new JSONObject().put("total",r.getTotalFrames()).put("detected",r.getDetectedFrames())
                .put("time",r.getDetectionTime()).put("audio",r.getAudioStatus()).put("objects",objects)
                .put("hashes",new JSONObject(hashes)).toString();
    }

    static VideoDetectionResult restore(MediaJobs.Job job, Map<String,String> hashes) throws JSONException {
        VideoDetectionResult r = new VideoDetectionResult(job.uri.toString(), job.name);
        if (job.summary == null) return r;
        JSONObject o = new JSONObject(job.summary);
        r.restoreCounts(o.getInt("total"),o.getInt("detected"),o.getLong("time"));
        r.setAudioStatus(o.getString("audio"));
        JSONArray objects = o.getJSONArray("objects");
        for (int i = 0; i < objects.length(); i++) {
            JSONObject src = objects.getJSONObject(i);
            VideoDetectionResult.DetectedObject item = new VideoDetectionResult.DetectedObject(
                    src.getString("type"),src.getLong("first"),src.getString("path"));
            item.lastSeenTime = src.getLong("last");
            item.occurrenceCount = src.getInt("count");
            r.getDetectedObjects().add(item);
        }
        JSONObject history = o.getJSONObject("hashes");
        for (Iterator<String> it = history.keys(); it.hasNext();) {
            String key = it.next();
            hashes.put(key,history.getString(key));
        }
        return r;
    }

    static String encode(MultimodalFrameEvent frame) throws JSONException {
        JSONObject o = new JSONObject().put("audioStatus",frame.getAudioStatus());
        JSONArray vision = new JSONArray();
        for (YoloV8Detector.Detection d : frame.getVisualDetections()) {
            RectF b = d.boundingBox;
            vision.put(new JSONArray().put(d.label).put(d.confidence).put(d.classId)
                    .put(b.left).put(b.top).put(b.right).put(b.bottom));
        }
        o.put("vision",vision);
        YAMNetClassifier.SoundDetectionResult a = frame.getAudioDetection();
        if (a != null) o.put("sound",new JSONArray().put(a.label).put(a.confidence).put(a.snoreScore));
        return o.toString();
    }

    static List<MultimodalFrameEvent> frames(Context ctx, String id, long afterMs, int limit, boolean notable) throws JSONException {
        ArrayList<MultimodalFrameEvent> result = new ArrayList<>();
        String sql = "SELECT time_ms,event FROM media_video WHERE job_id=? AND time_ms>?" +
                (notable ? " AND notable=1" : "") + " ORDER BY time_ms LIMIT ?";
        try (Cursor cursor = MediaJobs.db(ctx).rawQuery(sql, new String[]{id,Long.toString(afterMs),Integer.toString(limit)})) {
            while (cursor.moveToNext()) {
                JSONObject o = new JSONObject(cursor.getString(1));
                JSONArray vision = o.getJSONArray("vision");
                ArrayList<YoloV8Detector.Detection> detections = new ArrayList<>();
                for (int i = 0; i < vision.length(); i++) {
                    JSONArray d = vision.getJSONArray(i);
                    RectF box = new RectF((float)d.getDouble(3),(float)d.getDouble(4),(float)d.getDouble(5),(float)d.getDouble(6));
                    detections.add(new YoloV8Detector.Detection(box,d.getString(0),(float)d.getDouble(1),d.getInt(2)));
                }
                JSONArray a = o.optJSONArray("sound");
                YAMNetClassifier.SoundDetectionResult sound = a == null ? null : new YAMNetClassifier.SoundDetectionResult(
                        a.getString(0),(float)a.getDouble(1),(float)a.getDouble(2));
                result.add(new MultimodalFrameEvent(cursor.getLong(0),detections,sound,o.getString("audioStatus")));
            }
        }
        return result;
    }

    static void show(Context ctx, MediaJobs.Job job) {
        androidx.fragment.app.FragmentManager fragments = ((androidx.fragment.app.FragmentActivity)ctx).getSupportFragmentManager();
        if (fragments.isStateSaved() || fragments.findFragmentByTag("video-result") != null) return;
        VideoResultFragment dialog = new VideoResultFragment();
        android.os.Bundle args = new android.os.Bundle();
        args.putString("id",job.id);
        dialog.setArguments(args);
        dialog.show(fragments,"video-result");
    }

    static android.app.Dialog dialog(Context ctx, MediaJobs.Job job, Runnable playOriginal) {
        try {
            if (job == null) throw new JSONException("记录已删除");
            VideoDetectionResult result = restore(job,new HashMap<>());
            List<MultimodalFrameEvent> preview = frames(ctx,job.id,-1,20,false);
            for (MultimodalFrameEvent e : preview) result.addMultimodalFrameEvent(e);
            if (preview.size() == 20) {
                // The online report uses twenty frames. The local report uses the first ten relevant events.
                for (MultimodalFrameEvent e : frames(ctx,job.id,preview.get(19).getTimestampMs(),10,true))
                    result.addMultimodalFrameEvent(e);
            }
            return new DetectionResultDialog(ctx,result,job,playOriginal);
        } catch (JSONException error) {
            return new androidx.appcompat.app.AlertDialog.Builder(ctx).setMessage("视频结果无法读取或已删除")
                    .setPositiveButton("关闭",null).create();
        }
    }
}
