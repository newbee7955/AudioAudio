package com.example.snoredetector;

/** Display names for the selectable model classes. Stored identifiers remain the original labels. */
final class SoundLabels {
    private SoundLabels() {}

    static String display(String label) {
        if (label == null) return "";
        switch (label) {
            case "Speech": return "说话声";
            case "Singing": return "歌声";
            case "Laughter": return "笑声";
            case "Crying": return "哭声";
            case "Baby cry": return "婴儿啼哭";
            case "Infant cry": return "婴儿哭声";
            case "Cough": return "咳嗽";
            case "Sneeze": return "喷嚏";
            case "Snoring": return "鼾声";
            case "Whispering": return "耳语";
            case "Breathing": return "呼吸声";
            case "Music": return "音乐";
            case "Dog": return "狗叫声";
            case "Bark": return "吠声";
            case "Cat": return "猫叫声";
            case "Meow": return "喵声";
            case "Bird": return "鸟鸣";
            case "Chicken": return "鸡叫声";
            case "Alarm": return "警报";
            case "Siren": return "警笛";
            case "Alarm clock": return "闹钟";
            case "Doorbell": return "门铃";
            case "Ringtone": return "来电铃声";
            case "Telephone": return "电话声";
            case "Beep": return "哔声";
            case "Horn": return "喇叭声";
            case "Glass": return "玻璃声";
            case "Breaking": return "破碎声";
            case "Explosion": return "爆炸声";
            case "Bang": return "巨响";
            case "Fire": return "火焰声";
            case "Door": return "门响";
            case "Knock": return "敲门声";
            case "Tap": return "轻敲声";
            case "Clicking": return "咔哒声";
            case "Keys jangling": return "钥匙碰撞声";
            case "Water": return "水声";
            case "Running water": return "流水声";
            case "Drip": return "滴水声";
            case "Vehicle": return "车辆声";
            case "Car": return "汽车声";
            case "Engine": return "引擎声";
            case "Motorcycle": return "摩托车声";
            case "Train": return "火车声";
            case "Aircraft": return "飞机声";
            case "Rain": return "雨声";
            case "Thunder": return "雷声";
            case "Wind": return "风声";
            case "Silence": return "安静";
            default: return label;
        }
    }
}
