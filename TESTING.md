# Testing MyLink without a head unit (emulator + phone over Wi-Fi protocol)

This runs a full Android Auto session from a real phone into MyLink running in the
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
2. Install / update MyLink on the emulator:
   ```
   adb -s emulator-5554 install -r app\build\outputs\apk\github\debug\com.mylink.headunit_4.2.0_debug.apk
   ```
3. In MyLink on the emulator (first time only): **Settings → Wireless Connection →
   Wireless Mode → Headunit Server → Save**.
   The default (Native) keeps trying Wi-Fi Direct, which the emulator can't do.
4. Phone: Android Auto settings → **⋮** → **Start head unit server**.
5. Forward port 5277 from the PC to the phone (resets whenever the phone is unplugged):
   ```
   adb -s <PHONE_SERIAL> forward tcp:5277 tcp:5277
   adb -s <PHONE_SERIAL> forward --list
   ```
6. Tell MyLink to connect. The `headunit://connect` link connects straight to
   `<ip>:5277`, whatever the Wireless Mode setting is:
   ```
   adb -s emulator-5554 shell am start -a android.intent.action.VIEW -d "headunit://connect?ip=10.0.2.2"
   ```
7. Allow the connection on the phone if asked. Android Auto appears in the emulator.

## Troubleshooting

- After reinstalling MyLink, stop and restart the head unit server on the phone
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
