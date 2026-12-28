package lk.vihanga.hboost;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/**
 * Quick Settings tile: start/stop pinging from the notification shade,
 * without opening the app. Add it via the shade's edit (pencil) button.
 */
public class HBoostTileService extends TileService {

    static void requestUpdate(Context context) {
        requestListeningState(context,
                new ComponentName(context, HBoostTileService.class));
    }

    @Override
    public void onStartListening() {
        super.onStartListening();
        refreshTile();
    }

    @Override
    public void onClick() {
        super.onClick();
        if (isLocked()) {
            unlockAndRun(new Runnable() {
                @Override
                public void run() {
                    toggle();
                }
            });
        } else {
            toggle();
        }
    }

    private void toggle() {
        boolean running = Prefs.get(this).getBoolean(Prefs.KEY_RUNNING, false);
        if (running) {
            stopService(new Intent(this, PingService.class));
            Prefs.get(this).edit().putBoolean(Prefs.KEY_RUNNING, false).apply();
        } else {
            Intent start = new Intent(this, PingService.class);
            start.setAction(PingService.ACTION_START);
            // Optimistic, so the tile flips active right away; the service
            // writes the same value when it starts.
            Prefs.get(this).edit().putBoolean(Prefs.KEY_RUNNING, true).apply();
            try {
                startForegroundService(start);
            } catch (RuntimeException e) {
                Prefs.get(this).edit().putBoolean(Prefs.KEY_RUNNING, false).apply();
                // If Android refuses a background foreground-service start,
                // fall back to opening the app so the user can tap Start.
                openApp();
                return;
            }
        }
        refreshTile();
    }

    private void openApp() {
        Intent open = new Intent(this, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) {
            PendingIntent pending = PendingIntent.getActivity(
                    this, 2, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            startActivityAndCollapse(pending);
        } else {
            startActivityAndCollapse(open);
        }
    }

    private void refreshTile() {
        Tile tile = getQsTile();
        if (tile == null) {
            return;
        }
        boolean running = Prefs.get(this).getBoolean(Prefs.KEY_RUNNING, false);
        int interval = Prefs.get(this).getInt(
                Prefs.KEY_INTERVAL, Prefs.DEFAULT_INTERVAL_SECONDS);
        tile.setState(running ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setLabel("HBoost");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            boolean full = Prefs.get(this)
                    .getBoolean(Prefs.KEY_FULL_BODY, false);
            tile.setSubtitle(running
                    ? (full ? "Full page" : "Light ping") + " every " + interval + "s"
                    : "Tap to start pinging");
        }
        tile.setIcon(Icon.createWithResource(this, R.drawable.ic_stat_ping));
        tile.updateTile();
    }
}
