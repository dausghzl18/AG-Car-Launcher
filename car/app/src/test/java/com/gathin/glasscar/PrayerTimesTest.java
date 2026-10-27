package com.gathin.glasscar;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Plain JVM tests for the prayer times, against JAKIM's own e-Solat tables. */
public class PrayerTimesTest {

    private static final double KL_LAT = 3.1390, KL_LON = 101.6869;

    private static int[] kualaLumpur(int year, int month, int day) {
        return PrayerTimes.forDay(year, month, day, KL_LAT, KL_LON, 8,
                PrayerTimes.Rules.of("Asia/Kuala_Lumpur", KL_LAT, KL_LON));
    }

    private static int at(String hhmm) {
        return Integer.parseInt(hhmm.substring(0, 2)) * 60 + Integer.parseInt(hhmm.substring(3));
    }

    /** JAKIM's times for WLY01, Subuh to Isyak: each start at most a minute early, at most two late. */
    private static void assertNearJakim(int[] got, String fajr, String sunrise, String dhuhr, String asr,
            String maghrib, String isha) {
        String[] want = {fajr, sunrise, dhuhr, asr, maghrib, isha};
        for (int i = 0; i < want.length; i++) {
            int t = PrayerTimes.FAJR + i;
            int off = got[t] - at(want[i]);
            if (t == PrayerTimes.SUNRISE) {
                assertTrue("sunrise off by " + off, off >= -2 && off <= 0);
            } else {
                assertTrue("time " + t + " off by " + off, off >= -1 && off <= 2);
            }
        }
    }

    @Test
    public void kualaLumpurMatchesJakim() {
        assertNearJakim(kualaLumpur(2026, 10, 27), "05:48", "06:56", "13:00", "16:19", "18:59", "20:09");
        assertNearJakim(kualaLumpur(2026, 1, 1), "06:06", "07:18", "13:19", "16:42", "19:17", "20:31");
    }

    @Test
    public void imsakIsTenMinutesBeforeFajr() {
        int[] m = kualaLumpur(2026, 10, 27);
        assertEquals(m[PrayerTimes.FAJR] - 10, m[PrayerTimes.IMSAK]);
    }

    @Test
    public void rulesFollowTheTimeZone() {
        assertEquals(PrayerTimes.Rules.JAKIM, PrayerTimes.Rules.of("Asia/Kuching", 1.55, 110.34));
        assertEquals(PrayerTimes.Rules.SOUTHEAST_ASIA, PrayerTimes.Rules.of("Asia/Singapore", 1.35, 103.82));
        assertEquals(PrayerTimes.Rules.MWL, PrayerTimes.Rules.of("Europe/London", 51.5, -0.13));
        // A head unit set to a bare offset: where the car is decides.
        assertEquals(PrayerTimes.Rules.JAKIM, PrayerTimes.Rules.of("GMT+08:00", KL_LAT, KL_LON));
        assertEquals(PrayerTimes.Rules.MWL, PrayerTimes.Rules.of("GMT+08:00", 22.3, 114.2));
    }

    @Test
    public void nextPrayerFollowsTheDay() {
        int[] m = kualaLumpur(2026, 10, 27);
        assertEquals(PrayerTimes.FAJR, PrayerTimes.next(m, at("03:00")));
        assertEquals(PrayerTimes.DHUHR, PrayerTimes.next(m, at("09:00")));
        assertEquals(PrayerTimes.DHUHR, PrayerTimes.next(m, m[PrayerTimes.DHUHR] - 1));
        assertEquals(PrayerTimes.ASR, PrayerTimes.next(m, m[PrayerTimes.DHUHR]));
        assertEquals(PrayerTimes.FAJR, PrayerTimes.next(m, at("21:00")));
    }

    @Test
    public void noTimeWhenTheSunNeverGoesThatLow() {
        // Tromsø in June: the sun never sets, so there is no Isha.
        int[] m = PrayerTimes.forDay(2026, 6, 21, 69.65, 18.96, 2, PrayerTimes.Rules.MWL);
        assertEquals(PrayerTimes.NONE, m[PrayerTimes.ISHA]);
        assertEquals(PrayerTimes.NONE, m[PrayerTimes.FAJR]);
    }
}
