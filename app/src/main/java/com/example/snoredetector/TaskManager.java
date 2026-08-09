package com.example.snoredetector;

import android.content.Context;
import android.os.Environment;
import android.util.Log;

import com.example.snoredetector.model.RecordingTask;
import com.example.snoredetector.model.SnoreRecording;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 任务和录音记录管理器
 */
public class TaskManager {
    private static final String TAG = "TaskManager";
    private static TaskManager instance;
    
    private Map<Integer, RecordingTask> activeTasks; // 活跃的任务
    private Map<Integer, RecordingTask> completedTasks; // 已完成的任务
    private Map<Integer, List<SnoreRecording>> recordingsByTask; // 按任务分组的录音记录
    private Context context;
    
    private int currentTaskId = 0;
    private int currentRecordingId = 0;
    
    public static synchronized TaskManager getInstance(Context context) {
        if (instance == null) {
            instance = new TaskManager(context.getApplicationContext());
        }
        return instance;
    }
    
    private TaskManager(Context context) {
        this.context = context;
        this.activeTasks = new HashMap<>();
        this.completedTasks = new HashMap<>(); 
        this.recordingsByTask = new HashMap<>();
        loadFromDisk(); // 启动时从磁盘加载
    }

    private synchronized void saveToDisk() {
        try {
            org.json.JSONObject root = new org.json.JSONObject();
            root.put("currentTaskId", currentTaskId);
            root.put("currentRecordingId", currentRecordingId);

            org.json.JSONArray tasksArray = new org.json.JSONArray();
            List<RecordingTask> allTasks = getAllTasks();
            for (RecordingTask task : allTasks) {
                org.json.JSONObject tJson = new org.json.JSONObject();
                tJson.put("id", task.getTaskId());
                tJson.put("start", task.getStartTime().getTime());
                if (task.getEndTime() != null) tJson.put("end", task.getEndTime().getTime());
                tJson.put("active", task.isActive());
                
                org.json.JSONArray recArray = new org.json.JSONArray();
                List<SnoreRecording> recs = getRecordingsForTask(task.getTaskId());
                for (SnoreRecording r : recs) {
                    org.json.JSONObject rJson = new org.json.JSONObject();
                    rJson.put("id", r.getRecordingId());
                    rJson.put("tid", r.getTaskId());
                    rJson.put("start", r.getStartTime().getTime());
                    if (r.getEndTime() != null) rJson.put("end", r.getEndTime().getTime());
                    rJson.put("path", r.getFilePath());
                    rJson.put("size", r.getFileSize());
                    rJson.put("vol", r.getPeakVolume());
                    rJson.put("label", r.getSoundLabel());
                    recArray.put(rJson);
                }
                tJson.put("recordings", recArray);
                tasksArray.put(tJson);
            }
            root.put("tasks", tasksArray);

            java.io.File file = new java.io.File(context.getFilesDir(), "tasks_metadata.json");
            java.io.FileWriter writer = new java.io.FileWriter(file);
            writer.write(root.toString());
            writer.close();
        } catch (Exception e) {
            Log.e(TAG, "Error saving tasks to disk", e);
        }
    }

    private synchronized void loadFromDisk() {
        java.io.File file = new java.io.File(context.getFilesDir(), "tasks_metadata.json");
        if (!file.exists()) return;

        try {
            java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.FileReader(file));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) sb.append(line);
            reader.close();

            org.json.JSONObject root = new org.json.JSONObject(sb.toString());
            currentTaskId = root.optInt("currentTaskId", 0);
            currentRecordingId = root.optInt("currentRecordingId", 0);

            org.json.JSONArray tasksArray = root.optJSONArray("tasks");
            if (tasksArray != null) {
                for (int i = 0; i < tasksArray.length(); i++) {
                    org.json.JSONObject tJson = tasksArray.getJSONObject(i);
                    int tid = tJson.getInt("id");
                    RecordingTask task = new RecordingTask(tid);
                    task.setStartTime(new java.util.Date(tJson.getLong("start")));
                    if (tJson.has("end")) task.setEndTime(new java.util.Date(tJson.getLong("end")));
                    task.setActive(tJson.getBoolean("active"));

                    List<SnoreRecording> recList = new ArrayList<>();
                    org.json.JSONArray recArray = tJson.optJSONArray("recordings");
                    if (recArray != null) {
                        for (int j = 0; j < recArray.length(); j++) {
                            org.json.JSONObject rJson = recArray.getJSONObject(j);
                            SnoreRecording r = new SnoreRecording(rJson.getInt("id"), rJson.getInt("tid"));
                            r.setStartTime(new java.util.Date(rJson.getLong("start")));
                            if (rJson.has("end")) r.setEndTime(new java.util.Date(rJson.getLong("end")));
                            r.setFilePath(rJson.optString("path"));
                            r.setFileSize(rJson.optLong("size"));
                            r.setPeakVolume(rJson.optDouble("vol"));
                            r.setSoundLabel(rJson.optString("label"));
                            recList.add(r);
                        }
                    }
                    
                    recordingsByTask.put(tid, recList);
                    if (task.isActive()) activeTasks.put(tid, task);
                    else completedTasks.put(tid, task);
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error loading tasks from disk", e);
        }
    }

