<p align="center">
  <img src="branding/store/drivxfnx-play-store-512.png" alt="Drivxfnx logo" width="160" height="160">
</p>

# Drivxfnx

Android Auto and Apple CarPlay receiver with synced lyrics: turns an Android tablet or car
head unit into a display for your phone.

## Features

- **Android Auto over USB or Wi-Fi.** Plug the phone into the tablet/head unit (USB,
  Android Open Accessory), or connect wirelessly (Android Auto's head unit server,
  native wireless, Wi-Fi Direct, wireless dongles). Tested most on one head unit (Topway / FILIX,
  Android 10): over USB, and with the head unit server over the phone's hotspot. Native wireless
  did not connect there. It also ran on two older units (Allwinner T3, Android 8.1), where the app
  stood still for 1 to 4 seconds at times. The other ways come from Open Headunit and are not tested here.
- **Apple CarPlay (experimental).** Over USB or without a cable, on head units that can sign for
  it. See [What CarPlay needs](#what-carplay-needs).
- **Home screen.** The song with its cover, lyrics and buttons, the weather and your favorite
  apps. On head units whose firmware allows app windows, an app can open beside the song.
- **Synced lyrics strip.** Shows the current line of the song playing on the phone
  (e.g. Spotify) in a compact pill over Android Auto. Lyrics come from
  [LRCLIB](https://lrclib.net) and [LRC.RED](https://lrc.red); where a song has a time for
  every word, the line fills up as it is sung. Lines wrap and shrink instead of being cut
  off, and a button shows or hides the strip.
- **Settings.** Resolution, DPI, night mode, screen margins, audio, automation
  (auto-start on boot or when a phone is plugged in) and lyrics: mode (off / current
  line / two lines), sources (who is asked first), position (media card / top centre / bottom centre) and timing
  offset (−3 s … +3 s).
- **Updates.** "Check for updates" in the settings downloads a new version in the app and opens Android's
  installer. A new main version, such as 2.0.0, opens its page on GitHub instead. Below Android 7 the browser
  downloads the APK. If an old browser cannot do that, use a USB stick.

## What CarPlay needs

- **An Apple signer.** An iPhone shows CarPlay only on a unit that signs with an Apple certificate.
  Drivxfnx does not contain one. It uses the Apple chip that some head units have, or a certificate
  and key that you import.
- **Android 5.0 or later** on the head unit.

Over USB:

1. In Settings, set **Projection platform** to **Android Auto & Apple CarPlay** or **Apple CarPlay**.
2. Tap **Apple signer** to test the chip. No chip: use **Import certificate and key**.
3. Turn on **Native CarPlay over USB**, then tap **Save**.
4. Plug in the iPhone and accept its questions.

Without a cable, after steps 1 to 3 above:

1. Put the head unit on a Wi-Fi network or phone hotspot that the iPhone can join too.
2. Turn on **Wireless CarPlay**. With an imported certificate it is already on.
3. On the iPhone, open **Settings**, then **Wi-Fi**, join the same network and leave **Auto-Join** on. You do this once for
   each network.
4. Connect the iPhone to the car's Bluetooth. CarPlay starts by itself.
5. A newly paired iPhone needs the network's password from the app. If CarPlay has not started after about 40 seconds, a box on
   the home screen asks for it. Type it once for each network.

Good to know:

- Tested with one iPhone on one head unit (Topway / FILIX, Android 10). Other units may not work.
- Siri and phone calls have had one short test, over USB. The app does not send the head unit's own
  microphone to the iPhone yet.
- The app sends that password to the iPhone over Bluetooth, for that network only. To change it, open **Wi-Fi password for the
  iPhone** in the app's settings.
- Keep the iPhone's own Personal Hotspot off. Wireless CarPlay did not start over it, so the head unit needs another
  Wi-Fi or another phone's hotspot.
- A VPN or ad blocker on the head unit, such as AdGuard, can stop CarPlay. Exclude Drivxfnx in it.
- Open Headunit names iOS 17 or later. Older versions are not tested here.
- A USB CarPlay box needs no Apple signer. This way is not tested.

## Safety and privacy

- Set the app up while parked. The app tells Android Auto and CarPlay that no driving limits apply,
  so your phone may not lock its keyboard while you drive.
- Use a Wi-Fi network you trust, such as your own hotspot. With wireless Android Auto on, another
  device on the same network can connect to the head unit as if it were your phone.
- No account, no ads, no tracking. The [privacy policy](PRIVACY.md) says what is sent where, and
  how to switch it off.

## Credits & license

Drivxfnx is a modified version of [Open Headunit](https://github.com/andreknieriem/headunit-revived)
by André Rinas, changed since December 2026. Open Headunit continues
[Headunit](https://github.com/mikereidis/headunit) by Michael Reid.

Licensed under the GNU Affero General Public License v3.0 (AGPL-3.0). See
[LICENSE](LICENSE) and
[COPYRIGHT_MICHAEL_REID_GPLv3AFFERO.txt](COPYRIGHT_MICHAEL_REID_GPLv3AFFERO.txt).

Fonts: [Inter](https://github.com/rsms/inter) by Rasmus Andersson, SIL Open Font License 1.1
(see `branding/fonts/Inter-LICENSE.txt`).
Icons: [Material Symbols](https://github.com/google/material-design-icons) (Rounded) by Google,
Apache License 2.0. Weather: [Open-Meteo](https://open-meteo.com) (CC BY 4.0).
Liquid glass: [Liquid Glass for Android](https://github.com/QWEA0/Liquid-Glass-Android),
Copyright (c) 2025-2026 pandadog, MIT License (see [LICENSE-LiquidGlass.txt](LICENSE-LiquidGlass.txt)).
CarPlay: based on [LIVI](https://github.com/f-io/LIVI) by Lasse Heitgres (GPL-3.0-or-later), with
parts from [xcertplay](https://github.com/shilapi/xcertplay) and
[DiPlay](https://github.com/shihabal3amri/DiPlay) (both GPL-3.0) and
[CarLink](https://github.com/F-e-n-y-x/CarLink) (AGPL-3.0).
Map: [Leaflet](https://leafletjs.com) (BSD) and [OpenStreetMap](https://www.openstreetmap.org/copyright)
contributors (ODbL). Video and USB: [FFmpeg](https://ffmpeg.org) and [libusb](https://libusb.info)
(LGPL-2.1). Lyrics: [LRCLIB](https://lrclib.net) and [LRC.RED](https://lrc.red).
All libraries and their licences: [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md).

Android Auto is a trademark of Google LLC. Apple, CarPlay, iPhone and Siri are trademarks of
Apple Inc. Drivxfnx is an independent project. It is not affiliated with, certified or endorsed by
Google or Apple.

[Privacy policy](PRIVACY.md) · [Terms of use](TERMS.md)
