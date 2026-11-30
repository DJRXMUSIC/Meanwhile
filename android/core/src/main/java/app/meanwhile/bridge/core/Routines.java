package app.meanwhile.bridge.core;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * When the phone's standing routines happen, on US Eastern time (EST/EDT):
 * <ul>
 *   <li>every Sunday, high alerts off from 8:30 to 9:40 am;</li>
 *   <li>every night at 9 pm, the alarm volume put back to the High profile at 80%.</li>
 * </ul>
 * Only the times are worked out here; the app does the rest.
 */
public final class Routines {

    public static final ZoneId EASTERN = ZoneId.of("America/New_York");
    public static final LocalTime HIGHS_OFF_FROM = LocalTime.of(8, 30);
    public static final LocalTime HIGHS_OFF_TO = LocalTime.of(9, 40);
    public static final LocalTime VOLUME_AT = LocalTime.of(21, 0);
    /** If the phone missed 9 pm (off, asleep), the volume is still reset up to this much later. */
    public static final long VOLUME_LATE_MS = 60 * 60_000L;
    /** What the nightly reset puts the alarms back to. */
    public static final String VOLUME_PROFILE = AlertSettings.HIGH;
    public static final int VOLUME_PERCENT = 80;

    private Routines() {
    }

    private static ZonedDateTime at(long ms) {
        return Instant.ofEpochMilli(ms).atZone(EASTERN);
    }

    private static long ms(LocalDate day, LocalTime time) {
        return day.atTime(time).atZone(EASTERN).toInstant().toEpochMilli();
    }

    /** The day in Eastern time, "2026-11-29": which day a routine last ran for. */
    public static String day(long now) {
        return at(now).toLocalDate().toString();
    }

    /** If {@code now} is in a Sunday's 8:30-9:40 am, when it ends (ms); else 0. */
    public static long sundayHighsOffUntil(long now) {
        final ZonedDateTime t = at(now);
        if (t.getDayOfWeek() != DayOfWeek.SUNDAY) return 0;
        final long from = ms(t.toLocalDate(), HIGHS_OFF_FROM);
        final long to = ms(t.toLocalDate(), HIGHS_OFF_TO);
        return now >= from && now < to ? to : 0;
    }

    /** The next Sunday 8:30 am after {@code now}. */
    public static long nextSundayStart(long now) {
        LocalDate d = at(now).toLocalDate();
        while (true) {
            if (d.getDayOfWeek() == DayOfWeek.SUNDAY) {
                final long from = ms(d, HIGHS_OFF_FROM);
                if (from > now) return from;
            }
            d = d.plusDays(1);
        }
    }

    /** True from 9 pm until {@link #VOLUME_LATE_MS} after it. */
    public static boolean inVolumeWindow(long now) {
        final long nine = ms(at(now).toLocalDate(), VOLUME_AT);
        return now >= nine && now < nine + VOLUME_LATE_MS;
    }

    /** The next 9 pm after {@code now}. */
    public static long nextVolumeAt(long now) {
        final LocalDate d = at(now).toLocalDate();
        final long today = ms(d, VOLUME_AT);
        return today > now ? today : ms(d.plusDays(1), VOLUME_AT);
    }
}
