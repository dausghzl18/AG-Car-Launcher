package com.gathin.glasscar;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/** Plain JVM tests for the live map's sums. */
public class TileMathTest {

    @Test
    public void kualaLumpurIsOnItsTile() {
        // Tile 15/25639/16098 (CARTO's, OpenStreetMap's) covers central Kuala Lumpur.
        int n = 1 << 15;
        assertEquals(25639, (int) (TileMath.x(101.6869) * n));
        assertEquals(16098, (int) (TileMath.y(3.1390) * n));
    }

    @Test
    public void projectionRoundTrips() {
        assertEquals(3.1390, TileMath.lat(TileMath.y(3.1390)), 1e-9);
        assertEquals(101.6869, TileMath.lon(TileMath.x(101.6869)), 1e-9);
        assertEquals(0.5, TileMath.y(0), 1e-12);
    }

    @Test
    public void zoomFollowsSpeedBands() {
        assertEquals(17, TileMath.band(0));
        assertEquals(17, TileMath.band(29));
        assertEquals(16, TileMath.band(30));
        assertEquals(15, TileMath.band(75));
        assertEquals(14, TileMath.band(110));
    }

    @Test
    public void zoomDoesNotFlickerAtABandEdge() {
        // At 31 km/h, just past 30, the town zoom stays; at 36 it moves out.
        assertEquals(17, TileMath.zoomForSpeed(31, 17));
        assertEquals(16, TileMath.zoomForSpeed(36, 17));
        // Slowing from 16 back to 28 km/h keeps 16; at 24 it moves in.
        assertEquals(16, TileMath.zoomForSpeed(28, 16));
        assertEquals(17, TileMath.zoomForSpeed(24, 16));
        // A zoom far from the speed (after the person zoomed) goes straight to the band.
        assertEquals(14, TileMath.zoomForSpeed(100, 17));
    }

    @Test
    public void headingsTurnTheShortWay() {
        assertEquals(20, TileMath.turn(350, 10), 1e-4);
        assertEquals(-20, TileMath.turn(10, 350), 1e-4);
        assertEquals(0, TileMath.lerpAngle(350, 10, 0.5f), 1e-4);
        assertEquals(355, TileMath.lerpAngle(10, 340, 0.5f), 1e-4);
    }
}
