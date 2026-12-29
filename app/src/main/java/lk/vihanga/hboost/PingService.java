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
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Foreground service that periodically pings the configured URL
 * (https://selfcare.hutch.lk/ by default; see {@link Prefs}).
 * Light mode (default) is an HTTPS HEAD request over a reused keep-alive
 * connection, so most pings skip the DNS/TCP/TLS handshake entirely.
 * Full-page mode does a GET and downloads the whole body instead.
 *
 * A persistent notification is required by Android for this kind of
 * background work; it doubles as the live status + Stop control.
 */
public class PingService extends Service {
    static final String ACTION_START = "lk.vihanga.hboost.action.START";
    static final String ACTION_STOP = "lk.vihanga.hboost.action.STOP";
    static final String EXTRA_INTERVAL = "interval_seconds";
    static final String EXTRA_WAKELOCK = "exact_timing_wakelock";
    static final String EXTRA_FULL_BODY = "full_page_load";
    static final String EXTRA_URL = "ping_url";

    private static final String CHANNEL_ID = "hboost_ping";
    private static final int NOTIFICATION_ID = 1001;
    private static final int TIMEOUT_MS = 8000;
    private static final int MAX_LOG_CHARS = 4000;

    private ScheduledExecutorService executor;
    private PowerManager.WakeLock wakeLock;
    private volatile boolean running;
    private volatile int intervalSeconds = Prefs.DEFAULT_INTERVAL_SECONDS;
    private volatile boolean fullBody;
    private volatile String targetUrl = Prefs.DEFAULT_URL;
    private volatile String targetHost = Prefs.DEFAULT_HOST;
    // Bumped on every (re)start/stop so a ping still in flight from the
    // previous settings (e.g. the old URL) can't log or notify afterwards.
    private volatile int generation;
    private Boolean lastNotifiedOk;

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
                ? intent.getBooleanExtra(EXTRA_WAKELOCK, false)
                : prefs.getBoolean(Prefs.KEY_WAKELOCK, false);
        fullBody = intent != null && intent.hasExtra(EXTRA_FULL_BODY)
                ? intent.getBooleanExtra(EXTRA_FULL_BODY, false)
                : prefs.getBoolean(Prefs.KEY_FULL_BODY, false);
        String requestedUrl = intent != null && intent.hasExtra(EXTRA_URL)
                ? Prefs.normaliseUrl(intent.getStringExtra(EXTRA_URL))
                : null;
        targetUrl = requestedUrl != null ? requestedUrl : Prefs.getUrl(this);
        targetHost = Prefs.hostOf(targetUrl);

        if (intervalSeconds < 5) {
            intervalSeconds = 5;
        }

        // Must be called promptly after startForegroundService().
        startInForeground(buildNotification("Starting ping to " + targetHost + "…"));

        prefs.edit()
                .putBoolean(Prefs.KEY_RUNNING, true)
                .putInt(Prefs.KEY_INTERVAL, intervalSeconds)
                .putBoolean(Prefs.KEY_WAKELOCK, exactTiming)
                .putBoolean(Prefs.KEY_FULL_BODY, fullBody)
                .putString(Prefs.KEY_URL, targetUrl)
                .apply();

        lastNotifiedOk = null;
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
        generation++;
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
        generation++;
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
        // Capture settings up front: if the user changes the URL/mode
        // mid-ping, this ping finishes against the old target and its
        // result is then discarded via the generation check below.
        final int pingGeneration = generation;
        final String urlAtStart = targetUrl;
        final String hostAtStart = targetHost;
        final boolean fullBodyAtStart = fullBody;
        long startedNanos = System.nanoTime();
        int code = -1;
        long bytes = 0;
        String error = null;
        HttpURLConnection connection = null;
        boolean success = false;
        try {
            URL url = new URL(urlAtStart);
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod(fullBodyAtStart ? "GET" : "HEAD");
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(fullBodyAtStart ? 15000 : TIMEOUT_MS);
            connection.setInstanceFollowRedirects(fullBodyAtStart);
            connection.setUseCaches(false);
            connection.setRequestProperty("User-Agent", "HBoost/1.3 (Android)");
            connection.setRequestProperty("Cache-Control", "no-cache");
            if (fullBodyAtStart) {
                connection.setRequestProperty("Accept-Encoding", "gzip");
            }
            // HttpURLConnection pools connections per host, so after a
            // URL change the next ping naturally opens a fresh connection
            // to the new host instead of reusing the old one.
            // No "Connection: close": reusing the keep-alive connection
            // avoids a fresh DNS/TCP/TLS handshake on most pings, which
            // is the single biggest battery saving in light mode.
            code = connection.getResponseCode();
            if (fullBodyAtStart) {
                InputStream in = code >= 400
                        ? connection.getErrorStream()
                        : connection.getInputStream();
                if (in != null) {
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        bytes += read;
                    }
                    in.close();
                }
            }
            success = true;
        } catch (IOException | RuntimeException e) {
            error = e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : ": " + e.getMessage());
        } finally {
            // Only disconnect on failure. On success, leaving the
            // connection alone lets HttpURLConnection pool and reuse it.
            if (connection != null && !success) {
                connection.disconnect();
            }
        }

        if (pingGeneration != generation) {
            // Settings changed (or stopped) while this ping was in
            // flight; don't let the old target pollute stats/log.
            return;
        }
        long latencyMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos);
        boolean ok = code >= 200 && code < 400;
        long now = System.currentTimeMillis();

        String time = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date(now));
        String size = !fullBodyAtStart ? ""
                : bytes >= 1024 ? "  " + (bytes / 1024) + " KB"
                : "  " + bytes + " B";
        String line = ok || code > 0
                ? time + "  " + hostAtStart + "  HTTP " + code + "  "
                        + latencyMs + " ms" + size
                : time + "  " + hostAtStart + "  FAILED  " + latencyMs
                        + " ms" + size + "  " + error;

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
                .putLong(Prefs.KEY_LAST_BYTES, bytes)
                .putString(Prefs.KEY_LAST_ERROR, error == null ? "" : error)
                .putString(Prefs.KEY_LOG, log)
                .apply();

        // Updating the notification every ping wakes the UI for nothing.
        // Only refresh it when the state flips, or every 10th ping.
        boolean stateChanged = lastNotifiedOk == null || lastNotifiedOk != ok;
        if (running && (stateChanged || total % 10 == 0)) {
            lastNotifiedOk = ok;
            String mode = fullBodyAtStart ? "full page" : "light ping";
            String status = code > 0
                    ? "Last " + mode + ": HTTP " + code + " \u00b7 " + latencyMs
                            + " ms" + size + " \u00b7 every " + intervalSeconds + "s"
                    : "Last " + mode + " failed \u00b7 " + latencyMs
                            + " ms \u00b7 retrying every " + intervalSeconds + "s";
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
            channel.setDescription("Shows while HBoost is pinging");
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
                .setContentTitle("HBoost · " + targetHost)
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
