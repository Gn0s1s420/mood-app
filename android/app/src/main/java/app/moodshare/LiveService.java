package app.moodshare;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

import org.json.JSONObject;

/**
 * Holds a connection to the database open so the widget changes as soon as a mood is shared.
 * RefreshJob still runs as a backup in case the phone stops this service.
 */
public class LiveService extends Service {
    private static final String CHANNEL = "live";
    private static final long MAX_WAIT_MS = 5 * 60 * 1000;

    private final Object retry = new Object();
    private PowerManager.WakeLock wakeLock;
    private Watcher watcher;

    private final BroadcastReceiver unlocked = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { retryNow(); }
    };
    private final ConnectivityManager.NetworkCallback online = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(Network n) { retryNow(); }
    };

    static void start(Context c) {
        try {
            c.startForegroundService(new Intent(c, LiveService.class));
        } catch (IllegalStateException e) {
            // Android 12+ may refuse while the app is in the background; the periodic check still runs.
            Log.w("Mood", "Live updates not started: " + e.getClass().getSimpleName());
        }
    }

    static void stop(Context c) { c.stopService(new Intent(c, LiveService.class)); }

    @Override public void onCreate() {
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, "Instant widget updates", NotificationManager.IMPORTANCE_MIN));
        wakeLock = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "mood:update");
        wakeLock.setReferenceCounted(false);
        registerReceiver(unlocked, new IntentFilter(Intent.ACTION_USER_PRESENT));
        getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(online);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        Notification n = new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_heart)
                .setContentTitle("Keeping the mood widget up to date").setOngoing(true)
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE))
                .build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(1, n);

        JSONObject pair = Store.pair(this);
        if (pair == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (watcher == null || !watcher.pair.toString().equals(pair.toString())) {
            if (watcher != null) watcher.end();
            watcher = new Watcher(pair);
            watcher.start();
        }
        return START_STICKY;
    }

    @Override public void onDestroy() {
        if (watcher != null) watcher.end();
        unregisterReceiver(unlocked);
        getSystemService(ConnectivityManager.class).unregisterNetworkCallback(online);
        if (wakeLock.isHeld()) wakeLock.release();
    }

    @Override public IBinder onBind(Intent i) { return null; }

    private void retryNow() {
        synchronized (retry) { retry.notifyAll(); }
    }

    private final class Watcher extends Thread {
        final JSONObject pair;
        private volatile boolean ended;
        private long wait;

        Watcher(JSONObject pair) { this.pair = pair; }

        void end() {
            ended = true;
            retryNow(); // a connection still open is dropped at its next message, at most 30 seconds later
        }

        @Override public void run() {
            wait = 5000;
            while (!ended) {
                try {
                    Feed.watch(pair, this::update);
                } catch (Exception e) {
                    Log.i("Mood", "Live connection lost: " + e.getClass().getSimpleName());
                }
                synchronized (retry) {
                    if (ended) return;
                    try {
                        retry.wait(wait);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                wait = Math.min(wait * 2, MAX_WAIT_MS);
            }
        }

        /** Called for each message on the connection. Returns false to hang up. */
        private boolean update(boolean changed) throws Exception {
            if (ended) return false;
            wait = 5000;
            if (!changed) return true;
            wakeLock.acquire(30000); // keep the phone awake just long enough to redraw
            try {
                JSONObject mood = Feed.fetch(pair);
                if (mood != null) Store.saveMood(LiveService.this, mood, pair);
                MoodWidget.render(LiveService.this);
            } finally {
                wakeLock.release();
            }
            return true;
        }
    }
}
