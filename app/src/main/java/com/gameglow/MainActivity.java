package com.gameglow;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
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

public class MainActivity extends Activity {
    private static final int REQ_CAPTURE = 1;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (24 * getResources().getDisplayMetrics().density);
        box.setPadding(p, p * 2, p, p);

        text(box, "GameGlow", 28);
        text(box, "1. Payagan ang floating window (Display over other apps).", 15);
        button(box, "Allow floating window", () -> startActivity(new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName()))));

        text(box, "2a. LITE: tint, vignette, scanlines. Android 8+, magaan sa phone.", 15);
        button(box, "Start Lite mode", () -> {
            if (!allowed()) return;
            startForegroundService(new Intent(this, OverlayService.class));
            moveTaskToBack(true);
        });

        text(box, "2b. ENHANCE: sharpen at color (Android 14+). Sa lalabas na popup, piliin ang "
                + "\"A single app\" tapos ang laro mo. HUWAG \"Entire screen\".", 15);
        button(box, "Start Enhance mode", () -> {
            if (!allowed()) return;
            if (Build.VERSION.SDK_INT < 34) {
                toast("Kailangan ng Android 14 pataas. Gamitin ang Lite mode.");
                return;
            }
            MediaProjectionManager m = getSystemService(MediaProjectionManager.class);
            startActivityForResult(m.createScreenCaptureIntent(), REQ_CAPTURE);
        });

        button(box, "Stop", () -> stopService(new Intent(this, OverlayService.class)));

        ScrollView scroll = new ScrollView(this);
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

    private void text(LinearLayout box, String s, int size) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setPadding(0, 24, 0, 8);
        box.addView(t);
    }

    private void button(LinearLayout box, String s, Runnable action) {
        Button b = new Button(this);
        b.setText(s);
        b.setOnClickListener(v -> action.run());
        box.addView(b);
    }
}
