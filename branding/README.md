# Drivxfnx app icon — concept 2 "Road to sound wave"

Charcoal `#111418` · off-white dashes `#F3F5F8` · signal orange accent `#FF6B2C`

## Drop into your Android project

Copy `android/res/` over `app/src/main/res/` (merge folders). Then in `AndroidManifest.xml`:

```xml
<application
    android:icon="@mipmap/ic_launcher"
    android:roundIcon="@mipmap/ic_launcher_round" … >
```

| File | What it is |
|---|---|
| `drawable/ic_launcher_background.xml` | Background layer: solid charcoal, full 108 dp |
| `drawable/ic_launcher_foreground.xml` | Foreground layer: transparent, art inside the 66 dp safe circle |
| `drawable/ic_launcher_monochrome.xml` | Monochrome layer for Android 13+ themed icons |
| `mipmap-anydpi-v26/ic_launcher*.xml` | Adaptive icon (Android 8+), ties the three layers together |
| `mipmap-*dpi/ic_launcher*.png` | Legacy PNGs for Android 7.1 and older (48–192 px) |

## Play Store

`store/drivxfnx-play-store-512.png`: 512 × 512, 32-bit PNG, full square. Play adds the rounded corners and shadow itself.

## Masters

`svg/`: foreground, background, monochrome and store artwork as SVG on the 108-unit grid, for editing or re-export.

## Changing the accent

Replace `FF6B2C` in `ic_launcher_foreground.xml` and the SVGs: cyan `22E0FF` or lime `C4F23A`. Re-export the PNGs from `svg/store-512.svg`.
