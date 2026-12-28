package lk.vihanga.hboost;

import android.content.Context;
import android.content.SharedPreferences;

/** Shared constants + persisted state. No data leaves the phone except the ping itself. */
final class Prefs {
    static final String TARGET_URL = "https://selfcare.hutch.lk/";
    static final String TARGET_HOST = "selfcare.hutch.lk";

    private static final String NAME = "hboost";

    static final String KEY_RUNNING = "running";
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
}
