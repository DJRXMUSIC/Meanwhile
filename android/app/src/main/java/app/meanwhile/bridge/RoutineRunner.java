package app.meanwhile.bridge;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import java.util.ArrayList;
import java.util.List;

import app.meanwhile.bridge.core.AlertConfig;
import app.meanwhile.bridge.core.AlertRule;
import app.meanwhile.bridge.core.AlertSettings;
import app.meanwhile.bridge.core.Routines;

/**
 * The standing routines the user asked for (times in {@link Routines}), each logged to the
 * History tab:
 * <ul>
 *   <li>Sunday 8:30-9:40 am Eastern: high alerts off (as "turn off high alerts until 9:40",
 *       so they come back by themselves);</li>
 *   <li>9 pm Eastern: the alarm volume back to the High profile and every low and high alert
 *       at 80%, if it isn't already.</li>
 * </ul>
 * {@link #run} is safe to call at any time and as often as wanted: the keep-alive service
 * calls it every minute, and an exact alarm wakes the phone for each routine on time. Each
 * routine runs once per day it is due. Alert changes are made on the alert thread.
 */
final class RoutineRunner {

    static final String ACTION = "app.meanwhile.bridge.ROUTINES";
    /**
     * The emulator test puts this file in the app's own folder (which only adb and the app
     * can write) so the routines leave its alert settings alone whatever the time.
     */
    static final String PAUSE_FILE = "routines-off";
    private static final String PREFS = "routines";
    private static final String KEY_SUNDAY_DONE = "sunday_done";
    private static final String KEY_SUNDAY_UNTIL = "sunday_until";
    private static final String KEY_VOLUME_DONE = "volume_done";

    private RoutineRunner() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Runs whatever routine is due now, then sets the alarm for the next. */
    static synchronized void run(Context context, long now) {
        final Context c = context.getApplicationContext();
        if (Automation.stagedFile(c, PAUSE_FILE) != null) return;
        final SharedPreferences p = prefs(c);
        final String day = Routines.day(now);

        // Sunday: high alerts off until 9:40
        final long until = Routines.sundayHighsOffUntil(now);
        if (until > 0 && !day.equals(p.getString(KEY_SUNDAY_DONE, ""))) {
            p.edit().putString(KEY_SUNDAY_DONE, day).putLong(KEY_SUNDAY_UNTIL, until).commit();
            Alerts.post(c, x -> highsOff(x, until), null);
        }
        // ... and back on at 9:40
        final long setUntil = p.getLong(KEY_SUNDAY_UNTIL, 0);
        if (setUntil > 0 && now >= setUntil) {
            p.edit().remove(KEY_SUNDAY_UNTIL).commit();
            Alerts.post(c, x -> highsBackOn(x, setUntil), null);
        }

        // 9 pm: the alarm volume back to High at 80%
        if (Routines.inVolumeWindow(now) && !day.equals(p.getString(KEY_VOLUME_DONE, ""))) {
            p.edit().putString(KEY_VOLUME_DONE, day).commit();
            Alerts.post(c, RoutineRunner::resetVolume, null);
        }

        schedule(c, now);
    }

    static void highsOff(Context c, long until) {
        final AlertConfig cfg = Alerts.config(c);
        final AlertSettings s = cfg.settings;
        if (s.highDisabledUntil >= until) {
            History.add(c, "Sunday 8:30 am: high alerts were already off past 9:40 am, left as they were");
            return;
        }
        Alerts.update(c, cfg.withSettings(s.withDisabledUntil(s.allDisabledUntil, s.lowDisabledUntil, until)),
                "high alerts off until 9:40 am (Sunday routine)");
        History.add(c, "Sunday 8:30 am: high alerts turned off until 9:40 am");
    }

    static void highsBackOn(Context c, long setUntil) {
        // if they were changed by hand since, that stands, and there is nothing to say
        if (Alerts.config(c).settings.highDisabledUntil != setUntil) return;
        History.add(c, "Sunday 9:40 am: high alerts back on");
        Alerts.checkNow(c, "Sunday routine over");
    }

    static void resetVolume(Context c) {
        final AlertConfig cfg = Alerts.config(c);
        final List<AlertRule> rules = new ArrayList<>();
        final StringBuilder was = new StringBuilder();
        if (!Routines.VOLUME_PROFILE.equals(cfg.settings.profile)) was.append(cfg.settings.profile).append(" profile");
        for (AlertRule r : cfg.rules) {
            if (r.volumePercent != Routines.VOLUME_PERCENT) {
                if (was.length() > 0) was.append(", ");
                was.append(Alerts.title(r)).append(' ').append(r.volumePercent).append('%');
                rules.add(r.withVolume(Routines.VOLUME_PERCENT));
            } else {
                rules.add(r);
            }
        }
        if (was.length() == 0) {
            History.add(c, "9 pm: alarm volume already High at " + Routines.VOLUME_PERCENT + "%, nothing changed");
            return;
        }
        Alerts.update(c, cfg.withRules(rules).withSettings(cfg.settings.withProfile(Routines.VOLUME_PROFILE)),
                "alarm volume reset to High, " + Routines.VOLUME_PERCENT + "% (9 pm routine)");
        History.add(c, "9 pm: alarm volume reset to High, " + Routines.VOLUME_PERCENT + "% (was " + was + ")");
    }

    /** An exact alarm for the next routine: the next Sunday 8:30, 9:40 if it is on, or 9 pm. */
    static void schedule(Context c, long now) {
        final AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am == null) return;
        long next = Math.min(Routines.nextSundayStart(now), Routines.nextVolumeAt(now));
        final long setUntil = prefs(c).getLong(KEY_SUNDAY_UNTIL, 0);
        if (setUntil > now) next = Math.min(next, setUntil);
        final PendingIntent pi = PendingIntent.getBroadcast(c, 0,
                new Intent(c, RoutineReceiver.class).setAction(ACTION),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        try {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi);
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi);
            }
        } catch (SecurityException e) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi);
        }
    }

    static void resetForTests(Context c) {
        prefs(c).edit().clear().commit();
    }
}
