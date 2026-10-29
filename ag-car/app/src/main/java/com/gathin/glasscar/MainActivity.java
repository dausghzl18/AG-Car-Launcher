package com.gathin.glasscar;

import android.Manifest;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.StateListAnimator;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.app.NotificationManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.location.Address;
import android.location.Geocoder;
import android.location.GnssStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.util.Log;
import android.util.TypedValue;
import android.graphics.Outline;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONException;

import java.io.File;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.function.Consumer;
import java.util.function.ToIntFunction;

/**
 * AG Car Launcher ("Premium Night-Map Car Dashboard UI"): a live map that fills the screen, with panes of glass
 * floating over it. On the left the clock, date and place, the weather and the day's prayer times; on the right
 * the GPS speed, a music card and a navigation card; along the bottom the car's own Home, a dock of six app
 * shortcuts with All apps and Settings, and the day/night buttons. It opens as an app
 * from the car's own launcher, or as the Home screen when the person picks it as Home; the car's launcher
 * stays installed and enabled either way, and the Home button opens it. It only starts other apps'
 * activities and sends the media keys any steering wheel sends. With Notification access (switched on by the
 * person), the music card shows the song playing and the navigation card the next turn; see MediaListener.
 *
 * The glass is pale by day and dark at night, by the device's own clock unless the person picks one; see Look.
 * The prayer times are worked out on the head unit (PrayerTimes); the weather (Weather) and the live map's tiles
 * (TileCache) are fetched from the network, and only while the dashboard is in front. The map follows the car
 * (LiveMap) and is always the backdrop.
 *
 * Everything is sized from the screen in pixels, in units of 1/720 of a 1280x720 screen, so it looks the same
 * whatever density the head unit reports.
 */
public class MainActivity extends Activity {

    private static final String PREFS = "car_home";
    private static final String KEY_SLOTS = "shortcuts";
    private static final String KEY_LAYOUT = "layout";
    private static final String KEY_MUSIC = "music_app";
    private static final String KEY_NAV = "nav_app";
    private static final String KEY_CAR_LAUNCHER = "car_launcher";
    private static final String KEY_CRASH = "last_crash";
    private static final String KEY_LOOK = "look";
    /** The last place the car was seen, "lat,lon": prayer times and weather keep working before a new fix. */
    private static final String KEY_PLACE = "place";
    /** The place's name, as the head unit's geocoder gave it, and where it was asked. */
    private static final String KEY_PLACE_NAME = "place_name";
    /** The supply voltage has been seen to change in the car's range: it is real, show it from the start. */
    private static final String KEY_VOLT_LIVE = "volt_live";
    private static final String KEY_WEATHER = "weather";
    private static final String KEY_WEATHER_AT = "weather_at";
    private static final String KEY_WEATHER_PLACE = "weather_place";
    /** The weather is fetched again after this long, or when the car has gone this far from where it was fetched. */
    private static final long WEATHER_EVERY_MS = 30 * 60_000L;
    private static final float WEATHER_MOVE_M = 10_000;
    /** A failed fetch is not tried again by itself sooner than this; a tap tries at once. */
    private static final long WEATHER_RETRY_MS = 5 * 60_000L;
    /** The place is saved again when the car has moved this far: prayer times shift a minute in about 25 km. */
    private static final float PLACE_MOVE_M = 2_000;
    private static final String KEY_MAP_HEADING = "map_heading_up";
    private static final int[] PRAYER_NAMES = {R.string.prayer_imsak, R.string.prayer_fajr, R.string.prayer_sunrise,
            R.string.prayer_dhuhr, R.string.prayer_asr, R.string.prayer_maghrib, R.string.prayer_isha};
    /** Auto look: checked again at the next change, and at least this often, in case the clock was set. */
    private static final long LOOK_CHECK_MS = 15 * 60_000L;
    private static final int REQUEST_LOCATION = 1;
    /** The next prayer, on the card and in the day's list. */
    private static final int PRAYER_GOLD = 0xFFF5B940;
    /** The dock's first four slots before their apps are there: Maps, Waze, Spotify, Bluetooth. */
    private static final int[] SUGGESTED_NAMES = {R.string.dock_maps, R.string.dock_waze, R.string.dock_spotify,
            R.string.dock_bluetooth};
    private static final int[] SUGGESTED_ICONS = {R.drawable.ic_map, R.drawable.ic_nav, R.drawable.ic_music,
            R.drawable.ic_bluetooth};
    /** No new fix for this long: the speed is no longer known. */
    private static final long FIX_STALE_MS = 5000;
    /** The head unit's clock this far from the GPS's: secure connections, and so the map tiles, fail. */
    private static final long CLOCK_WRONG_MS = 10 * 60_000L;
    /** Shown next to the map's credit on this test build only, so the build on the car can be told apart. */
    private static final String BUILD_MARK = "LIVE MAP FIX";

