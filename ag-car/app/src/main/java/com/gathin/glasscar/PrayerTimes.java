package com.gathin.glasscar;

/**
 * The day's prayer times, worked out on the head unit from where it is and the date: the sun's position from
 * the usual low-precision formulas (good to well under a minute), so they work with no network at all. Plain
 * Java, so the sums are tested on the JVM.
 *
 * Which rules apply follows the head unit's time zone, else where it is: see {@link Rules}. Official tables are
 * made per zone from its edge, not from where the car is, so a time here can be a minute or two off them.
 */
final class PrayerTimes {

    static final int IMSAK = 0, FAJR = 1, SUNRISE = 2, DHUHR = 3, ASR = 4, MAGHRIB = 5, ISHA = 6;
    /** The five prayers shown on the strip, in the day's order. */
    static final int[] PRAYERS = {FAJR, DHUHR, ASR, MAGHRIB, ISHA};
    /** A time that can't be worked out (far north or south in summer). */
    static final int NONE = -1;

    /**
     * The angles of the sun below the horizon for Fajr and Isha, and the minutes added to each time before it is
     * rounded up (Sunrise, the end of Fajr, is moved earlier and rounded down instead). Asr is Shafi'i
     * everywhere: a shadow its own length plus its noon shadow.
     */
    enum Rules {
        /**
         * JAKIM, Malaysia: Subuh at 18°, Isyak at 18°. The margins were fitted to JAKIM's 2026 e-Solat tables
         * for zones WLY01 and SGR01: each start is the same minute or up to two minutes later, and about one day in
         * twenty a minute early; Sunrise, the end of Subuh, is up to two minutes early and rarely a minute late.
         */
        JAKIM(18, 18, 2, 1.5, 2.5, 2, 2, 2),
        /** MUIS (Singapore), Kemenag (Indonesia) and Brunei: Fajr at 20°, Isha at 18°, a 2-minute margin. */
        SOUTHEAST_ASIA(20, 18, 2, 2, 2, 2, 2, 2),
        /** The Muslim World League, for everywhere else: 18° and 17°, no margin. */
        MWL(18, 17, 0, 0, 0, 0, 0, 0);

        final double fajrAngle, ishaAngle;
        /** Minutes: Fajr, Sunrise (taken off), Dhuhr, Asr, Maghrib, Isha. */
        final double[] margin;

        Rules(double fajrAngle, double ishaAngle, double... margin) {
            this.fajrAngle = fajrAngle;
            this.ishaAngle = ishaAngle;
            this.margin = margin;
        }

        /** By the time zone's name; for a bare "GMT+08:00", by whether the car is in Malaysia or near it. */
        static Rules of(String zoneId, double lat, double lon) {
            switch (zoneId) {
                case "Asia/Kuala_Lumpur":
                case "Asia/Kuching":
                    return JAKIM;
                case "Asia/Singapore":
                case "Asia/Brunei":
                case "Asia/Jakarta":
                case "Asia/Pontianak":
                case "Asia/Makassar":
                case "Asia/Jayapura":
                    return SOUTHEAST_ASIA;
                default:
                    boolean named = zoneId.contains("/") && !zoneId.startsWith("Etc/");
                    return !named && lat > 0.8 && lat < 7.5 && lon > 99.5 && lon < 119.5 ? JAKIM : MWL;
            }
        }
    }

    private PrayerTimes() {
    }

