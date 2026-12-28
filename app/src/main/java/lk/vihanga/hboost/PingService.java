package lk.vihanga.hboost;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Foreground service that periodically pings https://selfcare.hutch.lk/
 * with a lightweight HTTPS HEAD request (no page body is downloaded).
 *
 * A persistent notification is required by Android for this kind of
 * background work; it doubles as the live status + Stop control.
 */
public class PingService extends Service {
    static final String ACTION_START = "lk.vihanga.hboost.action.START";
    static final String ACTION_STOP = "lk.vihanga.hboost.action.STOP";
    static final String EXTRA_INTERVAL = "interval_seconds";
    static final String EXTRA_WAKELOCK = "exact_timing_wakelock";

    private static final String CHANNEL_ID = "hboost_ping";
    private static final int NOTIFICATION_ID = 1001;
    private static final int TIMEOUT_MS = 8000;
    private static final int MAX_LOG_CHARS = 4000;

    private ScheduledExecutorService executor;
    private PowerManager.WakeLock wakeLock;
    private volatile boolean running;
    private volatile int intervalSeconds = Prefs.DEFAULT_INTERVAL_SECONDS;

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? ACTION_START : intent.getAction();

        if (ACTION_STOP.equals(action)) {
            stopPinging();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }

        SharedPreferences prefs = Prefs.get(this);
        intervalSeconds = intent != null && intent.hasExtra(EXTRA_INTERVAL)
                ? intent.getIntExtra(EXTRA_INTERVAL, Prefs.DEFAULT_INTERVAL_SECONDS)
                : prefs.getInt(Prefs.KEY_INTERVAL, Prefs.DEFAULT_INTERVAL_SECONDS);
        boolean exactTiming = intent != null && intent.hasExtra(EXTRA_WAKELOCK)
                ? intent.getBooleanExtra(EXTRA_WAKELOCK, true)
                : prefs.getBoolean(Prefs.KEY_WAKELOCK, true);

        if (intervalSeconds < 5) {
            intervalSeconds = 5;
        }

        // Must be called promptly after startForegroundService().
        startInForeground(buildNotification("Starting ping to " + Prefs.TARGET_HOST + "…"));

        prefs.edit()
                .putBoolean(Prefs.KEY_RUNNING, true)
                .putInt(Prefs.KEY_INTERVAL, intervalSeconds)
                .putBoolean(Prefs.KEY_WAKELOCK, exactTiming)
                .apply();

        HBoostTileService.requestUpdate(this);
        restartScheduler();
        updateWakeLock(exactTiming);
        running = true;

        // If Android kills and restarts us, resume with the saved settings.
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        stopPinging();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void restartScheduler() {
        if (executor != null) {
            executor.shutdownNow();
        }
        executor = Executors.newSingleThreadScheduledExecutor();
        executor.scheduleWithFixedDelay(new Runnable() {
            @Override
            public void run() {
                pingOnce();
            }
        }, 0, intervalSeconds, TimeUnit.SECONDS);
    }

    private void stopPinging() {
        running = false;
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
        updateWakeLock(false);
        Prefs.get(this).edit().putBoolean(Prefs.KEY_RUNNING, false).apply();
        HBoostTileService.requestUpdate(this);
    }

    private void updateWakeLock(boolean acquire) {
        if (acquire) {
            if (wakeLock == null) {
                PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                if (pm != null) {
                    wakeLock = pm.newWakeLock(
                            PowerManager.PARTIAL_WAKE_LOCK, "HBoost:PingWakeLock");
                    wakeLock.setReferenceCounted(false);
                }
            }
            if (wakeLock != null && !wakeLock.isHeld()) {
                wakeLock.acquire();
            }
        } else if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
    }

    private void pingOnce() {
        long startedNanos = System.nanoTime();
        int code = -1;
        String error = null;
        HttpURLConnection connection = null;
        try {
            URL url = new URL(Prefs.TARGET_URL);
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("HEAD");
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setRequestProperty("User-Agent", "HBoost/1.1 (Android)");
            connection.setRequestProperty("Cache-Control", "no-cache");
            // Fresh DNS/TCP/TLS each time, so this is a real network ping
            // rather than a reused keep-alive connection.
            connection.setRequestProperty("Connection", "close");
            code = connection.getResponseCode();
        } catch (IOException | RuntimeException e) {
            error = e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : ": " + e.getMessage());
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }

        long latencyMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos);
        boolean ok = code >= 200 && code < 400;
        long now = System.currentTimeMillis();

        String time = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date(now));
        String line = ok || code > 0
                ? time + "  HTTP " + code + "  " + latencyMs + " ms"
                : time + "  FAILED  " + latencyMs + " ms  " + error;

        SharedPreferences prefs = Prefs.get(this);
        int total = prefs.getInt(Prefs.KEY_TOTAL, 0) + 1;
        int okCount = prefs.getInt(Prefs.KEY_OK, 0) + (ok ? 1 : 0);
        int failCount = prefs.getInt(Prefs.KEY_FAIL, 0) + (ok ? 0 : 1);
        String log = prefs.getString(Prefs.KEY_LOG, "");
        log = line + (log == null || log.isEmpty() ? "" : "\n" + log);
        if (log.length() > MAX_LOG_CHARS) {
            log = log.substring(0, MAX_LOG_CHARS);
        }

        prefs.edit()
                .putInt(Prefs.KEY_TOTAL, total)
                .putInt(Prefs.KEY_OK, okCount)
                .putInt(Prefs.KEY_FAIL, failCount)
                .putLong(Prefs.KEY_LAST_TIME, now)
                .putInt(Prefs.KEY_LAST_CODE, code)
                .putLong(Prefs.KEY_LAST_LATENCY, latencyMs)
                .putString(Prefs.KEY_LAST_ERROR, error == null ? "" : error)
                .putString(Prefs.KEY_LOG, log)
                .apply();

        if (running) {
            String status = code > 0
                    ? "Last ping: HTTP " + code + " · " + latencyMs + " ms · every "
                            + intervalSeconds + "s"
                    : "Last ping failed · " + latencyMs + " ms · retrying every "
                            + intervalSeconds + "s";
            NotificationManager nm =
                    (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.notify(NOTIFICATION_ID, buildNotification(status));
            }
        }
    }

    private void startInForeground(Notification notification) {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "HBoost ping status", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Shows while HBoost is pinging " + Prefs.TARGET_HOST);
            channel.setShowBadge(false);
            NotificationManager nm =
                    (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.createNotificationChannel(channel);
            }
        }
    }

    private Notification buildNotification(String status) {
        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPending = PendingIntent.getActivity(
                this, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Intent stopIntent = new Intent(this, PingService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPending = PendingIntent.getService(
                this, 1, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(this, CHANNEL_ID);
        } else {
            builder = new Notification.Builder(this);
        }

        return builder
                .setSmallIcon(R.drawable.ic_stat_ping)
                .setContentTitle("HBoost · " + Prefs.TARGET_HOST)
                .setContentText(status)
                .setContentIntent(openPending)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_SERVICE)
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_stat_ping),
                        "Stop", stopPending).build())
                .build();
    }
}
