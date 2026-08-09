package com.example.snoredetector;

import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.viewpager2.widget.ViewPager2;

import com.google.android.material.tabs.TabLayout;
import com.google.android.material.tabs.TabLayoutMediator;

public class MainActivityNew extends AppCompatActivity {

    public static final String PREFS_NAME = "SnoreDetectorPrefs";
    public static final String PREF_CONFIDENCE_THRESHOLD = "confidence_threshold";
    public static final String PREF_TARGET_CATEGORIES = "target_categories";
    public static final float DEFAULT_CONFIDENCE_THRESHOLD = 0.60f;
    
    public static final String DEFAULT_TARGET_CATEGORIES = 
        "Speech,Singing,Laughter,Crying,Baby cry,Infant cry,Cough,Sneeze,Snoring,Whispering," +
        "Music," +
        "Dog,Bark,Cat,Meow,Bird,Chicken," +
        "Alarm,Siren,Alarm clock,Doorbell,Ringtone,Telephone,Beep,Horn," +
        "Glass,Breaking,Explosion,Bang,Fire," +
        "Door,Knock,Tap,Clicking,Keys jangling,Water,Running water,Drip," +
        "Vehicle,Car,Engine,Motorcycle,Train,Aircraft," +
        "Rain,Thunder,Wind";

    private TabLayout tabLayout;
    private ViewPager2 viewPager;
    private MainPagerAdapter pagerAdapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main_new);

        tabLayout = findViewById(R.id.tab_layout);
        viewPager = findViewById(R.id.view_pager);

        pagerAdapter = new MainPagerAdapter(this);
        viewPager.setAdapter(pagerAdapter);

        new TabLayoutMediator(tabLayout, viewPager, new TabLayoutMediator.TabConfigurationStrategy() {
            @Override
            public void onConfigureTab(@NonNull TabLayout.Tab tab, int position) {
                switch (position) {
                    case 0:
                        tab.setText("音频检测");
                        tab.setIcon(android.R.drawable.ic_btn_speak_now);
                        break;
                    case 1:
                        tab.setText("视频检测");
                        tab.setIcon(android.R.drawable.ic_menu_camera);
                        break;
                }
            }
        }).attach();
    }
}
