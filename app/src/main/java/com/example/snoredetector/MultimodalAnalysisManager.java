package com.example.snoredetector;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.example.snoredetector.model.RecordingTask;
import com.example.snoredetector.model.SnoreRecording;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 多模态大模型 (Multimodal LLM) 引擎
 * 支持 OpenAI 兼容协议 (OpenAI, DeepSeek, 阿里通义, 智谱, Ollama 等)
 * 支持 Google Gemini 协议
 * 支持自定义 Base URL, API Key 与 Model Name
 */
public class MultimodalAnalysisManager {

    private static final String TAG = "MultimodalLLM";
    public static final String PREF_NAME = "LLMConfigPrefs";
    
    public static final String PREF_PROVIDER = "llm_provider"; // "openai", "gemini", "local"
    public static final String PREF_BASE_URL = "llm_base_url"; // e.g. "https://api.deepseek.com/v1"
    public static final String PREF_API_KEY = "llm_api_key";
    public static final String PREF_MODEL_NAME = "llm_model_name"; // e.g. "deepseek-chat"

    public static final String DEFAULT_PROVIDER = "openai";
    public static final String DEFAULT_BASE_URL = "https://api.deepseek.com/v1";
    public static final String DEFAULT_MODEL = "deepseek-chat";

    private static MultimodalAnalysisManager instance;
    private final Context context;
    private final ExecutorService executorService;
    private final Handler mainHandler;

    public interface AnalysisCallback {
        void onSuccess(String resultMarkdown);
        void onError(String errorMessage);
    }

    private MultimodalAnalysisManager(Context context) {
        this.context = context.getApplicationContext();
        this.executorService = Executors.newSingleThreadExecutor();
        this.mainHandler = new Handler(Looper.getMainLooper());
    }

    public static synchronized MultimodalAnalysisManager getInstance(Context context) {
        if (instance == null) {
            instance = new MultimodalAnalysisManager(context.getApplicationContext());
        }
        return instance;
    }

    /**
     * 生成 AI 睡眠健康诊断报告
     */
    public void generateSleepHealthReport(RecordingTask task, List<SnoreRecording> recordings, AnalysisCallback callback) {
        executorService.execute(() -> {
            SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
            String provider = prefs.getString(PREF_PROVIDER, DEFAULT_PROVIDER);
            String apiKey = prefs.getString(PREF_API_KEY, "");

            // 如果未配置 API Key 且选了联机大模型，优先尝试或者回退本地内置算法
            if ((apiKey == null || apiKey.trim().isEmpty()) && !"local".equalsIgnoreCase(provider)) {
                // 本地备用分析
                generateLocalFallbackReport(task, recordings, callback);
                return;
            }

            if ("local".equalsIgnoreCase(provider)) {
                generateLocalFallbackReport(task, recordings, callback);
                return;
            }

            try {
                String prompt = buildSleepPrompt(task, recordings);
                String systemPrompt = "你是一位专业的睡眠医学专家与AI诊断助手。请根据用户的夜间声音监测数据，输出一份专业的《夜间睡眠与打呼健康评估报告》。报告需包含：睡眠质量评级、打呼频次分析、潜在风险提示（如呼吸暂停）与改进建议。使用Markdown格式，语言亲切专业。";

                String responseMarkdown;
                if ("gemini".equalsIgnoreCase(provider)) {
                    responseMarkdown = callGeminiAPI(prefs, systemPrompt, prompt);
                } else {
                    // 默认使用 OpenAI 兼容协议 (支持 OpenAI, DeepSeek, Qwen, Ollama 等)
                    responseMarkdown = callOpenAICompatibleAPI(prefs, systemPrompt, prompt);
                }
                String finalResult = responseMarkdown;
                mainHandler.post(() -> callback.onSuccess(finalResult));
            } catch (Exception e) {
                Log.e(TAG, "LLM Request failed", e);
                // 出错时自动回退本地报告并提示
                mainHandler.post(() -> {
                    generateLocalFallbackReport(task, recordings, callback);
                });
            }
        });
    }

