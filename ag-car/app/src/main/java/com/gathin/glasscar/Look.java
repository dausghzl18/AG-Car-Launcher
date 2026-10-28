package com.gathin.glasscar;

/**
 * Day or night glass: the colours the dashboard's panes, words and icons take. Night is the dark glass, a
 * little dimmer than before; day is pale frosted glass with dark ink, for a sunlit screen. Only how the app
 * draws itself changes: the screen's brightness and the car's own settings are left alone. Plain Java, so the
 * time rule is tested on the JVM.
 */
final class Look {

    /** The person's choice, saved: follow the clock, or keep one look. */
    static final int AUTO = 0, DAY = 1, NIGHT = 2;
    /** In {@link #AUTO}, day glass from 07:00 to 19:00, device-local time. */
    static final int DAY_FROM = 7 * 60, NIGHT_FROM = 19 * 60;

    private static final int DAY_INK = 0x0E1628, NIGHT_INK = 0xFFFFFF;

    final boolean day;
    /** Over the full-screen map: panes tinted enough to read over streets and labels. */
    final boolean overMap;

    Look(boolean day) {
        this(day, false);
    }

    private Look(boolean day, boolean overMap) {
        this.day = day;
        this.overMap = overMap;
    }

    /** The same look, for glass over the full-screen map. */
    Look overMap() {
        return new Look(day, true);
    }

    static boolean isDay(int mode, int minuteOfDay) {
        if (mode == DAY) return true;
        if (mode == NIGHT) return false;
        return minuteOfDay >= DAY_FROM && minuteOfDay < NIGHT_FROM;
    }

    /** Minutes from {@code minuteOfDay} until Auto changes look next, at least 1. */
    static int minutesToChange(int minuteOfDay) {
        int m = ((minuteOfDay % 1440) + 1440) % 1440;
        int next = m < DAY_FROM ? DAY_FROM : m < NIGHT_FROM ? NIGHT_FROM : DAY_FROM + 1440;
        return Math.max(1, next - m);
    }

    /** Auto, then Day, then Night, then Auto again: one button, no settings page. */
    static int next(int mode) {
        return mode == AUTO ? DAY : mode == DAY ? NIGHT : AUTO;
    }

    /**
     * Words and icons on the glass at the given strength (0xFF the main text, about 0x80 a hint). Dark ink by
     * day, a little stronger than asked so pale glass in the sun stays readable; white at night, never quite
     * full so it doesn't glare in the dark.
     */
    int ink(int alpha) {
        int a = day ? Math.min(0xFF, alpha + 0x26) : Math.min(0xF2, alpha);
        return (a << 24) | (day ? DAY_INK : NIGHT_INK);
    }

    /** Links such as "tap to allow": a soft blue at night, a dark teal by day. */
    int accent() {
        return day ? 0xFF0B6E80 : 0xFF8FB8FF;
    }

    /** The pane's own tint under its sheen: none at night, milky white by day; stronger over the map. */
    int paneBase() {
        if (overMap) return day ? 0xD9F2F5F9 : 0xC2141B29;
        return day ? 0x80FFFFFF : 0;
    }

    /** Over the map, the shade behind the clock and date, fading down to nothing. */
    int scrim() {
        return day ? 0xE6F2F5F9 : 0xD90A0E18;
    }

    int sheenTop() {
        return day ? 0x66FFFFFF : 0x29FFFFFF;
    }

    int sheenBottom() {
        return day ? 0x1FFFFFFF : 0x08FFFFFF;
    }

    /** The rim from the top-left, through the middle, to the bottom-right. */
    int[] rim() {
        return day ? new int[] {0xE6FFFFFF, 0x40FFFFFF, 0x33000000} : new int[] {0x99FFFFFF, 0x14FFFFFF, 0x47FFFFFF};
    }

    int pressed() {
        return day ? 0x1A0E1628 : 0x1FFFFFFF;
    }

    /** The shadow's darkness under a pane, out of 255: lighter by day, where the backdrop is pale. */
    int shadowAlpha() {
        return day ? 40 : 54;
    }

    int skyTop() {
        return day ? 0xFFDCE5F0 : 0xFF080C17;
    }

    int skyBottom() {
        return day ? 0xFFB4C2D4 : 0xFF030408;
    }

    /** The backdrop's three glows, teal, blue and violet: dimmed at night. */
    int[] glows() {
        return day ? new int[] {0x8C7FD6E8, 0x734F8DF5, 0x669B6BF2} : new int[] {0x731E8A9E, 0x5C2A4FA8, 0x665B3A9C};
    }
}
