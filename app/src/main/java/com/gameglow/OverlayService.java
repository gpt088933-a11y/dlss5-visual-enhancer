package com.gameglow;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.hardware.input.InputManager;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

public class OverlayService extends Service {
    static final String EXTRA_CODE = "code", EXTRA_DATA = "data";
    private static final String ACTION_STOP = "stop";

    private final Handler main = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private Settings settings;

    private View effect;            // full screen, never takes touches
    private TintView tint;
    private View bubble, panel;
    private WindowManager.LayoutParams bubbleParams;

    private MediaProjection projection;
    private int lastFrames;
    private long lastTick;
    private final Runnable meter = new Runnable() {
        @Override
        public void run() {
            if (bubble == null) return;
            long now = SystemClock.elapsedRealtime();
            String text;
            if (tint != null) {
                // Lite mode cannot see the game's frames, so show the screen's refresh rate
                text = Math.round(getSystemService(DisplayManager.class)
                        .getDisplay(Display.DEFAULT_DISPLAY).getRefreshRate()) + "\nHz";
            } else {
                int total = renderer == null ? 0 : renderer.frames;
                long passed = Math.max(1, now - lastTick);
                text = Math.round(Math.max(0, total - lastFrames) * 1000f / passed) + "\nFPS";
                lastFrames = total;
            }
            lastTick = now;
            ((TextView) bubble).setText(text);
            main.postDelayed(this, 1000);
        }
    };
    private VirtualDisplay display;
    private Renderer renderer;
    private int capW, capH, viewW, viewH;
    private SurfaceTexture outputTexture;

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        wm = getSystemService(WindowManager.class);
        settings = new Settings(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        Intent data = intent.getParcelableExtra(EXTRA_DATA);
        boolean enhance = data != null && Build.VERSION.SDK_INT >= 34;
        clearAll();
        goForeground(enhance);
        if (enhance) startEnhance(intent.getIntExtra(EXTRA_CODE, 0), data);
        else startLite();
        addBubble();
        return START_NOT_STICKY;
    }

    private void goForeground(boolean enhance) {
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("gg", "GameGlow", NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this, 0,
                new Intent(this, OverlayService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, "gg")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle("GameGlow is running")
                .setContentText("Tap to stop")
                .setContentIntent(stop)
                .build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, enhance
                    ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                    : ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(1, n);
        }
    }

    // ---- full screen layers ----

    private WindowManager.LayoutParams fullScreen() {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        // Android 12+ blocks touches through overlays more opaque than this.
        if (Build.VERSION.SDK_INT >= 31) {
            lp.alpha = getSystemService(InputManager.class).getMaximumObscuringOpacityForTouch();
        }
        if (Build.VERSION.SDK_INT >= 30) {
            lp.setFitInsetsTypes(0);
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        }
        return lp;
    }

    private void startLite() {
        tint = new TintView(this, settings);
        effect = tint;
        wm.addView(effect, fullScreen());
        applyRefreshRate();
    }

    private void applyRefreshRate() {
        if (tint == null || Build.VERSION.SDK_INT < 30) return;
        float best = 0;
        for (Display.Mode mode : getSystemService(DisplayManager.class)
                .getDisplay(Display.DEFAULT_DISPLAY).getSupportedModes()) {
            best = Math.max(best, mode.getRefreshRate());
        }
        WindowManager.LayoutParams lp = (WindowManager.LayoutParams) tint.getLayoutParams();
        lp.preferredRefreshRate = settings.v[Settings.HIGH_HZ] == 1 ? best : 0;
        wm.updateViewLayout(tint, lp);
    }

    private void startEnhance(int code, Intent data) {
        projection = getSystemService(MediaProjectionManager.class).getMediaProjection(code, data);
        if (projection == null) {
            stopSelf();
            return;
        }
        final MediaProjection mine = projection;
        mine.registerCallback(new MediaProjection.Callback() {
            @Override
            public void onStop() {
                if (projection == mine) stopSelf();
            }

            @Override
            public void onCapturedContentResize(int width, int height) { resize(width, height); }

            @Override
            public void onCapturedContentVisibilityChanged(boolean visible) {
                // Hide the effect when the captured game is not on screen.
                if (effect != null) effect.setVisibility(visible ? View.VISIBLE : View.INVISIBLE);
            }
        }, main);

        Point size = screenSize();
        capW = size.x;
        capH = size.y;

        TextureView view = new TextureView(this);
        view.setOpaque(false);
        view.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(SurfaceTexture out, int w, int h) {
                if (projection == null) return;
                outputTexture = out;
                viewW = w;
                viewH = h;
                applyOutput();
                renderer = new Renderer(asset("enhance.frag"), new Surface(out), settings, w, h,
                        input -> main.post(() -> attach(input)));
                applyResolution();
            }

            @Override
            public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) {
                viewW = w;
                viewH = h;
                applyOutput();
                if (renderer != null) renderer.redraw();
            }

