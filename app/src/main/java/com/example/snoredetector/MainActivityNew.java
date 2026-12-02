package com.example.snoredetector;

import android.content.Intent;
import android.os.Bundle;
import androidx.appcompat.app.AppCompatActivity;
import androidx.viewpager2.widget.ViewPager2;
import com.google.android.material.tabs.TabLayout;
import com.google.android.material.tabs.TabLayoutMediator;

public class MainActivityNew extends AppCompatActivity {
    static final String OPEN_MONITOR = "com.example.snoredetector.OPEN_MONITOR";
    private ViewPager2 pager;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setContentView(R.layout.activity_main_new);
        MediaJobs.recover(this);
        pager = findViewById(R.id.view_pager);
        pager.setAdapter(new MainPagerAdapter(this));
        new TabLayoutMediator((TabLayout) findViewById(R.id.tab_layout), pager,
                (tab, index) -> tab.setText(index == 0 ? "现场监测" : "视频分析")).attach();
        if (saved == null) showDestination(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        showDestination(intent);
    }

    private void showDestination(Intent intent) {
        if ("video".equals(intent.getStringExtra("source"))) {
            pager.setCurrentItem(1, false);
            String job = intent.getStringExtra(MediaJobs.EXTRA_JOB_ID);
            if (job != null) {
                Bundle target = new Bundle();
                target.putString(MediaJobs.EXTRA_JOB_ID, job);
                getSupportFragmentManager().setFragmentResult(MediaJobs.VIDEO_JOB_REQUEST, target);
            }
        } else if (OPEN_MONITOR.equals(intent.getAction())) pager.setCurrentItem(0, false);
    }
}
