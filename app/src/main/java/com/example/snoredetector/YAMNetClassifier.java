package com.example.snoredetector;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.util.Log;

import org.tensorflow.lite.Interpreter;
import org.tensorflow.lite.support.common.FileUtil;
import org.tensorflow.lite.support.tensorbuffer.TensorBuffer;
import org.tensorflow.lite.Delegate;
import org.tensorflow.lite.nnapi.NnApiDelegate;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.util.List;

/**
 * 使用YAMNet模型进行音频分类的类
 */
public class YAMNetClassifier {
    private static final String TAG = "YAMNetClassifier";
    private static final String MODEL_FILE_NAME = "lite-model_yamnet_classification_tflite_1.tflite";
    private static final String LABELS_FILE_NAME = "yamnet_class_map.csv";
    
    private Interpreter interpreter;
    private List<String> labels;
    private Context context;
    private final TensorBuffer inputTensor = TensorBuffer.createFixedSize(new int[]{1, YAMNetClassifier.INPUT_SIZE}, org.tensorflow.lite.DataType.FLOAT32);
    private final TensorBuffer outputTensor = TensorBuffer.createFixedSize(new int[]{1, 521}, org.tensorflow.lite.DataType.FLOAT32);
    
    // 打鼾与呼气异常相关标签及其权重定义
    private static final java.util.Map<String, Float> SNORE_WEIGHTS = new java.util.HashMap<String, Float>() {{
        put("Snoring", 1.0f);
        put("Breathing", 0.75f);
        put("Wheeze", 0.85f);
        put("Snort", 0.85f);
        put("Gasp", 0.65f);
        put("Sigh", 0.4f);
        put("Throat clearing", 0.5f);
        put("Cough", 0.3f);
    }};
    
    // YAMNet模型参数
    static final int INPUT_SIZE = 15600; // YAMNet期望的输入大小 (约1秒的16kHz音频)
    private static final int SAMPLE_RATE = 16000; // YAMNet期望的采样率
    
    public YAMNetClassifier(Context context) {
        Log.d(TAG, "========== YAMNetClassifier Constructor START ==========");
        this.context = context;
        Log.d(TAG, "Calling initializeModel()...");
        initializeModel();
        Log.d(TAG, "========== YAMNetClassifier Constructor END ==========");
    }
    
    /**
     * 初始化YAMNet模型
     */
    private void initializeModel() {
        Log.d(TAG, "========== initializeModel START ==========");
        try {
            // 使用TFLite Support库加载模型，更可靠
            Log.d(TAG, "Loading model file: " + MODEL_FILE_NAME);
            MappedByteBuffer modelBuffer = FileUtil.loadMappedFile(context, MODEL_FILE_NAME);
            Log.d(TAG, "Model file loaded successfully, size: " + modelBuffer.capacity() + " bytes");
            
            // 创建Interpreter选项
            Log.d(TAG, "Creating Interpreter options...");
            Interpreter.Options options = new Interpreter.Options();
            options.setNumThreads(4);
            Log.d(TAG, "Options created: numThreads=4");
            
            // 暂时禁用NNAPI以提高在某些设备（如荣耀/华为）上的稳定性
            /*
            try {
                Delegate nnApiDelegate = new NnApiDelegate();
                options.addDelegate(nnApiDelegate);
                Log.d(TAG, "NNAPI委托已启用");
            } catch (Exception e) {
                Log.w(TAG, "无法启用NNAPI委托，使用CPU执行: " + e.getMessage());
            }
            */
            
            Log.d(TAG, "Creating TFLite Interpreter...");
            interpreter = new Interpreter(modelBuffer, options);
            Log.d(TAG, "Interpreter created successfully");
            
            // 加载并解析CSV标签文件
            Log.d(TAG, "Loading labels from CSV...");
            loadLabelsFromCSV();
            Log.d(TAG, "Labels loaded successfully");
            
            Log.d(TAG, "YAMNet模型加载成功");
            Log.d(TAG, "========== initializeModel SUCCESS ==========");
        } catch (IOException e) {
            Log.e(TAG, "FATAL ERROR: 加载YAMNet模型失败", e);
            e.printStackTrace();
            Log.e(TAG, "========== initializeModel FAILED ==========");
        } catch (Exception e) {
            Log.e(TAG, "FATAL ERROR: 初始化模型时发生意外错误", e);
            e.printStackTrace();
            Log.e(TAG, "========== initializeModel FAILED ==========");
        }
    }