    /**
     * 创建新任务
     */
    public synchronized RecordingTask createNewTask() {
        currentTaskId++;
        RecordingTask task = new RecordingTask(currentTaskId);
        activeTasks.put(currentTaskId, task);
        recordingsByTask.put(currentTaskId, new ArrayList<>());
        
        Log.d(TAG, "Created new task: " + currentTaskId);
        saveToDisk();
        return task;
    }
    
    /**
     * 结束指定任务
     */
    public synchronized void finishTask(int taskId) {
        RecordingTask task = activeTasks.get(taskId);
        if (task != null) {
            task.setActive(false);
            // 将任务从活跃任务移动到已完成任务
            activeTasks.remove(taskId);
            completedTasks.put(taskId, task); // 新增：保存到已完成任务
            Log.d(TAG, "Finished task: " + taskId);
            saveToDisk();
        }
    }
    
    /**
     * 获取活跃任务数量
     */
    public synchronized int getActiveTaskCount() {
        return activeTasks.size();
    }
    
    /**
     * 获取已完成任务数量
     */
    public synchronized int getCompletedTaskCount() {
        return completedTasks.size();
    }
    
    /**
     * 获取总任务数量
     */
    public synchronized int getTotalTaskCount() {
        return activeTasks.size() + completedTasks.size();
    }
    
    /**
     * 获取所有活跃任务
     */
    public synchronized List<RecordingTask> getActiveTasks() {
        return new ArrayList<>(activeTasks.values());
    }
    
    /**
     * 获取所有已完成任务
     */
    public synchronized List<RecordingTask> getCompletedTasks() {
        return new ArrayList<>(completedTasks.values());
    }
    
    /**
     * 获取所有任务（活跃+已完成）
     */
    public synchronized List<RecordingTask> getAllTasks() {
        List<RecordingTask> allTasks = new ArrayList<>();
        allTasks.addAll(activeTasks.values());
        allTasks.addAll(completedTasks.values());
        return allTasks;
    }
    
    /**
     * 获取指定任务
     */
    public synchronized RecordingTask getTask(int taskId) {
        RecordingTask task = activeTasks.get(taskId);
        if (task == null) {
            task = completedTasks.get(taskId); // 检查已完成任务
        }
        return task;
    }
    
    /**
     * 创建新的录音记录
     */
    public synchronized SnoreRecording createNewRecording(int taskId, String label) {
        currentRecordingId++;
        SnoreRecording recording = new SnoreRecording(currentRecordingId, taskId);
        recording.setSoundLabel(label);
        
        // 生成录音文件路径
        String filePath = generateRecordingFilePath(taskId, currentRecordingId, label);
        recording.setFilePath(filePath);
        
        // 添加到任务的录音列表
        List<SnoreRecording> recordings = recordingsByTask.get(taskId);
        if (recordings != null) {
            recordings.add(recording);
        }
        
        // 同时添加到任务对象中
        RecordingTask task = activeTasks.get(taskId);
        if (task != null) {
            task.addRecording(recording);
        }
        
        Log.d(TAG, "Created new recording: " + currentRecordingId + " for task: " + taskId);
        return recording;
    }
    
    /**
     * 完成录音记录
     */
    public synchronized void finishRecording(SnoreRecording recording, double peakVolume) {
        if (recording != null) {
            recording.setEndTime(new Date());
            recording.setPeakVolume(peakVolume);
            
            // 设置文件大小
            if (recording.getFilePath() != null) {
                File file = new File(recording.getFilePath());
                if (file.exists()) {
                    recording.setFileSize(file.length());
                }
            }
            
            Log.d(TAG, "Finished recording: " + recording.getRecordingId() + 
                  " with peak volume: " + peakVolume + 
                  " and file size: " + recording.getFileSize());
            saveToDisk();
        }
    }
    
    /**
     * 获取指定任务的所有录音记录
     */
    public synchronized List<SnoreRecording> getRecordingsForTask(int taskId) {
        List<SnoreRecording> recordings = recordingsByTask.get(taskId);
        return recordings != null ? new ArrayList<>(recordings) : new ArrayList<>();
    }
    
    /**
     * 获取总的录音记录数
     */
    public synchronized int getTotalRecordingCount() {
        int total = 0;
        for (List<SnoreRecording> recordings : recordingsByTask.values()) {
            total += recordings.size();
        }
        return total;
    }
    
    /**
     * 生成录音文件路径
     */
    private String generateRecordingFilePath(int taskId, int recordingId, String label) {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.getDefault());
        String timestamp = sdf.format(new Date());
        
