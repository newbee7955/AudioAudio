# YAMNet模型设置指南

## 概述

本应用使用Google的YAMNet模型进行音频分类，以提高打呼噜检测的准确性。YAMNet是一个预训练的音频分类模型，可以识别超过500种音频事件。

## 获取YAMNet模型

### 方法一：从TensorFlow Hub下载

1. 访问[YAMNet TensorFlow Hub页面](https://tfhub.dev/google/yamnet/1)
2. 点击"Download"按钮下载模型文件
3. 将下载的`yamnet.tflite`文件复制到项目的`app/src/main/assets/`目录

### 方法二：使用命令行下载

```bash
# 在项目根目录下执行
cd app/src/main/assets/
wget https://storage.googleapis.com/tfhub-lite-models/google/yamnet/1.tflite -O yamnet.tflite
```

## 文件结构

下载完成后，您的项目assets目录应该是这样的：

```
app/
└── src/main/
    └── assets/
        ├── yamnet.tflite          # YAMNet模型文件
        └── yamnet_labels.txt      # YAMNet标签文件（已包含）
```

## 验证模型

确保模型文件正确加载：

1. 检查`yamnet.tflite`文件是否存在
2. 检查文件大小是否合理（通常几MB）
3. 运行应用并观察日志，确认没有模型加载错误

## 模型使用

YAMNet模型将执行以下操作：

1. 接收音频输入（16kHz采样率）
2. 提取音频特征
3. 对音频进行分类（521个类别）
4. 返回与打呼噜相关的置信度分数

## 注意事项

- 模型文件较大，请确保有足够的存储空间
- 首次加载模型可能需要几秒钟
- 模型推理需要一定的计算资源，可能影响电池续航
- 如果模型文件不存在，应用将使用备用检测算法

## 性能优化

- 模型推理在后台线程执行，不会阻塞UI
- 使用音频缓冲区累积足够的数据进行有效分类
- 设置了合适的置信度阈值以平衡准确性和响应速度