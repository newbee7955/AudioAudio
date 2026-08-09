# SnoreDetector 项目技术架构与识别录音逻辑总结

## 📋 一、项目概览

**项目名称**: SnoreDetector（声音检测与录音系统）  
**核心功能**: 实时检测和录制多种声音类型（打呼噜、说话、动物叫声等43个类别）  
**应用场景**: 睡眠监测、婴儿监护、安全监控、声音事件记录

---

## 🏗️ 二、技术架构

### 2.1 整体架构

```mermaid
graph TB
    subgraph UI_Layer [用户界面层]
        MainActivity[MainActivity 主界面]
        HistoryActivity[RecordingHistoryActivity 历史记录]
        SettingsActivity[CategorySettingsActivity 类别配置]
        DetailActivity[TaskDetailActivity 录音详情]
    end

    subgraph Service_Layer [服务层]
        AudioService[AudioRecordingService 前台服务]
    end

    subgraph Detection_Layer [核心检测层]
        Detector[SnoreDetector 检测控制器]
        Classifier[YAMNetClassifier AI模型封装]
    end

    subgraph Data_Layer [数据处理层]
        AudioUtils[AudioUtils 音频工具]
        TaskManager[TaskManager 任务管理]
    end

    UI_Layer --> Service_Layer
    Service_Layer --> Detection_Layer
    Service_Layer --> Data_Layer
    Detection_Layer --> Classifier
    Detection_Layer --> AudioUtils
    Data_Layer --> SQLite[(SQLite 数据库)]
```

### 2.2 技术栈

| 层级 | 技术/框架 | 版本 | 用途 |
|------|----------|------|------|
| **开发平台** | Android | SDK 21-34 | 应用运行平台 |
| **AI框架** | TensorFlow Lite | 2.13.0 | 模型推理引擎 |
| **AI模型** | YAMNet | v1 | 521类音频分类模型 |
| **UI框架** | Material Design | 1.10.0 | 界面设计规范 |
| **数据存储** | SQLite | 系统自带 | 本地任务与录音索引 |
| **音频处理** | AudioRecord | 系统API | 高保真音频采集 |

---

## 🎯 三、核心识别录音逻辑

### 3.1 识别算法：YAMNet 深度学习模型

**技术特点：**
- **架构**: 基于 MobileNet 的深度可分离卷积神经网络。
- **输入**: 16kHz 采样率，0.96秒音频窗口（15600 样本）。
- **输出**: 521 维置信度向量，覆盖人类语言、动物、器物、自然等全方位声音。

### 3.2 滑动窗口机制（Sliding Window）

**设计目标**: 确保推理实时性并防止声音事件在边界丢失。
- **窗口大小**: 0.96秒 (15600 samples)。
- **步长 (Hop Size)**: 0.48秒 (7680 samples)，即 50% 重叠。
- **缓冲区**: 环形缓冲区 (Ring Buffer)，大小为 2 倍窗口，实现零拷贝数据滚动。

### 3.3 EMA 时间平滑（Exponential Moving Average）

**目的**: 消除模型推理的瞬时抖动，使检测结果更稳定。
- **公式**: `smoothed[t] = 0.7 × raw[t] + 0.3 × smoothed[t-1]`
- **策略**: 标签一致时应用平滑，标签切换时立即响应，平衡了稳定性和灵敏度。

### 3.4 双阈值状态机（Hysteresis State Machine）

**核心逻辑**: 采用迟滞比较器原理，防止在阈值边缘频繁触发录音。
- **进入阈值 (Enter)**: 置信度 ≥ 0.6，且需连续 2 帧（约1秒）满足。
- **退出阈值 (Exit)**: 置信度 < 0.4，需连续 3 帧（约1.5秒）满足。
- **状态流转**: `IDLE` (监测中) ↔ `ACTIVE` (录制中)。

### 3.5 多层链式过滤

通过 `if-else` 链确保逻辑互斥，防止多重判定导致的结果失效：
1. **音量过滤**: RMS < 100 自动忽略。
2. **类别过滤**: 匹配用户自定义的 43 类白名单。
3. **噪音排除**: 明确剔除 Silence、Background noise 等无意义类别。

### 3.6 录音保障机制

- **最短时长**: 3秒兜底（即使检测到声音仅 1 秒，也会录满 3 秒）。
- **最长时长**: 120秒强制切割，防止文件过大。
- **智能停止**: 满足最短时长且最近 2 秒处于安静状态时自动结束。
- **采样率分离**: 16kHz 识别（保证模型精度），48kHz 存储（保证回放音质）。

---

## 🎨 四、项目技术亮点

1. **实时生效配置**: 修改录音类别后，通过广播通知 Service 动态重载配置，无需重启应用。
2. **高可用性**: 结合 WakeLock 和前台服务，保障应用在后台长时间稳定运行。
3. **自适应重采样**: 线性插值重采样算法，支持多种硬件采样率自动适配模型要求。
4. **性能平衡**: 400ms 推理限频与 4 线程并行处理，在保证检测精度的同时大幅降低功耗。

---

## 🚀 五、总结

该项目是一套完整的**移动端边缘侧音频 AI 解决方案**。它成功地将 Google 领先的 **YAMNet 深度学习模型**与传统的**信号处理算法（EMA、滑动窗口、状态机）**相结合，构建了一个既有深度学习的高准确性，又具备传统工程方案稳定性的商用级声音监测系统。