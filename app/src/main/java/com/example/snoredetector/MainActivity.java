package com.example.snoredetector;

/** Existing shortcuts and v8 PendingIntents open the current home. */
public class MainActivity extends MainActivityNew {
    public static final String PREFS_NAME = "SnoreDetectorPrefs";
    public static final String PREF_CONFIDENCE_THRESHOLD = "confidence_threshold";
    public static final String PREF_TARGET_CATEGORIES = "target_categories";
    public static final float DEFAULT_CONFIDENCE_THRESHOLD = 0.45f;
    public static final String DEFAULT_TARGET_CATEGORIES =
            "Speech,Singing,Laughter,Crying,Baby cry,Infant cry,Cough,Sneeze,Snoring,Whispering,Music," +
            "Dog,Bark,Cat,Meow,Bird,Chicken,Alarm,Siren,Alarm clock,Doorbell,Ringtone,Telephone,Beep,Horn," +
            "Glass,Breaking,Explosion,Bang,Fire,Door,Knock,Tap,Clicking,Keys jangling,Water,Running water,Drip," +
            "Vehicle,Car,Engine,Motorcycle,Train,Aircraft,Rain,Thunder,Wind";
}
