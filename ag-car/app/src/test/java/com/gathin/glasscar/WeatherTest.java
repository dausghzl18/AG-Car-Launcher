package com.gathin.glasscar;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Plain JVM tests for the weather codes and what is sent. */
public class WeatherTest {

    @Test
    public void wmoCodesBecomeSkies() {
        assertEquals(Weather.CLEAR, Weather.kind(0));
        assertEquals(Weather.PARTLY, Weather.kind(2));
        assertEquals(Weather.CLOUDY, Weather.kind(3));
        assertEquals(Weather.FOG, Weather.kind(45));
        assertEquals(Weather.RAIN, Weather.kind(53));
        assertEquals(Weather.RAIN, Weather.kind(81));
        assertEquals(Weather.SNOW, Weather.kind(73));
        assertEquals(Weather.STORM, Weather.kind(95));
    }

    @Test
    public void placeIsSentRoundedToAboutAKilometre() {
        String url = Weather.url(3.139012, 101.686855);
        assertTrue(url, url.startsWith("https://api.open-meteo.com/"));
        assertTrue(url, url.contains("latitude=3.14&longitude=101.69&"));
    }
}
