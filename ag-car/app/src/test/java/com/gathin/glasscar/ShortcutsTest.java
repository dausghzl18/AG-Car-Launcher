package com.gathin.glasscar;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Plain JVM tests for the saved shortcut slots. */
public class ShortcutsTest {

    private static final String MAPS = "com.google.android.apps.maps/com.google.android.maps.MapsActivity";
    private static final String RADIO = "com.syu.radio/.RadioActivity";

    @Test
    public void roundTripKeepsEmptySlotsInPlace() {
        String[] slots = Shortcuts.decode(null);
        slots[0] = MAPS;
        slots[5] = RADIO;
        String[] back = Shortcuts.decode(Shortcuts.encode(slots));
        assertArrayEquals(slots, back);
        assertEquals("", back[1]);
        assertEquals(RADIO, back[5]);
    }

    @Test
    public void decodeAlwaysGivesEverySlot() {
        assertEquals(Shortcuts.SLOTS, Shortcuts.decode(null).length);
        assertEquals(Shortcuts.SLOTS, Shortcuts.decode("").length);
        assertEquals(Shortcuts.SLOTS, Shortcuts.decode(MAPS).length);
        String tooMany = String.join("\n", Collections.nCopies(Shortcuts.SLOTS + 3, RADIO));
        assertEquals(Shortcuts.SLOTS, Shortcuts.decode(tooMany).length);
    }

    @Test
    public void decodeDropsWhatIsNotAComponent() {
        String[] slots = Shortcuts.decode("com.waze\n/x\na/b/c\n  " + RADIO + "  \nbad entry/x");
        assertEquals("", slots[0]);
        assertEquals("", slots[1]);
        assertEquals("", slots[2]);
        assertEquals(RADIO, slots[3]);
        assertEquals("", slots[4]);
    }

    @Test
    public void defaultsFillInOrderWithoutDuplicates() {
        String[] slots = Shortcuts.defaults(Arrays.asList(MAPS, "not-a-component", MAPS, RADIO));
        assertEquals(MAPS, slots[0]);
        assertEquals(RADIO, slots[1]);
        assertEquals("", slots[2]);
    }

    @Test
    public void defaultsStopAtTheLastSlot() {
        String[] many = new String[Shortcuts.SLOTS + 4];
        for (int i = 0; i < many.length; i++) many[i] = "p" + i + "/.A";
        String[] slots = Shortcuts.defaults(Arrays.asList(many));
        assertEquals("p" + (Shortcuts.SLOTS - 1) + "/.A", slots[Shortcuts.SLOTS - 1]);
    }

    @Test
    public void moveSwapsNeighboursAndStaysInTheGrid() {
        String[] slots = Shortcuts.decode(MAPS + "\n" + RADIO);
        assertTrue(Shortcuts.move(slots, 0, 1));
        assertEquals(RADIO, slots[0]);
        assertEquals(MAPS, slots[1]);
        assertFalse(Shortcuts.move(slots, 0, -1));
        assertFalse(Shortcuts.move(slots, Shortcuts.SLOTS - 1, 1));
        assertEquals(RADIO, slots[0]);
    }

    @Test
    public void frontPutsTheFrontRowFirstAndKeepsTheRest() {
        String waze = "com.waze/.FreeMapAppActivity";
        String spotify = "com.spotify.music/.MainActivity";
        String[] current = Shortcuts.decode(MAPS + "\n\n" + spotify + "\n" + RADIO);
        String[] slots = Shortcuts.front(current, Arrays.asList(RADIO, waze, spotify));
        assertEquals(RADIO, slots[0]);
        assertEquals(waze, slots[1]);
        assertEquals(spotify, slots[2]);
        assertEquals(MAPS, slots[3]);
        assertEquals("", slots[4]);
    }

    @Test
    public void frontSkipsAppsThatAreNotThere() {
        String[] slots = Shortcuts.front(Shortcuts.decode(MAPS), Arrays.asList(RADIO));
        assertEquals(RADIO, slots[0]);
        assertEquals(MAPS, slots[1]);
    }

    @Test
    public void radioMatchPrefersTheRadiosOwnName() {
        assertEquals(2, Shortcuts.radioMatch("Radio"));
        assertEquals(2, Shortcuts.radioMatch(" FM "));
        assertEquals(1, Shortcuts.radioMatch("TuneIn Radio"));
        assertEquals(0, Shortcuts.radioMatch("Spotify"));
        assertEquals(0, Shortcuts.radioMatch(null));
    }

    @Test
    public void bluetoothMatchPrefersTheScreensOwnName() {
        assertEquals(2, Shortcuts.bluetoothMatch("Bluetooth"));
        assertEquals(2, Shortcuts.bluetoothMatch(" BT Music "));
        assertEquals(1, Shortcuts.bluetoothMatch("Bluetooth Settings"));
        assertEquals(0, Shortcuts.bluetoothMatch("Radio"));
        assertEquals(0, Shortcuts.bluetoothMatch(null));
    }

    @Test
    public void setupHomesAreNotTheCarLauncher() {
        assertTrue(Shortcuts.isSetupHome("com.android.settings", "com.android.settings.FallbackHome"));
        assertTrue(Shortcuts.isSetupHome("com.android.provision", "com.android.provision.DefaultActivity"));
        assertTrue(Shortcuts.isSetupHome("com.google.android.setupwizard", "com.google.android.setupwizard.SetupWizardActivity"));
        assertFalse(Shortcuts.isSetupHome("com.android.launcher3", "com.android.launcher3.Launcher"));
        assertFalse(Shortcuts.isSetupHome("com.syu.launcher", "com.syu.launcher.LauncherActivity"));
    }

    @Test
    public void positionedKeepsEachFirstSlotInPlace() {
        String waze = "com.waze/.FreeMapAppActivity";
        String spotify = "com.spotify.music/.MainActivity";
        String bluetooth = "com.head.bt/.BtActivity";
        // Maps is not installed: its slot stays empty instead of Waze moving up.
        String[] slots = Shortcuts.positioned(java.util.Arrays.asList("", waze, spotify, bluetooth),
                java.util.Arrays.asList(RADIO, waze, MAPS));
        assertEquals("", slots[0]);
        assertEquals(waze, slots[1]);
        assertEquals(spotify, slots[2]);
        assertEquals(bluetooth, slots[Shortcuts.BLUETOOTH_SLOT]);
        assertEquals(RADIO, slots[4]);
        assertEquals(MAPS, slots[5]);
        assertEquals(Shortcuts.SLOTS, slots.length);
    }
}
