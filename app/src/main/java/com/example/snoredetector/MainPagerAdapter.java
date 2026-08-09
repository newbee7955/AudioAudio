package com.example.snoredetector;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.viewpager2.adapter.FragmentStateAdapter;

public class MainPagerAdapter extends FragmentStateAdapter {

    public MainPagerAdapter(@NonNull FragmentActivity fragmentActivity) {
        super(fragmentActivity);
    }

    @NonNull
    @Override
    public Fragment createFragment(int position) {
        switch (position) {
            case 0:
                return new AudioDetectionFragment();
            case 1:
                return new VideoDetectionFragment();
            default:
                return new AudioDetectionFragment();
        }
    }

    @Override
    public int getItemCount() {
        return 2; // 两个Tab：音频检测和视频检测
    }
}
