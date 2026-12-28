package lk.vihanga.hboost;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Single-screen control panel. The actual background work lives in
 * {@link PingService}; this screen just starts/stops it and shows stats.
 */
public class MainActivity extends Activity {
    private static final int BG = Color.rgb(15, 17, 21);
    private static final int CARD = Color.rgb(26, 30, 39);
    private static final int TEXT = Color.rgb(245, 247, 250);
    private static final int MUTED = Color.rgb(160, 168, 184);
    private static final int ACCENT = Color.rgb(255, 77, 46);
    private static final int GREEN = Color.rgb(46, 204, 113);
    private static final int[] INTERVALS = {10, 30, 60, 300};
    private static final String[] INTERVAL_LABELS = {"10s", "30s", "1m", "5m"};

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Button> intervalButtons = new ArrayList<>();

    private TextView statusView;
    private TextView statsView;
    private TextView logView;
    private Button startStopButton;
    private CheckBox exactTimingBox;
    private CheckBox bootBox;

    private final Runnable refresher = new Runnable() {
        @Override
        public void run() {
            refreshUi();
            handler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildUi());
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(refresher);
        handler.post(refresher);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refresher);
        super.onPause();
    }

    private View buildUi() {
        SharedPreferences prefs = Prefs.get(this);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(28), dp(20), dp(28));
        scroll.addView(root, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT,
                ScrollView.LayoutParams.WRAP_CONTENT));

        TextView title = text("HBoost", 40, TEXT, true);
        root.addView(title);

        TextView subtitle = text(
                "Background ping to " + Prefs.TARGET_HOST, 16, MUTED, false);
        subtitle.setPadding(0, dp(2), 0, dp(6));
        root.addView(subtitle);

        TextView tileHint = text(
                "Tip: add the HBoost tile to Quick Settings (shade \u2192 edit) "
                        + "to start/stop without opening the app.",
                13, MUTED, false);
        tileHint.setPadding(0, 0, 0, dp(20));
        root.addView(tileHint);

        // Status card
        LinearLayout statusCard = card();
        statusView = text("○ Stopped", 20, TEXT, true);
        statusCard.addView(statusView);
        statsView = text("No pings yet.", 15, MUTED, false);
        statsView.setPadding(0, dp(8), 0, 0);
        statusCard.addView(statsView);
        root.addView(statusCard);

        // Start / stop
        startStopButton = new Button(this);
        startStopButton.setTextSize(18);
        startStopButton.setTypeface(Typeface.DEFAULT_BOLD);
        startStopButton.setAllCaps(false);
        startStopButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleService();
            }
        });
        LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(58));
        buttonParams.setMargins(0, dp(16), 0, dp(20));
        root.addView(startStopButton, buttonParams);

        // Interval picker
        root.addView(text("Ping every", 15, MUTED, true));
        LinearLayout intervalRow = new LinearLayout(this);
        intervalRow.setOrientation(LinearLayout.HORIZONTAL);
        intervalRow.setPadding(0, dp(8), 0, dp(18));
        for (int i = 0; i < INTERVALS.length; i++) {
            final int seconds = INTERVALS[i];
            Button b = new Button(this);
            b.setText(INTERVAL_LABELS[i]);
            b.setAllCaps(false);
            b.setTextSize(16);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Prefs.get(MainActivity.this).edit()
                            .putInt(Prefs.KEY_INTERVAL, seconds).apply();
                    if (isRunning()) {
                        startServiceWithCurrentSettings();
                    }
                    refreshUi();
                }
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                    0, dp(48), 1f);
            if (i > 0) {
                p.setMargins(dp(8), 0, 0, 0);
            }
            intervalRow.addView(b, p);
            intervalButtons.add(b);
        }
        root.addView(intervalRow);

        // Options
        LinearLayout optionsCard = card();
        exactTimingBox = checkBox(
                "Exact timing (keeps CPU awake, uses more battery)",
                prefs.getBoolean(Prefs.KEY_WAKELOCK, true));
        exactTimingBox.setOnCheckedChangeListener(
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton button, boolean checked) {
                        Prefs.get(MainActivity.this).edit()
                                .putBoolean(Prefs.KEY_WAKELOCK, checked).apply();
                        if (isRunning()) {
                            startServiceWithCurrentSettings();
                        }
                    }
                });
        optionsCard.addView(exactTimingBox);

        bootBox = checkBox(
                "Start automatically after reboot",
                prefs.getBoolean(Prefs.KEY_BOOT, false));
        bootBox.setOnCheckedChangeListener(
                new CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(CompoundButton button, boolean checked) {
                        Prefs.get(MainActivity.this).edit()
                                .putBoolean(Prefs.KEY_BOOT, checked).apply();
                    }
                });
        optionsCard.addView(bootBox);

        Button batteryButton = new Button(this);
        batteryButton.setText("Allow unrestricted battery use");
        batteryButton.setAllCaps(false);
        batteryButton.setTextColor(TEXT);
        batteryButton.setBackground(rounded(CARD, dp(12), MUTED));
        batteryButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                requestBatteryExemption();
            }
        });
        LinearLayout.LayoutParams batteryParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(50));
        batteryParams.setMargins(0, dp(12), 0, 0);
        optionsCard.addView(batteryButton, batteryParams);

        TextView batteryHint = text(
                "Recommended: stops Android/your phone maker from killing "
                        + "HBoost in the background. The persistent notification "
                        + "must stay while it runs.",
                13, MUTED, false);
        batteryHint.setPadding(0, dp(10), 0, 0);
        optionsCard.addView(batteryHint);
        root.addView(optionsCard);

        // Log
        TextView logTitle = text("Recent pings", 15, MUTED, true);
        logTitle.setPadding(0, dp(20), 0, dp(8));
        root.addView(logTitle);

        LinearLayout logCard = card();
        logView = text("Nothing yet — press Start.", 14, TEXT, false);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setLineSpacing(dp(2), 1f);
        logCard.addView(logView);
        root.addView(logCard);

        Button clearButton = new Button(this);
        clearButton.setText("Clear stats & log");
        clearButton.setAllCaps(false);
        clearButton.setTextColor(MUTED);
        clearButton.setBackgroundColor(Color.TRANSPARENT);
        clearButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Prefs.get(MainActivity.this).edit()
                        .remove(Prefs.KEY_TOTAL)
                        .remove(Prefs.KEY_OK)
                        .remove(Prefs.KEY_FAIL)
                        .remove(Prefs.KEY_LAST_TIME)
                        .remove(Prefs.KEY_LAST_CODE)
                        .remove(Prefs.KEY_LAST_LATENCY)
                        .remove(Prefs.KEY_LAST_ERROR)
                        .remove(Prefs.KEY_LOG)
                        .apply();
                refreshUi();
            }
        });
        root.addView(clearButton);

        return scroll;
    }

    private boolean isRunning() {
        return Prefs.get(this).getBoolean(Prefs.KEY_RUNNING, false);
    }

    private void toggleService() {
        if (isRunning()) {
            Intent stop = new Intent(this, PingService.class);
            stop.setAction(PingService.ACTION_STOP);
            startService(stop);
            Toast.makeText(this, "HBoost stopped", Toast.LENGTH_SHORT).show();
        } else {
            requestNotificationPermissionIfNeeded();
            startServiceWithCurrentSettings();
            Toast.makeText(this, "HBoost running in background",
                    Toast.LENGTH_SHORT).show();
        }
        // Give the service a moment to update prefs, then repaint.
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                refreshUi();
            }
        }, 400);
    }

    private void startServiceWithCurrentSettings() {
        SharedPreferences prefs = Prefs.get(this);
        Intent start = new Intent(this, PingService.class);
        start.setAction(PingService.ACTION_START);
        start.putExtra(PingService.EXTRA_INTERVAL,
                prefs.getInt(Prefs.KEY_INTERVAL, Prefs.DEFAULT_INTERVAL_SECONDS));
        start.putExtra(PingService.EXTRA_WAKELOCK,
                prefs.getBoolean(Prefs.KEY_WAKELOCK, true));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(start);
        } else {
            startService(start);
        }
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(
                    new String[]{Manifest.permission.POST_NOTIFICATIONS}, 42);
        }
    }

    private void requestBatteryExemption() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null && pm.isIgnoringBatteryOptimizations(getPackageName())) {
            Toast.makeText(this, "Already unrestricted", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Intent intent = new Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            intent.setData(Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (RuntimeException e) {
            try {
                Intent fallback = new Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                fallback.setData(Uri.parse("package:" + getPackageName()));
                startActivity(fallback);
            } catch (RuntimeException ignored) {
                Toast.makeText(this,
                        "Open Settings > Apps > HBoost > Battery > Unrestricted",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    private void refreshUi() {
        if (statusView == null) {
            return;
        }
        SharedPreferences prefs = Prefs.get(this);
        boolean running = prefs.getBoolean(Prefs.KEY_RUNNING, false);
        int interval = prefs.getInt(
                Prefs.KEY_INTERVAL, Prefs.DEFAULT_INTERVAL_SECONDS);

        statusView.setText(running
                ? "● Running — every " + interval + "s"
                : "○ Stopped");
        statusView.setTextColor(running ? GREEN : TEXT);

        startStopButton.setText(running ? "Stop" : "Start pinging");
        startStopButton.setTextColor(Color.WHITE);
        startStopButton.setBackground(rounded(
                running ? Color.rgb(70, 76, 90) : ACCENT, dp(14), Color.TRANSPARENT));

        for (int i = 0; i < intervalButtons.size(); i++) {
            boolean selected = INTERVALS[i] == interval;
            Button b = intervalButtons.get(i);
            b.setTextColor(selected ? Color.WHITE : MUTED);
            b.setBackground(rounded(
                    selected ? ACCENT : CARD, dp(12), Color.TRANSPARENT));
        }

        int total = prefs.getInt(Prefs.KEY_TOTAL, 0);
        if (total == 0) {
            statsView.setText("No pings yet.\nTarget: " + Prefs.TARGET_URL);
        } else {
            int ok = prefs.getInt(Prefs.KEY_OK, 0);
            int fail = prefs.getInt(Prefs.KEY_FAIL, 0);
            long lastTime = prefs.getLong(Prefs.KEY_LAST_TIME, 0);
            int lastCode = prefs.getInt(Prefs.KEY_LAST_CODE, -1);
            long lastLatency = prefs.getLong(Prefs.KEY_LAST_LATENCY, -1);
            String lastError = prefs.getString(Prefs.KEY_LAST_ERROR, "");
            String when = lastTime > 0
                    ? new SimpleDateFormat("HH:mm:ss", Locale.US)
                            .format(new Date(lastTime))
                    : "—";
            String last = lastCode > 0
                    ? "HTTP " + lastCode + " · " + lastLatency + " ms"
                    : "Failed · " + lastLatency + " ms"
                            + (lastError == null || lastError.isEmpty()
                                    ? "" : "\n" + lastError);
            statsView.setText(
                    "Target: " + Prefs.TARGET_URL + "\n"
                            + "Last ping: " + when + " · " + last + "\n"
                            + "Total: " + total + " · OK: " + ok
                            + " · Failed: " + fail);
        }

        String log = prefs.getString(Prefs.KEY_LOG, "");
        logView.setText(log == null || log.isEmpty()
                ? "Nothing yet — press Start." : log);
    }

    // --- small UI helpers -------------------------------------------------

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private TextView text(String value, int sizeSp, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sizeSp);
        view.setTextColor(color);
        if (bold) {
            view.setTypeface(Typeface.DEFAULT_BOLD);
        }
        view.setGravity(Gravity.START);
        return view;
    }

    private LinearLayout card() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(16), dp(16), dp(16), dp(16));
        layout.setBackground(rounded(CARD, dp(16), Color.TRANSPARENT));
        layout.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        return layout;
    }

    private CheckBox checkBox(String label, boolean checked) {
        CheckBox box = new CheckBox(this);
        box.setText(label);
        box.setTextColor(TEXT);
        box.setTextSize(15);
        box.setChecked(checked);
        box.setPadding(0, dp(6), 0, dp(6));
        return box;
    }

    private GradientDrawable rounded(int fill, int radius, int stroke) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setColor(fill);
        drawable.setCornerRadius(radius);
        if (stroke != Color.TRANSPARENT) {
            drawable.setStroke(dp(1), stroke);
        }
        return drawable;
    }
}
