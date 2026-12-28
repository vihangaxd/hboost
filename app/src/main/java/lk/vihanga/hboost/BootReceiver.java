package lk.vihanga.hboost;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** Optionally resumes pinging after a reboot, if the user turned that on. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            return;
        }
        if (!Prefs.get(context).getBoolean(Prefs.KEY_BOOT, false)) {
            return;
        }
        Intent service = new Intent(context, PingService.class);
        service.setAction(PingService.ACTION_START);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(service);
            } else {
                context.startService(service);
            }
        } catch (RuntimeException ignored) {
            // Some OEM builds block this; the user can start HBoost manually.
        }
    }
}