    /**
     * 生成视频音视频双轨多模态 AI 报告
     */
    public void generateVideoMultimodalReport(com.example.snoredetector.model.VideoDetectionResult result, AnalysisCallback callback) {
        executorService.execute(() -> {
            SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
            String provider = prefs.getString(PREF_PROVIDER, DEFAULT_PROVIDER);
            String apiKey = prefs.getString(PREF_API_KEY, "");

            String prompt = buildVideoMultimodalPrompt(result);

            if ((apiKey == null || apiKey.trim().isEmpty()) && !"local".equalsIgnoreCase(provider)) {
                generateVideoFallbackReport(result, callback);
                return;
            }

            if ("local".equalsIgnoreCase(provider)) {
                generateVideoFallbackReport(result, callback);
                return;
            }

            try {
                String systemPrompt = "你是一位精通计算机视觉与音频分析的 AI 场景洞察专家。请根据提供的视频同频“视觉目标 (YOLOv8) + 声音识别 (YAMNet)”双轨数据，输出一份专业的《视频音视频双轨多模态分析报告》。分析画面与声音的关联（例如在某时间点人体的动作与打呼/声音的结合），格式美观，使用 Markdown。";

                String responseMarkdown;
                if ("gemini".equalsIgnoreCase(provider)) {
                    responseMarkdown = callGeminiAPI(prefs, systemPrompt, prompt);
                } else {
                    responseMarkdown = callOpenAICompatibleAPI(prefs, systemPrompt, prompt);
                }

                mainHandler.post(() -> callback.onSuccess(responseMarkdown));
            } catch (Exception e) {
                Log.e(TAG, "Video Multimodal LLM Request failed", e);
                mainHandler.post(() -> generateVideoFallbackReport(result, callback));
            }
        });
    }

    private String buildVideoMultimodalPrompt(com.example.snoredetector.model.VideoDetectionResult result) {
        StringBuilder sb = new StringBuilder();
        sb.append("视频文件名: ").append(result.getVideoName()).append("\n");
        sb.append("音轨状态: ").append(result.getAudioStatus()).append("\n");
        sb.append("总帧数: ").append(result.getTotalFrames()).append("\n");
        sb.append("识别到的主要物体: ");
        for (com.example.snoredetector.model.VideoDetectionResult.DetectedObject obj : result.getDetectedObjects()) {
            sb.append(obj.objectType).append("(次数:").append(obj.occurrenceCount).append(") ");
        }
        sb.append("\n\n音视频双轨同频时间线（时间戳 | 视觉画面 | 声音事件）：\n");

        List<com.example.snoredetector.model.MultimodalFrameEvent> events = result.getMultimodalEvents();
        int limit = Math.min(events.size(), 20);
        for (int i = 0; i < limit; i++) {
            com.example.snoredetector.model.MultimodalFrameEvent e = events.get(i);
            long sec = e.getTimestampMs() / 1000;
            long min = sec / 60;
            sec = sec % 60;
            sb.append(String.format("[%02d:%02d] ", min, sec));

            if (e.hasVisualTargets()) {
                sb.append("📹 视觉: ");
                for (com.example.snoredetector.YoloV8Detector.Detection d : e.getVisualDetections()) {
                    sb.append(d.label).append(String.format("(%.0f%%) ", d.confidence * 100));
                }
            }
            sb.append(" | 🛌 睡姿: ").append(e.getSleepPosture());

            if (e.hasAudioDetection()) {
                sb.append(" | 🎙️ 声音: ").append(e.getAudioDetection().label)
                        .append(String.format("(%.0f%%)", e.getAudioDetection().confidence * 100));
            } else {
                sb.append(" | 声音: ").append(e.getAudioStatus());
            }
            sb.append("\n");
        }
        return sb.toString();
    }

    private void generateVideoFallbackReport(com.example.snoredetector.model.VideoDetectionResult result, AnalysisCallback callback) {
        StringBuilder sb = new StringBuilder();
        sb.append("## 📹 视频音视频双轨多模态分析报告 (离线模式)\n\n");
        sb.append("- **视频名称**：").append(result.getVideoName()).append("\n");
        sb.append("- **音轨状态**：").append(result.getAudioStatus()).append("\n");
        sb.append("- **分析帧数**：").append(result.getTotalFrames()).append(" 帧\n");
        sb.append("- **识别目标类型**：").append(result.getDetectedObjects().size()).append(" 种\n\n");

        sb.append("### 🎥 音视频同频双轨记录\n");
        List<com.example.snoredetector.model.MultimodalFrameEvent> events = result.getMultimodalEvents();
        int count = 0;
        for (com.example.snoredetector.model.MultimodalFrameEvent e : events) {
            if (e.hasVisualTargets() || e.hasAudioDetection()) {
                count++;
                long sec = e.getTimestampMs() / 1000;
                sb.append(String.format("- **%02d:%02d** -> ", sec / 60, sec % 60));
                if (e.hasVisualTargets()) {
                    sb.append("画面检测到【");
                    for (com.example.snoredetector.YoloV8Detector.Detection d : e.getVisualDetections()) {
                        sb.append(d.label).append(" ");
                    }
                    sb.append("】 ");
                }
                if (e.hasAudioDetection()) {
                    sb.append(" | 声音捕获【").append(e.getAudioDetection().label).append("】");
                }
                sb.append("\n");
                if (count >= 10) break;
            }
        }
        sb.append("\n*💡 提示：在“类别设置 -> 🤖 AI大模型配置”中接入 API Key 后，可获得多模态大模型的自然语言场景解说。*");
        mainHandler.post(() -> callback.onSuccess(sb.toString()));
    }

