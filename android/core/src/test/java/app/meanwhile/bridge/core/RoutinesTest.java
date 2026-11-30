package app.meanwhile.bridge.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.time.ZonedDateTime;

public class RoutinesTest {

    /** ms of a time in Eastern time. */
    private static long et(int y, int mo, int d, int h, int mi) {
        return ZonedDateTime.of(y, mo, d, h, mi, 0, 0, Routines.EASTERN).toInstant().toEpochMilli();
    }

    @Test
    public void highsAreOffOnSundayFrom830To940EasternOnly() {
        // Sunday 29 Nov 2026 (EST)
        assertEquals(0, Routines.sundayHighsOffUntil(et(2026, 11, 29, 8, 29)));
        assertEquals(et(2026, 11, 29, 9, 40), Routines.sundayHighsOffUntil(et(2026, 11, 29, 8, 30)));
        assertEquals(et(2026, 11, 29, 9, 40), Routines.sundayHighsOffUntil(et(2026, 11, 29, 9, 39)));
        assertEquals(0, Routines.sundayHighsOffUntil(et(2026, 11, 29, 9, 40)));
        // the same times on a Saturday and a Monday: nothing
        assertEquals(0, Routines.sundayHighsOffUntil(et(2026, 11, 28, 8, 45)));
        assertEquals(0, Routines.sundayHighsOffUntil(et(2026, 11, 30, 8, 45)));
        // in summer (EDT) too: Sunday 5 July 2026
        assertEquals(et(2026, 7, 5, 9, 40), Routines.sundayHighsOffUntil(et(2026, 7, 5, 9, 0)));
        // 8:45 am EST is 13:45 UTC
        assertEquals(et(2026, 11, 29, 9, 40), Routines.sundayHighsOffUntil(java.time.Instant.parse("2026-11-29T13:45:00Z").toEpochMilli()));
    }

    @Test
    public void nextSundayStart() {
        assertEquals(et(2026, 11, 29, 8, 30), Routines.nextSundayStart(et(2026, 11, 25, 12, 0)));
        assertEquals(et(2026, 11, 29, 8, 30), Routines.nextSundayStart(et(2026, 11, 29, 8, 29)));
        assertEquals(et(2026, 12, 6, 8, 30), Routines.nextSundayStart(et(2026, 11, 29, 8, 30)));
        assertEquals(et(2026, 12, 6, 8, 30), Routines.nextSundayStart(et(2026, 11, 29, 22, 0)));
    }

    @Test
    public void volumeResetsAt9pmEasternWithAnHourToCatchUp() {
        assertFalse(Routines.inVolumeWindow(et(2026, 11, 29, 20, 59)));
        assertTrue(Routines.inVolumeWindow(et(2026, 11, 29, 21, 0)));
        assertTrue(Routines.inVolumeWindow(et(2026, 11, 29, 21, 59)));
        assertFalse(Routines.inVolumeWindow(et(2026, 11, 29, 22, 0)));
        assertFalse(Routines.inVolumeWindow(et(2026, 11, 30, 0, 30)));
        assertEquals(et(2026, 11, 29, 21, 0), Routines.nextVolumeAt(et(2026, 11, 29, 20, 0)));
        assertEquals(et(2026, 11, 30, 21, 0), Routines.nextVolumeAt(et(2026, 11, 29, 21, 0)));
        assertEquals("2026-11-29", Routines.day(et(2026, 11, 29, 21, 30)));
        assertEquals("High", Routines.VOLUME_PROFILE);
        assertEquals(80, Routines.VOLUME_PERCENT);
    }
}
