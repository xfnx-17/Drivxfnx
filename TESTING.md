# Daily setup in the car: Headunit Server over the phone's hotspot

This is the main way to use Drivxfnx wirelessly. The head unit joins your phone's hotspot,
Android Auto's "head unit server" on the phone accepts the connection, and lyrics/weather use
the hotspot's internet.

## One-time setup

1. Phone: unlock Android Auto developer settings: Android Auto settings → tap **Version**
   ~10 times → confirm.
2. Phone: turn on the **hotspot** (Settings → Connections → Mobile Hotspot and Tethering).
   2.4 GHz or 5 GHz both work; 5 GHz gives a smoother picture if the head unit supports it.
3. Head unit: Android **Settings → Wi-Fi** → join the phone's hotspot once and let it
   remember the password (auto-connect on).
4. Drivxfnx: nothing to set. With **Settings → Wireless → Advanced / experimental** off
   (the default), wireless is always Headunit Server on the phone's hotspot, and Drivxfnx
   never turns on the head unit's own hotspot.

## Every drive

1. Phone: hotspot on (many phones can turn it on automatically when the car's Bluetooth
   connects).
2. Phone: Android Auto settings → **⋮** → **Start head unit server**.
3. Head unit: the home screen's Android Auto bar shows the steps:
   - **Waiting for phone hotspot**: the head unit isn't on Wi-Fi yet. Tap **Wi-Fi** to
     open Wi-Fi settings.
   - **Start head unit server on your phone**: on the hotspot, searching for the phone.
     Drivxfnx keeps retrying by itself.
   - **Connecting…**, then **Connected — tap to open**.

## Using the head unit's Wi-Fi for something else (updates)