    private FrameLayout root;
    private Typeface font;
    private Typeface fontLight, fontBold;
    /** Pixels per unit: 1 on a 1280x720 screen. */
    private float u;
    private int laidW, laidH;
    private String[] slots;
    private String musicApp, navApp;
    private final ImageView[] tileIcons = new ImageView[Shortcuts.SLOTS];
    private final TextView[] tileLabels = new TextView[Shortcuts.SLOTS];
    private final View[] tiles = new View[Shortcuts.SLOTS];
    private final boolean[] tileReady = new boolean[Shortcuts.SLOTS];
    private Dialog dialog;
    private int lookMode;
    private Look look = new Look(false);
    /** The map is lit for daylight: by Auto in the day, or Day picked by hand. */
    private boolean mapDay;
    /** The date in Malay, as the reference shows it, whatever the head unit's language. */
    private static final Locale MALAY = new Locale("ms", "MY");
    private TextView dateText;
    /** Bluetooth on or off, and Wi-Fi connected or not, on the status pill: read from Android, never guessed. */
    private ImageView btIcon, wifiIcon;
    private boolean statusListening;
    /**
     * The supply voltage, as Android's battery report gives it: shown only once it looks like a car's 12 V
     * battery (9 to 16 V) and has been seen to change, since many head units report a made-up battery that
     * never moves. The car's own reading would need the MCU, which is left alone.
     */
    private View voltBox;
    private TextView voltText;
    private int voltFirst, voltNow;
    private boolean voltLive;
    private final android.content.BroadcastReceiver batteryChanged = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(android.content.Context context, Intent intent) {
            onVoltage(intent);
        }
    };
    private final android.content.BroadcastReceiver bluetoothChanged = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(android.content.Context context, Intent intent) {
            showStatusIcons();
        }
    };
    private final ConnectivityManager.NetworkCallback networkChanged = new ConnectivityManager.NetworkCallback() {
        @Override
        public void onAvailable(Network network) {
            showStatusIcons();
        }

        @Override
        public void onLost(Network network) {
            showStatusIcons();
        }

        @Override
        public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
            showStatusIcons();
        }
    };
    /** Animations switched off in the system's settings: buttons don't shrink, the dial jumps. */
    private boolean reducedMotion;
    private double placeLat, placeLon;
    private boolean hasPlace;
    private String placeName;
    private boolean placeNameLoading;
    private TextView placeText;
    private Weather weather;
    private double weatherLat, weatherLon;
    private boolean weatherLoading;
    private long weatherTried;
    private ImageView weatherIcon;
    private TextView weatherTemp, weatherText, weatherHigh, weatherLow;
    /** The line and today's high and low: hidden while there is no weather to show. */
    private View weatherRange, weatherDivider;
    private LinearLayout prayerRow;
    private TileCache tileCache;
    private LiveMap liveMap;
    private TextView mapStatus, mapSpeed, mapCredit;
    private View recenterButton;
    /** The clock disagrees with the GPS's time: what a failed secure connection most likely means in a car. */
    private boolean clockWrong;
    private int fixCount;
    private boolean mapHeadingUp;
    private Location lastLocation;
    private int satellitesUsed = -1, satellitesSeen;
    private final GnssStatus.Callback gnssCallback = new GnssStatus.Callback() {
        @Override
        public void onSatelliteStatusChanged(GnssStatus status) {
            int used = 0;
            for (int i = 0; i < status.getSatelliteCount(); i++) if (status.usedInFix(i)) used++;
            satellitesUsed = used;
            satellitesSeen = status.getSatelliteCount();
        }
    };
    private final Runnable prayerTick = new Runnable() {
        @Override
        public void run() {
            if (!resumed) return;
            showPrayers(); // the next prayer moves on, and at midnight the day changes
            showDate();
            handler.postDelayed(this, 60_000 - System.currentTimeMillis() % 60_000 + 500);
        }
    };
    private final Runnable weatherTick = new Runnable() {
        @Override
        public void run() {
            if (!resumed) return;
            if (weatherDue() && System.currentTimeMillis() - weatherTried > WEATHER_RETRY_MS) fetchWeather();
            handler.postDelayed(this, WEATHER_RETRY_MS);
        }
    };
    private final Runnable lookTick = new Runnable() {
        @Override
        public void run() {
            if (resumed && laidW > 0 && currentLook().day != mapDay) render();
            scheduleLookCheck();
        }
    };

    private TextView musicName, musicSub, navName, navHint, turnTitle, turnText;
    private ImageView musicIcon, musicArt, navIcon, playPause, turnIcon;
    private SongProgress songProgress;
    private View turnBox, navIdle;
    private MediaController controller;
    private boolean mediaListening;
    private final MediaController.Callback mediaCallback = new MediaController.Callback() {
        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            showSong();
        }

        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            showSong();
        }

        @Override
        public void onSessionDestroyed() {
            setController(null);
            showSong();
        }
    };
    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsChanged = this::pickController;
    private final Runnable progressTick = new Runnable() {
        @Override
        public void run() {
            updateProgress();
            if (resumed && isPlaying()) handler.postDelayed(this, 1000);
        }
    };
    private LocationManager locations;
    private boolean listening;
    private boolean resumed;
    /** Location was refused with "don't ask again": a tap opens this app's settings page instead. */
    private boolean locationBlocked;
    private long lastFix;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable staleCheck = new Runnable() {
        @Override
        public void run() {
            if (listening && fixStale()) {
                setGauge(-1f);
                if (liveMap != null) liveMap.setStale(true);
            }
            updateMapStatus();
            if (listening) handler.postDelayed(this, 1000);
        }
    };
    /**
     * Every method spelled out: on Android 10 and older the last three have no default, and a missing one
     * stops the app the first time the GPS calls it.
     */
    private final LocationListener speedListener = new LocationListener() {
        @Override
        public void onLocationChanged(Location location) {
            lastFix = SystemClock.elapsedRealtime();
            lastLocation = location;
            logFix(location);
            onPlace(location);
            setGauge(location.hasSpeed() ? location.getSpeed() * 3.6f : 0f);
            if (liveMap != null) liveMap.onFix(location);
            updateMapStatus();
        }

        @Override
        @SuppressWarnings("deprecation")
        public void onStatusChanged(String provider, int status, Bundle extras) {
        }

        @Override
        public void onProviderEnabled(String provider) {
            updateMapStatus();
        }

        @Override
        public void onProviderDisabled(String provider) {
            setGauge(-1f);
            if (liveMap != null) liveMap.setStale(true);
            updateMapStatus();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        recordCrashes();
        font = getResources().getFont(R.font.outfit);
        fontLight = Build.VERSION.SDK_INT >= 28 ? Typeface.create(font, 300, false) : font;
        // Outfit is bundled in one weight only, and Android draws no bold from it: the clock and the temperature
        // take the system's own bold sans-serif, as heavy as the reference's.
        fontBold = Typeface.create("sans-serif", Typeface.BOLD);
        locations = getSystemService(LocationManager.class);
        slots = loadSlots();
        loadCardApps();
        lookMode = getSharedPreferences(PREFS, MODE_PRIVATE).getInt(KEY_LOOK, Look.AUTO);
        loadPlace();
        mapHeadingUp = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_MAP_HEADING, false);
        tileCache = new TileCache(new File(getCacheDir(), "tiles"), versionName());
        root = new FrameLayout(this);
        root.setClipChildren(false); // the glass panes cast their shadows outside their bounds
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int w = r - l, h = b - t;
            if (w > 0 && h > 0 && (w != laidW || h != laidH)) {
                laidW = w;
                laidH = h;
                v.post(this::render);
            }
        });
        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        // An app may have been installed or removed while we were away.
        if (tiles[0] != null) {
            if (currentLook().day != mapDay) {
                render();
            } else {
                refreshTiles();
                refreshCards();
            }
        }
        startSpeed();
        startMedia();
        startStatusIcons();
        scheduleLookCheck();
        readLastPlace();
        if (placeName == null) lookUpPlaceName();
        handler.post(prayerTick);
        handler.post(weatherTick);
    }

    @Override
    protected void onPause() {
        // The GPS is only read while this screen is in front.
        resumed = false;
        stopSpeed();
        stopMedia();
        stopStatusIcons();
        tileCache.cancel();
        handler.removeCallbacksAndMessages(null);
        super.onPause();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // Home pressed while already here: close whatever menu is open.
        dismissDialog();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        // As the Home screen there is nothing to go back to; as an app, Back closes it as usual.
        if (!isDefaultHome()) super.onBackPressed();
    }

    private boolean isDefaultHome() {
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        ResolveInfo ri = getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
        return ri != null && ri.activityInfo != null && getPackageName().equals(ri.activityInfo.packageName);
    }

    @Override
    protected void onDestroy() {
        dismissDialog();
        tileCache.close();
        super.onDestroy();
    }

    // ---- Crashes ----

    private static boolean recording;

    /**
     * There is no USB debugging on some head units, so a crash would be invisible: as Home the app just comes
     * back. Its first lines are kept and shown once on the next start, to be read off the screen.
     */
    @SuppressLint("ApplySharedPref") // the process is about to end: write now, not later
    private void recordCrashes() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String last = prefs.getString(KEY_CRASH, null);
        if (last != null) showCrash(last);
        if (recording) return;
        recording = true;
        Thread.UncaughtExceptionHandler next = Thread.getDefaultUncaughtExceptionHandler();
        SharedPreferences store = getApplicationContext().getSharedPreferences(PREFS, MODE_PRIVATE);
        Thread.setDefaultUncaughtExceptionHandler((thread, e) -> {
            StringBuilder text = new StringBuilder(String.valueOf(e));
            int lines = 0;
            for (StackTraceElement at : e.getStackTrace()) {
                if (lines++ == 6) break;
                text.append("\n  at ").append(at.getClassName().replace("com.gathin.glasscar.", ""))
                        .append('.').append(at.getMethodName()).append(':').append(at.getLineNumber());
            }
            store.edit().putString(KEY_CRASH, text.toString()).commit();
            if (next != null) next.uncaughtException(thread, e);
        });
    }

    private void showCrash(String text) {
        handler.postDelayed(() -> {
            if (isFinishing() || laidW == 0) return;
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(KEY_CRASH).apply();
            LinearLayout panel = openDialog(getString(R.string.last_error), px(820), ViewGroup.LayoutParams.WRAP_CONTENT);
            TextView body = new TextView(this);
            body.setText(text);
            body.setTextIsSelectable(true);
            style(body, 18, Typeface.MONOSPACE, 0xCCFFFFFF);
            panel.addView(body);
            panel.addView(action(getString(R.string.cancel), v -> dismissDialog()), actionParams(px(16)));
        }, 1500);
    }

    // ---- Shortcuts storage ----

    /**
     * The saved slots. On first start, and once after an update to a newer layout, Maps, Waze, Spotify and the
     * head unit's Bluetooth screen take the first four slots, then the radio; after that the person's own arrangement is kept as it is.
     */
    private String[] loadSlots() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String saved = prefs.getString(KEY_SLOTS, null);
        if (saved != null && prefs.getInt(KEY_LAYOUT, 1) >= Shortcuts.LAYOUT) return Shortcuts.decode(saved);
        // Maps, Waze, Spotify and Bluetooth each in its own slot ("" when missing), then the radio and the rest.
        List<String> first = new ArrayList<>();
        for (String pkg : Shortcuts.DOCK_PACKAGES) first.add(launchComponent(pkg));
        String bluetooth = findSystemApp(Shortcuts::bluetoothMatch);
        first.add(bluetooth == null ? "" : bluetooth);
        List<String> rest = new ArrayList<>();
        String radio = findRadio();
        if (radio != null) rest.add(radio);
        if (saved == null) addInstalled(rest, Shortcuts.MORE_PACKAGES);
        else rest.addAll(java.util.Arrays.asList(Shortcuts.decode(saved)));
        String[] loaded = Shortcuts.positioned(first, rest);
        prefs.edit().putString(KEY_SLOTS, Shortcuts.encode(loaded)).putInt(KEY_LAYOUT, Shortcuts.LAYOUT).apply();
        return loaded;
    }

    private void saveSlots() {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_SLOTS, Shortcuts.encode(slots)).apply();
        refreshTiles();
    }

    /** The music and navigation cards' apps: Spotify (else the radio) and Waze (else Google Maps) at first. */
    private void loadCardApps() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        musicApp = prefs.getString(KEY_MUSIC, null);
        navApp = prefs.getString(KEY_NAV, null);
        if (musicApp == null) {
            List<String> found = new ArrayList<>();
            addInstalled(found, Shortcuts.MUSIC_PACKAGES);
            String radio = findRadio();
            if (radio != null) found.add(radio);
            musicApp = found.isEmpty() ? "" : found.get(0);
        }
        if (navApp == null) {
            List<String> found = new ArrayList<>();
            addInstalled(found, Shortcuts.NAV_PACKAGES);
            navApp = found.isEmpty() ? "" : found.get(0);
        }
        prefs.edit().putString(KEY_MUSIC, musicApp).putString(KEY_NAV, navApp).apply();
    }

    private void setCardApp(String key, ComponentName cn) {
        String flat = cn.flattenToString();
        if (KEY_MUSIC.equals(key)) musicApp = flat;
        else navApp = flat;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(key, flat).apply();
        MediaListener.setNavPackages(navPackages());
        refreshCards();
    }

    /** The app's launch screen, flattened, or "" when it isn't installed. */
    private String launchComponent(String pkg) {
        Intent launch = getPackageManager().getLaunchIntentForPackage(pkg);
        return launch != null && launch.getComponent() != null ? launch.getComponent().flattenToString() : "";
    }

    private void addInstalled(List<String> into, List<String> packages) {
        PackageManager pm = getPackageManager();
        for (String pkg : packages) {
            Intent launch = pm.getLaunchIntentForPackage(pkg);
            if (launch != null && launch.getComponent() != null) into.add(launch.getComponent().flattenToString());
        }
    }

    /**
     * The head unit's own radio screen, found by its name among the system's apps (its package differs from
     * maker to maker). System apps only, so an internet radio app is never taken for it.
     */
    private String findRadio() {
        return findSystemApp(Shortcuts::radioMatch);
    }

    /** The system app whose name {@code match} scores highest, or null when none scores. */
    private String findSystemApp(ToIntFunction<String> match) {
        PackageManager pm = getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        String best = null;
        int bestScore = 0;
        for (ResolveInfo ri : pm.queryIntentActivities(main, 0)) {
            int flags = ri.activityInfo.applicationInfo.flags;
            if ((flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) == 0) continue;
            int score = match.applyAsInt(ri.loadLabel(pm).toString());
            if (score > bestScore) {
                bestScore = score;
                best = new ComponentName(ri.activityInfo.packageName, ri.activityInfo.name).flattenToString();
            }
        }
        return best;
    }

    // ---- Layout ----

    private int px(float units) {
        return Math.round(units * u);
    }

    private float stroke() {
        return Math.max(1f, 1.5f * u);
    }

    private void render() {
        u = Math.min(laidW / 1280f, laidH / 720f);
        // Dark glass by day and by night, as in the reference; Auto, Day and Night only brighten the map.
        mapDay = currentLook().day;
        look = new Look(false).overMap();
        reducedMotion = !ValueAnimator.areAnimatorsEnabled();
        // The views made last time go; the map hands its view of the car on to the new one.
        LiveMap oldMap = liveMap;
        liveMap = null;
        musicName = musicSub = navName = navHint = turnTitle = turnText = mapStatus = mapSpeed = placeText = dateText = null;
        weatherHigh = weatherLow = null;
        btIcon = wifiIcon = null;
        voltBox = null;
        voltText = null;
        musicIcon = musicArt = navIcon = playPause = turnIcon = null;
        songProgress = null;
        turnBox = navIdle = recenterButton = null;
        root.removeAllViews();
        root.setBackground(new Backdrop(look));
        int pad = px(24), gap = px(14), target = touchTarget();
        int leftW = px(414), rightW = px(330), rightX = laidW - pad - rightW;

        // Bottom: the car's own Home, the dock of shortcuts, and the day/night pair.
        int dockH = px(160), dockY = laidH - px(18) - dockH;
        int sideH = px(128), sideY = laidH - px(18) - sideH;
        int homeW = px(140), lookW = px(156);
        place(homePanel(), pad, sideY, homeW, sideH);
        int dockX = pad + homeW + gap;
        int dockW = laidW - pad - lookW - gap - dockX;
        place(dock(), dockX, dockY, dockW, dockH);
        // The small handle at the top of the dock, as in the reference: drawn only, it does nothing.
        View handle = new View(this);
        GradientDrawable bar = new GradientDrawable();
        bar.setCornerRadius(px(3));
        bar.setColor(look.ink(0x59));
        handle.setBackground(bar);
        handle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int handleW = px(64);
        place(handle, dockX + (dockW - handleW) / 2, dockY + px(7), handleW, Math.max(2, px(5)));
        place(lookPanel(), laidW - pad - lookW, sideY, lookW, sideH);

        // The map behind all the glass, the car in the middle of the space the panes leave open.
        LiveMap map = newLiveMap(oldMap);
        map.setAnchor((pad + leftW + rightX) / 2f / laidW, dockY * 0.56f / laidH);
        root.addView(map, 0, new FrameLayout.LayoutParams(laidW, laidH));

        // Left: the clock, the weather and the prayer times.
        int y = px(28);
        place(clockCard(), pad, y, leftW, px(232));
        y += px(232) + gap;
        place(weatherPane(), pad, y, leftW, px(116));
        y += px(116) + gap;
        place(prayerPane(), pad, y, leftW, px(80));

        // Right: GPS speed and the map's state, the music card and the navigation card.
        LinearLayout status = new LinearLayout(this);
        status.setGravity(Gravity.CENTER_VERTICAL);
        status.setBackground(mapGlass(px(28)));
        status.setPadding(px(12), 0, px(22), 0);
        status.setOnClickListener(v -> onStatusTap());
        btIcon = statusIcon(Settings.ACTION_BLUETOOTH_SETTINGS);
        status.addView(btIcon);
        wifiIcon = statusIcon(Settings.ACTION_WIFI_SETTINGS);
        status.addView(wifiIcon);
        status.addView(voltPane());
        showStatusIcons();
        mapStatus = statusText(17);
        mapStatus.setMaxWidth(px(230));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.setMarginStart(px(10));
        status.addView(mapStatus, mlp);
        mapSpeed = statusText(22);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.setMarginStart(px(16));
        status.addView(mapSpeed, slp);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                px(58), Gravity.TOP | Gravity.END);
        plp.topMargin = px(20);
        plp.rightMargin = pad;
        root.addView(status, plp);
        setGauge(listening && !fixStale() && lastLocation != null && lastLocation.hasSpeed()
                ? lastLocation.getSpeed() * 3.6f : -1f);
        place(musicCard(), rightX, px(96), rightW, px(176));
        place(navCard(), rightX, px(96) + px(176) + gap, rightW, px(194));

        // The map's own buttons, beside the right-hand cards; its credit, above the dock.
        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.VERTICAL);
        buttons.setClipChildren(false);
        ImageView heading = mapButton(headingIcon(), headingLabel(), null);
        heading.setOnClickListener(v -> {
            mapHeadingUp = !mapHeadingUp;
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_MAP_HEADING, mapHeadingUp).apply();
            if (liveMap != null) liveMap.setHeadingUp(mapHeadingUp);
            heading.setImageResource(headingIcon());
            heading.setContentDescription(getString(headingLabel()));
        });
        buttons.addView(heading);
        recenterButton = mapButton(R.drawable.ic_my_location, R.string.map_recenter, v -> recenterMap());
        ((LinearLayout.LayoutParams) recenterButton.getLayoutParams()).topMargin = px(12);
        buttons.addView(recenterButton);
        recenterButton.setVisibility(map.following() ? View.GONE : View.VISIBLE);
        place(buttons, rightX - gap - target, px(96), target, ViewGroup.LayoutParams.WRAP_CONTENT);
        FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        alp.rightMargin = laidW - rightX + gap;
        alp.topMargin = dockY - px(28);
        mapCredit = attribution();
        root.addView(mapCredit, alp);

        refreshTiles();
        refreshCards();
        startSpeed();
        startMedia();
        updateMapStatus();
        if (resumed) scheduleLookCheck();
    }

    private void place(View view, int x, int y, int w, int h) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(w, h);
        lp.leftMargin = x;
        lp.topMargin = y;
        root.addView(view, lp);
    }

    /** A floating pane of glass over the map, with its soft shadow. */
    private GlassDrawable pane(float radius) {
        return new GlassDrawable(radius, stroke(), 0, look).shadow(px(18), px(8));
    }

    private View divider(boolean vertical) {
        View line = new View(this);
        line.setBackgroundColor(look.ink(0x1F));
        line.setLayoutParams(vertical ? new LinearLayout.LayoutParams(Math.max(1, px(1)), ViewGroup.LayoutParams.MATCH_PARENT)
                : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, px(1))));
        return line;
    }

    private View clockCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(pane(px(30)));
        card.setPadding(px(30), px(14), px(30), px(16));
        TextClock time = new TextClock(this);
        time.setFormat12Hour("h:mm");
        time.setFormat24Hour("HH:mm");
        style(time, 104, fontBold, look.ink(0xFF));
        time.setIncludeFontPadding(false);
        card.addView(time);
        TextView date = new TextView(this);
        dateText = date;
        showDate();
        style(date, 26, font, look.ink(0xE6));
        date.setMaxLines(1);
        date.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = px(4);
        card.addView(date, dlp);
        card.addView(new View(this), new LinearLayout.LayoutParams(0, 0, 1f));
        // Where the car is, by name, when the head unit can look it up; otherwise the row stays empty.
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        ImageView pin = new ImageView(this);
        pin.setImageResource(R.drawable.ic_place);
        pin.setImageTintList(ColorStateList.valueOf(look.ink(0xCC)));
        row.addView(pin, new LinearLayout.LayoutParams(px(26), px(26)));
        placeText = new TextView(this);
        style(placeText, 21, font, look.ink(0xE6));
        placeText.setMaxLines(1);
        placeText.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.setMarginStart(px(12));
        row.addView(placeText, tlp);
        card.addView(row);
        showPlaceName();
        return card;
    }

    /** "Rabu, 28 Oktober 2026": made again each minute with the prayer times, so it turns at midnight. */
    private void showDate() {
        if (dateText == null) return;
        dateText.setText(new java.text.SimpleDateFormat("EEEE, d MMMM yyyy", MALAY).format(new java.util.Date()));
    }

    private void showPlaceName() {
        if (placeText == null) return;
        ((View) placeText.getParent()).setVisibility(TextUtils.isEmpty(placeName) ? View.INVISIBLE : View.VISIBLE);
        placeText.setText(placeName);
    }

    /** Asks for location, or opens the screen where it is switched on: what the speed, weather and prayers need. */
    private void askLocation() {
        if (!hasLocation() && locationBlocked) {
            startOrToast(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.fromParts("package", getPackageName(), null)));
        } else if (!hasLocation()) {
            requestPermissions(new String[] {Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, REQUEST_LOCATION);
        } else if (!gpsOn()) {
            startOrToast(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
        }
    }

    private View weatherPane() {
        LinearLayout pane = new LinearLayout(this);
        pane.setGravity(Gravity.CENTER_VERTICAL);
        pane.setBackground(pane(px(26)));
        pane.setPadding(px(24), px(8), px(24), px(8));
        pane.setStateListAnimator(pressScale());
        pane.setOnClickListener(v -> {
            if (hasPlace) fetchWeather();
            else askLocation();
        });
        weatherIcon = new ImageView(this);
        weatherIcon.setImageTintList(inkTint());
        pane.addView(weatherIcon, new LinearLayout.LayoutParams(px(58), px(58)));
        LinearLayout now = new LinearLayout(this);
        now.setOrientation(LinearLayout.VERTICAL);
        weatherTemp = new TextView(this);
        style(weatherTemp, 48, fontBold, look.ink(0xFF));
        weatherTemp.setIncludeFontPadding(false);
        now.addView(weatherTemp);
        weatherText = new TextView(this);
        style(weatherText, 18, font, look.ink(0xCC));
        weatherText.setMaxLines(1);
        weatherText.setEllipsize(TextUtils.TruncateAt.END);
        now.addView(weatherText);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nlp.setMarginStart(px(16));
        pane.addView(now, nlp);
        View line = divider(true);
        ((LinearLayout.LayoutParams) line.getLayoutParams()).setMarginEnd(px(20));
        pane.addView(line);
        weatherDivider = line;
        LinearLayout range = new LinearLayout(this);
        weatherRange = range;
        range.setOrientation(LinearLayout.VERTICAL);
        weatherHigh = new TextView(this);
        style(weatherHigh, 20, font, look.ink(0x99));
        range.addView(weatherHigh);
        weatherLow = new TextView(this);
        style(weatherLow, 20, font, look.ink(0x99));
        range.addView(weatherLow);
        pane.addView(range);
        showWeather();
        return pane;
    }

    private View prayerPane() {
        prayerRow = new LinearLayout(this);
        prayerRow.setGravity(Gravity.CENTER_VERTICAL);
        prayerRow.setBackground(pane(px(24)));
        prayerRow.setPadding(px(8), px(10), px(8), px(10));
        prayerRow.setStateListAnimator(pressScale());
        prayerRow.setOnClickListener(v -> {
            if (hasPlace) showPrayerDay();
            else askLocation();
        });
        showPrayers();
        return prayerRow;
    }

    private View musicCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(pane(px(28)));
        card.setPadding(px(20), px(16), px(20), px(10));
        card.setStateListAnimator(pressScale());
        card.setOnClickListener(v -> openMusic());
        card.setOnLongClickListener(v -> {
            showPicker(getString(R.string.choose_music), cn -> setCardApp(KEY_MUSIC, cn));
            return true;
        });

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        // The cover: the song's album art, or a glowing square with the music app's own icon.
        FrameLayout cover = new FrameLayout(this);
        GradientDrawable art = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[] {0xFF9B6BF2, 0xFF4F8DF5, 0xFF2BB5C8});
        art.setCornerRadius(px(14));
        cover.setBackground(art);
        cover.setClipToOutline(true);
        musicIcon = new ImageView(this);
        cover.addView(musicIcon, new FrameLayout.LayoutParams(px(44), px(44), Gravity.CENTER));
        musicArt = new ImageView(this);
        musicArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        musicArt.setVisibility(View.GONE);
        cover.addView(musicArt, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        row.addView(cover, new LinearLayout.LayoutParams(px(68), px(68)));
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        musicName = new TextView(this);
        style(musicName, 23, font, look.ink(0xFF));
        musicName.setMaxLines(1);
        musicName.setEllipsize(TextUtils.TruncateAt.END);
        words.addView(musicName);
        musicSub = new TextView(this);
        // Two lines, so "tap to allow notification access" and long artist names are read whole.
        style(musicSub, 16, font, look.ink(0x99));
        musicSub.setMaxLines(2);
        musicSub.setEllipsize(TextUtils.TruncateAt.END);
        musicSub.setOnClickListener(v -> {
            if (hasNotificationAccess()) openMusic();
            else openNotificationAccess();
        });
        words.addView(musicSub);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        wlp.setMarginStart(px(16));
        row.addView(words, wlp);
        card.addView(row);

        songProgress = new SongProgress(this, look);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(4));
        plp.topMargin = px(10);
        card.addView(songProgress, plp);

        LinearLayout controls = new LinearLayout(this);
        controls.setGravity(Gravity.CENTER);
        controls.addView(mediaButton(R.drawable.ic_prev, R.string.previous, KeyEvent.KEYCODE_MEDIA_PREVIOUS, false));
        playPause = mediaButton(R.drawable.ic_play, R.string.play_pause, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, true);
        controls.addView(playPause);
        controls.addView(mediaButton(R.drawable.ic_next, R.string.next, KeyEvent.KEYCODE_MEDIA_NEXT, false));
        card.addView(controls, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return card;
    }

    /** Previous and next as bare icons; play and pause on a round pane of glass, as on a car's own player. */
    private ImageView mediaButton(int icon, int label, int keyCode, boolean ring) {
        int size = touchTarget();
        ImageView button = new ImageView(this);
        button.setImageResource(icon);
        button.setImageTintList(inkTint());
        button.setContentDescription(getString(label));
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        button.setPadding(size / 4, size / 4, size / 4, size / 4);
        button.setBackground(ring ? new GlassDrawable(size / 2f, stroke(), 0, look)
                : GlassDrawable.pressOnly(size / 2f, look));
        button.setStateListAnimator(pressScale());
        button.setOnClickListener(v -> sendMediaKey(keyCode));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.setMarginStart(px(18));
        lp.setMarginEnd(px(18));
        button.setLayoutParams(lp);
        return button;
    }

    /**
     * The next turn and what is left of the route, read from the navigation app's own notification; without
     * one, the navigation app's name and how to start it. Nothing here is made up: no notification, no turn.
     */
    private View navCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(pane(px(28)));
        card.setPadding(px(22), px(18), px(22), px(16));
        card.setStateListAnimator(pressScale());
        card.setOnClickListener(v -> openNav());
        card.setOnLongClickListener(v -> {
            showPicker(getString(R.string.choose_nav), cn -> setCardApp(KEY_NAV, cn));
            return true;
        });

        FrameLayout top = new FrameLayout(this);
        LinearLayout idle = new LinearLayout(this);
        idle.setGravity(Gravity.CENTER_VERTICAL);
        navIcon = new ImageView(this);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(px(56), px(56));
        ilp.setMarginEnd(px(16));
        idle.addView(navIcon, ilp);
        navName = new TextView(this);
        style(navName, 26, font, look.ink(0xFF));
        navName.setMaxLines(1);
        navName.setEllipsize(TextUtils.TruncateAt.END);
        idle.addView(navName, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(idle);
        navIdle = idle;

        LinearLayout box = new LinearLayout(this);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setVisibility(View.GONE);
        turnIcon = new ImageView(this);
        turnIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        GradientDrawable chip = new GradientDrawable();
        chip.setCornerRadius(px(14));
        chip.setColor(0xFF2B6FE0); // the navigation app's white arrow reads on this by day and by night
        turnIcon.setBackground(chip);
        turnIcon.setPadding(px(6), px(6), px(6), px(6));
        LinearLayout.LayoutParams tilp = new LinearLayout.LayoutParams(px(60), px(60));
        tilp.setMarginEnd(px(16));
        box.addView(turnIcon, tilp);
        LinearLayout turnLines = new LinearLayout(this);
        turnLines.setOrientation(LinearLayout.VERTICAL);
        turnTitle = new TextView(this);
        style(turnTitle, 30, font, look.ink(0xFF));
        turnTitle.setMaxLines(1);
        turnTitle.setEllipsize(TextUtils.TruncateAt.END);
        turnLines.addView(turnTitle);
        turnText = new TextView(this);
        style(turnText, 19, font, look.ink(0xCC));
        turnText.setMaxLines(1);
        turnText.setEllipsize(TextUtils.TruncateAt.END);
        turnLines.addView(turnText);
        box.addView(turnLines, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(box);
        turnBox = box;
        card.addView(top);

        View line = divider(false);
        LinearLayout.LayoutParams dlp = (LinearLayout.LayoutParams) line.getLayoutParams();
        dlp.topMargin = px(14);
        dlp.bottomMargin = px(14);
        card.addView(line);

        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        ImageView pin = new ImageView(this);
        pin.setImageResource(R.drawable.ic_place);
        pin.setImageTintList(inkTint());
        row.addView(pin, new LinearLayout.LayoutParams(px(30), px(30)));
        navHint = new TextView(this);
        navHint.setText(R.string.tap_to_navigate);
        style(navHint, 18, font, look.ink(0x99));
        navHint.setMaxLines(2);
        navHint.setEllipsize(TextUtils.TruncateAt.END);
        navHint.setOnClickListener(v -> {
            if (hasNotificationAccess()) openNav();
            else openNotificationAccess();
        });
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        hlp.setMarginStart(px(14));
        row.addView(navHint, hlp);
        card.addView(row);
        return card;
    }

    /** The car's own launcher, lit as the way back home; hold it to pick which launcher that is. */
    private View homePanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setGravity(Gravity.CENTER);
        panel.setBackground(pane(px(30)));
        panel.setPadding(px(12), px(12), px(12), px(12));
        LinearLayout button = sideButton(R.drawable.ic_car, R.string.home, true);
        button.setOnClickListener(v -> openCarHome());
        button.setOnLongClickListener(v -> {
            pickCarLauncher();
            return true;
        });
        // Neon blue, its glow spilling onto the pane around it: the panel and the button don't clip it.
        panel.setClipChildren(false);
        panel.setClipToPadding(false);
        button.setBackground(new NeonDrawable(px(24), px(20), Math.max(1.5f, px(2))));
        // The word glows too, in the same blue.
        ((TextView) button.getChildAt(1)).setShadowLayer(px(6), 0, 0, 0xB36FA8FF);
        panel.addView(button, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        return panel;
    }

    /** Auto, and the one look kept by hand (Night, or Day once picked): the lit one is in use. */
    private View lookPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setGravity(Gravity.CENTER);
        panel.setBackground(pane(px(30)));
        panel.setPadding(px(8), px(12), px(8), px(12));
        boolean auto = lookMode == Look.AUTO;
        LinearLayout autoButton = sideButton(R.drawable.ic_auto, R.string.look_auto_short, false);
        autoButton.setContentDescription(getString(R.string.look_auto));
        autoButton.setOnClickListener(v -> setLook(Look.AUTO));
        boolean dayKept = lookMode == Look.DAY;
        LinearLayout kept = sideButton(dayKept ? R.drawable.ic_sun : R.drawable.ic_moon,
                dayKept ? R.string.look_day_short : R.string.look_night_short, false);
        kept.setContentDescription(getString(dayKept ? R.string.look_day : R.string.look_night));
        kept.setOnClickListener(v -> setLook(lookMode == Look.NIGHT ? Look.DAY : Look.NIGHT));
        (auto ? autoButton : kept).setBackground(new GlassDrawable(px(22), stroke(), 0, look));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        panel.addView(autoButton, lp);
        panel.addView(kept, new LinearLayout.LayoutParams(lp));
        return panel;
    }

    /** An icon over its name, finger-sized: the Home and day/night buttons. */
    private LinearLayout sideButton(int icon, int label, boolean white) {
        LinearLayout button = new LinearLayout(this);
        button.setOrientation(LinearLayout.VERTICAL);
        button.setGravity(Gravity.CENTER);
        button.setBackground(GlassDrawable.pressOnly(px(22), look));
        button.setStateListAnimator(pressScale());
        button.setClickable(true);
        button.setContentDescription(getString(label));
        ImageView image = new ImageView(this);
        image.setImageResource(icon);
        image.setImageTintList(white ? ColorStateList.valueOf(Color.WHITE) : inkTint());
        button.addView(image, new LinearLayout.LayoutParams(px(38), px(38)));
        TextView name = new TextView(this);
        name.setText(label);
        style(name, 18, font, white ? Color.WHITE : look.ink(0xCC));
        name.setMaxLines(1);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = px(6);
        button.addView(name, nlp);
        return button;
    }

    /** The person's shortcuts, then All apps and Settings, which are always there. */
    private View dock() {
        LinearLayout dock = new LinearLayout(this);
        dock.setGravity(Gravity.CENTER_VERTICAL);
        dock.setBackground(pane(px(34)));
        dock.setPadding(px(14), px(12), px(14), px(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        for (int i = 0; i < Shortcuts.SLOTS; i++) dock.addView(tile(i), new LinearLayout.LayoutParams(lp));
        LinearLayout apps = dockTile();
        setTile(apps, getDrawable(R.drawable.ic_apps), true, getString(R.string.apps));
        apps.setOnClickListener(v -> showPicker(getString(R.string.all_apps), this::launch));
        dock.addView(apps, new LinearLayout.LayoutParams(lp));
        LinearLayout settings = dockTile();
        setTile(settings, getDrawable(R.drawable.ic_settings), true, getString(R.string.settings));
        settings.setOnClickListener(v -> openSettings());
        dock.addView(settings, new LinearLayout.LayoutParams(lp));
        return dock;
    }

    /** An app's icon on a small square of glass, its name under it. */
    private LinearLayout dockTile() {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setBackground(GlassDrawable.pressOnly(px(22), look));
        tile.setPadding(px(4), px(4), px(4), px(4));
        tile.setStateListAnimator(pressScale());
        tile.setClickable(true);
        ImageView icon = new ImageView(this);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setBackground(new GlassDrawable(px(22), stroke(), 0, look).shadow(px(8), px(4)));
        tile.addView(icon, new LinearLayout.LayoutParams(px(80), px(80)));
        TextView label = new TextView(this);
        style(label, 19, font, look.ink(0xFF));
        label.setGravity(Gravity.CENTER);
        label.setMaxLines(1);
        label.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = px(8);
        tile.addView(label, llp);
        return tile;
    }

    /** App icons fill most of their square; Android's own small icons are tinted and given room. */
    private void setTile(LinearLayout tile, Drawable drawable, boolean tint, CharSequence text) {
        ImageView icon = (ImageView) tile.getChildAt(0);
        TextView label = (TextView) tile.getChildAt(1);
        int in = tint ? px(22) : px(10);
        icon.setPadding(in, in, in, in);
        icon.setImageDrawable(drawable);
        icon.setImageTintList(tint ? inkTint() : null);
        label.setText(text);
    }

    private View tile(int slot) {
        LinearLayout tile = dockTile();
        tile.setOnClickListener(v -> onTile(slot));
        tile.setOnLongClickListener(v -> {
            if (tileReady[slot]) showOptions(slot);
            else pickForSlot(slot);
            return true;
        });
        tiles[slot] = tile;
        tileIcons[slot] = (ImageView) tile.getChildAt(0);
        tileLabels[slot] = (TextView) tile.getChildAt(1);
        return tile;
    }

    private void refreshTiles() {
        PackageManager pm = getPackageManager();
        for (int i = 0; i < Shortcuts.SLOTS; i++) {
            if (tiles[i] == null) continue;
            ActivityInfo info = resolve(slots[i]);
            tileReady[i] = info != null;
            if (info != null) {
                setTile((LinearLayout) tiles[i], info.loadIcon(pm), false, info.loadLabel(pm));
                tileIcons[i].setImageAlpha(255);
                tileLabels[i].setTextColor(look.ink(0xFF));
            } else if (i < Shortcuts.SUGGESTED) {
                showSuggested(i);
            } else {
                // Empty, or the app has gone: the slot keeps its entry, so a reinstalled app comes back.
                setTile((LinearLayout) tiles[i], getDrawable(R.drawable.ic_add), true, getString(R.string.add_app));
                tileIcons[i].setImageAlpha(0x8C);
                tileLabels[i].setTextColor(look.ink(0x8C));
            }
        }
    }

    /**
     * One of the dock's first four slots with no app in it: Maps, Waze or Spotify by their own icon once
     * installed, by a plain one with their name until then; Bluetooth, which is always there.
     */
    private void showSuggested(int slot) {
        LinearLayout tile = (LinearLayout) tiles[slot];
        boolean ready = true;
        if (slot == Shortcuts.BLUETOOTH_SLOT) {
            setTile(tile, getDrawable(R.drawable.ic_bluetooth), true, getString(R.string.dock_bluetooth));
        } else {
            String pkg = Shortcuts.DOCK_PACKAGES.get(slot);
            Drawable icon = launchComponent(pkg).isEmpty() ? null : appIcon(pkg);
            if (icon != null) {
                setTile(tile, icon, false, appLabel(pkg));
            } else {
                setTile(tile, getDrawable(SUGGESTED_ICONS[slot]), true, getString(SUGGESTED_NAMES[slot]));
                ready = false;
            }
        }
        tileIcons[slot].setImageAlpha(ready ? 255 : 0xB3);
        tileLabels[slot].setTextColor(look.ink(ready ? 0xFF : 0xB3));
    }

    private void refreshCards() {
        if (musicName == null) return;
        PackageManager pm = getPackageManager();
        ActivityInfo nav = resolve(navApp);
        navName.setText(nav != null ? nav.loadLabel(pm) : getString(R.string.hold_to_choose));
        if (nav != null) navIcon.setImageDrawable(nav.loadIcon(pm));
        else navIcon.setImageResource(R.drawable.ic_nav);
        navIcon.setImageTintList(nav != null ? null : inkTint());
        showSong();
        showTurn();
    }

    private void refreshPlayState() {
        if (playPause == null) return;
        playPause.setImageResource(isPlaying() ? R.drawable.ic_pause : R.drawable.ic_play);
    }

    private boolean isPlaying() {
        PlaybackState state = controller == null ? null : controller.getPlaybackState();
        if (state != null) return state.getState() == PlaybackState.STATE_PLAYING;
        AudioManager audio = getSystemService(AudioManager.class);
        return audio != null && audio.isMusicActive();
    }

    // ---- The song playing, and the next turn (both need Notification access) ----

    private boolean hasNotificationAccess() {
        ComponentName me = new ComponentName(this, MediaListener.class);
        if (Build.VERSION.SDK_INT >= 27) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            return nm != null && nm.isNotificationListenerAccessGranted(me);
        }
        String enabled = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return enabled != null && enabled.contains(me.flattenToString());
    }

    private void openNotificationAccess() {
        startOrToast(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private java.util.Set<String> navPackages() {
        java.util.Set<String> packages = new java.util.HashSet<>(Shortcuts.NAV_PACKAGES);
        ComponentName cn = navApp == null || navApp.isEmpty() ? null : ComponentName.unflattenFromString(navApp);
        if (cn != null) packages.add(cn.getPackageName());
        return packages;
    }

    private void startMedia() {
        if (laidW == 0 || !resumed) return;
        MediaListener.setNavPackages(navPackages());
        MediaListener.onTurnChanged = this::showTurn;
        showTurn();
        if (mediaListening) return;
        if (!hasNotificationAccess()) {
            showSong();
            return;
        }
        ComponentName me = new ComponentName(this, MediaListener.class);
        MediaSessionManager sessions = getSystemService(MediaSessionManager.class);
        try {
            sessions.addOnActiveSessionsChangedListener(sessionsChanged, me, handler);
            mediaListening = true;
            pickController(sessions.getActiveSessions(me));
        } catch (SecurityException e) {
            showSong();
        }
    }

    private void stopMedia() {
        MediaListener.onTurnChanged = null;
        if (mediaListening) {
            getSystemService(MediaSessionManager.class).removeOnActiveSessionsChangedListener(sessionsChanged);
            mediaListening = false;
        }
        setController(null);
    }

    /** The session that is playing, else the most recent one. */
    private void pickController(List<MediaController> list) {
        MediaController best = null;
        if (list != null) {
            for (MediaController c : list) {
                PlaybackState state = c.getPlaybackState();
                if (state != null && state.getState() == PlaybackState.STATE_PLAYING) {
                    best = c;
                    break;
                }
                if (best == null) best = c;
            }
        }
        setController(best);
        showSong();
    }

    private void setController(MediaController next) {
        if (controller != null && next != null && controller.getSessionToken().equals(next.getSessionToken())) return;
        if (controller != null) controller.unregisterCallback(mediaCallback);
        controller = next;
        if (controller != null) controller.registerCallback(mediaCallback, handler);
    }

    private void showSong() {
        if (musicName == null) return;
        PackageManager pm = getPackageManager();
        MediaMetadata md = controller == null ? null : controller.getMetadata();
        CharSequence title = md == null ? null : md.getText(MediaMetadata.METADATA_KEY_TITLE);
        if (title != null && title.length() > 0) {
            musicName.setText(title);
            CharSequence artist = md.getText(MediaMetadata.METADATA_KEY_ARTIST);
            if (TextUtils.isEmpty(artist)) artist = md.getText(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
            if (TextUtils.isEmpty(artist)) artist = md.getText(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
            musicSub.setText(TextUtils.isEmpty(artist) ? appLabel(controller.getPackageName()) : artist);
            musicSub.setTextColor(look.ink(0x99));
            Bitmap cover = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (cover == null) cover = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
            if (cover == null) cover = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
            if (cover != null) {
                musicArt.setImageBitmap(cover);
                musicArt.setVisibility(View.VISIBLE);
                musicIcon.setVisibility(View.GONE);
            } else {
                showAppCover(appIcon(controller.getPackageName()));
            }
        } else {
            ActivityInfo music = resolve(musicApp);
            musicName.setText(music != null ? music.loadLabel(pm) : getString(R.string.hold_to_choose));
            showAppCover(music != null ? music.loadIcon(pm) : null);
            boolean access = hasNotificationAccess();
            musicSub.setText(access ? R.string.song_none : R.string.song_allow);
            musicSub.setTextColor(access ? look.ink(0x80) : look.accent());
        }
        refreshPlayState();
        updateProgress();
        handler.removeCallbacks(progressTick);
        if (resumed && isPlaying()) handler.postDelayed(progressTick, 1000);
    }

    private void showAppCover(Drawable icon) {
        musicArt.setImageDrawable(null);
        musicArt.setVisibility(View.GONE);
        musicIcon.setVisibility(View.VISIBLE);
        if (icon != null) musicIcon.setImageDrawable(icon);
        else musicIcon.setImageResource(R.drawable.ic_music);
    }

    private void updateProgress() {
        if (songProgress == null) return;
        PlaybackState state = controller == null ? null : controller.getPlaybackState();
        MediaMetadata md = controller == null ? null : controller.getMetadata();
        long duration = md == null ? 0 : md.getLong(MediaMetadata.METADATA_KEY_DURATION);
        if (state == null || duration <= 0) {
            songProgress.setFraction(-1f);
            return;
        }
        long position = state.getPosition();
        if (state.getState() == PlaybackState.STATE_PLAYING) {
            position += (long) ((SystemClock.elapsedRealtime() - state.getLastPositionUpdateTime())
                    * state.getPlaybackSpeed());
        }
        songProgress.setFraction(Math.max(0L, position) / (float) duration);
    }

    private void showTurn() {
        if (turnBox == null) return;
        MediaListener.Turn turn = MediaListener.turn;
        if (navIdle != null) navIdle.setVisibility(turn == null ? View.VISIBLE : View.GONE);
        if (turn == null) {
            turnBox.setVisibility(View.GONE);
            if (navHint == null) return;
            boolean access = hasNotificationAccess();
            navHint.setText(access ? R.string.tap_to_navigate : R.string.turns_allow);
            navHint.setTextColor(access ? look.ink(0x80) : look.accent());
            return;
        }
        turnBox.setVisibility(View.VISIBLE);
        turnTitle.setText(turn.title);
        turnText.setText(turn.text);
        turnText.setVisibility(TextUtils.isEmpty(turn.text) ? View.GONE : View.VISIBLE);
        Drawable arrow = null;
        try {
            if (turn.icon != null) arrow = turn.icon.loadDrawable(this);
        } catch (RuntimeException e) {
            // The app's arrow could not be read; the words are enough.
        }
        turnIcon.setImageDrawable(arrow);
        turnIcon.setVisibility(arrow == null ? View.GONE : View.VISIBLE);
        if (navHint == null) return;
        navHint.setText(TextUtils.isEmpty(turn.sub) ? getString(R.string.navigating) : turn.sub);
        navHint.setTextColor(look.ink(0xE6));
    }

    private CharSequence appLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationInfo(pkg, 0).loadLabel(pm);
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    private Drawable appIcon(String pkg) {
        try {
            return getPackageManager().getApplicationIcon(pkg);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    private ActivityInfo resolve(String flat) {
        ComponentName cn = flat == null || flat.isEmpty() ? null : ComponentName.unflattenFromString(flat);
        if (cn == null) return null;
        try {
            ActivityInfo info = getPackageManager().getActivityInfo(cn, 0);
            return info.enabled && info.applicationInfo.enabled && info.exported ? info : null;
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    private View action(String text, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(new GlassDrawable(px(24), stroke(), 0, new Look(false))); // dialogs stay dark
        row.setPadding(px(26), 0, px(26), 0);
        row.setStateListAnimator(pressScale());
        row.setClickable(true);
        row.setOnClickListener(click);
        TextView label = new TextView(this);
        label.setText(text);
        style(label, 24, font, Color.WHITE);
        label.setMaxLines(1);
        label.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(label);
        return row;
    }

    private LinearLayout.LayoutParams actionParams(int topMargin) {
        // 76 units is about 13 mm on a 7" screen: easy to hit without looking long.
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(76));
        lp.topMargin = topMargin;
        return lp;
    }

    private void style(TextView view, float size, Typeface face, int color) {
        view.setTypeface(face);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * u);
        view.setTextColor(color);
    }

    private StateListAnimator pressScale() {
        if (reducedMotion) return null; // the pane still brightens under the finger
        StateListAnimator animator = new StateListAnimator();
        animator.addState(new int[] {android.R.attr.state_pressed}, scaleTo(0.95f));
        animator.addState(new int[0], scaleTo(1f));
        return animator;
    }

    private static ObjectAnimator scaleTo(float scale) {
        ObjectAnimator a = ObjectAnimator.ofPropertyValuesHolder((Object) null,
                PropertyValuesHolder.ofFloat(View.SCALE_X, scale), PropertyValuesHolder.ofFloat(View.SCALE_Y, scale));
        a.setDuration(90);
        return a;
    }

    /** A finger-sized button: 48 dp, as Android advises, kept within 56 to 76 units of the screen. */
    private int touchTarget() {
        int dp48 = Math.round(48 * getResources().getDisplayMetrics().density);
        return Math.max(px(56), Math.min(px(76), dp48));
    }

    private ColorStateList inkTint() {
        return ColorStateList.valueOf(look.ink(0xFF));
    }

    private ImageView dockButton(Drawable icon, boolean tint, CharSequence label, View.OnClickListener click) {
        int size = touchTarget();
        ImageView button = new ImageView(this);
        button.setImageDrawable(icon);
        if (tint) button.setImageTintList(inkTint());
        button.setContentDescription(label);
        button.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int in = tint ? size / 4 : size / 7;
        button.setPadding(in, in, in, in);
        button.setBackground(GlassDrawable.pressOnly(size / 2f, look));
        button.setStateListAnimator(pressScale());
        button.setOnClickListener(click);
        button.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        return button;
    }

    // ---- Day and night ----

    private Look currentLook() {
        Calendar now = Calendar.getInstance();
        return new Look(Look.isDay(lookMode, now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)));
    }

    /** In Auto, looks again when the look is next due to change, and every 15 minutes in case the clock moved. */
    private void scheduleLookCheck() {
        handler.removeCallbacks(lookTick);
        if (lookMode != Look.AUTO || !resumed) return;
        Calendar now = Calendar.getInstance();
        int minute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
        long due = Look.minutesToChange(minute) * 60_000L
                - now.get(Calendar.SECOND) * 1000L - now.get(Calendar.MILLISECOND) + 1000L;
        handler.postDelayed(lookTick, Math.min(due, LOOK_CHECK_MS));
    }

    /** Auto, Day or Night, named in a short message. */
    private void setLook(int mode) {
        lookMode = mode;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt(KEY_LOOK, lookMode).apply();
        Toast.makeText(this, lookMode == Look.DAY ? R.string.look_day : lookMode == Look.NIGHT ? R.string.look_night
                : R.string.look_auto, Toast.LENGTH_SHORT).show();
        render();
    }

    // ---- Speed from the GPS ----

    private boolean hasLocation() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean gpsOn() {
        try {
            return locations != null && locations.isProviderEnabled(LocationManager.GPS_PROVIDER);
        } catch (IllegalArgumentException | SecurityException e) {
            return false;
        }
    }

    private void startSpeed() {
        if (laidW == 0 || listening || !resumed) return;
        if (!hasLocation()) {
            setGauge(-1f);
            return;
        }
        if (!gpsOn()) {
            setGauge(-1f);
            return;
        }
        try {
            locations.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, speedListener,
                    Looper.getMainLooper());
            listening = true;
            fixCount = 0;
            Log.i(TileCache.TAG, "GPS updates started, providers on: " + locations.getProviders(true));
            lastFix = 0;
            setGauge(-1f);
            handler.postDelayed(staleCheck, 1000);
        } catch (SecurityException | IllegalArgumentException e) {
            Log.w(TileCache.TAG, "GPS updates refused: " + e);
            return;
        }
        try {
            // How many satellites the GPS sees: shown while it waits for a fix, and in Map info.
            locations.registerGnssStatusCallback(gnssCallback, handler);
        } catch (SecurityException | IllegalArgumentException e) {
            satellitesUsed = -1;
        }
    }

    private void stopSpeed() {
        if (!listening) return;
        listening = false;
        locations.removeUpdates(speedListener);
        locations.unregisterGnssStatusCallback(gnssCallback);
    }

    private boolean fixStale() {
        return lastFix == 0 || SystemClock.elapsedRealtime() - lastFix > FIX_STALE_MS;
    }

    /** The GPS speed on the status pill; -1 when it isn't known. */
    private void setGauge(float kmh) {
        if (mapSpeed != null) {
            mapSpeed.setText(kmh < 0 ? "– " + getString(R.string.kmh)
                    : getString(R.string.speed_kmh, Math.round(kmh)));
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != REQUEST_LOCATION) return;
        locationBlocked = !hasLocation()
                && !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION);
        startSpeed();
        readLastPlace();
        showWeather();
        showPrayers();
    }

    // ---- Where the car is: for the prayer times and the weather ----

    private void loadPlace() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        double[] at = decodePlace(prefs.getString(KEY_PLACE, null));
        if (at != null) {
            placeLat = at[0];
            placeLon = at[1];
            hasPlace = true;
            placeName = prefs.getString(KEY_PLACE_NAME, null);
        }
        double[] fetchedAt = decodePlace(prefs.getString(KEY_WEATHER_PLACE, null));
        String json = prefs.getString(KEY_WEATHER, null);
        if (json != null && fetchedAt != null) {
            try {
                weather = Weather.parse(json, prefs.getLong(KEY_WEATHER_AT, 0));
                weatherLat = fetchedAt[0];
                weatherLon = fetchedAt[1];
            } catch (JSONException e) {
                weather = null;
            }
        }
    }

    private static double[] decodePlace(String text) {
        if (text == null) return null;
        String[] parts = text.split(",");
        try {
            return parts.length == 2 ? new double[] {Double.parseDouble(parts[0]), Double.parseDouble(parts[1])} : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String encodePlace(double lat, double lon) {
        return String.format(Locale.US, "%.4f,%.4f", lat, lon);
    }

    /** Where the phone's location services last saw the car, from any of them, when there is no fix yet. */
    @SuppressLint("MissingPermission") // hasLocation() is checked first, and a refusal is caught
    private void readLastPlace() {
        if (!hasLocation() || locations == null) return;
        Location best = null;
        try {
            for (String provider : locations.getProviders(true)) {
                Location l = locations.getLastKnownLocation(provider);
                if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
            }
        } catch (SecurityException | IllegalArgumentException e) {
            return;
        }
        if (best != null) onPlace(best);
    }

    private void onPlace(Location l) {
        if (hasPlace && distance(placeLat, placeLon, l.getLatitude(), l.getLongitude()) < PLACE_MOVE_M) return;
        boolean first = !hasPlace;
        placeLat = l.getLatitude();
        placeLon = l.getLongitude();
        hasPlace = true;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_PLACE, encodePlace(placeLat, placeLon)).apply();
        lookUpPlaceName();
        showPrayers();
        if (first) showWeather();
        if (resumed && weatherDue()) fetchWeather();
    }

    /**
     * The town and state where the car is, from the head unit's own geocoder, off the main thread. Many head
     * units have none, or it needs the internet: then the clock card shows no place rather than a guess.
     */
    @SuppressWarnings("deprecation") // the listener form needs Android 13; this one runs on Android 8 too
    private void lookUpPlaceName() {
        if (placeNameLoading || !hasPlace || !Geocoder.isPresent()) return;
        placeNameLoading = true;
        double lat = placeLat, lon = placeLon;
        Geocoder geocoder = new Geocoder(this, Locale.getDefault());
        new Thread(() -> {
            String name = null;
            try {
                List<Address> found = geocoder.getFromLocation(lat, lon, 1);
                if (found != null && !found.isEmpty()) name = placeName(found.get(0));
            } catch (java.io.IOException | RuntimeException e) {
                // No geocoder service or no network: keep the last name, if any.
            }
            String result = name;
            runOnUiThread(() -> {
                placeNameLoading = false;
                if (result == null) return;
                placeName = result;
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_PLACE_NAME, result).apply();
                if (!isFinishing()) showPlaceName();
            });
        }, "agcar-place").start();
    }

    /** "Kuala Nerang, Kedah": the locality, else the district, then the state. */
    private static String placeName(Address a) {
        String town = a.getLocality() != null ? a.getLocality()
                : a.getSubAdminArea() != null ? a.getSubAdminArea() : a.getSubLocality();
        String state = a.getAdminArea();
        if (town == null) return state;
        return state == null || state.equals(town) ? town : town + ", " + state;
    }

    private static float distance(double lat1, double lon1, double lat2, double lon2) {
        float[] out = new float[1];
        Location.distanceBetween(lat1, lon1, lat2, lon2, out);
        return out[0];
    }

    // ---- Weather ----

    private boolean weatherDue() {
        if (!hasPlace) return false;
        return weather == null || System.currentTimeMillis() - weather.fetched > WEATHER_EVERY_MS
                || distance(weatherLat, weatherLon, placeLat, placeLon) > WEATHER_MOVE_M;
    }

    private void fetchWeather() {
        if (weatherLoading || !hasPlace) return;
        weatherLoading = true;
        weatherTried = System.currentTimeMillis();
        showWeather();
        double lat = placeLat, lon = placeLon;
        new Thread(() -> {
            String json;
            Weather got;
            try {
                json = Weather.fetch(lat, lon);
                got = Weather.parse(json, System.currentTimeMillis());
            } catch (java.io.IOException | JSONException | RuntimeException e) {
                json = null;
                got = null;
            }
            String raw = json;
            Weather result = got;
            runOnUiThread(() -> {
                weatherLoading = false;
                if (result != null) {
                    weather = result;
                    weatherLat = lat;
                    weatherLon = lon;
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_WEATHER, raw)
                            .putLong(KEY_WEATHER_AT, result.fetched)
                            .putString(KEY_WEATHER_PLACE, encodePlace(lat, lon)).apply();
                }
                if (!isFinishing()) showWeather();
            });
        }, "agcar-weather").start();
    }

    private void showWeather() {
        if (weatherText == null) return;
        Weather w = weather;
        if (w == null) {
            weatherIcon.setImageResource(R.drawable.ic_w_cloud);
            weatherTemp.setVisibility(View.GONE);
            weatherDivider.setVisibility(View.GONE);
            weatherRange.setVisibility(View.GONE);
            weatherText.setText(!hasPlace ? (hasLocation() ? R.string.weather_waiting : R.string.weather_allow)
                    : weatherLoading ? R.string.weather_loading : R.string.weather_offline);
            return;
        }
        weatherIcon.setImageResource(weatherIcon(w));
        weatherTemp.setVisibility(View.VISIBLE);
        weatherTemp.setText(getString(R.string.weather_degrees, Math.round(w.temperature)));
        weatherDivider.setVisibility(View.VISIBLE);
        weatherRange.setVisibility(View.VISIBLE);
        weatherHigh.setText(getString(R.string.weather_high, Math.round(w.high)));
        weatherLow.setText(getString(R.string.weather_low, Math.round(w.low)));
        // The chance of rain, when it is likely and not raining yet.
        String line = getString(weatherName(w.kind));
        if (w.rainChance >= 50 && w.kind != Weather.RAIN && w.kind != Weather.STORM) {
            line += " · " + getString(R.string.weather_rain_chance, w.rainChance);
        }
        long hours = (System.currentTimeMillis() - w.fetched) / 3_600_000L;
        if (hours >= 2) line += " · " + getString(R.string.weather_age, (int) hours);
        weatherText.setText(line);
    }

    private static int weatherIcon(Weather w) {
        switch (w.kind) {
            case Weather.CLEAR: return w.day ? R.drawable.ic_sun : R.drawable.ic_moon;
            case Weather.PARTLY: return w.day ? R.drawable.ic_w_partly : R.drawable.ic_w_cloud;
            case Weather.FOG: return R.drawable.ic_w_fog;
            case Weather.RAIN: return R.drawable.ic_w_rain;
            case Weather.SNOW: return R.drawable.ic_w_snow;
            case Weather.STORM: return R.drawable.ic_w_storm;
            default: return R.drawable.ic_w_cloud;
        }
    }

    private static int weatherName(int kind) {
        switch (kind) {
            case Weather.CLEAR: return R.string.weather_clear;
            case Weather.PARTLY: return R.string.weather_partly;
            case Weather.FOG: return R.string.weather_fog;
            case Weather.RAIN: return R.string.weather_rain;
            case Weather.SNOW: return R.string.weather_snow;
            case Weather.STORM: return R.string.weather_storm;
            default: return R.string.weather_cloudy;
        }
    }

    // ---- Prayer times ----

    private int[] prayerTimesToday() {
        Calendar now = Calendar.getInstance();
        double zone = now.getTimeZone().getOffset(now.getTimeInMillis()) / 3_600_000.0;
        return PrayerTimes.forDay(now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1, now.get(Calendar.DAY_OF_MONTH),
                placeLat, placeLon, zone, prayerRules());
    }

    private PrayerTimes.Rules prayerRules() {
        return PrayerTimes.Rules.of(TimeZone.getDefault().getID(), placeLat, placeLon);
    }

    private static int minuteNow() {
        Calendar now = Calendar.getInstance();
        return now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
    }

    /** Minutes after midnight as the top clock shows time: 24-hour or 12-hour, by the head unit's setting. */
    private String clock(int minutes) {
        if (minutes == PrayerTimes.NONE) return "–";
        int h = minutes / 60;
        if (!DateFormat.is24HourFormat(this)) h = h % 12 == 0 ? 12 : h % 12;
        return String.format(Locale.getDefault(), "%d:%02d", h, minutes % 60);
    }

    /** The five prayers on the strip, the next one lit. Made again each minute: ten small words. */
    private void showPrayers() {
        if (prayerRow == null) return;
        prayerRow.removeAllViews();
        if (!hasPlace) {
            TextView hint = new TextView(this);
            hint.setText(hasLocation() ? R.string.prayer_waiting : R.string.prayer_allow);
            style(hint, 17, font, look.ink(0x99));
            hint.setGravity(Gravity.CENTER);
            prayerRow.addView(hint, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            return;
        }
        int[] m = prayerTimesToday();
        int next = PrayerTimes.next(m, minuteNow());
        // The next prayer in gold, the others in the glass's own ink, a hairline between them.
        int gold = PRAYER_GOLD;
        for (int p : PrayerTimes.PRAYERS) {
            if (prayerRow.getChildCount() > 0) prayerRow.addView(divider(true));
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            TextView name = new TextView(this);
            name.setText(PRAYER_NAMES[p]);
            style(name, 17, font, p == next ? gold : look.ink(0xB3));
            name.setGravity(Gravity.CENTER);
            name.setLetterSpacing(0.06f);
            name.setIncludeFontPadding(false);
            cell.addView(name);
            TextView time = new TextView(this);
            time.setText(clock(m[p]));
            style(time, 23, p == next ? fontBold : font, p == next ? gold : look.ink(0xFF));
            time.setGravity(Gravity.CENTER);
            time.setIncludeFontPadding(false);
            cell.addView(time);
            prayerRow.addView(cell, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }
    }

    /** The whole day, Imsak to Isyak, and how the times were worked out. */
    private void showPrayerDay() {
        LinearLayout panel = openDialog(getString(R.string.prayer_times), px(560), ViewGroup.LayoutParams.WRAP_CONTENT);
        int[] m = prayerTimesToday();
        int next = PrayerTimes.next(m, minuteNow());
        for (int t = PrayerTimes.IMSAK; t <= PrayerTimes.ISHA; t++) {
            int colour = t == next ? PRAYER_GOLD : t == PrayerTimes.IMSAK || t == PrayerTimes.SUNRISE ? 0x99FFFFFF : Color.WHITE;
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView name = new TextView(this);
            name.setText(PRAYER_NAMES[t]);
            style(name, 24, font, colour);
            row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView time = new TextView(this);
            time.setText(clock(m[t]));
            style(time, 24, font, colour);
            row.addView(time);
            panel.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(44)));
        }
        PrayerTimes.Rules rules = prayerRules();
        TextView note = new TextView(this);
        note.setText(rules == PrayerTimes.Rules.JAKIM ? R.string.prayer_rules_jakim
                : rules == PrayerTimes.Rules.SOUTHEAST_ASIA ? R.string.prayer_rules_sea : R.string.prayer_rules_mwl);
        style(note, 16, font, 0x99FFFFFF);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = px(14);
        panel.addView(note, nlp);
        panel.addView(action(getString(R.string.cancel), v -> dismissDialog()), actionParams(px(16)));
    }

    // ---- The live map ----

    private LiveMap newLiveMap(LiveMap old) {
        LiveMap map = new LiveMap(this, tileCache, u, !mapDay, reducedMotion);
        map.takeOver(old);
        if (old == null && lastLocation != null) map.onFix(lastLocation);
        if (old == null && hasPlace) map.showPlace(placeLat, placeLon);
        map.setStale(!listening || fixStale());
        map.setHeadingUp(mapHeadingUp);
        map.setListener(following -> {
            if (recenterButton != null) recenterButton.setVisibility(following ? View.GONE : View.VISIBLE);
        });
        map.setOnLongClickListener(v -> {
            showMapMenu();
            return true;
        });
        liveMap = map;
        return map;
    }

    /** Glass that stays readable over the map: pale by day, dark by night. */
    private GlassDrawable mapGlass(float radius) {
        return new GlassDrawable(radius, stroke(), look.day ? 0 : 0xC0121827, look).shadow(px(8), px(3));
    }

    private ImageView mapButton(int icon, int label, View.OnClickListener click) {
        ImageView b = dockButton(getDrawable(icon), true, getString(label), click);
        b.setBackground(mapGlass(touchTarget() / 2f));
        return b;
    }

    /** Bluetooth or Wi-Fi on the status pill; a tap opens its settings. */
    private ImageView statusIcon(String settings) {
        ImageView icon = new ImageView(this);
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        icon.setPadding(px(9), px(12), px(9), px(12));
        icon.setImageTintList(inkTint());
        icon.setBackground(GlassDrawable.pressOnly(px(18), look));
        icon.setOnClickListener(v -> startOrToast(new Intent(settings).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        icon.setLayoutParams(new LinearLayout.LayoutParams(px(48), px(54)));
        return icon;
    }

    /** Listens for Bluetooth and the network only while the dashboard is in front, as with the GPS. */
    private void startStatusIcons() {
        if (statusListening) return;
        statusListening = true;
        registerReceiver(bluetoothChanged, new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED));
        voltLive = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_VOLT_LIVE, false);
        voltFirst = 0;
        onVoltage(registerReceiver(batteryChanged, new IntentFilter(Intent.ACTION_BATTERY_CHANGED)));
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        try {
            if (cm != null) cm.registerDefaultNetworkCallback(networkChanged, handler);
        } catch (RuntimeException e) {
            // Too many callbacks or no permission on an odd firmware: the icon shows what it read on resume.
        }
        showStatusIcons();
    }

    private void stopStatusIcons() {
        if (!statusListening) return;
        statusListening = false;
        unregisterReceiver(bluetoothChanged);
        unregisterReceiver(batteryChanged);
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        try {
            if (cm != null) cm.unregisterNetworkCallback(networkChanged);
        } catch (RuntimeException e) {
            // It was never registered.
        }
    }

    /** Bluetooth: on, off, or hidden on a head unit without it. Wi-Fi: connected or not, hidden without Wi-Fi. */
    private void showStatusIcons() {
        if (btIcon == null) return;
        BluetoothManager bm = getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = bm == null ? null : bm.getAdapter();
        boolean btOn;
        try {
            btOn = adapter != null && adapter.isEnabled();
        } catch (SecurityException e) {
            btOn = false;
        }
        btIcon.setVisibility(adapter == null ? View.GONE : View.VISIBLE);
        btIcon.setImageResource(btOn ? R.drawable.ic_bluetooth : R.drawable.ic_bluetooth_off);
        btIcon.setImageAlpha(btOn ? 255 : 0x73);
        btIcon.setContentDescription(getString(btOn ? R.string.bluetooth_on : R.string.bluetooth_off));

        boolean hasWifi = getPackageManager().hasSystemFeature(PackageManager.FEATURE_WIFI);
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        boolean wifiOn = false;
        try {
            NetworkCapabilities caps = cm == null ? null : cm.getNetworkCapabilities(cm.getActiveNetwork());
            wifiOn = caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        } catch (SecurityException e) {
            wifiOn = false;
        }
        wifiIcon.setVisibility(hasWifi ? View.VISIBLE : View.GONE);
        wifiIcon.setImageResource(wifiOn ? R.drawable.ic_wifi : R.drawable.ic_wifi_off);
        wifiIcon.setImageAlpha(wifiOn ? 255 : 0x73);
        wifiIcon.setContentDescription(getString(wifiOn ? R.string.wifi_on : R.string.wifi_off));
    }

    /** The battery icon and "13.8V", hidden until the voltage is known to be real. */
    private View voltPane() {
        LinearLayout box = new LinearLayout(this);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(px(8), 0, px(4), 0);
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_car_battery);
        icon.setImageTintList(inkTint());
        box.addView(icon, new LinearLayout.LayoutParams(px(30), px(30)));
        voltText = statusText(22);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.setMarginStart(px(8));
        box.addView(voltText, tlp);
        voltBox = box;
        showVoltage();
        return box;
    }

    /** Millivolts from the battery report; some firmwares give volts or microvolts instead. */
    private void onVoltage(Intent battery) {
        if (battery == null) return;
        int v = battery.getIntExtra(android.os.BatteryManager.EXTRA_VOLTAGE, 0);
        if (v > 0 && v < 100) v *= 1000;
        else if (v > 100_000) v /= 1000;
        voltNow = v >= 9000 && v <= 16000 ? v : 0;
        if (voltNow == 0) {
            voltFirst = 0;
        } else if (voltFirst == 0) {
            voltFirst = voltNow;
        } else if (!voltLive && Math.abs(voltNow - voltFirst) >= 50) {
            voltLive = true;
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_VOLT_LIVE, true).apply();
        }
        showVoltage();
    }

    private void showVoltage() {
        if (voltBox == null) return;
        boolean show = voltLive && voltNow > 0;
        voltBox.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            String volts = String.format(MALAY, "%.1fV", voltNow / 1000f);
            voltText.setText(volts);
            voltBox.setContentDescription(getString(R.string.battery_voltage, volts));
        }
    }

    /** Words on the status pill: the map's state, and the GPS speed. */
    private TextView statusText(float size) {
        TextView text = new TextView(this);
        style(text, size, font, look.ink(0xFF));
        text.setMaxLines(1);
        text.setEllipsize(TextUtils.TruncateAt.END);
        return text;
    }

    /** OpenStreetMap's credit, which its tiles must carry, on the map and never under anything. */
    private TextView attribution() {
        TextView t = new TextView(this);
        t.setText(credit());
        style(t, 12, font, look.day ? 0xFF333333 : 0xFFDDDDDD);
        GradientDrawable back = new GradientDrawable();
        back.setColor(look.day ? 0xB3FFFFFF : 0xB3000000);
        back.setCornerRadius(px(6));
        t.setBackground(back);
        t.setPadding(px(6), px(1), px(6), px(2));
        t.setMaxLines(1);
        return t;
    }

    private int headingIcon() {
        return mapHeadingUp ? R.drawable.ic_heading_up : R.drawable.ic_north_up;
    }

    private int headingLabel() {
        return mapHeadingUp ? R.string.map_heading_up : R.string.map_north_up;
    }

    private void recenterMap() {
        if (liveMap != null) liveMap.recenter();
    }

    /**
     * Why the map shows no live car, or no roads, if it doesn't: no permission, location off, no fix yet, the
     * clock wrong, or the tiles failing and why. "Saved map" only while saved tiles are really on screen.
     */
    private void updateMapStatus() {
        if (mapStatus == null) return;
        String text = null;
        boolean noRoads = liveMap != null && liveMap.showing() && liveMap.tilesShown() == 0f;
        int failure = tileCache.failure();
        if (!hasLocation()) {
            text = getString(R.string.map_allow);
        } else if (!gpsOn()) {
            text = getString(R.string.map_gps_off);
        } else if (fixStale()) {
            text = satellitesUsed >= 0 ? getString(R.string.map_waiting_sats, satellitesUsed, satellitesSeen)
                    : getString(R.string.map_waiting);
        } else if (clockWrong && (noRoads || failure == TileCache.TLS)) {
            text = getString(R.string.map_clock);
        } else if (noRoads && failure != TileCache.OK) {
            text = getString(failure == TileCache.NETWORK ? R.string.map_fail_network
                    : failure == TileCache.TLS ? R.string.map_fail_tls
                    : failure == TileCache.REFUSED ? R.string.map_fail_refused : R.string.map_fail_other);
        } else if (noRoads) {
            text = getString(R.string.map_loading);
        } else if (tileCache.offline()) {
            text = getString(R.string.map_offline);
        }
        mapStatus.setText(text);
        mapStatus.setVisibility(text == null ? View.GONE : View.VISIBLE);
        if (mapCredit != null) {
            String credit = credit();
            if (!credit.contentEquals(mapCredit.getText())) mapCredit.setText(credit);
        }
    }

    /** The tiles' credit, which they must carry, and this build's mark. */
    private String credit() {
        return tileCache.attribution() + " · " + BUILD_MARK;
    }

    /** The status pill: a failed map is tried again (or the clock opened), else location is asked for. */
    private void onStatusTap() {
        if (hasLocation() && gpsOn() && clockWrong) {
            startOrToast(new Intent(Settings.ACTION_DATE_SETTINGS));
        } else if (hasLocation() && gpsOn() && tileCache.failure() != TileCache.OK) {
            Log.i(TileCache.TAG, "map retried by tap");
            tileCache.retryNow();
            if (liveMap != null) liveMap.invalidate();
        } else {
            askLocation();
        }
        updateMapStatus();
    }

    /**
     * Each fix's provider, accuracy, age and speed in the log: the first five, then one every 30, so the map can be
     * checked against the real GPS from logcat. Also compares the head unit's clock with the GPS's time.
     */
    private void logFix(Location l) {
        long skew = System.currentTimeMillis() - l.getTime();
        boolean wrong = LocationManager.GPS_PROVIDER.equals(l.getProvider()) && Math.abs(skew) > CLOCK_WRONG_MS;
        if (wrong != clockWrong) {
            clockWrong = wrong;
            Log.w(TileCache.TAG, "head unit clock " + (wrong ? "is " + skew / 1000 + " s off GPS time" : "agrees with GPS time"));
        }
        if (fixCount++ < 5 || fixCount % 30 == 0) {
            Log.i(TileCache.TAG, String.format(Locale.US, "fix #%d %s %.5f,%.5f ±%.0f m, %.0f km/h, %.0f°, clock %+d s, "
                            + "map following %s, tiles %.0f%% %s",
                    fixCount, l.getProvider(), l.getLatitude(), l.getLongitude(), l.getAccuracy(),
                    l.hasSpeed() ? l.getSpeed() * 3.6f : 0f, l.getBearing(), skew / 1000,
                    liveMap != null && liveMap.following(), liveMap == null ? 0f : liveMap.tilesShown() * 100,
                    tileCache.failure() == TileCache.OK ? "ok" : tileCache.lastError()));
        }
    }

    private void showMapMenu() {
        LinearLayout panel = openDialog(getString(R.string.map_menu), px(520), ViewGroup.LayoutParams.WRAP_CONTENT);
        panel.addView(action(getString(R.string.choose_nav),
                v -> showPicker(getString(R.string.choose_nav), cn -> setCardApp(KEY_NAV, cn))), actionParams(0));
        panel.addView(action(getString(R.string.map_info), v -> showMapInfo()), actionParams(px(12)));
        panel.addView(action(getString(R.string.cancel), v -> dismissDialog()), actionParams(px(12)));
    }

    /** What the head unit offers the map, read off the screen: there may be no USB debugging to ask it. */
    private void showMapInfo() {
        LinearLayout panel = openDialog(getString(R.string.map_info), px(940), ViewGroup.LayoutParams.WRAP_CONTENT);
        List<String> lines = new ArrayList<>();
        lines.add(getString(R.string.info_android, Build.VERSION.RELEASE, Build.VERSION.SDK_INT, Build.MANUFACTURER,
                Build.MODEL));
        lines.add(getString(hasLocation() ? R.string.info_location_yes : R.string.info_location_no));
        StringBuilder providers = new StringBuilder();
        if (locations != null) {
            for (String name : locations.getAllProviders()) {
                boolean on;
                try {
                    on = locations.isProviderEnabled(name);
                } catch (RuntimeException e) {
                    on = false;
                }
                if (providers.length() > 0) providers.append(", ");
                providers.append(name).append(on ? " (on)" : " (off)");
            }
        }
        lines.add(getString(R.string.info_providers, providers.length() == 0 ? "none" : providers.toString()));
        lines.add(satellitesUsed >= 0 ? getString(R.string.info_satellites, satellitesUsed, satellitesSeen)
                : getString(R.string.info_no_satellites));
        Location l = lastLocation;
        if (l != null) {
            lines.add(getString(R.string.info_fix, l.getProvider(),
                    (int) ((SystemClock.elapsedRealtime() - lastFix) / 1000), Math.round(l.getAccuracy()),
                    Math.round(l.hasSpeed() ? l.getSpeed() * 3.6f : 0f), Math.round(l.getBearing())));
        } else {
            lines.add(getString(R.string.info_no_fix));
        }
        lines.add(getString(R.string.info_tiles, getString(tileCache.offline() ? R.string.info_offline
                : R.string.info_online), tileCache.stats()));
        if (clockWrong) lines.add(getString(R.string.info_clock));
        lines.add(BUILD_MARK + " · " + getString(R.string.info_build, versionName()));
        TextView body = new TextView(this);
        body.setText(TextUtils.join("\n", lines));
        body.setLineSpacing(px(6), 1f);
        style(body, 18, font, 0xDDFFFFFF);
        panel.addView(body);
        panel.addView(action(getString(R.string.cancel), v -> dismissDialog()), actionParams(px(16)));
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "?"; // names the app in the map's requests, and in Map info
        }
    }

    // ---- Actions ----

    private void onTile(int slot) {
        if (tileReady[slot]) launch(ComponentName.unflattenFromString(slots[slot]));
        else if (slot < Shortcuts.SUGGESTED) openSuggested(slot);
        else pickForSlot(slot);
    }

    /**
     * Bluetooth: the head unit's own screen if one turns up, else Android's Bluetooth settings. Maps, Waze or
     * Spotify: opened, and kept in the slot, once installed; until then its page in the app store, if there is one.
     */
    private void openSuggested(int slot) {
        if (slot == Shortcuts.BLUETOOTH_SLOT) {
            String bluetooth = findSystemApp(Shortcuts::bluetoothMatch);
            if (bluetooth != null) {
                slots[slot] = bluetooth;
                saveSlots();
                launch(ComponentName.unflattenFromString(bluetooth));
            } else {
                startOrToast(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            }
            return;
        }
        String pkg = Shortcuts.DOCK_PACKAGES.get(slot);
        String installed = launchComponent(pkg);
        if (!installed.isEmpty()) {
            slots[slot] = installed;
            saveSlots();
            launch(ComponentName.unflattenFromString(installed));
            return;
        }
        Intent store = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=" + pkg))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (store.resolveActivity(getPackageManager()) != null) {
            startOrToast(store);
        } else {
            Toast.makeText(this, getString(R.string.not_installed, getString(SUGGESTED_NAMES[slot])),
                    Toast.LENGTH_SHORT).show();
        }
    }

    private void openCardApp(String flat, String key) {
        if (resolve(flat) != null) {
            launch(ComponentName.unflattenFromString(flat));
        } else {
            int title = KEY_MUSIC.equals(key) ? R.string.choose_music : R.string.choose_nav;
            showPicker(getString(title), cn -> setCardApp(key, cn));
        }
    }

    /** The app that is playing, else the music card's app. */
    private void openMusic() {
        if (controller != null && openPackage(controller.getPackageName())) return;
        openCardApp(musicApp, KEY_MUSIC);
    }

    /** Back to the navigation that is running, else the navigation card's app. */
    private void openNav() {
        MediaListener.Turn turn = MediaListener.turn;
        if (turn != null && openPackage(turn.pkg)) return;
        openCardApp(navApp, KEY_NAV);
    }

    private boolean openPackage(String pkg) {
        Intent launch = getPackageManager().getLaunchIntentForPackage(pkg);
        if (launch == null) return false;
        startOrToast(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
        return true;
    }

    /**
     * The playing app's own controls when the session is known; otherwise the same keys the steering wheel
     * sends, which reach whatever app is playing.
     */
    private void sendMediaKey(int keyCode) {
        if (controller != null) {
            MediaController.TransportControls t = controller.getTransportControls();
            if (keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS) t.skipToPrevious();
            else if (keyCode == KeyEvent.KEYCODE_MEDIA_NEXT) t.skipToNext();
            else if (isPlaying()) t.pause();
            else t.play();
            handler.postDelayed(this::refreshPlayState, 600);
            return;
        }
        AudioManager audio = getSystemService(AudioManager.class);
        if (audio == null) return;
        long now = SystemClock.uptimeMillis();
        audio.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0));
        audio.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0));
        handler.postDelayed(this::refreshPlayState, 600);
    }

    private void launch(ComponentName cn) {
        Intent intent = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(cn)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        startOrToast(intent);
    }

    private void openSettings() {
        startOrToast(new Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private void startOrToast(Intent intent) {
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, R.string.cant_open, Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * The head unit's own car launcher. The first tap asks which one it is (a list of the Home screens
     * installed, but this one and setup screens) and remembers it; hold the button to choose again.
     * It is opened as a plain activity, not as "Home": Android keeps one Home at a time and can quietly
     * ignore a second one started as Home, which looked like nothing happening.
     */
    private void openCarHome() {
        String saved = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_CAR_LAUNCHER, "");
        ActivityInfo info = resolve(saved);
        if (info == null) {
            pickCarLauncher();
            return;
        }
        ComponentName cn = ComponentName.unflattenFromString(saved);
        Toast.makeText(this, getString(R.string.opening, info.loadLabel(getPackageManager())), Toast.LENGTH_SHORT).show();
        Intent plain = new Intent(Intent.ACTION_MAIN).setComponent(cn)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            startActivity(plain);
        } catch (ActivityNotFoundException | SecurityException e) {
            startOrToast(homeQuery().setComponent(cn).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
    }

    private void pickCarLauncher() {
        showPicker(getString(R.string.choose_car_launcher), homeQuery(), cn -> {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_CAR_LAUNCHER, cn.flattenToString()).apply();
            openCarHome();
        });
    }

    private static Intent homeQuery() {
        return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
    }

    // ---- Dialogs ----

    private LinearLayout openDialog(CharSequence title, int width, int height) {
        dismissDialog();
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(new GlassDrawable(px(32), stroke(), 0xE6121827, look));
        panel.setPadding(px(32), px(28), px(32), px(28));
        TextView heading = new TextView(this);
        heading.setText(title);
        style(heading, 28, font, Color.WHITE);
        heading.setMaxLines(1);
        heading.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = px(18);
        panel.addView(heading, hlp);

        Dialog d = new Dialog(this, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
        d.setContentView(panel);
        d.setCanceledOnTouchOutside(true);
        Window window = d.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(width, height);
            window.setDimAmount(0.6f);
        }
        dialog = d;
        d.show();
        return panel;
    }

    private void dismissDialog() {
        if (dialog != null) dialog.dismiss();
        dialog = null;
    }

    private void showOptions(int slot) {
        LinearLayout panel = openDialog(tileLabels[slot].getText(), px(520), ViewGroup.LayoutParams.WRAP_CONTENT);
        panel.addView(action(getString(R.string.change_app), v -> pickForSlot(slot)), actionParams(0));
        if (slot > 0) panel.addView(action(getString(R.string.move_left), v -> moveSlot(slot, -1)), actionParams(px(12)));
        if (slot < Shortcuts.SLOTS - 1) {
            panel.addView(action(getString(R.string.move_right), v -> moveSlot(slot, 1)), actionParams(px(12)));
        }
        panel.addView(action(getString(R.string.remove), v -> {
            slots[slot] = "";
            saveSlots();
            dismissDialog();
        }), actionParams(px(12)));
        panel.addView(action(getString(R.string.cancel), v -> dismissDialog()), actionParams(px(12)));
    }

    private void moveSlot(int slot, int by) {
        if (Shortcuts.move(slots, slot, by)) saveSlots();
        dismissDialog();
    }

    private void pickForSlot(int slot) {
        showPicker(getString(R.string.choose_app), cn -> {
            slots[slot] = cn.flattenToString();
            saveSlots();
        });
    }

    /** Lists every launchable app; the chosen one goes to {@code onPick}. */
    private void showPicker(String title, Consumer<ComponentName> onPick) {
        showPicker(title, new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), onPick);
    }

    /** Lists the activities {@code query} finds, but this app's own and setup screens. */
    private void showPicker(String title, Intent query, Consumer<ComponentName> onPick) {
        LinearLayout panel = openDialog(title, Math.min(px(760), Math.round(laidW * 0.7f)), Math.round(laidH * 0.86f));
        Dialog mine = dialog;
        TextView loading = new TextView(this);
        loading.setText(R.string.loading);
        style(loading, 22, font, 0x99FFFFFF);
        panel.addView(loading);

        ListView list = new ListView(this);
        list.setDivider(null);
        list.setVerticalScrollBarEnabled(true);
        panel.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Reading every app's label is slow on a head unit; keep it off the main thread.
        PackageManager pm = getPackageManager();
        new Thread(() -> {
            List<ResolveInfo> found = pm.queryIntentActivities(query, 0);
            List<App> apps = new ArrayList<>();
            for (ResolveInfo ri : found) {
                if (getPackageName().equals(ri.activityInfo.packageName)) continue;
                if (Shortcuts.isSetupHome(ri.activityInfo.packageName, ri.activityInfo.name)
                        && query.hasCategory(Intent.CATEGORY_HOME)) continue;
                apps.add(new App(ri, ri.loadLabel(pm).toString()));
            }
            Collator collator = Collator.getInstance();
            apps.sort((a, b) -> collator.compare(a.label, b.label));
            runOnUiThread(() -> {
                if (dialog != mine || isFinishing()) return;
                if (apps.isEmpty()) {
                    loading.setText(R.string.nothing_found);
                    return;
                }
                panel.removeView(loading);
                list.setAdapter(new AppList(apps));
                list.setOnItemClickListener((parent, view, position, id) -> {
                    ComponentName cn = apps.get(position).component();
                    dismissDialog();
                    onPick.accept(cn);
                });
            });
        }, "glasscar-apps").start();
    }

    private static final class App {
        final ResolveInfo info;
        final String label;
        Drawable icon;

        App(ResolveInfo info, String label) {
            this.info = info;
            this.label = label;
        }

        ComponentName component() {
            return new ComponentName(info.activityInfo.packageName, info.activityInfo.name);
        }
    }

    private final class AppList extends BaseAdapter {
        private final List<App> apps;

        AppList(List<App> apps) {
            this.apps = apps;
        }

        @Override
        public int getCount() {
            return apps.size();
        }

        @Override
        public Object getItem(int position) {
            return apps.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convert, ViewGroup parent) {
            LinearLayout row = (LinearLayout) convert;
            if (row == null) {
                row = new LinearLayout(MainActivity.this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setMinimumHeight(px(84));
                row.setPadding(px(12), 0, px(12), 0);
                ImageView icon = new ImageView(MainActivity.this);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(px(56), px(56));
                ilp.setMarginEnd(px(22));
                row.addView(icon, ilp);
                TextView label = new TextView(MainActivity.this);
                style(label, 24, font, Color.WHITE);
                label.setMaxLines(1);
                label.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
            App app = apps.get(position);
            if (app.icon == null) app.icon = app.info.loadIcon(getPackageManager());
            ((ImageView) row.getChildAt(0)).setImageDrawable(app.icon);
            ((TextView) row.getChildAt(1)).setText(app.label);
            return row;
        }
    }
}
