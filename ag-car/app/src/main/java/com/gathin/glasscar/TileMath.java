package com.gathin.glasscar;

/**
 * The sums behind the live map: Web Mercator, as every tiled web map uses, with the world as a square from 0 to
 * 1 in both directions (x east, y south); the zoom that suits the car's speed; and turning the shortest way
 * round. Plain Java, so they are tested on the JVM.
 */
final class TileMath {

    /** Tiles are 256 pixels square; at zoom z the world is 256 × 2^z pixels wide. */
    static final int TILE = 256;
    static final int MIN_ZOOM = 3, MAX_ZOOM = 18;
    /** Speed bands, km/h, and their zooms: closer in town, further out on the highway. */
    private static final float[] BAND_FROM = {30, 60, 90};
    private static final int[] BAND_ZOOM = {17, 16, 15, 14};
    /** How far past a band's edge the speed must go before the zoom changes, so it doesn't flicker. */
    static final float HYSTERESIS = 5;

    private TileMath() {
    }

    static double x(double lon) {
        return (lon + 180) / 360;
    }

    static double y(double lat) {
        double s = Math.sin(Math.toRadians(Math.max(-85.05112878, Math.min(85.05112878, lat))));
        return 0.5 - Math.log((1 + s) / (1 - s)) / (4 * Math.PI);
    }

    static double lon(double x) {
        return x * 360 - 180;
    }

    static double lat(double y) {
        return Math.toDegrees(Math.atan(Math.sinh(Math.PI * (1 - 2 * y))));
    }

    static int band(float kmh) {
        int i = 0;
        while (i < BAND_FROM.length && kmh >= BAND_FROM[i]) i++;
        return BAND_ZOOM[i];
    }

    /** The zoom for {@code kmh}, keeping {@code current} while the speed is within the hysteresis of its band. */
    static int zoomForSpeed(float kmh, int current) {
        // Zoom goes down as speed goes up: band(kmh + h) <= band(kmh) <= band(kmh - h).
        if (current >= band(kmh + HYSTERESIS) && current <= band(Math.max(0, kmh - HYSTERESIS))) return current;
        return band(kmh);
    }

    /** The signed turn from {@code from} to {@code to}, in degrees, the short way: -180 to 180. */
    static float turn(float from, float to) {
        float d = (to - from) % 360;
        if (d > 180) d -= 360;
        if (d <= -180) d += 360;
        return d;
    }

    /** From one heading to another the short way, {@code t} from 0 to 1; the answer is 0 to 360. */
    static float lerpAngle(float from, float to, float t) {
        float a = (from + turn(from, to) * t) % 360;
        return a < 0 ? a + 360 : a;
    }

    /** Ground metres one map pixel covers at {@code lat} and {@code zoom}. */
    static double metresPerPixel(double lat, double zoom) {
        return 156543.03392 * Math.cos(Math.toRadians(lat)) / Math.pow(2, zoom);
    }
}
