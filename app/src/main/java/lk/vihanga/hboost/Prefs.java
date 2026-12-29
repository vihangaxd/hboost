package lk.vihanga.hboost;

import android.content.Context;
import android.content.SharedPreferences;

import java.net.MalformedURLException;
import java.net.URL;
import java.util.Locale;

/** Shared constants + persisted state. No data leaves the phone except the ping itself. */
final class Prefs {
    static final String DEFAULT_URL = "https://selfcare.hutch.lk/";
    static final String DEFAULT_HOST = "selfcare.hutch.lk";

    private static final String NAME = "hboost";

    static final String KEY_RUNNING = "running";
    static final String KEY_URL = "ping_url";
    static final String KEY_INTERVAL = "interval_seconds";
    // v2 key: exact timing (continuous wake lock) is now OFF by default
    // for battery life, including for users upgrading from v1.x.
    static final String KEY_WAKELOCK = "exact_timing_wakelock_v2";
    static final String KEY_FULL_BODY = "full_page_load";
    static final String KEY_BOOT = "start_on_boot";
    static final String KEY_TOTAL = "total_pings";
    static final String KEY_OK = "ok_pings";
    static final String KEY_FAIL = "failed_pings";
    static final String KEY_LAST_TIME = "last_time_ms";
    static final String KEY_LAST_CODE = "last_http_code";
    static final String KEY_LAST_LATENCY = "last_latency_ms";
    static final String KEY_LAST_BYTES = "last_bytes";
    static final String KEY_LAST_ERROR = "last_error";
    static final String KEY_LOG = "log";

    static final int DEFAULT_INTERVAL_SECONDS = 30;

    private Prefs() {
    }

    static SharedPreferences get(Context context) {
        return context.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    /** The saved ping URL, normalised, or the Hutch default if unset/invalid. */
    static String getUrl(Context context) {
        String saved = get(context).getString(KEY_URL, DEFAULT_URL);
        String normalised = normaliseUrl(saved);
        return normalised == null ? DEFAULT_URL : normalised;
    }

    static String getHost(Context context) {
        return hostOf(getUrl(context));
    }

    static String hostOf(String url) {
        try {
            String host = new URL(url).getHost();
            return host == null || host.isEmpty() ? DEFAULT_HOST : host;
        } catch (MalformedURLException e) {
            return DEFAULT_HOST;
        }
    }

    /**
     * Turns user input into a pingable HTTPS URL, or returns null if it
     * doesn't look like one. Accepts a bare domain ("google.com",
     * "www.google.com/search") as well as a full URL. Plain http:// is
     * upgraded to https:// because the app blocks cleartext traffic.
     */
    static String normaliseUrl(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim();
        if (value.isEmpty() || value.contains(" ") || value.contains("\t")) {
            return null;
        }
        String lower = value.toLowerCase(Locale.US);
        if (lower.startsWith("http://")) {
            value = "https://" + value.substring("http://".length());
        } else if (!lower.startsWith("https://")) {
            if (value.contains("://")) {
                return null; // some other scheme we can't ping
            }
            value = "https://" + value;
        }
        try {
            URL url = new URL(value);
            String host = url.getHost();
            if (host == null || host.isEmpty()
                    || (!host.contains(".") && !"localhost".equals(host))
                    || host.startsWith(".") || host.endsWith(".")
                    || host.contains("..")) {
                return null;
            }
            // Rebuild: lower-case host, keep port/path/query, drop any
            // fragment or embedded credentials.
            StringBuilder out = new StringBuilder("https://");
            out.append(host.toLowerCase(Locale.US));
            if (url.getPort() != -1) {
                out.append(':').append(url.getPort());
            }
            String path = url.getPath();
            out.append(path == null || path.isEmpty() ? "/" : path);
            if (url.getQuery() != null && !url.getQuery().isEmpty()) {
                out.append('?').append(url.getQuery());
            }
            return out.toString();
        } catch (MalformedURLException e) {
            return null;
        }
    }
}