    /**
     * 测试大模型 API 连接
     */
    public void testConnection(String provider, String baseUrl, String apiKey, String modelName, AnalysisCallback callback) {
        executorService.execute(() -> {
            try {
                String response;
                if ("gemini".equalsIgnoreCase(provider)) {
                    response = testGeminiConnection(baseUrl, apiKey, modelName);
                } else {
                    response = testOpenAIConnection(baseUrl, apiKey, modelName);
                }
                mainHandler.post(() -> callback.onSuccess(response));
            } catch (Exception e) {
                mainHandler.post(() -> callback.onError("连接失败: " + e.getMessage()));
            }
        });
    }

    /**
     * OpenAI 兼容协议 (`/v1/chat/completions`) 调用实现
     */
    private String callOpenAICompatibleAPI(SharedPreferences prefs, String systemPrompt, String userPrompt) throws Exception {
        String baseUrl = prefs.getString(PREF_BASE_URL, DEFAULT_BASE_URL).trim();
        String apiKey = prefs.getString(PREF_API_KEY, "").trim();
        String model = prefs.getString(PREF_MODEL_NAME, DEFAULT_MODEL).trim();

        if (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }
        String endpoint = baseUrl.endsWith("/chat/completions") ? baseUrl : baseUrl + "/chat/completions";

        URL url = new URL(endpoint);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        conn.setRequestProperty("Authorization", "Bearer " + apiKey);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setDoOutput(true);

        JSONObject payload = new JSONObject();
        payload.put("model", model);

        JSONArray messages = new JSONArray();
        JSONObject sysMsg = new JSONObject();
        sysMsg.put("role", "system");
        sysMsg.put("content", systemPrompt);
        messages.put(sysMsg);

        JSONObject usrMsg = new JSONObject();
        usrMsg.put("role", "user");
        usrMsg.put("content", userPrompt);
        messages.put(usrMsg);

        payload.put("messages", messages);
        payload.put("temperature", 0.7);

        try (OutputStream os = conn.getOutputStream()) {
            byte[] input = payload.toString().getBytes(StandardCharsets.UTF_8);
            os.write(input, 0, input.length);
        }

        int code = conn.getResponseCode();
        if (code != 200) {
            BufferedReader br = new BufferedReader(new InputStreamReader(conn.getErrorStream(), StandardCharsets.UTF_8));
            StringBuilder errResp = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) errResp.append(line);
            throw new RuntimeException("HTTP " + code + ": " + errResp.toString());
        }

        BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
        StringBuilder resp = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null) resp.append(line);

        JSONObject jsonResp = new JSONObject(resp.toString());
        JSONArray choices = jsonResp.getJSONArray("choices");
        if (choices.length() > 0) {
            JSONObject firstChoice = choices.getJSONObject(0);
            JSONObject msg = firstChoice.getJSONObject("message");
            return msg.getString("content");
        }
        throw new RuntimeException("API 返回结果为空");
    }

    /**
     * Gemini 原生 API 调用实现
     */
    private String callGeminiAPI(SharedPreferences prefs, String systemPrompt, String userPrompt) throws Exception {
        String apiKey = prefs.getString(PREF_API_KEY, "").trim();
        String model = prefs.getString(PREF_MODEL_NAME, "gemini-1.5-flash").trim();

        String endpoint = String.format("https://generativelanguage.googleapis.com/v1beta/models/%s:generateContent?key=%s", model, apiKey);

        URL url = new URL(endpoint);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setDoOutput(true);

        JSONObject payload = new JSONObject();
        JSONArray contents = new JSONArray();
        JSONObject contentObj = new JSONObject();
        JSONArray parts = new JSONArray();
        JSONObject part = new JSONObject();
        part.put("text", systemPrompt + "\n\n用户数据：\n" + userPrompt);
        parts.put(part);
        contentObj.put("parts", parts);
        contents.put(contentObj);
        payload.put("contents", contents);

        try (OutputStream os = conn.getOutputStream()) {
            byte[] input = payload.toString().getBytes(StandardCharsets.UTF_8);
            os.write(input, 0, input.length);
        }

        int code = conn.getResponseCode();
        if (code != 200) {
            throw new RuntimeException("Gemini HTTP Error: " + code);
        }

        BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
        StringBuilder resp = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null) resp.append(line);

        JSONObject jsonResp = new JSONObject(resp.toString());
        JSONArray candidates = jsonResp.getJSONArray("candidates");
        if (candidates.length() > 0) {
            JSONObject cand = candidates.getJSONObject(0);
            JSONObject content = cand.getJSONObject("content");
            JSONArray partsArr = content.getJSONArray("parts");
            return partsArr.getJSONObject(0).getString("text");
        }
        throw new RuntimeException("Gemini API 返回结果为空");
    }

    private String testOpenAIConnection(String baseUrl, String apiKey, String model) throws Exception {
        SharedPreferences tempPrefs = context.getSharedPreferences("temp", Context.MODE_PRIVATE);
        tempPrefs.edit().putString(PREF_BASE_URL, baseUrl).putString(PREF_API_KEY, apiKey).putString(PREF_MODEL_NAME, model).apply();
        String reply = callOpenAICompatibleAPI(tempPrefs, "You are a helpful assistant.", "Hello! Reply with 'API Connected Successfully!'");
        return "✅ API 测试通过！模型响应：\n\n" + reply;
    }

    private String testGeminiConnection(String baseUrl, String apiKey, String model) throws Exception {
        SharedPreferences tempPrefs = context.getSharedPreferences("temp", Context.MODE_PRIVATE);
        tempPrefs.edit().putString(PREF_API_KEY, apiKey).putString(PREF_MODEL_NAME, model).apply();
        String reply = callGeminiAPI(tempPrefs, "You are a helpful assistant.", "Hello! Reply with 'Gemini API Connected Successfully!'");
        return "✅ Gemini API 测试通过！模型响应：\n\n" + reply;
    }

    private String buildSleepPrompt(RecordingTask task, List<SnoreRecording> recordings) {
        int count = recordings.size();
        long durationMs = task.getDuration();
        long minutes = durationMs / (1000 * 60);

        StringBuilder sb = new StringBuilder();
        sb.append(String.format("任务 ID: #%d\n", task.getTaskId()));
        sb.append(String.format("监测时长: %d 分钟\n", Math.max(1, minutes)));
        sb.append(String.format("检测到的打呼与异响事件总数: %d 次\n", count));
        sb.append("详细打呼与音效事件采样记录：\n");

        int maxDetail = Math.min(count, 15);
        for (int i = 0; i < maxDetail; i++) {
            SnoreRecording r = recordings.get(i);
            sb.append(String.format(" - 事件 #%d: 识别类别 [%s], 音量分贝 %.1f dB, 置信度 %.0f%%\n",
                    i + 1, r.getLabel(), r.getVolume(), r.getConfidence() * 100));
        }
        return sb.toString();
    }

    private void generateLocalFallbackReport(RecordingTask task, List<SnoreRecording> recordings, AnalysisCallback callback) {
        int snoreCount = recordings.size();
        long totalDurationMs = task.getDuration();
        long durationMinutes = totalDurationMs / (1000 * 60);

        StringBuilder report = new StringBuilder();
        report.append("## 🌙 AI 夜间睡眠健康与打呼评估报告 (内置规则引擎)\n\n");
        report.append(String.format("- **监测时长**：%d 分钟\n", Math.max(1, durationMinutes)));
        report.append(String.format("- **打呼与异常音次数**：%d 次\n", snoreCount));
        
        if (snoreCount == 0) {
            report.append("- **睡眠质量评级**：🌟🌟🌟🌟🌟 极佳\n\n");
            report.append("### 💡 健康建议\n未检测到明显的夜间打呼声，呼吸平稳。建议保持良好的作息习惯。");
        } else if (snoreCount < 10) {
            report.append("- **睡眠质量评级**：🌟🌟🌟🌟 良好 (轻度打呼)\n\n");
            report.append("### 💡 健康建议\n偶有轻微打呼，多发生于仰卧睡眠姿势。建议尝试侧卧睡姿并保持室内空气湿润。");
        } else {
            report.append("- **睡眠质量评级**：🌟🌟 需关注 (中度打呼)\n\n");
            report.append("### ⚠️ 潜在健康提示\n监测到较频繁的打呼事件。提示可能存在轻度阻塞性睡眠呼吸暂停 (OSAHS) 风险，建议注意睡姿调节或咨询医师。");
        }

        report.append("\n\n---\n*💡 提示：您可在“类别设置 -> 🤖 AI大模型配置”中输入 OpenAI / DeepSeek / 通义千问 API Key，开启实时在线多模态 LLM 诊断。*");

        String finalResult = report.toString();
        mainHandler.post(() -> callback.onSuccess(finalResult));
    }
}
