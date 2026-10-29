# AG Car Launcher

Shown on the head unit as **Premium Night-Map Car Dashboard UI**. Application id `com.agcar.launcher`, so it
installs next to Glass TV Car (`com.gathin.glasscar`, in [../car](../car)) and the car's own launcher without
replacing either.

Built for Android head units with Android 13 ("V13") firmware, 2 GB of RAM and a 1280x720 landscape touchscreen;
it runs on Android 8 (API 26) and newer. The design follows
[`reference/Premium Night-Map Car Dashboard UI.png`](../reference/).

**Installing on a head unit, step by step with pictures (Malay):** [PANDUAN-PASANG.md](PANDUAN-PASANG.md).
The APK is attached to the [v1.1 release](https://github.com/dausghzl18/AG-Car-Launcher/releases/tag/v1.1).

**New in 1.1:** the map loads on head units whose hotspot or SIM hands out IPv6 that goes nowhere. Tiles are
fetched over IPv4 first (`TileHttp`), the status pill says why the map is missing if it is (loading, no
internet, secure connection, refused, server error, or the head unit's clock off the GPS time), "saved map"
shows only when saved tiles are on screen, and Map info shows where tiles came from. Problems are logged
under the logcat tag `AGCarMap`. 1.1 installs over 1.0 and keeps its settings.

## The screen

- **The map** fills the screen behind everything: OpenStreetMap tiles drawn by the app itself (no map library),
  darkened at night, following the car from the GPS. Drag it to look around; ◎ brings it back; the arrow button
  turns it with the car or keeps north up. Hold it for Map info. If OpenStreetMap refuses the app, it moves to
  OSM France's Humanitarian tiles, with their credit.
- **Left**: the clock, the date and the place's name (from the head unit's geocoder when it has one, otherwise
  hidden); the weather (Open-Meteo) with today's high and low; the five prayer times, the next one in gold.
- **Right**: Bluetooth on/off, Wi-Fi connected or not, the supply voltage (only when Android reports a real
  9 to 16 V that changes, never from the MCU) and the GPS speed on a pill, a music card (song, cover and ⏮ ⏯ ⏭ with Notification
  access) and a navigation card (the next turn and what is left of the route, read from Google Maps' or Waze's
  own notification while navigating).
- **Bottom**: a neon blue Home (opens the car's own launcher; hold to choose it), six shortcuts (Maps, Waze,
  Spotify and Bluetooth always first, each in its own slot; one not installed opens its app store page), All
  apps, Settings, and **Auto / Malam (Siang)**. Text is in Malay, as in the reference.

Nothing on the screen is made up: with no GPS fix the speed shows "–", with no navigation notification the card
shows the navigation app and how to start it, and with no geocoder there is no place name.

## What it leaves alone

As Glass TV Car: no background or accessibility service, no setting changed, nothing disabled or uninstalled,
no MCU, CAN bus, radio, camera or vehicle service touched. It never makes itself Home: Android offers it as a Home
app and the person chooses. Uninstalling it puts everything back.

## Building

```sh
cd ag-car
./gradlew testDebugUnitTest assembleDebug lintDebug
```

The APK is `app/build/outputs/apk/debug/app-debug.apk`; the release copy is kept in
`../releases/AG-Car-Launcher-v1.1.apk`.
