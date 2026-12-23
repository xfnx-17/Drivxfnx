# AirPlay mirroring receiver

Lets an iPhone mirror its screen to Drivxfnx. This is screen mirroring, not CarPlay. It is built into
the `github` flavour only, for arm64-v8a, armeabi-v7a and x86_64, and runs in the app's `:airplay`
process.

| Folder | What | Version | Licence |
|---|---|---|---|
| `uxplay/` | `lib/` of [UxPlay](https://github.com/FDH2/UxPlay), without `dns_sd/` and the CMake files | commit `026f9ba0a59d41002958e32f594c50d4be12c687` | GPL-3.0 as a whole (`uxplay/LICENSE`); many files LGPL-2.1+, `llhttp` MIT, see each file's header |
| `libplist/` | [libplist](https://github.com/libimobiledevice/libplist) sources needed by UxPlay | commit `f41b1ea` | LGPL-2.1+ (`libplist/COPYING.LESSER`) |
| `openssl/` | headers and static `libcrypto.a` of [OpenSSL](https://github.com/openssl/openssl) | 3.5.10 | Apache-2.0 (`openssl/LICENSE.txt`) |
| `airplay_bridge.cpp` | JNI layer | Drivxfnx | AGPL-3.0 |

The third-party sources are unmodified. `dnssd_mdnsd.c` is compiled with `gethostname` replaced,
because Android answers `localhost` there. AGPL-3.0 section 13 allows this combination with GPL-3.0 code.

UxPlay contains `playfair`, a reverse-engineered part of Apple's FairPlay pairing. Apple has not
approved it, and an iOS update can stop it from working.

## Updating

- UxPlay: replace `uxplay/` with the new `lib/`, then compare `raop.h`'s callbacks with the bridge.
  The library calls several of them without a null check.
- OpenSSL: run `build-openssl.sh <unpacked source> <NDK>` on Linux. It writes all three libraries and the headers.
