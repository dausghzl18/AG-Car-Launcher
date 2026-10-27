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
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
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
import android.location.GnssStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.text.format.DateFormat;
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
 * Glass TV Car Edition: a dashboard on frosted glass. A rail of quick buttons on the left, the time and date
 * on top with a small floating dock (Maps, Waze, Spotify, Bluetooth, all apps) and the day/night button, a strip
 * with the weather and the day's prayer times, three cards (GPS speed, music, navigation) and a dock of eight app
 * shortcuts. It opens as an app
 * from the car's own launcher, or as the Home screen when the person picks it as Home; the car's launcher
 * stays installed and enabled either way, and the rail's first button opens it. It only starts other apps'
 * activities and sends the media keys any steering wheel sends. With Notification access (switched on by the
 * person), the music card shows the song playing and the navigation card the next turn; see MediaListener.
 *
 * The glass is pale by day and dark at night, by the device's own clock unless the person picks one; see Look.
 * The prayer times are worked out on the head unit (PrayerTimes); the weather (Weather) and the live map's tiles
 * (TileCache) are fetched from the network, and only while the dashboard is in front. The navigation card holds a
 * live map that follows the car (LiveMap); full screen, the map is the backdrop and the cards make way for it.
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
    private static final String KEY_DOCK_OPEN = "dock_open";
    /** The last place the car was seen, "lat,lon": prayer times and weather keep working before a new fix. */
    private static final String KEY_PLACE = "place";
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
    private static final String KEY_MAP_FULL = "map_full";
    private static final String KEY_MAP_HEADING = "map_heading_up";
    private static final int[] PRAYER_NAMES = {R.string.prayer_imsak, R.string.prayer_fajr, R.string.prayer_sunrise,
            R.string.prayer_dhuhr, R.string.prayer_asr, R.string.prayer_maghrib, R.string.prayer_isha};
    /** Auto look: checked again at the next change, and at least this often, in case the clock was set. */
    private static final long LOOK_CHECK_MS = 15 * 60_000L;
    private static final int REQUEST_LOCATION = 1;
    /** No new fix for this long: the speed is no longer known. */
    private static final long FIX_STALE_MS = 5000;

    private FrameLayout root;
    private Typeface font;
    private Typeface fontLight;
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
    /** Animations switched off in the system's settings: buttons don't shrink, the dial jumps. */
    private boolean reducedMotion;
    private LinearLayout quickDock;
    /** The head unit's own Bluetooth screen: null until looked for, "" when there is none. */
    private String bluetoothApp;
    private double placeLat, placeLon;
    private boolean hasPlace;
    private Weather weather;
    private double weatherLat, weatherLon;
    private boolean weatherLoading;
    private long weatherTried;
    private ImageView weatherIcon;
    private TextView weatherTemp, weatherText;
    private LinearLayout prayerRow;
    /** The cards' height, set by render() before the cards are made. */
    private int cardsH;
    private TileCache tileCache;
    private LiveMap liveMap;
    private TextView mapStatus, mapSpeed;
    private View recenterButton;
    private boolean mapFull, mapHeadingUp;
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
            if (resumed && laidW > 0 && currentLook().day != look.day) render();
            scheduleLookCheck();
        }
    };

    private SpeedGauge gauge;
    private TextView speedStatus;
    private TextView musicName, musicSub, navName, navHint, turnTitle, turnText;
    private ImageView musicIcon, musicArt, navIcon, playPause, turnIcon;
    private SongProgress songProgress;
    private View turnBox;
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
                setSpeedStatus(R.string.gps_waiting);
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
            onPlace(location);
            setGauge(location.hasSpeed() ? location.getSpeed() * 3.6f : 0f);
            setSpeedStatus(R.string.gps_live);
            if (liveMap != null) liveMap.onFix(location);
            updateMapStatus();
        }

        @Override
        @SuppressWarnings("deprecation")
        public void onStatusChanged(String provider, int status, Bundle extras) {
        }

        @Override
        public void onProviderEnabled(String provider) {
            setSpeedStatus(R.string.gps_waiting);
            updateMapStatus();
        }

        @Override
        public void onProviderDisabled(String provider) {
            setGauge(-1f);
            setSpeedStatus(R.string.gps_off);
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
        locations = getSystemService(LocationManager.class);
        slots = loadSlots();
        loadCardApps();
        lookMode = getSharedPreferences(PREFS, MODE_PRIVATE).getInt(KEY_LOOK, Look.AUTO);
        loadPlace();
        mapFull = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_MAP_FULL, false);
        mapHeadingUp = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_MAP_HEADING, false);
        String version = "?";
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            // Only names the app in the map's requests.
        }
        tileCache = new TileCache(new File(getCacheDir(), "tiles"), version);
        findBluetooth();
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
            if (currentLook().day != look.day) {
                render();
            } else {
                refreshTiles();
                refreshCards();
                fillQuickDock();
            }
        }
        startSpeed();
        startMedia();
        scheduleLookCheck();
        readLastPlace();
        handler.post(prayerTick);
        handler.post(weatherTick);
    }

    @Override
    protected void onPause() {
        // The GPS is only read while this screen is in front.
        resumed = false;
        stopSpeed();
        stopMedia();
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
     * The saved slots. On first start, and once after an update to a newer layout, the front row (the car's
     * radio, Waze, Spotify) is put in front; after that the person's own arrangement is kept as it is.
     */
    private String[] loadSlots() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        String saved = prefs.getString(KEY_SLOTS, null);
        if (saved != null && prefs.getInt(KEY_LAYOUT, 1) >= Shortcuts.LAYOUT) return Shortcuts.decode(saved);
        List<String> front = new ArrayList<>();
        String radio = findRadio();
        if (radio != null) front.add(radio);
        addInstalled(front, Shortcuts.FRONT_PACKAGES);
        String[] loaded;
        if (saved == null) {
            addInstalled(front, Shortcuts.MORE_PACKAGES);
            loaded = Shortcuts.defaults(front);
        } else {
            loaded = Shortcuts.front(Shortcuts.decode(saved), front);
        }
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
        look = mapFull ? currentLook().overMap() : currentLook();
        reducedMotion = !ValueAnimator.areAnimatorsEnabled();
        // The views made last time go; the map hands its view of the car on to the new one.
        LiveMap oldMap = liveMap;
        liveMap = null;
        gauge = null;
        speedStatus = null;
        musicName = musicSub = navName = navHint = turnTitle = turnText = mapStatus = mapSpeed = null;
        musicIcon = musicArt = navIcon = playPause = turnIcon = null;
        songProgress = null;
        turnBox = recenterButton = null;
        root.removeAllViews();
        root.setBackground(new Backdrop(look));
        int pad = px(20), gap = px(18);

        // Left: the rail of quick buttons.
        int railW = px(88);
        LinearLayout rail = new LinearLayout(this);
        rail.setOrientation(LinearLayout.VERTICAL);
        rail.setGravity(Gravity.CENTER_HORIZONTAL);
        rail.setBackground(new GlassDrawable(px(30), stroke(), 0, look).shadow(px(14), px(6)));
        rail.setPadding(0, px(14), 0, px(14));
        place(rail, pad, pad, railW, laidH - 2 * pad);
        railButton(rail, R.drawable.ic_car, R.string.car_home, v -> openCarHome())
                .setOnLongClickListener(v -> {
                    pickCarLauncher();
                    return true;
                });
        railButton(rail, R.drawable.ic_music, R.string.music, v -> openCardApp(musicApp, KEY_MUSIC));
        railButton(rail, R.drawable.ic_nav, R.string.navigation, v -> openCardApp(navApp, KEY_NAV));
        railButton(rail, R.drawable.ic_apps, R.string.all_apps,
                v -> showPicker(getString(R.string.all_apps), this::launch));
        railButton(rail, R.drawable.ic_settings, R.string.settings, v -> openSettings());

        int x0 = pad + railW + gap, x1 = laidW - pad, cw = x1 - x0;

        // Top: the time and the date, then the floating dock and the day/night button.
        int target = touchTarget();
        int topH = Math.max(px(64), target + px(8));
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setClipChildren(false); // the dock's shadow
        top.setPadding(px(8), 0, px(8), 0);
        TextClock time = new TextClock(this);
        time.setFormat12Hour("h:mm");
        time.setFormat24Hour("H:mm");
        style(time, 46, fontLight, look.ink(0xFF));
        time.setIncludeFontPadding(false);
        top.addView(time);
        TextClock date = new TextClock(this);
        String pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEdMMMM");
        date.setFormat12Hour(pattern);
        date.setFormat24Hour(pattern);
        style(date, 24, font, look.ink(0xB3));
        date.setMaxLines(1);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        dlp.setMarginStart(px(20));
        top.addView(date, dlp);
        // Temporary: proves on the screen that the v2 test build is the one running.
        TextView testLabel = new TextView(this);
        testLabel.setText(R.string.test_label);
        style(testLabel, 16, font, look.accent());
        testLabel.setLetterSpacing(0.08f);
        top.addView(testLabel);
        quickDock = new LinearLayout(this);
        quickDock.setGravity(Gravity.CENTER_VERTICAL);
        int in = px(4);
        quickDock.setPadding(in, in, in, in);
        quickDock.setBackground(new GlassDrawable(target / 2f + in, stroke(), 0, look).shadow(px(10), px(4)));
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        qlp.setMarginStart(px(12));
        top.addView(quickDock, qlp);
        fillQuickDock();
        ImageView lookButton = dockButton(getDrawable(lookIcon()), true, getString(lookLabel()), v -> cycleLook());
        lookButton.setBackground(new GlassDrawable(target / 2f, stroke(), 0, look).shadow(px(10), px(4)));
        LinearLayout.LayoutParams llp = (LinearLayout.LayoutParams) lookButton.getLayoutParams();
        llp.setMarginStart(px(12));
        top.addView(lookButton, llp);
        place(top, x0, pad, cw, topH);

        // Under it, the weather over the speed card, and the prayer times over the other two cards.
        int cardW = (cw - 2 * gap) / 3;
        int stripY = pad + topH + px(10), stripH = px(56);
        place(weatherPane(), x0, stripY, cardW, stripH);
        place(prayerPane(), x0 + cardW + gap, stripY, cw - cardW - gap, stripH);

        // Bottom: the dock of shortcuts.
        int dockH = px(130);
        int dockY = laidH - pad - dockH;
        LinearLayout dock = new LinearLayout(this);
        dock.setBackground(new GlassDrawable(px(30), stroke(), 0, look).shadow(px(14), px(6)));
        dock.setPadding(px(10), px(10), px(10), px(10));
        place(dock, x0, dockY, cw, dockH);
        for (int i = 0; i < Shortcuts.SLOTS; i++) {
            dock.addView(tile(i), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }

        // Middle: the three cards.
        int cardsY = stripY + stripH + px(14);
        cardsH = dockY - gap - cardsY;
        if (mapFull) {
            // The map behind all the glass, the car in the middle of the space the cards leave.
            LiveMap map = newLiveMap(oldMap);
            map.setAnchor((x0 + cw / 2f) / laidW, (cardsY + cardsH / 2f) / laidH);
            root.addView(map, 0, new FrameLayout.LayoutParams(laidW, laidH));
            // A shade under the clock and date, which have no pane of their own.
            View scrim = new View(this);
            scrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[] {look.scrim(), look.scrim() & 0x00FFFFFF}));
            root.addView(scrim, 1, new FrameLayout.LayoutParams(laidW, pad + topH + px(24)));
            mapOverlays(x0, cardsY, cw, cardsH, cardW);
        } else {
            place(speedCard(), x0, cardsY, cardW, cardsH);
            place(musicCard(), x0 + cardW + gap, cardsY, cardW, cardsH);
            place(navCard(oldMap), x0 + 2 * (cardW + gap), cardsY, cw - 2 * (cardW + gap), cardsH);
        }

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

    private ImageView railButton(LinearLayout rail, int icon, int label, View.OnClickListener click) {
        ImageView button = new ImageView(this);
        button.setImageResource(icon);
        button.setImageTintList(inkTint());
        button.setContentDescription(getString(label));
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        button.setPadding(px(18), px(18), px(18), px(18));
        button.setBackground(GlassDrawable.pressOnly(px(20), look));
        button.setStateListAnimator(pressScale());
        button.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(68), 0, 1f);
        lp.topMargin = px(4);
        lp.bottomMargin = px(4);
        rail.addView(button, lp);
        return button;
    }

    private LinearLayout card(int title) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(new GlassDrawable(px(30), stroke(), 0, look).shadow(px(14), px(6)));
        card.setPadding(px(24), px(20), px(24), px(20));
        TextView heading = new TextView(this);
        heading.setText(title);
        style(heading, 20, font, look.ink(0x99));
        heading.setLetterSpacing(0.08f);
        heading.setAllCaps(true);
        card.addView(heading);
        return card;
    }

    private View speedCard() {
        LinearLayout card = card(R.string.speed);
        gauge = new SpeedGauge(this, fontLight, font, getString(R.string.kmh), look);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        glp.topMargin = px(6);
        card.addView(gauge, glp);
        speedStatus = new TextView(this);
        style(speedStatus, 18, font, look.ink(0x80));
        speedStatus.setGravity(Gravity.CENTER);
        speedStatus.setMaxLines(2);
        card.addView(speedStatus, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        card.setOnClickListener(v -> askLocation());
        return card;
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
        pane.setBackground(new GlassDrawable(px(22), stroke(), 0, look).shadow(px(10), px(4)));
        pane.setPadding(px(16), 0, px(16), 0);
        pane.setStateListAnimator(pressScale());
        pane.setOnClickListener(v -> {
            if (hasPlace) fetchWeather();
            else askLocation();
        });
        weatherIcon = new ImageView(this);
        weatherIcon.setImageTintList(inkTint());
        pane.addView(weatherIcon, new LinearLayout.LayoutParams(px(34), px(34)));
        weatherTemp = new TextView(this);
        style(weatherTemp, 28, fontLight, look.ink(0xFF));
        weatherTemp.setIncludeFontPadding(false);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.setMarginStart(px(10));
        pane.addView(weatherTemp, tlp);
        weatherText = new TextView(this);
        style(weatherText, 17, font, look.ink(0x99));
        weatherText.setMaxLines(1);
        weatherText.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        wlp.setMarginStart(px(12));
        pane.addView(weatherText, wlp);
        showWeather();
        return pane;
    }

    private View prayerPane() {
        prayerRow = new LinearLayout(this);
        prayerRow.setGravity(Gravity.CENTER_VERTICAL);
        prayerRow.setBackground(new GlassDrawable(px(22), stroke(), 0, look).shadow(px(10), px(4)));
        prayerRow.setPadding(px(6), px(5), px(6), px(5));
        prayerRow.setStateListAnimator(pressScale());
        prayerRow.setOnClickListener(v -> {
            if (hasPlace) showPrayerDay();
            else askLocation();
        });
        showPrayers();
        return prayerRow;
    }

    private View musicCard() {
        LinearLayout card = card(R.string.music);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setStateListAnimator(pressScale());
        card.setOnClickListener(v -> openMusic());
        card.setOnLongClickListener(v -> {
            showPicker(getString(R.string.choose_music), cn -> setCardApp(KEY_MUSIC, cn));
            return true;
        });

        // The cover: the song's album art, or a glowing square with the music app's own icon.
        FrameLayout cover = new FrameLayout(this);
        GradientDrawable art = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[] {0xFF9B6BF2, 0xFF4F8DF5, 0xFF2BB5C8});
        art.setCornerRadius(px(26));
        cover.setBackground(art);
        cover.setClipToOutline(true);
        musicIcon = new ImageView(this);
        int iconSize = px(80);
        cover.addView(musicIcon, new FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER));
        musicArt = new ImageView(this);
        musicArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        musicArt.setVisibility(View.GONE);
        cover.addView(musicArt, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        // As large as the card leaves room for, under the words and the buttons.
        int coverSize = Math.max(px(90), Math.min(px(150), cardsH - px(250)));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(coverSize, coverSize);
        clp.topMargin = px(12);
        card.addView(cover, clp);

        musicName = new TextView(this);
        style(musicName, 26, font, look.ink(0xFF));
        musicName.setGravity(Gravity.CENTER);
        musicName.setMaxLines(1);
        musicName.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = px(12);
        card.addView(musicName, nlp);

        musicSub = new TextView(this);
        style(musicSub, 18, font, look.ink(0x99));
        musicSub.setGravity(Gravity.CENTER);
        musicSub.setMaxLines(1);
        musicSub.setEllipsize(TextUtils.TruncateAt.END);
        musicSub.setOnClickListener(v -> {
            if (hasNotificationAccess()) openMusic();
            else openNotificationAccess();
        });
        card.addView(musicSub, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        songProgress = new SongProgress(this, look);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(6));
        plp.topMargin = px(12);
        plp.leftMargin = px(16);
        plp.rightMargin = px(16);
        card.addView(songProgress, plp);

        card.addView(new View(this), new LinearLayout.LayoutParams(0, 0, 1f));
        LinearLayout controls = new LinearLayout(this);
        controls.setGravity(Gravity.CENTER);
        controls.addView(mediaButton(R.drawable.ic_prev, R.string.previous, KeyEvent.KEYCODE_MEDIA_PREVIOUS));
        playPause = mediaButton(R.drawable.ic_play, R.string.play_pause, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
        controls.addView(playPause);
        controls.addView(mediaButton(R.drawable.ic_next, R.string.next, KeyEvent.KEYCODE_MEDIA_NEXT));
        card.addView(controls, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(76)));
        return card;
    }

    private ImageView mediaButton(int icon, int label, int keyCode) {
        ImageView button = new ImageView(this);
        button.setImageResource(icon);
        button.setImageTintList(inkTint());
        button.setContentDescription(getString(label));
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        button.setPadding(px(18), px(18), px(18), px(18));
        button.setBackground(new GlassDrawable(px(38), stroke(), 0, look));
        button.setStateListAnimator(pressScale());
        button.setOnClickListener(v -> sendMediaKey(keyCode));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(76), px(76));
        lp.setMarginStart(px(10));
        lp.setMarginEnd(px(10));
        button.setLayoutParams(lp);
        return button;
    }

    private View navCard(LiveMap oldMap) {
        LinearLayout card = card(R.string.navigation);
        card.setStateListAnimator(pressScale());
        card.setOnClickListener(v -> openNav());
        card.setOnLongClickListener(v -> {
            showPicker(getString(R.string.choose_nav), cn -> setCardApp(KEY_NAV, cn));
            return true;
        });

        // The live map, with the drawing of one under it while there is no tile to show.
        FrameLayout map = new FrameLayout(this);
        map.setBackground(new MapArt(px(20), u));
        int radius = px(20);
        map.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        });
        map.setClipToOutline(true);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        mlp.topMargin = px(14);
        card.addView(map, mlp);
        LiveMap live = newLiveMap(oldMap);
        live.setOnClickListener(v -> openNav());
        map.addView(live, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        tlp.setMargins(px(10), px(10), px(10), 0);
        map.addView(turnPane(), tlp);

        LinearLayout controls = new LinearLayout(this);
        recenterButton = mapButton(R.drawable.ic_my_location, R.string.map_recenter, v -> recenterMap());
        controls.addView(recenterButton);
        View full = mapButton(R.drawable.ic_fullscreen, R.string.map_full, v -> setMapFull(true));
        ((LinearLayout.LayoutParams) full.getLayoutParams()).setMarginStart(px(8));
        controls.addView(full);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
        clp.setMargins(0, 0, px(10), px(10));
        map.addView(controls, clp);

        mapStatus = mapChip(15);
        mapStatus.setMaxWidth(px(230));
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
        slp.setMargins(px(10), 0, 0, px(30));
        map.addView(mapStatus, slp);
        FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
        alp.setMargins(px(10), 0, 0, px(8));
        map.addView(attribution(), alp);
        recenterButton.setVisibility(live.following() ? View.GONE : View.VISIBLE);
        return navCardRow(card);
    }

    /** The next turn, from the navigation app's own notification, on a pane over the map. */
    private View turnPane() {
        LinearLayout box = new LinearLayout(this);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setBackground(new GlassDrawable(px(18), stroke(), 0xD9121827, look).shadow(px(8), px(3)));
        box.setPadding(px(14), px(12), px(16), px(12));
        box.setVisibility(View.GONE);
        turnIcon = new ImageView(this);
        turnIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams tilp = new LinearLayout.LayoutParams(px(60), px(60));
        tilp.setMarginEnd(px(14));
        box.addView(turnIcon, tilp);
        LinearLayout turnLines = new LinearLayout(this);
        turnLines.setOrientation(LinearLayout.VERTICAL);
        turnTitle = new TextView(this);
        style(turnTitle, 26, font, Color.WHITE);
        turnTitle.setMaxLines(1);
        turnTitle.setEllipsize(TextUtils.TruncateAt.END);
        turnLines.addView(turnTitle);
        turnText = new TextView(this);
        style(turnText, 18, font, 0xB3FFFFFF);
        turnText.setMaxLines(2);
        turnText.setEllipsize(TextUtils.TruncateAt.END);
        turnLines.addView(turnText);
        box.addView(turnLines, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        turnBox = box;
        return box;
    }

    /** The navigation app's icon and name under the map. */
    private View navCardRow(LinearLayout card) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        navIcon = new ImageView(this);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(px(52), px(52));
        ilp.setMarginEnd(px(16));
        row.addView(navIcon, ilp);
        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        navName = new TextView(this);
        style(navName, 24, font, look.ink(0xFF));
        navName.setMaxLines(1);
        navName.setEllipsize(TextUtils.TruncateAt.END);
        text.addView(navName);
        navHint = new TextView(this);
        navHint.setText(R.string.tap_to_navigate);
        style(navHint, 17, font, look.ink(0x80));
        navHint.setMaxLines(1);
        navHint.setEllipsize(TextUtils.TruncateAt.END);
        navHint.setOnClickListener(v -> {
            if (hasNotificationAccess()) openNav();
            else openNotificationAccess();
        });
        text.addView(navHint);
        row.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = px(14);
        card.addView(row, rlp);
        return card;
    }

    private View tile(int slot) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setBackground(GlassDrawable.pressOnly(px(22), look));
        tile.setPadding(px(6), px(6), px(6), px(6));
        tile.setStateListAnimator(pressScale());
        tile.setClickable(true);
        tile.setOnClickListener(v -> onTile(slot));
        tile.setOnLongClickListener(v -> {
            if (tileReady[slot]) showOptions(slot);
            else pickForSlot(slot);
            return true;
        });

        ImageView icon = new ImageView(this);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        tile.addView(icon, new LinearLayout.LayoutParams(px(60), px(60)));

        TextView label = new TextView(this);
        style(label, 17, font, look.ink(0xFF));
        label.setGravity(Gravity.CENTER);
        label.setMaxLines(1);
        label.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = px(8);
        tile.addView(label, llp);

        tiles[slot] = tile;
        tileIcons[slot] = icon;
        tileLabels[slot] = label;
        return tile;
    }

    private void refreshTiles() {
        PackageManager pm = getPackageManager();
        for (int i = 0; i < Shortcuts.SLOTS; i++) {
            if (tiles[i] == null) continue;
            ActivityInfo info = resolve(slots[i]);
            tileReady[i] = info != null;
            if (info != null) {
                tileIcons[i].setImageDrawable(info.loadIcon(pm));
                tileIcons[i].setImageTintList(null);
                tileIcons[i].setImageAlpha(255);
                tileLabels[i].setText(info.loadLabel(pm));
                tileLabels[i].setTextColor(look.ink(0xFF));
            } else {
                // Empty, or the app has gone: the slot keeps its entry, so a reinstalled app comes back.
                tileIcons[i].setImageResource(R.drawable.ic_add);
                tileIcons[i].setImageTintList(inkTint());
                tileIcons[i].setImageAlpha(0x8C);
                tileLabels[i].setText(R.string.add_app);
                tileLabels[i].setTextColor(look.ink(0x8C));
            }
        }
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
        navHint.setTextColor(look.ink(0xB3));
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

    // ---- The floating dock ----

    /**
     * Maps, Waze, Spotify and the head unit's Bluetooth screen, each only when it is there, then All apps.
     * Filled again on every return, as apps come and go. Collapsed, it is a single arrow that opens it again.
     */
    private void fillQuickDock() {
        if (quickDock == null) return;
        quickDock.removeAllViews();
        boolean open = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(KEY_DOCK_OPEN, true);
        if (open) {
            addDockApp(Shortcuts.MAPS);
            addDockApp(Shortcuts.WAZE);
            addDockApp(Shortcuts.SPOTIFY);
            Intent bluetooth = bluetoothIntent();
            if (bluetooth != null) {
                quickDock.addView(dockButton(getDrawable(R.drawable.ic_bluetooth), true, getString(R.string.bluetooth),
                        v -> startOrToast(bluetooth)));
            }
            quickDock.addView(dockButton(getDrawable(R.drawable.ic_apps), true, getString(R.string.all_apps),
                    v -> showPicker(getString(R.string.all_apps), this::launch)));
        }
        quickDock.addView(dockButton(getDrawable(open ? R.drawable.ic_chevron_right : R.drawable.ic_chevron_left), true,
                getString(open ? R.string.dock_close : R.string.dock_open), v -> {
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_DOCK_OPEN, !open).apply();
                    fillQuickDock();
                }));
    }

    /** The app's own launch screen, brought to the front as it was left: a route in progress carries on. */
    private void addDockApp(String pkg) {
        Intent launch = getPackageManager().getLaunchIntentForPackage(pkg);
        Drawable icon = appIcon(pkg);
        if (launch == null || icon == null) return;
        Intent open = launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        quickDock.addView(dockButton(icon, false, appLabel(pkg), v -> startOrToast(open)));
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

    /** Reading every system app's name is slow on a head unit: looked for once, off the main thread. */
    private void findBluetooth() {
        new Thread(() -> {
            String found = findSystemApp(Shortcuts::bluetoothMatch);
            runOnUiThread(() -> {
                bluetoothApp = found == null ? "" : found;
                if (!isFinishing()) fillQuickDock();
            });
        }, "glasscar-bluetooth").start();
    }

    /** The head unit's own Bluetooth screen (phone and Bluetooth music), else Android's Bluetooth settings. */
    private Intent bluetoothIntent() {
        if (bluetoothApp == null) return null;
        if (resolve(bluetoothApp) != null) {
            return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    .setComponent(ComponentName.unflattenFromString(bluetoothApp))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        }
        Intent settings = new Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return settings.resolveActivity(getPackageManager()) != null ? settings : null;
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

    /** Auto, Day, Night: one tap each, named in a short message. */
    private void cycleLook() {
        lookMode = Look.next(lookMode);
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putInt(KEY_LOOK, lookMode).apply();
        Toast.makeText(this, lookLabel(), Toast.LENGTH_SHORT).show();
        render();
    }

    private int lookIcon() {
        return lookMode == Look.DAY ? R.drawable.ic_sun : lookMode == Look.NIGHT ? R.drawable.ic_moon : R.drawable.ic_auto;
    }

    private int lookLabel() {
        return lookMode == Look.DAY ? R.string.look_day : lookMode == Look.NIGHT ? R.string.look_night : R.string.look_auto;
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
            setSpeedStatus(R.string.gps_allow);
            return;
        }
        if (!gpsOn()) {
            setGauge(-1f);
            setSpeedStatus(R.string.gps_off);
            return;
        }
        try {
            locations.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, speedListener,
                    Looper.getMainLooper());
            listening = true;
            lastFix = 0;
            setGauge(-1f);
            setSpeedStatus(R.string.gps_waiting);
            handler.postDelayed(staleCheck, 1000);
        } catch (SecurityException | IllegalArgumentException e) {
            setSpeedStatus(R.string.gps_off);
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

    /** The speed on the dial, and on the full-screen map's chip; -1 when it isn't known. */
    private void setGauge(float kmh) {
        if (gauge != null) gauge.setSpeed(kmh);
        if (mapSpeed != null) {
            mapSpeed.setText(kmh < 0 ? "– " + getString(R.string.kmh)
                    : getString(R.string.speed_kmh, Math.round(kmh)));
        }
    }

    private void setSpeedStatus(int text) {
        if (speedStatus != null) speedStatus.setText(text);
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
        showPrayers();
        if (first) showWeather();
        if (resumed && weatherDue()) fetchWeather();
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
        }, "glasscar-weather").start();
    }

    private void showWeather() {
        if (weatherText == null) return;
        Weather w = weather;
        if (w == null) {
            weatherIcon.setImageResource(R.drawable.ic_w_cloud);
            weatherTemp.setVisibility(View.GONE);
            weatherText.setText(!hasPlace ? (hasLocation() ? R.string.weather_waiting : R.string.weather_allow)
                    : weatherLoading ? R.string.weather_loading : R.string.weather_offline);
            return;
        }
        weatherIcon.setImageResource(weatherIcon(w));
        weatherTemp.setVisibility(View.VISIBLE);
        weatherTemp.setText(getString(R.string.weather_degrees, Math.round(w.temperature)));
        // The chance of rain, when it is likely and not raining yet; otherwise today's high and low.
        String line = w.rainChance >= 50 && w.kind != Weather.RAIN && w.kind != Weather.STORM
                ? getString(weatherName(w.kind)) + " · " + getString(R.string.weather_rain_chance, w.rainChance)
                : getString(R.string.weather_line, getString(weatherName(w.kind)), Math.round(w.high), Math.round(w.low));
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
        for (int p : PrayerTimes.PRAYERS) {
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            if (p == next) {
                GradientDrawable pill = new GradientDrawable();
                pill.setCornerRadius(px(17));
                pill.setColor((look.accent() & 0x00FFFFFF) | 0x33000000);
                cell.setBackground(pill);
            }
            TextView name = new TextView(this);
            name.setText(PRAYER_NAMES[p]);
            style(name, 14, font, p == next ? look.accent() : look.ink(0x99));
            name.setLetterSpacing(0.06f);
            name.setIncludeFontPadding(false);
            cell.addView(name);
            TextView time = new TextView(this);
            time.setText(clock(m[p]));
            style(time, 21, font, look.ink(0xFF));
            time.setIncludeFontPadding(false);
            cell.addView(time);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            lp.setMarginStart(px(2));
            lp.setMarginEnd(px(2));
            prayerRow.addView(cell, lp);
        }
    }

    /** The whole day, Imsak to Isyak, and how the times were worked out. */
    private void showPrayerDay() {
        LinearLayout panel = openDialog(getString(R.string.prayer_times), px(560), ViewGroup.LayoutParams.WRAP_CONTENT);
        int[] m = prayerTimesToday();
        int next = PrayerTimes.next(m, minuteNow());
        for (int t = PrayerTimes.IMSAK; t <= PrayerTimes.ISHA; t++) {
            int colour = t == next ? 0xFF7FD6E8 : t == PrayerTimes.IMSAK || t == PrayerTimes.SUNRISE ? 0x99FFFFFF : Color.WHITE;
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
        LiveMap map = new LiveMap(this, tileCache, u, !look.day, reducedMotion);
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

    /**
     * Full screen: the turn pane top left, the speed and the map's state bottom left, the map's buttons on the
     * right, the credit bottom right, all inside the space between the strip and the dock.
     */
    private void mapOverlays(int x, int y, int w, int h, int paneW) {
        View turn = turnPane();
        FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(paneW + px(40),
                ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = x;
        tlp.topMargin = y;
        root.addView(turn, tlp);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.VERTICAL);
        buttons.setClipChildren(false);
        buttons.addView(mapButton(R.drawable.ic_fullscreen_exit, R.string.map_cards, v -> setMapFull(false)));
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
        buttons.addView(recenterButton);
        for (int i = 1; i < buttons.getChildCount(); i++) {
            ((LinearLayout.LayoutParams) buttons.getChildAt(i).getLayoutParams()).topMargin = px(12);
        }
        recenterButton.setVisibility(liveMap != null && !liveMap.following() ? View.VISIBLE : View.GONE);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        blp.topMargin = y;
        blp.rightMargin = laidW - (x + w);
        root.addView(buttons, blp);

        mapSpeed = mapChip(30);
        mapSpeed.setTypeface(fontLight);
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        sp.leftMargin = x;
        sp.topMargin = y + h - px(60);
        root.addView(mapSpeed, sp);
        setGauge(listening && !fixStale() && lastLocation != null && lastLocation.hasSpeed()
                ? lastLocation.getSpeed() * 3.6f : -1f);

        mapStatus = mapChip(17);
        FrameLayout.LayoutParams st = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        st.leftMargin = x;
        st.topMargin = y + h - px(60) - px(56);
        root.addView(mapStatus, st);

        FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        alp.rightMargin = laidW - (x + w);
        alp.topMargin = y + h - px(22);
        root.addView(attribution(), alp);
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

    private TextView mapChip(float size) {
        TextView chip = new TextView(this);
        style(chip, size, font, look.ink(0xFF));
        chip.setMaxLines(1);
        chip.setEllipsize(TextUtils.TruncateAt.END);
        chip.setBackground(mapGlass(px(16)));
        chip.setPadding(px(14), px(6), px(14), px(6));
        chip.setOnClickListener(v -> askLocation());
        return chip;
    }

    /** OpenStreetMap's credit, which its tiles must carry, on the map and never under anything. */
    private TextView attribution() {
        TextView t = new TextView(this);
        t.setText(TileCache.ATTRIBUTION);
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

    private void setMapFull(boolean full) {
        mapFull = full;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_MAP_FULL, full).apply();
        render();
    }

    /** Why the map shows no live car, if it doesn't: no permission, location off, no fix yet, or no internet. */
    private void updateMapStatus() {
        if (mapStatus == null) return;
        String text = null;
        if (!hasLocation()) {
            text = getString(R.string.map_allow);
        } else if (!gpsOn()) {
            text = getString(R.string.map_gps_off);
        } else if (fixStale()) {
            text = satellitesUsed >= 0 ? getString(R.string.map_waiting_sats, satellitesUsed, satellitesSeen)
                    : getString(R.string.map_waiting);
        } else if (tileCache.offline()) {
            text = getString(R.string.map_offline);
        }
        mapStatus.setText(text);
        mapStatus.setVisibility(text == null ? View.GONE : View.VISIBLE);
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
        TextView body = new TextView(this);
        body.setText(TextUtils.join("\n", lines));
        body.setLineSpacing(px(6), 1f);
        style(body, 18, font, 0xDDFFFFFF);
        panel.addView(body);
        panel.addView(action(getString(R.string.cancel), v -> dismissDialog()), actionParams(px(16)));
    }

    // ---- Actions ----

    private void onTile(int slot) {
        if (tileReady[slot]) launch(ComponentName.unflattenFromString(slots[slot]));
        else pickForSlot(slot);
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
