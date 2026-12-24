# Privacy Policy for Drivxfnx

**Last updated:** December 24, 2026

Drivxfnx (package name `com.xfnx.drivxfnx`) is a free, open-source app published at https://github.com/xfnx-17/Drivxfnx. It is based on Open Headunit by André Rinas, who does not publish this app.

## In short

- No account, no ads, no analytics. The Drivxfnx project runs no servers and receives no data from the app.
- Lyrics and dashboard weather contact outside services, and both can be switched off in Settings. The map for picking a place does too, but only when you open it.

## What leaves the device

- **Lyrics (LRCLIB, lrclib.net):** the title, artist, album and length of the song from Android Auto or CarPlay are sent to look up lyrics. Turn off: Settings, Lyrics, Off.
- **Weather (Open-Meteo, open-meteo.com):** the unit's location, rounded to about 1 km, is sent every 30 minutes while the dashboard is shown and location permission is granted. Turn off: Settings, Weather on the dashboard.
- **Town name:** with weather on, Android's own geocoder turns the same rounded location into a town name. On units with Google services, Google provides it.
- **Map (OpenStreetMap, openstreetmap.org):** when you open the map to pick a place, the map images for the area shown are downloaded, which reveals that area.
- **Your phone:** Android Auto on the phone receives microphone audio while it asks for it (voice commands, calls), and the unit's GPS position if "GPS for Navigation" is on.
- **Your iPhone:** CarPlay on the iPhone receives the unit's name, app version, Bluetooth address and screen size, and your taps and button presses. With wireless CarPlay on, it also receives the name and password of the Wi-Fi network the unit is on, so that it can join. It does not receive the unit's location or microphone.
- **USB CarPlay box (optional):** receives your taps, and microphone audio while it asks for it.
- **Google Play services:** the optional Nearby connection mode uses Google's Nearby library, under Google's privacy policy.

Like any website, these services see the unit's internet address. Lyrics and weather requests carry the app name and version, and the map sends the browser details of Android's web view, which can include the device model. No name, account or device ID is added.

## What stays on the device

- Settings, including names and passwords of the Wi-Fi networks used for wireless Android Auto and CarPlay. The CarPlay Wi-Fi password is left out of log files and settings backups.
- For CarPlay: the keys that pair the unit with your iPhone, the iPhone's serial number and Bluetooth address, and a certificate and key if you import them.
- The last known location (for sunrise and sunset), any places you save for dark mode, the last forecast and the last song with its cover.
- Log files. They can contain song titles, lyrics, phone names, Wi-Fi names, and Bluetooth and network addresses. They leave the device only when you share them, so check them before posting them publicly.

The app is excluded from Android's cloud backup. Voice audio is not saved.

## Permissions

- **Microphone:** voice commands and calls through Android Auto or a USB CarPlay box.
- **Location:** weather, sunrise and sunset, dark mode places, GPS for the phone, and Wi-Fi and Bluetooth discovery, for which Android asks for it. "Allow all the time" is optional.
- **Bluetooth, Wi-Fi, USB:** finding and connecting your phone.
- **Notification access (optional):** reads which media app is playing. Notifications are not read.
- **Shizuku or root (optional):** Wi-Fi functions that some head units block for normal apps.

## Deleting your data

Android Settings, Apps, Drivxfnx, Storage, Clear data removes everything in the app's private storage. So does uninstalling. Delete log files or settings you exported to a shared folder yourself. The project holds no data about you, so there is nothing to request from it.

## Children

The app is meant for drivers. It has no accounts and does not knowingly collect data about children.

## Changes and contact

Changes appear in this file with a new date. Questions: https://github.com/xfnx-17/Drivxfnx/issues (public, so do not post personal data).