Quick settings (swipe the rail's grabber) → **Pause wireless**. Drivxfnx stops searching and
the bar says **Wireless paused**. Tap the bar (or the toggle) to resume.

## Home map card (Google Maps widget)

The home's middle row splits into now playing + a live map by hosting the Google Maps app's own
widget ("Nearby Traffic"), the way a stock launcher does. No API key is needed.

1. Make sure Google Maps is installed and signed in on the head unit.
2. On the home screen tap **Add map** (top right of the song card). Only Google Maps' widgets
   are offered; "Nearby Traffic" is first.
3. Android asks "Create widget and allow access?" → **Create**. (Tick "Always allow" to skip
   this next time.)
4. If the map says "Maps needs your location": tap it → Settings → set Google Maps' location
   to **Allow all the time**.

Tap the map to open Google Maps. Long-press it to change or remove the widget. Without Google
Maps or a bound widget, the song card takes the full row. The widget stays bound after a reboot.

### How does another launcher show Google Maps? (adb)

An app can't list other apps' widgets, so this needs adb (USB or wireless debugging on the
head unit):

1. Show Google Maps on the stock launcher's home screen.
2. On the PC: `adb shell dumpsys appwidget > appwidget.txt`
3. Open `appwidget.txt` and search for `com.google.android.apps.maps`:
   - Under **Hosts**, a host whose package is the stock launcher with a widget whose provider is
     `com.google.android.apps.maps/...` means it hosts a Google Maps widget (the same thing
     Drivxfnx does). The provider name (e.g. `TrafficWidgetProvider`) says which one.
   - No Google Maps provider under any host while the map is on screen means the launcher embeds
     Google Maps some other (system-only) way.
4. Send me `appwidget.txt` if it's unclear.

## Bringing back the other modes

Settings → Wireless → **Advanced / experimental** on → Save. Native wireless, Wireless Helper,
the head unit hotspot options and the Self Mode button come back, with the choices you had
before. Turning it off again goes back to Headunit Server.

# Testing Drivxfnx without a head unit (emulator + phone over Wi-Fi protocol)

This runs a full Android Auto session from a real phone into Drivxfnx running in the
Android Studio emulator. The phone's Android Auto "head unit server" listens on TCP
port 5277; `adb forward` exposes that port on the PC, and the emulator reaches the PC
at the special address `10.0.2.2`.

What this tests: handshake, TLS, video, audio, touch (mouse), media metadata, UI and
settings.
What it does NOT test: USB/AOA (the Windows emulator can't take over a USB device),
plug-in auto-start, Bluetooth, Native wireless mode, real head-unit performance.

## One-time setup

1. Build the app:
   ```
   ./gradlew assembleGithubDebug
   ```
2. Have an emulator (AVD). Tested with `Pixel_4`, Android 16, Google Play image.
3. Phone: enable USB debugging and connect it to the PC.
4. Phone: unlock Android Auto developer settings: Android Auto settings →
   tap **Version** ~10 times → confirm.

## Every test session

Device names below are examples; check yours with `adb devices`
(the emulator is usually `emulator-5554`).

1. Start the emulator (separate terminal, it keeps running):
   ```
   "%LOCALAPPDATA%\Android\Sdk\emulator\emulator.exe" -avd Pixel_4
   ```
2. Install / update Drivxfnx on the emulator:
   ```
   adb -s emulator-5554 install -r app\build\outputs\apk\github\debug\com.xfnx.drivxfnx_<version>_debug.apk
   ```
3. Drivxfnx is on Headunit Server by default (Advanced / experimental off), so there is
   nothing to set.
4. Phone: Android Auto settings → **⋮** → **Start head unit server**.
5. Forward port 5277 from the PC to the phone (resets whenever the phone is unplugged):
   ```
   adb -s <PHONE_SERIAL> forward tcp:5277 tcp:5277
   adb -s <PHONE_SERIAL> forward --list
   ```
6. Tell Drivxfnx to connect. The `headunit://connect` link connects straight to
   `<ip>:5277`, whatever the Wireless Mode setting is:
   ```
   adb -s emulator-5554 shell am start -a android.intent.action.VIEW -d "headunit://connect?ip=10.0.2.2"
   ```
7. Allow the connection on the phone if asked. Android Auto appears in the emulator.

## Testing lyrics

Lyrics come from LRCLIB (lrclib.net), so the emulator/head unit needs internet.

### Settings (Drivxfnx → Settings → Audio → Lyrics, then **Save**)

- **Lyrics**: Off / Current line (default) / Two lines (next line dimmed).
- **Lyrics position**: Media card (default, inside the left music card) / Top centre /
  Bottom centre.
  You can also drag the lyrics (or their button) anywhere on the Android Auto picture;
  the spot is kept. Picking another position here puts them back on that preset.
- **Lyrics timing**: −3.0 s … +3.0 s in 0.1 s steps. "+" shows lines later.

Changes apply when you return to the projection screen.

### What to look for

1. Play a song with lyrics on the phone (e.g. "Usik" by Feby Putri).
2. Within a few seconds a dark pill shows the current line; ♪ during the intro and
   instrumental breaks. Lines switch instantly, no scrolling.
3. Long lines wrap to up to 3 lines and shrink (30 → 20 sp). Text is never cut off
   with "…". Extremely long lines show in two halves, one after the other.
4. The pill stays inside its zone (Media card: inside the Spotify card, below its
   logo row) and doesn't cover the play/skip buttons, Maps buttons or speed.
5. The 🎵 button at the pill's right end hides the lyrics; it stays (dimmed) in the
   same place. Tap again to show. Tapping the pill or button does nothing in
   Android Auto underneath.
6. Songs without lyrics show "No lyrics found" for 4 s, instrumentals "Instrumental",
   unsynced-only "Plain lyrics only"; then the pill hides until the next song.
7. Two lines mode: the next line appears dimmed and smaller below the current one.
8. Timing: if lines appear early/late, adjust **Lyrics timing** and re-check.
9. No lyrics? Long-press the 🎵 button: the pill shows the lookup status for 5 s
   (e.g. "No song info from phone yet", "No internet — is the head unit on your phone's
   hotspot?" (tap it to open Wi-Fi settings), "Connection/TLS error (check
   date/time)", "No match for …", "Found N lines") and retries a failed lookup. The same
   status is under Settings → Audio → Lyrics → **Lyrics status**.

### Checking from the PC

- Lookup results (always logged):
  ```
  adb -s emulator-5554 logcat -s OPENHU:I | findstr Lyrics
  ```
  Expect `Lyrics: now playing '<title>' by '<artist>' ...` then
  `Lyrics: found N synced lines ...` (or `no lyrics found`).
- Per-line timing logs appear only with Settings → Debug → Log Level = Debug.
- Screenshot to check layout:
  ```
  adb -s emulator-5554 exec-out screencap -p > shot.png
  ```

## Diagnosing in the car (no logcat)

- Stuck connection: if a step (e.g. "Your phone answered") lasts too long, the home
  screen banner says which step is stuck, what to try, and the last warning from the log.
- Debug log: Settings → Debug → Log Level → Verbose, reproduce the problem, then
  Settings → **Export Logs**. A copy is saved as `Download/Drivxfnx-log-<time>.txt`.

## Troubleshooting

- After reinstalling Drivxfnx, stop and restart the head unit server on the phone
  (or force-stop Android Auto). Otherwise the phone accepts the connection but never
  answers; logcat shows `Handshake: no peer bytes arrived before the opening version
  deadline`.
- `SocketTimeoutException: failed to connect to /10.0.2.2 (port 5277)` in logcat:
  the head unit server isn't running on the phone, or the `adb forward` is missing.
- Video is choppy: the emulator decodes in software; use 720p or lower.
- Watch the app log:
  ```
  adb -s emulator-5554 logcat -s OPENHU
  ```
