package com.gameglow;

import android.content.Context;
import android.content.SharedPreferences;

/** Slider values (0..100), shared by the UI and the GL thread. */
final class Settings {
    static final int SHARP = 0, SATURATION = 1, CONTRAST = 2, BRIGHTNESS = 3,
            WARMTH = 4, VIGNETTE = 5, SCANLINES = 6, SCALE = 7, COUNT = 8;
    static final String[] NAMES = {"Sharpness", "Saturation", "Contrast", "Brightness",
            "Warmth", "Vignette", "Scanlines", "Render quality"};
    /** 50 means "no change" for the two-way sliders. */
    static final int[] NEUTRAL = {0, 50, 50, 50, 50, 0, 0, 100};

    static final String[] PRESET_NAMES = {"Reset", "Vivid", "Cinematic", "Sharp"};
    static final int[][] PRESETS = {
            {0, 50, 50, 50, 50, 0, 0},
            {35, 68, 58, 52, 50, 0, 0},
            {25, 44, 62, 47, 60, 45, 0},
            {75, 52, 54, 50, 50, 0, 0}};

    final int[] v = new int[COUNT];
    volatile boolean compare;
    private final SharedPreferences prefs;

    Settings(Context c) {
        prefs = c.getSharedPreferences("gameglow", Context.MODE_PRIVATE);
        for (int i = 0; i < COUNT; i++) v[i] = prefs.getInt("v" + i, NEUTRAL[i]);
    }

    void set(int i, int value) {
        v[i] = value;
        prefs.edit().putInt("v" + i, value).apply();
    }
}
