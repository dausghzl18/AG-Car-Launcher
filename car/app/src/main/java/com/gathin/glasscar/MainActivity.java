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
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.Toast;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.ToIntFunction;

/**
 * Glass TV Car Edition: a dashboard on frosted glass. A rail of quick buttons on the left, the time and date
 * on top with a small floating dock (Maps, Waze, Spotify, Bluetooth, all apps) and the day/night button, three
 * cards (GPS speed, music, navigation) and a dock of eight app shortcuts. It opens as an app
 * from the car's own launcher, or as the Home screen when the person picks it as Home; the car's launcher
 * stays installed and enabled either way, and the rail's first button opens it. It only starts other apps'
 * activities and sends the media keys any steering wheel sends. With Notification access (switched on by the
 * person), the music card shows the song playing and the navigation card the next turn; see MediaListener.
 *
 * The glass is pale by day and dark at night, by the device's own clock unless the person picks one; see Look.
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
            if (listening && SystemClock.elapsedRealtime() - lastFix > FIX_STALE_MS) {
                if (gauge != null) gauge.setSpeed(-1f);
                setSpeedStatus(R.string.gps_waiting);
            }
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
            if (gauge != null) gauge.setSpeed(location.hasSpeed() ? location.getSpeed() * 3.6f : 0f);
            setSpeedStatus(R.string.gps_live);
        }

        @Override
        @SuppressWarnings("deprecation")
        public void onStatusChanged(String provider, int status, Bundle extras) {
        }

        @Override
        public void onProviderEnabled(String provider) {
            setSpeedStatus(R.string.gps_waiting);
        }

        @Override
        public void onProviderDisabled(String provider) {
            if (gauge != null) gauge.setSpeed(-1f);
            setSpeedStatus(R.string.gps_off);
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
    }

    @Override
    protected void onPause() {
        // The GPS is only read while this screen is in front.
        resumed = false;
        stopSpeed();
        stopMedia();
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
        look = currentLook();
        reducedMotion = !ValueAnimator.areAnimatorsEnabled();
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

        // Bottom: the dock of shortcuts.
        int dockH = px(150);
        int dockY = laidH - pad - dockH;
        LinearLayout dock = new LinearLayout(this);
        dock.setBackground(new GlassDrawable(px(30), stroke(), 0, look).shadow(px(14), px(6)));
        dock.setPadding(px(10), px(10), px(10), px(10));
        place(dock, x0, dockY, cw, dockH);
        for (int i = 0; i < Shortcuts.SLOTS; i++) {
            dock.addView(tile(i), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }

        // Middle: the three cards.
        int cardsY = pad + topH + px(10);
        int cardsH = dockY - gap - cardsY;
        int cardW = (cw - 2 * gap) / 3;
        place(speedCard(), x0, cardsY, cardW, cardsH);
        place(musicCard(), x0 + cardW + gap, cardsY, cardW, cardsH);
        place(navCard(), x0 + 2 * (cardW + gap), cardsY, cw - 2 * (cardW + gap), cardsH);

        refreshTiles();
        refreshCards();
        startSpeed();
        startMedia();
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
        card.setOnClickListener(v -> {
            if (!hasLocation() && locationBlocked) {
                startOrToast(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.fromParts("package", getPackageName(), null)));
            } else if (!hasLocation()) {
                requestPermissions(new String[] {Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION}, REQUEST_LOCATION);
            } else if (!gpsOn()) {
                startOrToast(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
            }
        });
        return card;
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
        int coverSize = px(150);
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

    private View navCard() {
        LinearLayout card = card(R.string.navigation);
        card.setStateListAnimator(pressScale());
        card.setOnClickListener(v -> openNav());
        card.setOnLongClickListener(v -> {
            showPicker(getString(R.string.choose_nav), cn -> setCardApp(KEY_NAV, cn));
            return true;
        });

        FrameLayout map = new FrameLayout(this);
        map.setBackground(new MapArt(px(20), u));
        map.setPadding(px(12), px(12), px(12), px(12));
        map.setClipChildren(false); // room in the padding for the turn pane's shadow
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        mlp.topMargin = px(14);
        card.addView(map, mlp);

        // The next turn, from the navigation app's own notification, on a pane over the map.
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
        map.addView(box, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));
        turnBox = box;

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
        tile.addView(icon, new LinearLayout.LayoutParams(px(68), px(68)));

        TextView label = new TextView(this);
        style(label, 17, font, look.ink(0xFF));
        label.setGravity(Gravity.CENTER);
        label.setMaxLines(1);
        label.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = px(10);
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
        if (musicName == null || !resumed) return;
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
        if (gauge == null || listening || !resumed) return;
        if (!hasLocation()) {
            gauge.setSpeed(-1f);
            setSpeedStatus(R.string.gps_allow);
            return;
        }
        if (!gpsOn()) {
            gauge.setSpeed(-1f);
            setSpeedStatus(R.string.gps_off);
            return;
        }
        try {
            locations.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, speedListener,
                    Looper.getMainLooper());
            listening = true;
            lastFix = 0;
            gauge.setSpeed(-1f);
            setSpeedStatus(R.string.gps_waiting);
            handler.postDelayed(staleCheck, 1000);
        } catch (SecurityException | IllegalArgumentException e) {
            setSpeedStatus(R.string.gps_off);
        }
    }

    private void stopSpeed() {
        if (!listening) return;
        listening = false;
        locations.removeUpdates(speedListener);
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
