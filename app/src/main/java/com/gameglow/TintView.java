package com.gameglow;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

/** Lite mode: plain translucent layers, no screen capture. */
final class TintView extends View {
    private final Settings s;
    private final Paint paint = new Paint();
    private final Paint edge = new Paint();

    TintView(Context c, Settings settings) {
        super(c);
        s = settings;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        float r = (float) Math.hypot(w, h) / 2f;
        edge.setShader(new RadialGradient(w / 2f, h / 2f, Math.max(1f, r),
                new int[]{Color.TRANSPARENT, Color.TRANSPARENT, Color.BLACK},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas c) {
        int warm = s.v[Settings.WARMTH] - 50;
        if (warm != 0) {
            int a = Math.abs(warm);
            c.drawColor(warm > 0 ? Color.argb(a, 255, 140, 0) : Color.argb(a, 0, 120, 255));
        }
        int bright = s.v[Settings.BRIGHTNESS] - 50;
        if (bright != 0) {
            int a = Math.abs(bright) * 2;
            c.drawColor(bright > 0 ? Color.argb(a / 2, 255, 255, 255) : Color.argb(a, 0, 0, 0));
        }
        if (s.v[Settings.VIGNETTE] > 0) {
            edge.setAlpha(s.v[Settings.VIGNETTE] * 255 / 100);
            c.drawRect(0, 0, getWidth(), getHeight(), edge);
        }
        if (s.v[Settings.PIXEL] > 0) {
            // LCD style grid for a pixelated look; the game picture itself is not resampled
            int step = 3 + s.v[Settings.PIXEL] / 8;
            paint.setColor(Color.argb(70, 0, 0, 0));
            for (int y = 0; y < getHeight(); y += step) c.drawRect(0, y, getWidth(), y + 1, paint);
            for (int x = 0; x < getWidth(); x += step) c.drawRect(x, 0, x + 1, getHeight(), paint);
        }
        if (s.v[Settings.SCANLINES] > 0) {
            paint.setColor(Color.argb(s.v[Settings.SCANLINES], 0, 0, 0));
            for (int y = 0; y < getHeight(); y += 4) c.drawRect(0, y, getWidth(), y + 2, paint);
        }
    }
}
