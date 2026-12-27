package com.gameglow;

import android.content.Context;
import android.content.SharedPreferences;

/** Slider values (0..100), shared by the UI and the GL thread. */
final class Settings {
    static final int SHARP = 0, CLARITY = 1, SATURATION = 2, CONTRAST = 3, BRIGHTNESS = 4,
            WARMTH = 5, GLOW = 6, VIGNETTE = 7, SCANLINES = 8, SCALE = 9, COUNT = 10;
    static final String[] NAMES = {"Sharpness", "Clarity", "Saturation", "Contrast",
            "Brightness", "Warmth", "Glow", "Vignette", "Scanlines", "Render quality"};
    /** 50 means "no change" for the two-way sliders. */
    static final int[] NEUTRAL = {0, 0, 50, 50, 50, 50, 0, 0, 0, 100};

    static final String[] PRESET_NAMES = {"Reset", "Vivid", "Cinema", "Sharp"};
    static final int[][] PRESETS = {
            {0, 0, 50, 50, 50, 50, 0, 0, 0},
            {35, 30, 68, 57, 52, 50, 20, 0, 0},
            {20, 35, 44, 62, 47, 60, 35, 45, 0},
            {75, 45, 52, 54, 50, 50, 0, 0, 0}};

    final int[] v = new int[COUNT];
    volatile boolean compare;
    private final SharedPreferences prefs;

    Settings(Context c) {
        prefs = c.getSharedPreferences("gameglow2", Context.MODE_PRIVATE);
        for (int i = 0; i < COUNT; i++) v[i] = prefs.getInt("v" + i, NEUTRAL[i]);
    }

    void set(int i, int value) {
        v[i] = value;
        prefs.edit().putInt("v" + i, value).apply();
    }
}
