# Glass TV Car Edition

A dashboard for Android car head units (built for 1280x720 landscape touchscreens and 2 GB of RAM), on frosted
glass: pale by day, dark at night:

- a rail on the left: the car's own launcher, music, navigation, all apps, Settings;
- the time and date along the top, then a small floating dock (Maps, Waze, Spotify, the head unit's Bluetooth
  screen, all apps; each only when it is installed) and the day/night button;
- a strip under them: the **weather** where the car is (now, today's high and low, or the chance of rain) and
  the day's five **prayer times**, the next one lit; tap the prayer times for the whole day, Imsak to Isyak;
- three cards: **speed** (from the GPS), **music** (opens the music app; ⏮ ⏯ ⏭ control whatever is playing,
  as the steering wheel buttons do) and **navigation**: a live map that follows the car (tap it to open Waze or
  Google Maps);
- a dock of eight app shortcuts, starting with the car's radio, Waze and Spotify when they are installed.

## What it leaves alone

- The car's own launcher is never disabled. Glass TV Car can be *chosen* as Home (Android asks when you press
  Home, or Settings → Apps → Default apps → Home app); choosing the car's launcher again, or uninstalling
  Glass TV Car, puts everything back. The rail's first button opens the car's launcher at any time.
- It asks for **location** on screen, for the speedometer, the prayer times and the weather. The GPS is read only
  while the dashboard is in front; the last place is kept so prayer times show before a new fix. The car's own speed would need the MCU or CAN bus, which it does not touch.
- It runs no background or accessibility service, changes no setting, disables and uninstalls nothing, and
  doesn't touch the MCU, the radio, the reversing camera, the steering wheel keys or any vehicle service.
- Its network use is the weather and the map, only while the dashboard is in front. The weather comes every 30
  minutes from [Open-Meteo](https://open-meteo.com) (free, no account), asked with the place rounded to about a
  kilometre; with no internet the last weather stays, marked with its age.
- The map's tiles come from OpenStreetMap's own server, under its
  [tile usage policy](https://operations.osmfoundation.org/policies/tiles/): only the tiles on screen, never an
  area ahead of time; the app names itself in its requests; each tile is kept on disk as long as the server says
  (7 days at least, up to 50 MB in all) and checked again with its ETag after that; "© OpenStreetMap
  contributors" is always on the map. Roads already driven draw without the network; elsewhere, offline, the map
  shows the coarser tiles it has, and a chip says **Offline · saved map**.
- The prayer times are worked out on the head unit, with no network. In Malaysia (time zone Kuala Lumpur or
  Kuching) they follow JAKIM's rules (Subuh and Isyak at 18°, Shafi'i Asar), checked against JAKIM's 2026
  e-Solat tables for WLY01 and SGR01: each time is the same minute or up to two minutes later, and on about one
  day in twenty a minute early. In Singapore, Brunei and Indonesia Fajr is at 20°; elsewhere the Muslim World
  League's rules. For an exact time, your zone's official table wins.
- **Notification access** is optional, and only the person can switch it on (Settings → Apps & notifications →
  Special app access → Notification access → *Glass TV Car: song and directions*). With it, the music card
  shows the song playing (title, artist, cover, progress; lyrics stay inside Spotify, which doesn't share them)
  and the navigation card shows the next turn, distance and arrival time from the notification Google Maps or
  Waze shows while navigating (after pressing **Start**; a route preview posts none). It keeps only that
  navigation notification and ignores every other one. Switching it off again stops both.

None of the TV steps in [AGENTS.md](../AGENTS.md) (debloat, cache cleaning) apply here.

## Using it

- **The map**: the car stays in the middle while the map moves under it; the zoom follows the speed (closer in
  town, further out above 60 and 90 km/h). **Drag** it to look around; the ◎ button brings it back to the car.
  The ⛶ button makes it **full screen**: the map is the backdrop, the cards make way, and the clock, weather,
  prayer times, rail and docks stay on top, on darker (or, by day, more frosted) glass. In full screen the arrow
  or compass button turns the map **with the car** (the road ahead pointing up, from the GPS direction above
  5 km/h) or keeps **north up**. **Hold** the map for its menu: the navigation app, and **Map info** (the Android
  version, the location providers, GPS satellites, the last fix and the map's cache), for head units without USB
  debugging. At night the map is darkened to match the glass.

- **Tap** a dock shortcut to open it; **hold** it to change, move or remove it; tap **Add app** to fill a slot.
- **Hold** the music or navigation card to pick its app.
- The arrow at the end of the floating dock hides it down to that one arrow; tap it again to bring the dock back.
- The day/night button cycles **Auto** (day glass 7:00 to 19:00 by the head unit's clock), **Day** and **Night**.
  It changes only how the dashboard looks, never the screen's brightness or any car setting.
- With animations switched off in Android's settings, buttons no longer shrink under the finger and the speed
  dial jumps instead of easing.
- The rail's first button (a car) opens the car's own launcher. The first tap asks which one it is; **hold** it to
  choose again. The house in the head unit's own top bar is Android's Home, which opens whatever is set as Home.
- If the app ever stops, the next start shows the error on screen, for head units without USB debugging.
- The radio shortcut is found by its name ("Radio", "FM"…) among the head unit's system apps, since its
  package differs from maker to maker. If it isn't found, add it from **Add app**.
- Speed is GPS speed: it can differ slightly from the car's own speedometer and needs a view of the sky.

## Building

Needs JDK 17 and Android SDK platform 34 with build-tools 34.0.0 (the same as the TV launcher).

```sh
cd car
./gradlew testDebugUnitTest assembleDebug lintDebug
```

The APK is `car/app/build/outputs/apk/debug/app-debug.apk` (about 120 KB). It needs Android 8 (API 26) or
newer and targets API 34. It has no AndroidX libraries; lint fails the build if any call needs a newer
Android than 8.

To install it later, use whatever sideloading the head unit allows (a USB stick and its file manager, or
`adb install` if its developer options offer it). Removing it is an ordinary uninstall, and nothing else on the
head unit changes.
