package com.example.snoredetector;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Log;

import com.example.snoredetector.model.ImportedAudioAnalysis;
import com.example.snoredetector.model.SoundEvent;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 导入音频识别结果数据库助手
 */
public class ImportedAudioDatabaseHelper extends SQLiteOpenHelper {
    private static final String TAG = "ImportedAudioDB";
    
    private static final String DATABASE_NAME = "imported_audio.db";
    private static final int DATABASE_VERSION = 1;
    
    // 表名
    private static final String TABLE_ANALYSIS = "audio_analysis";
    
    // 列名
    private static final String COL_ID = "id";
    private static final String COL_FILE_NAME = "file_name";
    private static final String COL_FILE_PATH = "file_path";
    private static final String COL_DURATION_MS = "duration_ms";
    private static final String COL_TOTAL_EVENTS = "total_events";
    private static final String COL_EVENTS_JSON = "events_json";  // JSON格式存储事件列表
    private static final String COL_ANALYZE_TIME = "analyze_time";  // 分析时间戳
    
    private static ImportedAudioDatabaseHelper instance;
    
    public static synchronized ImportedAudioDatabaseHelper getInstance(Context context) {
        if (instance == null) {
            instance = new ImportedAudioDatabaseHelper(context.getApplicationContext());
        }
        return instance;
    }
    
    private ImportedAudioDatabaseHelper(Context context) {
        super(context, DATABASE_NAME, null, DATABASE_VERSION);
    }
    
    @Override
    public void onCreate(SQLiteDatabase db) {
        String createTable = "CREATE TABLE " + TABLE_ANALYSIS + " (" +
                COL_ID + " INTEGER PRIMARY KEY AUTOINCREMENT, " +
                COL_FILE_NAME + " TEXT NOT NULL, " +
                COL_FILE_PATH + " TEXT, " +
                COL_DURATION_MS + " INTEGER, " +
                COL_TOTAL_EVENTS + " INTEGER, " +
                COL_EVENTS_JSON + " TEXT, " +
                COL_ANALYZE_TIME + " INTEGER" +
                ")";
        db.execSQL(createTable);
        Log.e(TAG, "Database created");
    }
    
    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        db.execSQL("DROP TABLE IF EXISTS " + TABLE_ANALYSIS);
        onCreate(db);
    }
    
    /**
     * 保存分析结果
     */
    public long saveAnalysis(ImportedAudioAnalysis analysis) {
        SQLiteDatabase db = getWritableDatabase();
        
        try {
            // 将事件列表转换为JSON
            JSONArray eventsArray = new JSONArray();
            for (SoundEvent event : analysis.getSoundEvents()) {
                JSONObject eventObj = new JSONObject();
                eventObj.put("startTimeMs", event.getStartTimeMs());
                eventObj.put("endTimeMs", event.getEndTimeMs());
                eventObj.put("label", event.getLabel());
                eventObj.put("confidence", event.getConfidence());
                eventsArray.put(eventObj);
            }
            
            ContentValues values = new ContentValues();
            values.put(COL_FILE_NAME, analysis.getAudioFileName());
            values.put(COL_FILE_PATH, analysis.getAudioFilePath());
            values.put(COL_DURATION_MS, analysis.getDurationMs());
            values.put(COL_TOTAL_EVENTS, analysis.getTotalEvents());
            values.put(COL_EVENTS_JSON, eventsArray.toString());
            values.put(COL_ANALYZE_TIME, System.currentTimeMillis());
            
            long id = db.insert(TABLE_ANALYSIS, null, values);
            Log.e(TAG, "Saved analysis: " + analysis.getAudioFileName() + ", id=" + id);
            return id;
            
        } catch (Exception e) {
            Log.e(TAG, "Error saving analysis", e);
            return -1;
        }
    }
    
    /**
     * 获取所有分析历史记录
     */
    public List<ImportedAudioAnalysis> getAllAnalysis() {
        List<ImportedAudioAnalysis> analysisList = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        
        Cursor cursor = db.query(TABLE_ANALYSIS, null, null, null, null, null, 
                COL_ANALYZE_TIME + " DESC");
        
        try {
            while (cursor.moveToNext()) {
                ImportedAudioAnalysis analysis = cursorToAnalysis(cursor);
                if (analysis != null) {
                    analysisList.add(analysis);
                }
            }
        } finally {
            cursor.close();
        }
        
        Log.e(TAG, "Loaded " + analysisList.size() + " analysis records");
        return analysisList;
    }
    
    /**
     * 根据ID获取分析结果
     */
    public ImportedAudioAnalysis getAnalysisById(long id) {
        SQLiteDatabase db = getReadableDatabase();
        
        Cursor cursor = db.query(TABLE_ANALYSIS, null, COL_ID + "=?", 
                new String[]{String.valueOf(id)}, null, null, null);
        
        try {
            if (cursor.moveToFirst()) {
                return cursorToAnalysis(cursor);
            }
        } finally {
            cursor.close();
        }
        
        return null;
    }
    
    /**
     * 删除分析记录
     */
    public boolean deleteAnalysis(long id) {
        SQLiteDatabase db = getWritableDatabase();
        int rows = db.delete(TABLE_ANALYSIS, COL_ID + "=?", new String[]{String.valueOf(id)});
        Log.e(TAG, "Deleted analysis id=" + id + ", rows=" + rows);
        return rows > 0;
    }
    
    /**
     * 清空所有记录
     */
    public void clearAll() {
        SQLiteDatabase db = getWritableDatabase();
        db.delete(TABLE_ANALYSIS, null, null);
        Log.e(TAG, "Cleared all analysis records");
    }
    
    /**
     * 将Cursor转换为ImportedAudioAnalysis对象
     */
    private ImportedAudioAnalysis cursorToAnalysis(Cursor cursor) {
        try {
            String fileName = cursor.getString(cursor.getColumnIndexOrThrow(COL_FILE_NAME));
            String filePath = cursor.getString(cursor.getColumnIndexOrThrow(COL_FILE_PATH));
            long durationMs = cursor.getLong(cursor.getColumnIndexOrThrow(COL_DURATION_MS));
            String eventsJson = cursor.getString(cursor.getColumnIndexOrThrow(COL_EVENTS_JSON));
            
            ImportedAudioAnalysis analysis = new ImportedAudioAnalysis(filePath, fileName, durationMs);
            
            // 解析事件JSON
            if (eventsJson != null && !eventsJson.isEmpty()) {
                JSONArray eventsArray = new JSONArray(eventsJson);
                for (int i = 0; i < eventsArray.length(); i++) {
                    JSONObject eventObj = eventsArray.getJSONObject(i);
                    long startTimeMs = eventObj.getLong("startTimeMs");
                    long endTimeMs = eventObj.getLong("endTimeMs");
                    String label = eventObj.getString("label");
                    float confidence = (float) eventObj.getDouble("confidence");
                    
                    SoundEvent event = new SoundEvent(startTimeMs, endTimeMs, label, confidence);
                    analysis.addSoundEvent(event);
                }
            }
            
            return analysis;
            
        } catch (Exception e) {
            Log.e(TAG, "Error parsing cursor to analysis", e);
            return null;
        }
    }
}
