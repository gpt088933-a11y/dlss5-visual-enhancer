package com.gameglow;

import android.content.Context;
import android.content.SharedPreferences;

/** Slider values (0..100), shared by the UI and the GL thread. */
final class Settings {
    static final int SHARP = 0, CLARITY = 1, SATURATION = 2, CONTRAST = 3, BRIGHTNESS = 4,
            WARMTH = 5, GLOW = 6, VIGNETTE = 7, SCANLINES = 8, PIXEL = 9, RETRO = 10,
            SCALE = 11,
            OUTPUT = 12, FSR = 13, HIGH_HZ = 14, COUNT = 15;
    static final String[] NAMES = {"Sharpness (RCAS)", "Clarity", "Saturation", "Contrast",
            "Brightness", "Warmth", "Glow", "Vignette", "Scanlines", "Pixel size",
            "Retro colors", "Render resolution %", "Output quality % (mas mababa = mas mabilis)", "FSR", "Max Hz"};
    /** 50 means "no change" for the two-way sliders. */
    static final int[] NEUTRAL = {0, 0, 50, 50, 50, 50, 0, 0, 0, 0, 0, 100, 70, 1, 0};

    static final String[] PRESET_NAMES = {"Reset", "Vivid", "Cinema", "Sharp", "Real*", "Pixel"};
    static final int[][] PRESETS = {
            {0, 0, 50, 50, 50, 50, 0, 0, 0, 0, 0},
            {35, 30, 68, 57, 52, 50, 20, 0, 0, 0, 0},
            {20, 35, 44, 62, 47, 60, 35, 45, 0, 0, 0},
            {85, 45, 52, 54, 50, 50, 0, 0, 0, 0, 0},
            {45, 60, 55, 59, 49, 53, 30, 18, 0, 0, 0},
            {0, 0, 62, 56, 50, 50, 0, 0, 20, 30, 45}};

    static final String[] MODE_NAMES = {"Native", "Ultra Q", "Quality", "Balanced", "Perf",
            "Ultra Perf"};
    static final int[] MODE_SCALES = {100, 77, 67, 59, 50, 33};

    final int[] v = new int[COUNT];
    volatile boolean compare;
    private final SharedPreferences prefs;

    Settings(Context c) {
        prefs = c.getSharedPreferences("gameglow4", Context.MODE_PRIVATE);
        for (int i = 0; i < COUNT; i++) v[i] = prefs.getInt("v" + i, NEUTRAL[i]);
    }

    void set(int i, int value) {
        v[i] = value;
        prefs.edit().putInt("v" + i, value).apply();
    }
}
