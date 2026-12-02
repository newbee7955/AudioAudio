package com.example.snoredetector;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import com.example.snoredetector.model.ImportedAudioAnalysis;
import com.example.snoredetector.model.SoundEvent;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.List;

/** v1 rows keep their paths and JSON events; new jobs store seekable event rows. */
public class ImportedAudioDatabaseHelper extends SQLiteOpenHelper {
    private static ImportedAudioDatabaseHelper instance;
    private final Context app;

    public static synchronized ImportedAudioDatabaseHelper getInstance(Context context) {
        if (instance == null) instance = new ImportedAudioDatabaseHelper(context.getApplicationContext());
        return instance;
    }

    private ImportedAudioDatabaseHelper(Context context) {
        super(context, "imported_audio.db", null, 2);
        this.app = context;
        setWriteAheadLoggingEnabled(true);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE audio_analysis (id INTEGER PRIMARY KEY AUTOINCREMENT, file_name TEXT NOT NULL, " +
                "file_path TEXT, duration_ms INTEGER, total_events INTEGER, events_json TEXT, analyze_time INTEGER)");
        onUpgrade(db, 1, 2);
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE audio_analysis ADD COLUMN job_id TEXT");
            db.execSQL("CREATE UNIQUE INDEX audio_job ON audio_analysis(job_id)");
            MediaJobs.createTables(db);
        }
    }

    public List<ImportedAudioAnalysis> getAllAnalysis() {
        List<ImportedAudioAnalysis> result = new ArrayList<>();
        try (Cursor c = getReadableDatabase().query("audio_analysis", null, null, null, null, null, "analyze_time DESC,id DESC")) {
            while (c.moveToNext()) result.add(read(c));
        }
        return result;
    }

    public ImportedAudioAnalysis getAnalysisById(long id) {
        try (Cursor c = getReadableDatabase().query("audio_analysis", null, "id=?", new String[]{Long.toString(id)}, null, null, null)) {
            return c.moveToFirst() ? read(c) : null;
        }
    }

    private ImportedAudioAnalysis read(Cursor c) {
        ImportedAudioAnalysis result = new ImportedAudioAnalysis(c.getString(c.getColumnIndexOrThrow("file_path")),
                c.getString(c.getColumnIndexOrThrow("file_name")), c.getLong(c.getColumnIndexOrThrow("duration_ms")));
        long id = c.getLong(c.getColumnIndexOrThrow("id"));
        result.setDatabaseId(id);
        result.setAnalysisId(Long.toString(id));
        result.setAnalyzeTime(c.getLong(c.getColumnIndexOrThrow("analyze_time")));
        String job = c.getString(c.getColumnIndexOrThrow("job_id"));
        if (job != null) {
            result.setSoundEvents(new EventList(job, c.getInt(c.getColumnIndexOrThrow("total_events"))));
        } else {
            String json = c.getString(c.getColumnIndexOrThrow("events_json"));
            try {
                JSONArray events = json == null ? new JSONArray() : new JSONArray(json);
                for (int i = 0; i < events.length(); i++) {
                    JSONObject e = events.getJSONObject(i);
                    result.addSoundEvent(new SoundEvent(e.getLong("startTimeMs"), e.getLong("endTimeMs"),
                            e.getString("label"), (float) e.getDouble("confidence")));
                }
            } catch (JSONException error) {
                android.util.Log.w("ImportedAudioDB", "无法读取旧音频事件 #" + id, error);
            }
        }
        return result;
    }

    /** Only the displayed page needs to fit in memory, including when history lists many long files. */
    private final class EventList extends AbstractList<SoundEvent> {
        private final String job;
        private final int count;
        private final ArrayList<SoundEvent> page = new ArrayList<>(64);
        private int start = -64;
        EventList(String job, int count) { this.job = job; this.count = count; }
        @Override public int size() { return count; }
        @Override public synchronized SoundEvent get(int index) {
            if (index < 0 || index >= count) throw new IndexOutOfBoundsException();
            if (index < start || index >= start + page.size()) {
                start = index - index % 64;
                page.clear();
                try (Cursor c = getReadableDatabase().rawQuery("SELECT start_ms,end_ms,label,confidence FROM media_audio " +
                        "WHERE job_id=? ORDER BY start_ms LIMIT 64 OFFSET ?", new String[]{job, Integer.toString(start)})) {
                    while (c.moveToNext()) {
                        SoundEvent event = new SoundEvent(c.getLong(0), c.getLong(1), c.getString(2), c.getFloat(3));
                        event.setEventId(start + page.size() + 1);
                        page.add(event);
                    }
                }
            }
            return page.get(index - start);
        }
    }

    public boolean deleteAnalysis(long id) {
        SQLiteDatabase db = getWritableDatabase();
        String[] args = {Long.toString(id)};
        try (Cursor entry = db.rawQuery("SELECT job_id FROM audio_analysis WHERE id=?",args)) {
            if (entry.moveToFirst() && !entry.isNull(0)) return MediaJobs.deleteAudio(app,entry.getString(0));
        }
        android.net.Uri uri = null;
        boolean removed;
        db.beginTransaction();
        try {
            try (Cursor result = db.rawQuery("SELECT file_path FROM audio_analysis WHERE id=?",args)) {
                if (result.moveToFirst() && !result.isNull(0)) uri = android.net.Uri.parse(result.getString(0));
            }
            db.execSQL("DELETE FROM media_audio WHERE job_id IN (SELECT job_id FROM audio_analysis WHERE id=?)", args);
            db.execSQL("DELETE FROM media_jobs WHERE audio_id=? AND state='done'", args);
            removed = db.delete("audio_analysis", "id=?", args) > 0;
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
        if (removed) MediaJobs.releaseIfUnused(app,uri);
        return removed;
    }

    public void clearAll() {
        for (ImportedAudioAnalysis entry : getAllAnalysis()) deleteAnalysis(entry.getDatabaseId());
    }
}