        // 创建录音文件夹
        File recordingsDir = new File(context.getExternalFilesDir(Environment.DIRECTORY_MUSIC), "SoundRecordings");
        if (!recordingsDir.exists()) {
            recordingsDir.mkdirs();
        }
        
        // 创建按任务分类的子文件夹
        File taskDir = new File(recordingsDir, "task_" + taskId);
        if (!taskDir.exists()) {
            taskDir.mkdirs();
        }
        
        // 清理 label 中的非法文件名字符
        String safeLabel = label.replaceAll("[^a-zA-Z0-9.-]", "_");
        
        // 生成文件名
        String fileName = "sound_" + safeLabel + "_" + recordingId + "_" + timestamp + ".pcm";
        return new File(taskDir, fileName).getAbsolutePath();
    }
    
    /**
     * 获取当前任务ID
     */
    public int getCurrentTaskId() {
        return currentTaskId;
    }
    
    /**
     * 获取当前录音ID
     */
    public int getCurrentRecordingId() {
        return currentRecordingId;
    }
    
    /**
     * 删除指定任务及其所有录音
     * @param taskId 任务ID
     * @return 是否成功删除
     */
    public synchronized boolean deleteTask(int taskId) {
        Log.d(TAG, "Deleting task: " + taskId);
        
        // 1. 删除所有录音文件
        List<SnoreRecording> recordings = recordingsByTask.get(taskId);
        if (recordings != null) {
            for (SnoreRecording recording : recordings) {
                deleteRecordingFile(recording);
            }
        }
        
        // 2. 删除任务文件夹
        File recordingsDir = new File(context.getExternalFilesDir(Environment.DIRECTORY_MUSIC), "SoundRecordings");
        File taskDir = new File(recordingsDir, "task_" + taskId);
        if (taskDir.exists()) {
            deleteDirectory(taskDir);
        }
        
        // 3. 从内存中移除
        recordingsByTask.remove(taskId);
        RecordingTask removed = activeTasks.remove(taskId);
        if (removed == null) {
            removed = completedTasks.remove(taskId);
        }
        
        // 4. 如果所有任务都被删除了，重置ID计数器
        if (activeTasks.isEmpty() && completedTasks.isEmpty()) {
            Log.d(TAG, "All tasks deleted, resetting ID counters");
            currentTaskId = 0;
            currentRecordingId = 0;
        }
        
        // 5. 保存到磁盘
        saveToDisk();
        
        Log.d(TAG, "Task " + taskId + " deleted successfully");
        return removed != null;
    }
    
    /**
     * 删除指定录音
     * @param taskId 任务ID
     * @param recordingId 录音ID
     * @return 是否成功删除
     */
    public synchronized boolean deleteRecording(int taskId, int recordingId) {
        Log.d(TAG, "Deleting recording: " + recordingId + " from task: " + taskId);
        
        List<SnoreRecording> recordings = recordingsByTask.get(taskId);
        if (recordings == null) {
            return false;
        }
        
        // 查找并删除录音
        SnoreRecording toDelete = null;
        for (SnoreRecording recording : recordings) {
            if (recording.getRecordingId() == recordingId) {
                toDelete = recording;
                break;
            }
        }
        
        if (toDelete != null) {
            // 删除文件
            deleteRecordingFile(toDelete);
            
            // 从列表中移除
            recordings.remove(toDelete);
            
            // 也从任务对象中移除
            RecordingTask task = getTask(taskId);
            if (task != null) {
                task.removeRecording(toDelete);
            }
            
            // 保存到磁盘
            saveToDisk();
            
            Log.d(TAG, "Recording " + recordingId + " deleted successfully");
            return true;
        }
        
        return false;
    }
    
    /**
     * 删除录音文件(包括PCM和WAV)
     */
    private void deleteRecordingFile(SnoreRecording recording) {
        if (recording.getFilePath() != null) {
            File file = new File(recording.getFilePath());
            if (file.exists()) {
                if (file.delete()) {
                    Log.d(TAG, "Deleted file: " + file.getAbsolutePath());
                } else {
                    Log.w(TAG, "Failed to delete file: " + file.getAbsolutePath());
                }
            }
            
            // 尝试删除PCM文件(如果存储的是WAV)
            if (recording.getFilePath().endsWith(".wav")) {
                String pcmPath = recording.getFilePath().replace(".wav", ".pcm");
                File pcmFile = new File(pcmPath);
                if (pcmFile.exists()) {
                    pcmFile.delete();
                }
            }
        }
    }
    
    /**
     * 递归删除目录
     */
    private void deleteDirectory(File directory) {
        if (directory.exists()) {
            File[] files = directory.listFiles();
            if (files != null) {
                for (File file : files) {
                    if (file.isDirectory()) {
                        deleteDirectory(file);
                    } else {
                        file.delete();
                    }
                }
            }
            directory.delete();
            Log.d(TAG, "Deleted directory: " + directory.getAbsolutePath());
        }
    }
}