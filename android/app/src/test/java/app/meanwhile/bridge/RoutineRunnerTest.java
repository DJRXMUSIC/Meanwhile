package app.meanwhile.bridge;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlarmManager;
import android.app.Application;

import org.json.JSONArray;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.io.File;
import java.time.ZonedDateTime;
import java.util.Arrays;

import app.meanwhile.bridge.core.AlertConfig;
import app.meanwhile.bridge.core.AlertRule;
import app.meanwhile.bridge.core.AlertSettings;
import app.meanwhile.bridge.core.Routines;

/** The standing routines: Sunday morning highs off, the 9 pm alarm volume, and the History tab. */
@RunWith(RobolectricTestRunner.class)
public class RoutineRunnerTest {

    private Application app;

    @Before
    public void setUp() {
        Bridge.resetForTests();
        app = RuntimeEnvironment.getApplication();
        app.getSharedPreferences("alerts", 0).edit().clear().commit();
        RoutineRunner.resetForTests(app);
        History.clearForTests(app);
        Alerts.noise = new AlertsTest.FakeNoise();
        final AlertSettings s = new AlertSettings(AlertSettings.ASCENDING, false, false, false, 15, false, true, false, false, 0, 0, 0);
        Alerts.update(app, new AlertConfig(Arrays.asList(
                new AlertRule("low-90", "LOW WARNING", true, false, 90, true, 0, 0, 1, 60, false, true, true, null, 50),
                new AlertRule("high-180", "Elevated", true, true, 180, true, 0, 0, 3, 90, true, false, true, null, 60)),
                s, "mgdl"), "test setup");
    }

    @After
    public void tearDown() {
        //noinspection ResultOfMethodCallIgnored
        new File(app.getExternalFilesDir(null), RoutineRunner.PAUSE_FILE).delete();
        Alerts.resetForTests();
        Bridge.resetForTests();
    }

    private static long et(int y, int mo, int d, int h, int mi) {
        return ZonedDateTime.of(y, mo, d, h, mi, 0, 0, Routines.EASTERN).toInstant().toEpochMilli();
    }

    private void run(long at) {
        RoutineRunner.run(app, at);
        shadowOf(Alerts.handler().getLooper()).idle();
    }

