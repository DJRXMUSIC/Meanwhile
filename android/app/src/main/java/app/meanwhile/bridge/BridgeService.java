package app.meanwhile.bridge;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.service.notification.NotificationListenerService;


import app.meanwhile.bridge.core.Reading;

/**
 * Foreground service that keeps the process at high priority and runs a once-a-minute
 * watchdog: restarts the HTTP endpoint if needed, asks Android to rebind the notification
 * listener if it dropped, and raises an alert if no reading has arrived for a while.
 */
public class BridgeService extends Service {

    static final int STATUS_ID = 1;
    static final int STALE_ID = 2;
    /**
     * Android requires a notification while the keep-alive service runs. It shows the latest
     * reading and nothing else, at minimal importance (no status bar icon, folded at the
     * bottom of the shade). The old "status" channel also showed the endpoint and listener
     * state and is removed.
     */
    static final String CHANNEL_KEEPALIVE = "keepalive";
    static final String OLD_CHANNEL_STATUS = "status";
    static final String CHANNEL_STALE = "stale";
    static final long WATCHDOG_MS = 60_000L;
    static final long REBIND_AFTER_MS = 2 * 60_000L;
    static final long STALE_REALERT_MS = 30 * 60_000L;

    private static volatile boolean running;
    /** The title last posted, to skip identical reposts. */
    private static volatile String postedTitle;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable watchdog = new Runnable() {
        @Override
        public void run() {
            try {
                tick();
            } catch (RuntimeException e) {
                EventLog.log(BridgeService.this, "ERROR", "watchdog: " + e);
            }
            handler.postDelayed(this, WATCHDOG_MS);
        }
    };
    private long lastStaleAlert;

    static void start(Context context) {
        try {
            context.startForegroundService(new Intent(context, BridgeService.class));
        } catch (RuntimeException e) {
            // e.g. ForegroundServiceStartNotAllowedException when started from the background
            // without a battery-optimisation exemption. Capture still works while the listener
            // is bound; the UI flags the missing exemption.
            EventLog.log(context, "SERVICE", "could not start keep-alive service: " + e);
        }
    }

    /** Shows a new reading in the notification (no-op if not running or unchanged). */
    static void refresh(Context context) {
        if (!running) return;
        final String title = title(Bridge.get(context));
        if (title.equals(postedTitle)) return;
        final NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm == null) return;
        nm.notify(STATUS_ID, buildKeepAlive(context, title));
        postedTitle = title;
    }

    static boolean isRunning() {
        return running;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannels(this);
        goForeground();
        running = true;
        EventLog.log(this, "SERVICE", "keep-alive service started");
        Bridge.get(this).ensureServer();
        handler.post(watchdog);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // every startForegroundService() must be matched by startForeground()
        goForeground();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        postedTitle = null;
        handler.removeCallbacks(watchdog);
        EventLog.log(this, "SERVICE", "keep-alive service stopped");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void goForeground() {
        final String title = title(Bridge.get(this));
        final Notification n = buildKeepAlive(this, title);
        postedTitle = title;
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(STATUS_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(STATUS_ID, n);
        }
    }

    void tick() {
        final Bridge bridge = Bridge.get(this);
        bridge.ensureServer();
        try {
            GarminPush.get(this).tick(); // re-send anything the watch hasn't accepted
        } catch (RuntimeException e) {
            EventLog.log(this, "GARMIN", "watchdog push failed: " + e);
        }

        final long now = System.currentTimeMillis();
        if (bridge.hasNotificationAccess() && !bridge.isListenerConnected()
                && now - bridge.listenerChangedAt() > REBIND_AFTER_MS) {
            EventLog.log(this, "WATCHDOG", "listener not connected; requesting rebind");
            NotificationListenerService.requestRebind(new ComponentName(this, EversenseListenerService.class));
        }

        final Reading last = bridge.latest();
        final boolean stale = last == null || now - last.timestamp > bridge.staleThresholdMs();
        final NotificationManager nm = getSystemService(NotificationManager.class);
        if (stale && last != null && bridge.settings.staleAlert() && now - lastStaleAlert > STALE_REALERT_MS) {
            lastStaleAlert = now;
            EventLog.log(this, "STALE", "no reading for " + ((now - last.timestamp) / 60_000) + " min: " + staleHint(bridge));
            nm.notify(STALE_ID, new Notification.Builder(this, CHANNEL_STALE)
                    .setSmallIcon(R.drawable.ic_stat_bridge)
                    .setContentTitle("No Eversense reading for " + ((now - last.timestamp) / 60_000) + " min")
                    .setContentText(staleHint(bridge))
                    .setContentIntent(openStatus(this))
                    .setAutoCancel(true)
                    .build());
        } else if (!stale) {
            nm.cancel(STALE_ID);
            lastStaleAlert = 0;
        }
        refresh(this);
        Alerts.check(this, "watchdog");
        try {
            RoutineRunner.run(this, now); // Sunday highs off, 9 pm volume (and the alarm for the next)
        } catch (RuntimeException e) {
            EventLog.log(this, "ERROR", "routines: " + e);
        }
    }

    private static String staleHint(Bridge bridge) {
        if (!bridge.hasNotificationAccess()) return "Notification access is off for Meanwhile v6";
        if (!bridge.isListenerConnected()) return "Notification listener disconnected; open the app";
        if (bridge.installedEversensePackage() == null) return "Eversense app not found";
        return "Check the Eversense app and transmitter";
    }

    static void createChannels(Context context) {
        final NotificationManager nm = context.getSystemService(NotificationManager.class);
        final NotificationChannel status = new NotificationChannel(CHANNEL_KEEPALIVE, "Running in the background",
                NotificationManager.IMPORTANCE_MIN);
        status.setShowBadge(false);
        status.setDescription("Android requires it while Meanwhile v6 keeps running; it can be turned off here");
        nm.deleteNotificationChannel(OLD_CHANNEL_STATUS);
        final NotificationChannel stale = new NotificationChannel(CHANNEL_STALE, "Missing readings",
                NotificationManager.IMPORTANCE_HIGH);
        nm.createNotificationChannel(status);
        nm.createNotificationChannel(stale);
        Alerts.createChannel(context);
    }

    /** "142 mg/dL at 10:15", or that it is waiting for the first reading. */
    static String title(Bridge bridge) {
        final Reading last = bridge.latest();
        if (last == null) return "Meanwhile v6: waiting for the first reading";
        return last.mgdl + " mg/dL at " + java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT)
                .format(new java.util.Date(last.timestamp));
    }

    private static Notification buildKeepAlive(Context context, String title) {
        return new Notification.Builder(context, CHANNEL_KEEPALIVE)
                .setSmallIcon(R.drawable.ic_stat_bridge)
                .setContentTitle(title)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setContentIntent(openApp(context))
                .build();
    }

    /** The bridge's status screen, where a problem can be fixed. */
    private static PendingIntent openStatus(Context context) {
        return PendingIntent.getActivity(context, 1, new Intent(context, StatusActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static PendingIntent openApp(Context context) {
        return PendingIntent.getActivity(context, 0, new Intent(context, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}