    /**
     * Minutes after local midnight for {@link #IMSAK} through {@link #ISHA}, or {@link #NONE}.
     *
     * @param zoneHours the clock's offset from UTC on that day, in hours
     */
    static int[] forDay(int year, int month, int day, double lat, double lon, double zoneHours, Rules rules) {
        double jd = julian(year, month, day) - lon / (15 * 24.0);

        // First guesses, then worked again at each time's own sun position. A NaN means the sun never reaches
        // that angle today; the guess stands in for it while the others are refined.
        double[] guess = {5, 6, 12, 13, 18, 18};
        double[] hours = guess;
        for (int pass = 0; pass < 3; pass++) {
            double[] f = new double[guess.length];
            for (int i = 0; i < f.length; i++) f[i] = (Double.isNaN(hours[i]) ? guess[i] : hours[i]) / 24;
            hours = new double[] {
                    sunAngleTime(jd, f[0], rules.fajrAngle, lat, true),
                    sunAngleTime(jd, f[1], 0.833, lat, true),
                    midDay(jd, f[2]),
                    asrTime(jd, f[3], lat),
                    sunAngleTime(jd, f[4], 0.833, lat, false),
                    sunAngleTime(jd, f[5], rules.ishaAngle, lat, false),
            };
        }
        int[] minutes = new int[ISHA + 1];
        for (int i = 0; i < hours.length; i++) {
            int at = FAJR + i;
            if (Double.isNaN(hours[i])) {
                minutes[at] = NONE;
                continue;
            }
            double local = (hours[i] + zoneHours - lon / 15) * 60;
            int m = at == SUNRISE ? (int) Math.floor(local - rules.margin[i]) : (int) Math.ceil(local + rules.margin[i]);
            minutes[at] = ((m % 1440) + 1440) % 1440;
        }
        minutes[IMSAK] = minutes[FAJR] == NONE ? NONE : (minutes[FAJR] + 1430) % 1440;
        return minutes;
    }

    /**
     * Which of {@link #PRAYERS} comes next at {@code minuteOfDay}: the first whose time hasn't come yet, or
     * Fajr (tomorrow's) once Isha has begun.
     */
    static int next(int[] minutes, int minuteOfDay) {
        for (int p : PRAYERS) if (minutes[p] != NONE && minutes[p] > minuteOfDay) return p;
        return FAJR;
    }

    // ---- The sun ----

    private static double julian(int year, int month, int day) {
        if (month <= 2) {
            year -= 1;
            month += 12;
        }
        double a = Math.floor(year / 100.0);
        double b = 2 - a + Math.floor(a / 4);
        return Math.floor(365.25 * (year + 4716)) + Math.floor(30.6001 * (month + 1)) + day + b - 1524.5;
    }

    /** The sun's declination (degrees) and the equation of time (hours) at Julian day {@code jd}. */
    private static double[] sun(double jd) {
        double d = jd - 2451545.0;
        double g = fix(357.529 + 0.98560028 * d, 360);
        double q = fix(280.459 + 0.98564736 * d, 360);
        double l = fix(q + 1.915 * sin(g) + 0.020 * sin(2 * g), 360);
        double e = 23.439 - 0.00000036 * d;
        double ra = Math.toDegrees(Math.atan2(cos(e) * sin(l), cos(l))) / 15;
        double eqt = q / 15 - fix(ra, 24);
        double decl = Math.toDegrees(Math.asin(sin(e) * sin(l)));
        return new double[] {decl, eqt};
    }

    private static double midDay(double jd, double fraction) {
        return fix(12 - sun(jd + fraction)[1], 24);
    }

    /** When the sun is {@code angle} degrees below the horizon: before noon if {@code morning}. */
    private static double sunAngleTime(double jd, double fraction, double angle, double lat, boolean morning) {
        double decl = sun(jd + fraction)[0];
        double noon = midDay(jd, fraction);
        double c = (-sin(angle) - sin(decl) * sin(lat)) / (cos(decl) * cos(lat));
        if (c < -1 || c > 1) return Double.NaN;
        double h = Math.toDegrees(Math.acos(c)) / 15;
        return noon + (morning ? -h : h);
    }

    /** Asr, Shafi'i: a shadow as long as the thing itself, plus its shadow at noon. */
    private static double asrTime(double jd, double fraction, double lat) {
        double decl = sun(jd + fraction)[0];
        double angle = -Math.toDegrees(Math.atan(1 / (1 + Math.tan(Math.toRadians(Math.abs(lat - decl))))));
        return sunAngleTime(jd, fraction, angle, lat, false);
    }

    private static double sin(double deg) {
        return Math.sin(Math.toRadians(deg));
    }

    private static double cos(double deg) {
        return Math.cos(Math.toRadians(deg));
    }

    private static double fix(double a, double b) {
        a = a - b * Math.floor(a / b);
        return a < 0 ? a + b : a;
    }
}
