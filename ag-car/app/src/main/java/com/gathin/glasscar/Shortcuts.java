package com.gathin.glasscar;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * The shortcut slots, saved as one line per slot: a flattened component ("package/.Activity") or an empty
 * line. Components rather than packages, because head-unit apps often put radio, music and video behind
 * one package with several launcher activities. Plain Java, so it is tested on the JVM.
 */
final class Shortcuts {

    static final int SLOTS = 6;

    /** Saved with the slots; a layout older than this gets the front row put in front once. */
    static final int LAYOUT = 3;

    /**
     * The dock's first slots, as in the reference: Maps, Waze, Spotify, then the head unit's Bluetooth screen
     * ({@link #BLUETOOTH_SLOT}). Each keeps its place: an app that isn't installed leaves its slot to a
     * suggestion that offers it, rather than letting the next app move up.
     */
    static final List<String> DOCK_PACKAGES = Arrays.asList(
            "com.google.android.apps.maps", "com.waze", "com.spotify.music");
    static final int BLUETOOTH_SLOT = 3, SUGGESTED = 4;

    /** On first start, after the front row, when installed. */
    static final List<String> MORE_PACKAGES = Arrays.asList(
            "com.google.android.apps.youtube.music",
            "com.google.android.youtube",
            "com.android.chrome");

    /** The music card's app at first, when installed; else the car's radio. */
    static final List<String> MUSIC_PACKAGES = Arrays.asList(
            "com.spotify.music", "com.google.android.apps.youtube.music");

    /** The navigation card's app at first, when installed. */
    static final List<String> NAV_PACKAGES = Arrays.asList("com.waze", "com.google.android.apps.maps");

    /** Names the head unit's own Bluetooth screen goes by (phone and Bluetooth music); system apps only. */
    private static final List<String> BLUETOOTH_NAMES = Arrays.asList(
            "bluetooth", "bt", "bt music", "bt phone", "bluetooth music", "bluetooth phone", "bt audio");

    /** Names the head unit's own radio app goes by; matched against system apps only. */
    private static final List<String> RADIO_NAMES = Arrays.asList(
            "radio", "fm", "fm radio", "radio fm", "car radio", "am/fm", "am fm", "fm/am", "tuner");

    private Shortcuts() {
    }

    /** {@code SLOTS} entries; anything that is not a component becomes an empty slot. */
    static String[] decode(String saved) {
        String[] slots = new String[SLOTS];
        Arrays.fill(slots, "");
        if (saved == null) return slots;
        String[] lines = saved.split("\n", -1);
        for (int i = 0; i < SLOTS && i < lines.length; i++) {
            String line = lines[i].trim();
            if (isComponent(line)) slots[i] = line;
        }
        return slots;
    }

    static String encode(String[] slots) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < SLOTS; i++) {
            if (i > 0) out.append('\n');
            String slot = i < slots.length ? slots[i] : null;
            if (isComponent(slot)) out.append(slot);
        }
        return out.toString();
    }

    /** First start: the given launchable components, in order, then empty slots. */
    static String[] defaults(List<String> components) {
        String[] slots = decode(null);
        int i = 0;
        for (String c : components) {
            if (i == SLOTS) break;
            if (isComponent(c) && !Arrays.asList(slots).contains(c)) slots[i++] = c;
        }
        return slots;
    }

    /**
     * {@code first} in place, slot for slot ("" where its app is missing), then {@code rest} in its own order in
     * the slots after them, skipping anything already placed.
     */
    static String[] positioned(List<String> first, List<String> rest) {
        String[] slots = decode(null);
        List<String> placed = new ArrayList<>();
        for (int i = 0; i < first.size() && i < SLOTS; i++) {
            String c = first.get(i);
            if (isComponent(c) && !placed.contains(c)) {
                slots[i] = c;
                placed.add(c);
            }
        }
        int next = Math.min(first.size(), SLOTS);
        for (String c : rest) {
            if (next == SLOTS) break;
            if (isComponent(c) && !placed.contains(c)) {
                slots[next++] = c;
                placed.add(c);
            }
        }
        return slots;
    }

    /**
     * The front components first, in order, then the rest of {@code current} in its own order, so nothing
     * already chosen is lost unless the grid is full.
     */
    static String[] front(String[] current, List<String> front) {
        List<String> order = new ArrayList<>();
        for (String c : front) if (isComponent(c) && !order.contains(c)) order.add(c);
        for (String c : current) if (isComponent(c) && !order.contains(c)) order.add(c);
        return defaults(order);
    }

    /** 2 for the radio's own name, 1 for a name that mentions the radio, 0 for anything else. */
    static int radioMatch(String label) {
        if (label == null) return 0;
        String l = label.trim().toLowerCase(Locale.ROOT);
        if (RADIO_NAMES.contains(l)) return 2;
        return l.contains("radio") ? 1 : 0;
    }

    /** 2 for the Bluetooth screen's own name, 1 for a name that mentions Bluetooth, 0 for anything else. */
    static int bluetoothMatch(String label) {
        if (label == null) return 0;
        String l = label.trim().toLowerCase(Locale.ROOT);
        if (BLUETOOTH_NAMES.contains(l)) return 2;
        return l.contains("bluetooth") ? 1 : 0;
    }

    /**
     * Home screens that are not the car's launcher: Android's own "FallbackHome", shown for a moment while the
     * system starts and closing at once, and setup wizards. Opening one of these looks like nothing happened.
     */
    static boolean isSetupHome(String pkg, String activity) {
        if (pkg == null || activity == null) return true;
        String a = activity.toLowerCase(Locale.ROOT), p = pkg.toLowerCase(Locale.ROOT);
        return a.contains("fallbackhome") || a.contains("setupwizard") || a.contains("provision")
                || p.equals("com.android.settings") || p.equals("com.android.provision")
                || p.contains("setupwizard") || p.contains("setupwraith");
    }

    /** Swaps a slot with its neighbour; false when that would leave the grid. */
    static boolean move(String[] slots, int from, int by) {
        int to = from + by;
        if (from < 0 || from >= SLOTS || to < 0 || to >= SLOTS) return false;
        String t = slots[to];
        slots[to] = slots[from];
        slots[from] = t;
        return true;
    }

    static boolean isComponent(String s) {
        if (s == null) return false;
        int slash = s.indexOf('/');
        return slash > 0 && slash < s.length() - 1 && s.indexOf('/', slash + 1) < 0
                && s.indexOf('\n') < 0 && s.indexOf(' ') < 0;
    }
}
