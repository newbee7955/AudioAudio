package com.example.snoredetector;

import android.content.ContentValues;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.AtomicFile;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Imports the previous index inside SQLiteOpenHelper's database creation transaction. */
final class RecordingDatabase extends SQLiteOpenHelper {
    private final Context context;

    RecordingDatabase(Context context) {
        super(context, "live_recordings.db", null, 2);
        this.context = context;
    }

    @Override public void onConfigure(SQLiteDatabase db) { db.setForeignKeyConstraintsEnabled(true); }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE sessions (id INTEGER PRIMARY KEY AUTOINCREMENT, started INTEGER NOT NULL, " +
                "sampled INTEGER NOT NULL, ended INTEGER, state TEXT NOT NULL, detail TEXT NOT NULL DEFAULT '', boot INTEGER)");
        db.execSQL("CREATE TABLE clips (id INTEGER PRIMARY KEY AUTOINCREMENT, session INTEGER NOT NULL REFERENCES " +
                "sessions(id) ON DELETE CASCADE, started INTEGER NOT NULL, ended INTEGER, label TEXT NOT NULL, path TEXT NOT NULL, " +
                "rate INTEGER NOT NULL, size INTEGER NOT NULL DEFAULT 0, peak REAL NOT NULL DEFAULT 0, state TEXT NOT NULL)");
        db.execSQL("CREATE INDEX clips_session_state ON clips(session,state)");
        importVersionEight(db);
    }

    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion == 1 && newVersion == 2) {
            db.execSQL("ALTER TABLE sessions ADD COLUMN boot INTEGER");
            db.execSQL("UPDATE sessions SET boot=-1 WHERE state='active'");
        } else {
            throw new IllegalStateException("Unexpected recording database version " + oldVersion);
        }
    }

    private void importVersionEight(SQLiteDatabase db) {
        File index = new File(context.getFilesDir(), "tasks_metadata.json");
        if (!index.exists() && !new File(index + ".bak").exists()) return;
        JSONObject data;
        try (FileInputStream input = new AtomicFile(index).openRead(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) bytes.write(buffer, 0, count);
            data = new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
        } catch (IOException | JSONException e) {
            Log.w("RecordingDatabase", "旧索引无法读取，保留原文件", e);
            return;
        }
        JSONArray tasks = data.optJSONArray("tasks");
        for (int i = 0; tasks != null && i < tasks.length(); i++) {
            JSONObject old = tasks.optJSONObject(i);
            if (old == null || old.optInt("id") <= 0) continue;
            int id = old.optInt("id");
            long start = old.optLong("start", 0);
            boolean active = old.optBoolean("active");
            long last = Math.max(start, old.optLong("end", start));
            JSONArray records = old.optJSONArray("recordings");
            if (records != null) for (int j = 0; j < records.length(); j++) {
                JSONObject record = records.optJSONObject(j);
                if (record != null) last = Math.max(last, record.optLong("end", record.optLong("start", start)));
            }
            ContentValues task = new ContentValues();
            task.put("id", id); task.put("started", start); task.put("sampled", last); task.put("ended", last);
            task.put("state", active ? "interrupted" : "completed");
            if (active) task.put("detail", "旧版监测未正常结束");
            if (db.insertWithOnConflict("sessions", null, task, SQLiteDatabase.CONFLICT_IGNORE) < 0) continue;
            if (records != null) for (int j = 0; j < records.length(); j++) {
                JSONObject record = records.optJSONObject(j);
                if (record == null || record.optInt("id") <= 0) continue;
                File file = new File(record.optString("path"));
                if (file.getName().endsWith(".pcm")) {
                    String name = file.getName();
                    File wav = new File(file.getParentFile(), name.substring(0, name.length() - 4) + ".wav");
                    if (WaveClip.isPlayable(wav)) file = wav;
                }
                boolean valid = WaveClip.isPlayable(file);
                ContentValues clip = new ContentValues();
                clip.put("id", record.optInt("id")); clip.put("session", id);
                clip.put("started", record.optLong("start", start)); clip.put("ended", record.optLong("end", last));
                clip.put("label", record.optString("label", "声音")); clip.put("path", file.getPath());
                clip.put("size", valid ? file.length() : record.optLong("size")); clip.put("peak", record.optDouble("vol", 0));
                clip.put("rate", 0); clip.put("state", valid ? "saved" : "unavailable");
                db.insertWithOnConflict("clips", null, clip, SQLiteDatabase.CONFLICT_IGNORE);
            }
        }
        // IDs may have gaps after deletion. Keep legacy high-water marks so stale links cannot address new records.
        preserveSequence(db, "sessions", data.optLong("currentTaskId"));
        preserveSequence(db, "clips", data.optLong("currentRecordingId"));
    }

    private static void preserveSequence(SQLiteDatabase db, String table, long value) {
        if (value <= 0) return;
        db.execSQL("INSERT INTO sqlite_sequence(name,seq) SELECT ?,? WHERE NOT EXISTS " +
                "(SELECT 1 FROM sqlite_sequence WHERE name=?)", new Object[]{table, value, table});
        db.execSQL("UPDATE sqlite_sequence SET seq=MAX(seq,?) WHERE name=?", new Object[]{value, table});
    }
}