            @Override
            public boolean onSurfaceTextureDestroyed(SurfaceTexture s) { return true; }

            @Override
            public void onSurfaceTextureUpdated(SurfaceTexture s) { }
        });
        effect = view;
        wm.addView(effect, fullScreen());
    }

    private String asset(String name) {
        try (InputStream in = getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            for (int n; (n = in.read(buffer)) > 0; ) out.write(buffer, 0, n);
            return out.toString("UTF-8");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private void attach(Surface input) {
        if (projection == null || display != null) return;
        display = projection.createVirtualDisplay("gameglow", capW, capH,
                getResources().getDisplayMetrics().densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, input, null, null);
    }

    private void resize(int width, int height) {
        if (width <= 0 || height <= 0) return;
        capW = width;
        capH = height;
        applyResolution();
    }

    private void applyOutput() {
        if (outputTexture == null) return;
        float o = Math.max(40, settings.v[Settings.OUTPUT]) / 100f;
        outputTexture.setDefaultBufferSize(Math.round(viewW * o), Math.round(viewH * o));
    }

    private void applyResolution() {
        if (renderer == null) return;
        renderer.resize(capW, capH);
        if (display != null) {
            display.resize(capW, capH, getResources().getDisplayMetrics().densityDpi);
        }
    }

    private Point screenSize() {
        Point p = new Point();
        getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY).getRealSize(p);
        return p;
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        if (bubble != null) {
            bubbleParams.x = 0;
            bubbleParams.y = dp(120);
            wm.updateViewLayout(bubble, bubbleParams);
        }
        closePanel();
    }

    // ---- floating bubble and settings window ----

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private WindowManager.LayoutParams floating(int w, int h) {
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(w, h,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        return lp;
    }

    private static GradientDrawable rounded(int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    private void addBubble() {
        TextView b = new TextView(this);
        b.setText("GG");
        b.setTextSize(12);
        b.setTextColor(Color.WHITE);
        b.setGravity(Gravity.CENTER);
        b.setBackground(rounded(0xCC6C5CE7, dp(28)));
        bubble = b;
        bubbleParams = floating(dp(56), dp(56));
        bubbleParams.y = dp(120);
        b.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY;
            int startX, startY;
            boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        downY = e.getRawY();
                        startX = bubbleParams.x;
                        startY = bubbleParams.y;
                        moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                        if (Math.abs(dx) + Math.abs(dy) > dp(8)) moved = true;
                        if (moved) {
                            bubbleParams.x = startX + (int) dx;
                            bubbleParams.y = startY + (int) dy;
                            wm.updateViewLayout(bubble, bubbleParams);
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!moved) togglePanel();
                        return true;
                    default:
                        return false;
                }
            }
        });
        wm.addView(bubble, bubbleParams);
        lastFrames = 0;
        lastTick = SystemClock.elapsedRealtime();
        main.postDelayed(meter, 1000);
    }

    private Button chip(String name, Runnable action) {
        Button b = new Button(this);
        b.setText(name);
        b.setTextSize(11);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        b.setBackgroundTintList(ColorStateList.valueOf(0xFF6C5CE7));
        b.setOnClickListener(v -> action.run());
        return b;
    }

    private void refresh() {
        if (tint != null) tint.invalidate();
        if (renderer != null) renderer.redraw();
    }

    private void togglePanel() {
        if (panel != null) {
            closePanel();
            return;
        }
        boolean lite = tint != null;
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(10), dp(14), dp(10));

        SeekBar[] bars = new SeekBar[Settings.COUNT];
        LinearLayout row = null;
        for (int p = 0; p < Settings.PRESET_NAMES.length; p++) {
            if (p % 3 == 0) {
                row = new LinearLayout(this);
                box.addView(row);
            }
            final int[] values = Settings.PRESETS[p];
            row.addView(chip(Settings.PRESET_NAMES[p], () -> {
                for (int i = 0; i < values.length; i++) {
                    if (bars[i] != null) bars[i].setProgress(values[i]);
                    settings.set(i, values[i]);
                }
                refresh();
            }), new LinearLayout.LayoutParams(0, -2, 1));
        }

        LinearLayout actions = new LinearLayout(this);
        Button close = new Button(this);
        close.setText("Close panel");
        close.setOnClickListener(v -> closePanel());
        actions.addView(close, new LinearLayout.LayoutParams(0, -2, 1));
        Button stop = new Button(this);
        stop.setText("Stop");
        stop.setOnClickListener(v -> stopSelf());
        actions.addView(stop, new LinearLayout.LayoutParams(0, -2, 1));
        box.addView(actions);

        if (!lite) {
            CheckBox compare = new CheckBox(this);
            compare.setText("Before / After (kaliwa = original)");
            compare.setTextColor(Color.WHITE);
            compare.setChecked(settings.compare);
            compare.setOnCheckedChangeListener((v, on) -> {
                settings.compare = on;
                refresh();
            });
            box.addView(compare);
        }

        if (!lite) {
            TextView title = new TextView(this);
            title.setText("Performance mode (mas mababa = mas magaan)");
            title.setTextColor(0xFF00D4AA);
            box.addView(title);
            LinearLayout modes = null;
            for (int m = 0; m < Settings.MODE_NAMES.length; m++) {
                if (m % 3 == 0) {
                    modes = new LinearLayout(this);
                    box.addView(modes);
                }
                final int scale = Settings.MODE_SCALES[m];
                modes.addView(chip(Settings.MODE_NAMES[m], () -> {
                    if (bars[Settings.OUTPUT] != null) bars[Settings.OUTPUT].setProgress(scale);
                    settings.set(Settings.OUTPUT, scale);
                    applyOutput();
                    refresh();
                }), new LinearLayout.LayoutParams(0, -2, 1));
            }
        }

        if (lite) {
            CheckBox hz = new CheckBox(this);
            hz.setText("Pilitin ang max refresh rate (kung kaya ng phone)");
            hz.setTextColor(Color.WHITE);
            hz.setChecked(settings.v[Settings.HIGH_HZ] == 1);
            hz.setOnCheckedChangeListener((v, on) -> {
                settings.set(Settings.HIGH_HZ, on ? 1 : 0);
                applyRefreshRate();
            });
            box.addView(hz);
            box.addView(chip("Performance: babaan ang resolution ng laro", () -> {
                closePanel();
                startActivity(new Intent(this, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            }));
        }

        for (int i = 0; i < Settings.FSR; i++) {
            if (i == Settings.SCALE) continue;
            // Sharpness, saturation, contrast and quality need screen capture.
            if (lite && (i == Settings.SHARP || i == Settings.CLARITY || i == Settings.GLOW
                    || i == Settings.SATURATION
                    || i == Settings.CONTRAST || i == Settings.RETRO || i == Settings.OUTPUT)) continue;
            final int index = i;
            TextView label = new TextView(this);
            label.setTextColor(Color.WHITE);
            label.setText(Settings.NAMES[i] + ": " + settings.v[i]);
            SeekBar bar = new SeekBar(this);
            bar.setProgressTintList(ColorStateList.valueOf(0xFF00D4AA));
            bar.setThumbTintList(ColorStateList.valueOf(0xFF00D4AA));
            bar.setMax(100);
            if (i == Settings.OUTPUT) bar.setMin(40);
            bar.setProgress(settings.v[i]);
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar s, int value, boolean fromUser) {
                    settings.set(index, value);
                    if (index == Settings.OUTPUT) applyOutput();
                    label.setText(Settings.NAMES[index] + ": " + value);
                    refresh();
                }

                @Override
                public void onStartTrackingTouch(SeekBar s) { }

                @Override
                public void onStopTrackingTouch(SeekBar s) {
                }
            });
            bars[i] = bar;
            box.addView(label);
            box.addView(bar);
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setBackground(rounded(0xF0161622, dp(18)));
        scroll.addView(box);
        panel = scroll;
        Point size = screenSize();
        WindowManager.LayoutParams lp = floating(Math.min(dp(300), size.x),
                Math.min(dp(560), size.y - dp(48)));
        lp.gravity = Gravity.CENTER;
        wm.addView(panel, lp);
    }

    private void closePanel() {
        if (panel != null) wm.removeView(panel);
        panel = null;
    }

    // ---- cleanup ----

    private void clearAll() {
        main.removeCallbacks(meter);
        closePanel();
        if (bubble != null) wm.removeView(bubble);
        bubble = null;
        if (effect != null) wm.removeView(effect);
        effect = null;
        tint = null;
        if (display != null) display.release();
        display = null;
        outputTexture = null;
        if (renderer != null) renderer.release();
        renderer = null;
        MediaProjection old = projection;
        projection = null;
        if (old != null) old.stop();
    }

    @Override
    public void onDestroy() {
        clearAll();
        super.onDestroy();
    }
}
