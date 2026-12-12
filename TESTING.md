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
3. In Drivxfnx on the emulator (first time only): **Settings → Wireless Connection →
   Wireless Mode → Headunit Server → Save**.
   The default (Native) keeps trying Wi-Fi Direct, which the emulator can't do.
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
   (e.g. "No song info from phone yet", "No internet", "Connection/TLS error (check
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

## Lyrics over Bluetooth (Native wireless + head unit hotspot)

In Native wireless on the head unit's own hotspot, the unit has no internet. The phone can
share its mobile data over Bluetooth tethering; Drivxfnx sends lyrics requests over whichever
network Android has checked reaches the internet.

Phone:
1. Settings → Network & internet → Hotspot & tethering → **Bluetooth tethering** on.

Head unit:
1. Pair the phone with the head unit's **Android** Bluetooth (Android Settings → Bluetooth),
   not only with the car Bluetooth module/app.
2. Tap the gear next to the phone → turn on **Internet access**.
   Shortcut: Drivxfnx Settings → Audio → Lyrics → **Bluetooth settings**, or tap the lyrics
   pill while it says "No internet".
3. Check: long-press 🎵 → the second line says **"Internet via Bluetooth"**.

If it never works: export the log and look for `Bluetooth PAN check:`. "PAN profile NOT
supported" means this unit's Android Bluetooth can't do tethering (some units run car
Bluetooth on a separate module that Android doesn't control).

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
