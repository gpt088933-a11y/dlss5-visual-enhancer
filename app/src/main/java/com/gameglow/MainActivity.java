package com.gameglow;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.GradientDrawable;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

public class MainActivity extends Activity {
    private static final int REQ_CAPTURE = 1;
    private TextView status;
    private String game;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(44), dp(20), dp(24));

        text(box, "GameGlow", 34, 0xFFFFFFFF);
        text(box, "Floating color at sharpness filter para sa mga laro", 14, 0xFFA0A0B8);
        status = text(box, "", 14, 0xFF00D4AA);

        LinearLayout first = card(box, "Permission", "Payagan ang floating window.");
        button(first, "Allow floating window", () -> startActivity(new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName()))));

        LinearLayout lite = card(box, "Lite mode",
                "Warmth, brightness, vignette, scanlines. Android 8+, magaan.");
        button(lite, "Start Lite mode", () -> {
            if (!allowed()) return;
            startForegroundService(new Intent(this, OverlayService.class));
            moveTaskToBack(true);
        });

        LinearLayout enhance = card(box, "Enhance mode",
                "FSR 1 sharpen (RCAS), pixel mode, kulay. May delay dahil nire-record ang screen; "
                        + "gamitin ang Lite kung ayaw ng delay. Android 14+. Piliin ang \"A single app\" "
                        + "tapos ang laro mo. Kung wala ang option na iyon, i-Cancel.");
        button(enhance, "Start Enhance mode", () -> {
            if (!allowed()) return;
            if (Build.VERSION.SDK_INT < 34) {
                toast("Kailangan ng Android 14 pataas. Gamitin ang Lite mode.");
                return;
            }
            MediaProjectionManager m = getSystemService(MediaProjectionManager.class);
            startActivityForResult(m.createScreenCaptureIntent(), REQ_CAPTURE);
        });

        LinearLayout perf = card(box, "Performance (totoong pampabilis)",
                "Binababa ang resolution ng mismong laro. Walang delay. Android 13+, at kailangang "
                        + "i-run ang command sa adb o LADB. Hindi lahat ng laro sumusunod.");
        TextView chosen = text(perf, "Laro: wala pa", 14, 0xFF00D4AA);
        button(perf, "Pumili ng laro", () -> pickGame(chosen));
        for (int percent : new int[]{85, 70, 60, 50}) {
            button(perf, "Kopyahin: " + percent + "% resolution", () -> copy(
                    "device_config put game_overlay " + game + " mode=2,downscaleFactor=0."
                            + (percent < 100 ? percent : 0) + "; cmd game mode performance " + game));
        }
        button(perf, "Kopyahin: ibalik sa normal", () -> copy(
                "device_config delete game_overlay " + game + "; cmd game mode standard " + game));

        button(box, "Stop GameGlow",
                () -> stopService(new Intent(this, OverlayService.class)));

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF0E0E16);
        scroll.addView(box);
        setContentView(scroll);

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 0);
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (request != REQ_CAPTURE || result != RESULT_OK || data == null) return;
        Intent i = new Intent(this, OverlayService.class)
                .putExtra(OverlayService.EXTRA_CODE, result)
                .putExtra(OverlayService.EXTRA_DATA, data);
        startForegroundService(i);
        moveTaskToBack(true);
    }

    private boolean allowed() {
        if (Settings.canDrawOverlays(this)) return true;
        toast("Gawin muna ang step 1.");
        return false;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private void pickGame(TextView label) {
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> apps = getPackageManager().queryIntentActivities(launcher, 0);
        apps.sort((a, b) -> a.loadLabel(getPackageManager()).toString()
                .compareToIgnoreCase(b.loadLabel(getPackageManager()).toString()));
        CharSequence[] names = new CharSequence[apps.size()];
        for (int i = 0; i < names.length; i++) names[i] = apps.get(i).loadLabel(getPackageManager());
        new AlertDialog.Builder(this).setItems(names, (dialog, which) -> {
            game = apps.get(which).activityInfo.packageName;
            label.setText("Laro: " + names[which]);
        }).show();
    }

    private void copy(String command) {
        if (game == null) {
            toast("Pumili muna ng laro.");
            return;
        }
        getSystemService(ClipboardManager.class)
                .setPrimaryClip(ClipData.newPlainText("GameGlow", command));
        toast("Nakopya. I-paste sa adb shell o LADB, tapos i-restart ang laro.");
    }

    @Override
    protected void onResume() {
        super.onResume();
        status.setText(Settings.canDrawOverlays(this)
                ? "\u25CF Floating window: allowed" : "\u25CB Floating window: hindi pa allowed");
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private static GradientDrawable rounded(int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    private TextView text(LinearLayout box, String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setPadding(0, dp(4), 0, dp(4));
        box.addView(t);
        return t;
    }

    private LinearLayout card(LinearLayout box, String title, String body) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(rounded(0xFF1A1A27, dp(18)));
        c.setPadding(dp(16), dp(12), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(14);
        box.addView(c, lp);
        text(c, title, 19, 0xFFFFFFFF);
        text(c, body, 13, 0xFFA0A0B8);
        return c;
    }

    private void button(LinearLayout box, String s, Runnable action) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextColor(0xFFFFFFFF);
        b.setBackground(rounded(0xFF6C5CE7, dp(14)));
        b.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(48));
        lp.topMargin = dp(10);
        box.addView(b, lp);
    }
}
