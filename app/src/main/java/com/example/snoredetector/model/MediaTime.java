package com.example.snoredetector.model;

import java.util.Locale;

public final class MediaTime {
    private MediaTime() {}

    public static String duration(long ms) {
        return format(ms, ms < 1000);
    }

    public static String timestamp(long ms) {
        return format(ms, true);
    }

    private static String format(long ms, boolean fractions) {
        String clock = String.format(Locale.getDefault(), "%02d:%02d", ms / 60000, ms / 1000 % 60);
        return fractions && ms % 1000 != 0 ? clock + String.format(Locale.getDefault(), ".%03d", ms % 1000) : clock;
    }
}
