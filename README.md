# 打呼噜监测器 (Snore Detector)

这是一个Android应用程序，用于实时监测声音并检测打呼噜。当检测到打呼噜时，它会记录这段录音并记录时间，每次开始算一个任务，每个任务下有所有的录音记录。

## 功能特性

- 实时音频监测和打呼噜检测
- 自动录音功能（检测到打呼噜时）
- 任务管理系统（每次监测为一个任务）
- 录音记录管理（每个任务下的录音）
- 息屏后持续录音支持
- 通知栏状态显示
- 前台服务确保稳定运行

## 技术实现

### 打呼噜检测算法
- 使用YAMNet模型进行专业音频分类
- 基于机器学习的音频事件检测
- 实时音频流处理
- 多类别声音识别（包括打呼噜、呼吸声等）

### 核心组件
- **MainActivity**: 主界面，控制录音开始/停止
- **AudioRecordingService**: 后台录音服务，实现核心录音和检测逻辑
- **SnoreDetector**: 打呼噜检测算法实现
- **TaskManager**: 任务和录音记录管理
- **NotificationHelper**: 通知管理
- **PowerManagerHelper**: 电源管理，确保息屏后继续运行

### 权限需求
- RECORD_AUDIO: 录制音频
- WRITE_EXTERNAL_STORAGE: 保存录音文件
- READ_EXTERNAL_STORAGE: 读取录音文件
- FOREGROUND_SERVICE: 前台服务运行
- FOREGROUND_SERVICE_MICROPHONE: Android 14+麦克风前台服务权限
- READ_MEDIA_AUDIO: Android 13+媒体音频权限
- RECEIVE_BOOT_COMPLETED: 开机启动服务
- REQUEST_IGNORE_BATTERY_OPTIMIZATIONS: 请求忽略电池优化
- WAKE_LOCK: 保持CPU运行
- SYSTEM_ALERT_WINDOW: 悬浮窗权限（可选）

## 项目结构

```
app/
├── src/main/
│   ├── java/com/example/snoredetector/
│   │   ├── MainActivity.java           # 主活动
│   │   ├── AudioRecordingService.java  # 音频录制服务
│   │   ├── SnoreDetector.java          # 打呼噜检测算法
│   │   ├── TaskManager.java            # 任务管理器
│   │   ├── NotificationHelper.java     # 通知辅助类
│   │   ├── PowerManagerHelper.java     # 电源管理辅助类
│   │   ├── BatteryOptimizationHelper.java # 电池优化辅助类
│   │   └── BootReceiver.java           # 开机启动接收器
│   ├── res/                           # 资源文件
│   └── AndroidManifest.xml            # 应用配置
```

## 使用方法

1. 安装APK到Android设备
2. 授予所有必要权限（特别是麦克风和存储权限）
3. 点击"开始监测"按钮启动服务
4. 应用将在后台持续监测打呼噜
5. 检测到打呼噜时会自动录音并发送通知
6. 可以通过点击"停止监测"按钮停止服务

## 注意事项

- 为了确保应用在后台持续运行，请将应用加入电池优化白名单
- 录音文件保存在应用私有目录中，路径为 `/Android/data/com.example.snoredetector/files/Music/SnoreRecordings/`
- 应用使用前台服务确保稳定运行，会在通知栏显示运行状态
- 需要下载YAMNet模型文件(yamnet.tflite)并放入assets目录才能正常使用高级音频检测功能