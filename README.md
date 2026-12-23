<p align="center">
  <img src="branding/store/drivxfnx-play-store-512.png" alt="Drivxfnx logo" width="160" height="160">
</p>

# Drivxfnx

Android Auto receiver app with synced lyrics: turns an Android tablet or car head unit
into an Android Auto display for your phone.

## Features

- **Android Auto over USB or Wi-Fi.** Plug the phone into the tablet/head unit (USB,
  Android Open Accessory), or connect wirelessly (Android Auto's head unit server,
  native wireless, Wi-Fi Direct, wireless dongles).
- **Synced lyrics strip.** Shows the current line of the song playing on the phone
  (e.g. Spotify) in a compact pill over Android Auto. Lyrics come from
  [LRCLIB](https://lrclib.net); lines wrap and shrink instead of being cut off, and a
  button shows or hides the strip.
- **Settings.** Resolution, DPI, night mode, screen margins, audio, automation
  (auto-start on boot or when a phone is plugged in) and lyrics: mode (off / current
  line / two lines), position (media card / top centre / bottom centre) and timing
  offset (−3 s … +3 s).

Android Auto only. CarPlay needs Apple's MFi hardware and isn't a goal of this fork.

An iPhone can mirror its screen instead (Settings → **AirPlay mirroring**, off by default): picture
and sound, no touch control. The picture shows only while the car is parked unless you change that.
Not yet tested with an iPhone.

## Credits & license

Drivxfnx is based on [Open Headunit](https://github.com/andreknieriem/headunit-revived)
by André Rinas, which continues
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
AirPlay mirroring: [UxPlay](https://github.com/FDH2/UxPlay) (GPL-3.0), libplist (LGPL-2.1+) and
OpenSSL (Apache-2.0), see `app/src/main/cpp/airplay/README.md`.
Home map: the Google Maps app's own widget, hosted on the home screen (no API key).

Android Auto is a trademark of Google LLC. Drivxfnx is an independent project and is not
affiliated with or endorsed by Google.

[Privacy policy](PRIVACY.md) · [Terms of use](TERMS.md)
