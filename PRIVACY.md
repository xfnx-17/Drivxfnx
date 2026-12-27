# Privacy Policy for Drivxfnx

**Last updated:** December 27, 2026

Drivxfnx (package name `com.xfnx.drivxfnx`) is a free, open-source app published at https://github.com/xfnx-17/Drivxfnx. It is based on Open Headunit by André Rinas, who does not publish this app.

## In short

- No account, no ads, no analytics. The Drivxfnx project runs no servers and receives no data from the app.
- Lyrics and dashboard weather contact outside services. Both are on from the start, and you can switch each one off in Settings. The map for picking a place and the check for updates each contact one too, but only when you open or tap them.
- Use wireless Android Auto and CarPlay on a network you trust, such as your own hotspot, and install only apps you trust on the unit.

## What leaves the device

- **Lyrics (LRCLIB, lrclib.net):** the title, artist, album and length of the song from Android Auto or CarPlay are sent to look up lyrics. Turn off: Settings, Lyrics, Off.
- **Lyrics (LRC.RED, lrc.red):** the title and artist of the song are sent when LRCLIB has no synced lyrics for it or does not answer, or before LRCLIB is asked if you choose so. Turn off: Settings, Lyrics, Sources, LRCLIB only.
- **Weather (Open-Meteo, open-meteo.com):** the unit's location, rounded to about 1 km, is sent every 30 minutes while the dashboard is on the screen and location permission is granted. Turn off: Settings, Weather on the dashboard.
- **Town name:** with weather on, Android's own geocoder turns the same rounded location into a town name. On units with Google services, Google provides it.
- **Map (OpenStreetMap, openstreetmap.org):** when you open the map to pick a place, the map images for the area shown are downloaded, which reveals that area.
- **Updates (GitHub, github.com):** when you tap "Check for updates", the app asks GitHub for the list of Drivxfnx versions. If you then choose to download one, it comes from GitHub too. The app never checks by itself.
- **Your phone:** Android Auto on the phone receives your taps and button presses, the unit's Bluetooth address and screen size, the car and unit names set in the app, whether it is day or night, and microphone audio while it asks for it (voice commands, calls). It also receives the unit's GPS position, unless you turn off "Use this unit's GPS in Android Auto". When the unit makes the Wi-Fi network for wireless Android Auto, the phone receives its name and password.
- **Your iPhone:** CarPlay on the iPhone receives the unit's name, app version, Bluetooth address and screen size, whether it is day or night, and your taps and button presses. With wireless CarPlay on, it also receives the name of the Wi-Fi network the unit is on, and its password if you saved it in the app. It does not receive the unit's location or microphone.
- **USB CarPlay box (optional):** receives your taps, and microphone audio while it asks for it.
- **Google Play services:** the optional Nearby connection mode uses Google's Nearby library, under Google's privacy policy.

Like any website, the outside services see the unit's internet address. Requests carry the app name and version, and the map also sends the unit's language. Requests to LRC.RED also carry the address of the app's GitHub page and an email address of the Drivxfnx project, because LRC.RED asks for them. No name, account or device ID of yours is added, and the map keeps no cookies.

## What others near the unit can reach

- **Same network:** with wireless Android Auto on, another device on the same network can connect to the unit as if it were your phone. For wireless CarPlay, a new iPhone is accepted only within 5 minutes after it connected over Bluetooth, and not while CarPlay is running.
- **Second screen (off from the start):** its network stream has no password and no encryption, so others on the same network can watch that picture.
- **Other apps on the unit:** they can see that a phone is connected, but not which one, and can start or end a connection. Changing settings or exporting logs needs "Allow external configuration", which is off from the start. The song that plays is given to Android as in any music app, so the system and apps with notification access can read it.
- **Apps you pick under "Share navigation with apps":** they receive road names, distances and the arrival time from Android Auto. No app is picked from the start.

## What stays on the device

- Settings, including names and passwords of the Wi-Fi networks used for wireless Android Auto and CarPlay.
- For CarPlay: the keys that pair the unit with your iPhone, the iPhone's serial number and Bluetooth address, and a certificate and key if you import them.
- The last known location (for sunrise and sunset), any places you save for dark mode, the last forecast and the last song with its cover.
- Log files. They can contain song titles, lyrics, phone names, Wi-Fi names, and Bluetooth and network addresses. They leave the device only when you share them, so check them before posting them publicly.
- Settings backups, if you make one. They contain hotspot and Wi-Fi Direct passwords, your saved places, the apps you hid from the app list, and Bluetooth and network addresses, so keep them private. The Wi-Fi passwords for CarPlay are left out of backups and logs.

The app is excluded from Android's cloud backup. Voice audio is not saved.

## Permissions

You can refuse each of these. The app works without it, except for the function named here.

- **Microphone:** voice commands and calls through Android Auto or a USB CarPlay box.
- **Location:** weather, sunrise and sunset, dark mode places, GPS for the phone, speed on the home screen, and Wi-Fi and Bluetooth discovery, for which Android asks for it. "Allow all the time" is optional.
- **Bluetooth, Wi-Fi, USB, nearby devices:** finding and connecting your phone.
- **Notifications:** shows that a connection is running.
- **Display over other apps:** opens the car screen on top of other apps, and shows the floating button.
- **Modify system settings (optional):** turns the hotspot on, and changes the screen brightness from the home screen.
- **Storage (Android 10 and older, optional):** settings backups, exported logs and your own loading picture.
- **Notification access (optional):** reads which media app is playing. Notifications are not read.
- **Install unknown apps (optional):** opens Android's installer with an update you downloaded in the app. Android asks you before it installs anything.
- **VPN (optional):** a VPN inside the unit that carries no traffic. It is used for Android Auto on the unit itself without internet, or if you turn on "Keep the offline VPN up while connected". Other apps have no internet while it is on.
- **Device admin (optional):** turns the screen off when the car's power goes away.
- **System log (optional, Android 12 and older):** reads the steering wheel buttons of some cars. It can be granted only with a computer.
- **Shizuku, root or the unit's own debugging port (optional):** Wi-Fi functions that some head units block for normal apps, and switching off the maker's own phone apps if you choose that.

The home screen reads the list of apps on the unit so that you can open them. The list is not sent anywhere. When an app you opened beside the song card has ended, the home screen also closes what is left of it in the background. The app starts with the unit only if it is your home app, or if you turn on an automatic start or the floating button.

## Deleting your data

Android Settings, Apps, Drivxfnx, Storage, Clear data removes everything in the app's private storage. So does uninstalling. Delete log files or settings you exported to a shared folder yourself. Your phone keeps its own entry for the car: remove it in the phone's Android Auto, CarPlay or Bluetooth settings. The project holds no data about you, so there is nothing to request from it.

## Children

The app is meant for drivers. It has no accounts and does not knowingly collect data about children.

## Changes and contact

Changes appear in this file with a new date. Questions: https://github.com/xfnx-17/Drivxfnx/issues (public, so do not post personal data).
