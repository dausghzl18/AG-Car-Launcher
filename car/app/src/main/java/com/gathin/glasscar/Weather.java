package com.gathin.glasscar;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * The weather where the car is, from Open-Meteo (open-meteo.com: free, no account and no key): the
 * temperature now, the sky, and today's high, low and chance of rain. The place is sent rounded to about a
 * kilometre and nothing else is; the answer is about 600 bytes. Fetched only while the dashboard is in front.
 */
final class Weather {

    static final int CLEAR = 0, PARTLY = 1, CLOUDY = 2, FOG = 3, RAIN = 4, SNOW = 5, STORM = 6;

    final double temperature, high, low;
    final int kind, rainChance;
    final boolean day;
    /** When it was fetched, System.currentTimeMillis(). */
    final long fetched;

    private Weather(double temperature, double high, double low, int kind, int rainChance, boolean day,
            long fetched) {
        this.temperature = temperature;
        this.high = high;
        this.low = low;
        this.kind = kind;
        this.rainChance = rainChance;
        this.day = day;
        this.fetched = fetched;
    }

    /** The sky for a WMO weather code, as Open-Meteo gives it. */
    static int kind(int wmo) {
        if (wmo <= 0) return CLEAR;
        if (wmo <= 2) return PARTLY;
        if (wmo == 3) return CLOUDY;
        if (wmo == 45 || wmo == 48) return FOG;
        if (wmo >= 95) return STORM;
        if ((wmo >= 71 && wmo <= 77) || wmo == 85 || wmo == 86) return SNOW;
        if (wmo >= 51 && wmo <= 82) return RAIN;
        return CLOUDY;
    }

    static String url(double lat, double lon) {
        return String.format(Locale.US, "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f"
                + "&current=temperature_2m,weather_code,is_day"
                + "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max"
                + "&timezone=auto&forecast_days=1", lat, lon);
    }

    /** Blocking: call off the main thread. The raw answer is kept as it is, to be read back with {@link #parse}. */
    static String fetch(double lat, double lon) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url(lat, lon)).openConnection();
        c.setConnectTimeout(10_000);
        c.setReadTimeout(10_000);
        c.setUseCaches(false);
        try {
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[2048];
                for (int n; (n = in.read(buf)) > 0; ) {
                    out.write(buf, 0, n);
                    if (out.size() > 64 * 1024) throw new IOException("answer too long");
                }
                return out.toString(StandardCharsets.UTF_8.name());
            }
        } finally {
            c.disconnect();
        }
    }

    static Weather parse(String json, long fetched) throws JSONException {
        JSONObject root = new JSONObject(json);
        JSONObject now = root.getJSONObject("current");
        JSONObject daily = root.getJSONObject("daily");
        return new Weather(now.getDouble("temperature_2m"),
                daily.getJSONArray("temperature_2m_max").getDouble(0),
                daily.getJSONArray("temperature_2m_min").getDouble(0),
                kind(now.getInt("weather_code")),
                daily.getJSONArray("precipitation_probability_max").optInt(0, -1),
                now.optInt("is_day", 1) == 1,
                fetched);
    }
}