    /**
     * 从Assets中的CSV文件加载标签
     */
    private void loadLabelsFromCSV() {
        labels = new java.util.ArrayList<>();
        try {
            java.io.InputStream is = context.getAssets().open(LABELS_FILE_NAME);
            java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.InputStreamReader(is));
            String line;
            boolean firstLine = true;
            while ((line = reader.readLine()) != null) {
                if (firstLine) {
                    firstLine = false;
                    continue; // 跳过标题行 (index,mid,display_name)
                }
                
                // 解析CSV行。注意：某些标签包含逗号并被引号括起来
                // 简单的正则表达式解析：分割逗号，但忽略引号内的逗号
                String[] parts = line.split(",(?=(?:[^\"]*\"[^\"]*\")*[^\"]*$)");
                if (parts.length >= 3) {
                    String displayName = parts[2].replace("\"", ""); // 移除引号
                    labels.add(displayName);
                }
            }
            reader.close();
            Log.d(TAG, "成功加载 " + labels.size() + " 个标签");
        } catch (IOException e) {
            Log.e(TAG, "加载标签文件失败: " + e.getMessage());
        }
    }
    
    /**
     * 检测音频中的声音类型
     * @param audioData 音频数据（应为16kHz采样率）
     * @return 检测结果，包含声音标签及其置信度
     */
    public SoundDetectionResult detectSound(float[] audioData) {
        if (interpreter == null) {
            Log.e(TAG, "YAMNet模型未初始化");
            return new SoundDetectionResult("Unknown", 0.0f, 0.0f);
        }
        
        // 确保输入数据大小正确
        float[] processedAudioData = audioData.length == INPUT_SIZE ? audioData : preprocessAudio(audioData);
        
        // The interpreter and its tensor storage belong to this classifier instance.
        inputTensor.getBuffer().rewind();
        outputTensor.getBuffer().rewind();
        // 加载输入数据
        inputTensor.loadArray(processedAudioData);
        
        try {
            // 运行推理
            interpreter.run(inputTensor.getBuffer(), outputTensor.getBuffer());
            
            // 解析结果
            float[] outputScores = outputTensor.getFloatArray();
            
            // 找出 Top-3 的结果（用于详细日志）
            int[] topIndices = new int[3];
            float[] topScores = new float[3];
            
            // 同时计算加权打鼾得分
            float weightedSnoreScore = 0.0f;
            
            for (int i = 0; i < outputScores.length; i++) {
                float score = outputScores[i];
                String labelName = (labels != null && i < labels.size()) ? labels.get(i) : "";
                
                // 计算加权分
                if (SNORE_WEIGHTS.containsKey(labelName)) {
                    weightedSnoreScore += score * SNORE_WEIGHTS.get(labelName);
                }

                // 找 Top-3
                for (int j = 0; j < 3; j++) {
                    if (score > topScores[j]) {
                        for (int k = 2; k > j; k--) {
                            topScores[k] = topScores[k-1];
                            topIndices[k] = topIndices[k-1];
                        }
                        topScores[j] = score;
                        topIndices[j] = i;
                        break;
                    }
                }
            }
            
            // 最高得分
            float maxScore = topScores[0];
            int maxIndex = topIndices[0];
            
            String detectedLabel = "Unknown";
            if (maxIndex != -1 && labels != null && maxIndex < labels.size()) {
                detectedLabel = labels.get(maxIndex);
            }
            
            // 如果加权分很高但 Top-1 不是 Snoring，日志记录一下
            if (weightedSnoreScore > 0.4f) {
                Log.d(TAG, String.format("[SnoreScore] Weighted Score: %.3f (Top-1: %s)", 
                    weightedSnoreScore, detectedLabel));
            }
            
            // 输出详细日志：Top-3 结果
            if (maxScore >= 0.3f) {
                StringBuilder logMsg = new StringBuilder();
                logMsg.append("[YAMNet] ");
                
                for (int i = 0; i < 3; i++) {
                    if (topScores[i] > 0.01f && topIndices[i] < labels.size()) {
                        if (i > 0) logMsg.append(", ");
                        logMsg.append(String.format("%d:%s(%.2f)", 
                            i+1, labels.get(topIndices[i]), topScores[i]));
                    }
                }
                
                Log.d(TAG, logMsg.toString());
            }
            
            return new SoundDetectionResult(detectedLabel, maxScore, weightedSnoreScore);
        } catch (Exception e) {
            Log.e(TAG, "运行YAMNet模型推理失败: " + e.getMessage());
            e.printStackTrace();
            return new SoundDetectionResult("Error", 0.0f, 0.0f);
        }
    }

    /**
     * 检测音频中是否包含打呼噜声 (保留以兼容旧代码，但底层使用 detectSound)
     * @param audioData 音频数据（应为16kHz采样率）
     * @return 检测结果，包含是否为打呼噜及其置信度
     */
    public SnoreDetectionResult detectSnore(float[] audioData) {
        SoundDetectionResult result = detectSound(audioData);
        boolean isSnore = result.snoreScore > 0.4f; // 使用加权分判断
        return new SnoreDetectionResult(isSnore, result.snoreScore);
    }
    
    /**
     * 预处理音频数据以适应YAMNet模型要求
     */
    private float[] preprocessAudio(float[] audioData) {
        // 调整音频数据大小以适应模型输入要求
        float[] result = new float[INPUT_SIZE];
        
        if (audioData.length >= INPUT_SIZE) {
            // 如果输入太长，截取前面的部分
            System.arraycopy(audioData, 0, result, 0, INPUT_SIZE);
        } else {
            // 如果输入太短，填充零
            System.arraycopy(audioData, 0, result, 0, audioData.length);
        }
        
        // 移除过度标准化逻辑，因为这会将背景噪音放大成虚假的声音
        // YAMNet 期望输入的波形范围在 [-1, 1] 之间，AudioUtils.bytesToFloats 已经处理了这一点
        
        return result;
    }
    
    /**
     * 判断标签是否与打呼噜相关
     */
    private boolean isSnoreRelated(String label) {
        // 检查标签是否包含与打呼噜或呼吸相关的关键词
        String[] snoreKeywords = {
            "snoring", "snore", "breathing", "wheeze", "raspberry", 
            "snort", "sniffle", "throat clearing", "cough", "gasp"
        };
        
        for (String keyword : snoreKeywords) {
            if (label.contains(keyword)) {
                return true;
            }
        }
        
        return false;
    }
    
    /**
     * 关闭并释放模型资源
     */
    public void close() {
        if (interpreter != null) {
            interpreter.close();
            interpreter = null;
        }
    }
    
    /**
     * 检测结果类（通用）
     */
    public static class SoundDetectionResult {
        public final String label;
        public final float confidence;
        public final float snoreScore; // 加权后的打鼾得分
        
        public SoundDetectionResult(String label, float confidence, float snoreScore) {
            this.label = label;
            this.confidence = confidence;
            this.snoreScore = snoreScore;
        }
        
        @Override
        public String toString() {
            return String.format("SoundDetectionResult{label='%s', confidence=%.2f, snoreScore=%.2f}", 
                label, confidence, snoreScore);
        }
    }

    /**
     * 检测结果类
     */
    public static class SnoreDetectionResult {
        public final boolean isSnore;
        public final float confidence;
        
        public SnoreDetectionResult(boolean isSnore, float confidence) {
            this.isSnore = isSnore;
            this.confidence = confidence;
        }
        
        @Override
        public String toString() {
            return "SnoreDetectionResult{" +
                    "isSnore=" + isSnore +
                    ", confidence=" + confidence +
                    '}';
        }
    }
    
    /**
     * 检查模型是否已正确加载
     */
    public boolean isModelLoaded() {
        return interpreter != null;
    }
}