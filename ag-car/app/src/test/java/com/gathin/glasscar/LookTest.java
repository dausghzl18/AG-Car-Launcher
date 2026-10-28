package com.gathin.glasscar;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Plain JVM tests for the day and night glass. */
public class LookTest {

    @Test
    public void autoFollowsTheClock() {
        assertFalse(Look.isDay(Look.AUTO, 6 * 60 + 59));
        assertTrue(Look.isDay(Look.AUTO, 7 * 60));
        assertTrue(Look.isDay(Look.AUTO, 18 * 60 + 59));
        assertFalse(Look.isDay(Look.AUTO, 19 * 60));
        assertFalse(Look.isDay(Look.AUTO, 0));
    }

    @Test
    public void manualChoiceIgnoresTheClock() {
        assertTrue(Look.isDay(Look.DAY, 23 * 60));
        assertFalse(Look.isDay(Look.NIGHT, 12 * 60));
    }

    @Test
    public void nextChangeIsTheComingBoundary() {
        assertEquals(60, Look.minutesToChange(6 * 60));
        assertEquals(12 * 60, Look.minutesToChange(7 * 60));
        assertEquals(1, Look.minutesToChange(18 * 60 + 59));
        assertEquals(12 * 60, Look.minutesToChange(19 * 60));
        assertEquals(7 * 60 + 60, Look.minutesToChange(23 * 60));
    }

    @Test
    public void buttonCyclesAutoDayNight() {
        assertEquals(Look.DAY, Look.next(Look.AUTO));
        assertEquals(Look.NIGHT, Look.next(Look.DAY));
        assertEquals(Look.AUTO, Look.next(Look.NIGHT));
        assertEquals(Look.AUTO, Look.next(99));
    }

    @Test
    public void inkIsDarkByDayAndSoftWhiteAtNight() {
        assertEquals(0xFF0E1628, new Look(true).ink(0xFF));
        assertEquals(0xBF0E1628, new Look(true).ink(0x99));
        assertEquals(0xF2FFFFFF, new Look(false).ink(0xFF));
        assertEquals(0x80FFFFFF, new Look(false).ink(0x80));
    }
}