    private String historyText() {
        final JSONArray a = History.entries(app);
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i < a.length(); i++) sb.append(a.optJSONObject(i).optString("text")).append('\n');
        return sb.toString();
    }

    @Test
    public void sundayHighAlertsOffFrom830To940() {
        // Saturday at 8:30: nothing
        run(et(2026, 11, 28, 8, 30));
        assertEquals(0, Alerts.config(app).settings.highDisabledUntil);
        assertEquals(0, History.entries(app).length());

        // Sunday 8:30: off until 9:40, lows untouched
        run(et(2026, 11, 29, 8, 30));
        assertEquals(et(2026, 11, 29, 9, 40), Alerts.config(app).settings.highDisabledUntil);
        assertEquals(0, Alerts.config(app).settings.lowDisabledUntil);
        assertTrue(historyText(), historyText().equals("High alerts off until 9:40 am\n"));

        // every minute after that: nothing more
        run(et(2026, 11, 29, 8, 31));
        run(et(2026, 11, 29, 9, 15));
        assertEquals(1, History.entries(app).length());

        // 9:40: back on, said once
        run(et(2026, 11, 29, 9, 40));
        run(et(2026, 11, 29, 9, 41));
        assertTrue(historyText(), historyText().endsWith("High alerts back on\n"));
        assertEquals(2, History.entries(app).length());
    }

    @Test
    public void sundayLeavesHighsAloneIfTheyAreAlreadyOffLonger() {
        // turned off by hand until noon: the routine doesn't shorten it, and says so
        final long noon = et(2026, 11, 29, 12, 0);
        final AlertConfig cfg = Alerts.config(app);
        Alerts.update(app, cfg.withSettings(cfg.settings.withDisabledUntil(0, 0, noon)), "test");
        run(et(2026, 11, 29, 8, 30));
        assertEquals(noon, Alerts.config(app).settings.highDisabledUntil);
        // nothing changed, so nothing in the history; and at 9:40 no "back on": they aren't
        run(et(2026, 11, 29, 9, 40));
        assertEquals(historyText(), 0, History.entries(app).length());
    }

    @Test
    public void ninePmPutsTheAlarmVolumeBackToHighAt80() {
        run(et(2026, 11, 29, 20, 59));
        assertEquals(AlertSettings.ASCENDING, Alerts.config(app).settings.profile);

        run(et(2026, 11, 29, 21, 0));
        final AlertConfig cfg = Alerts.config(app);
        assertEquals(AlertSettings.HIGH, cfg.settings.profile);
        assertEquals(80, cfg.rule("low-90").volumePercent);
        assertEquals(80, cfg.rule("high-180").volumePercent);
        // the rest of each alert as it was
        assertEquals(90, cfg.rule("low-90").threshold, 1e-9);
        assertTrue(cfg.rule("high-180").above);
        assertEquals("Alarm volume set to High, 80%\n", historyText());

        // once a night
        run(et(2026, 11, 29, 21, 30));
        assertEquals(1, History.entries(app).length());

        // the next night, already right: no change, nothing in the history
        run(et(2026, 11, 30, 21, 1));
        assertEquals(1, History.entries(app).length());
    }

    @Test
    public void historyKeepsEightDays() {
        final long now = System.currentTimeMillis();
        History.add(app, now - 9 * 24 * 3600_000L, "nine days ago");
        History.add(app, now - 7 * 24 * 3600_000L, "seven days ago");
        History.add(app, now, "now");
        assertEquals("seven days ago\nnow\n", historyText());
    }

    @Test
    public void ninePmMissedByMoreThanAnHourWaitsForTheNextNight() {
        run(et(2026, 11, 29, 22, 5));
        assertEquals(AlertSettings.ASCENDING, Alerts.config(app).settings.profile);
        assertEquals(0, History.entries(app).length());
    }

    @Test
    public void theNextRoutineHasAnExactAlarm() {
        run(et(2026, 11, 29, 12, 0));
        assertEquals(et(2026, 11, 29, 21, 0), routineAlarmAt());
        run(et(2026, 11, 29, 21, 0));
        assertEquals(et(2026, 11, 30, 21, 0), routineAlarmAt());
        // Saturday evening: 9 pm comes first; Saturday 22:00: Sunday 8:30
        run(et(2026, 12, 5, 22, 0));
        assertEquals(et(2026, 12, 6, 8, 30), routineAlarmAt());
        // during the Sunday window: 9:40
        run(et(2026, 12, 6, 8, 30));
        assertEquals(et(2026, 12, 6, 9, 40), routineAlarmAt());
    }

    private long routineAlarmAt() {
        long at = -1;
        for (org.robolectric.shadows.ShadowAlarmManager.ScheduledAlarm a
                : shadowOf(app.getSystemService(AlarmManager.class)).getScheduledAlarms()) {
            final android.content.Intent i = shadowOf(a.operation).getSavedIntent();
            if (RoutineRunner.ACTION.equals(i.getAction())) at = a.getTriggerAtMs();
        }
        return at;
    }

    @Test
    public void theEmulatorTestCanPauseTheRoutines() throws Exception {
        final File pause = new File(app.getExternalFilesDir(null), RoutineRunner.PAUSE_FILE);
        assertTrue(pause.createNewFile() || pause.isFile());
        run(et(2026, 11, 29, 8, 30));
        run(et(2026, 11, 29, 21, 0));
        assertEquals(0, Alerts.config(app).settings.highDisabledUntil);
        assertEquals(AlertSettings.ASCENDING, Alerts.config(app).settings.profile);
        assertEquals(0, History.entries(app).length());
    }
}
