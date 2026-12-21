# Code Index (Drivxfnx's own code)

*Last updated: 2026-12-21 (v0.2.11-test)*
*Scope: see `.claude/skills/code-deduplication/SKILL.md`. Upstream Open Headunit code is not indexed.*

Paths are relative to `app/src/main/java/com/andrerinas/openheadunit/`.

## Quick Reference

| Category | Count | Location |
|----------|-------|----------|
| Lyrics lookup and timing | 13 | lyrics/LrclibClient.kt, LyricsRepository.kt, LrcParser.kt, PlaybackClock.kt, LyricsMatchPolicy.kt, LyricsFailure.kt |
| Network choice (internet for lyrics/weather) | 7 | lyrics/LyricsNetworkPolicy.kt, lyrics/LyricsNetworks.kt |
| Lyrics on screen | 4 | lyrics/LyricsStripView.kt, lyrics/LyricsTextFit.kt |
| Dashboard data sources | 10 | main/dash/*Repository.kt, Weather.kt |
| Dashboard views and style | 18 | main/dash/DashboardView.kt, NowPlayingCard.kt, KaraokeLine.kt, QuickSheet.kt, DashStyle.kt, DashTokens.kt |
| Wireless (basic path, pause, bar status) | 12 | connection/wifi/BasicWirelessPolicy.kt, WirelessPausePolicy.kt, main/dash/WirelessPause.kt, main/dash/DashAaStatusPolicy.kt, main/SettingsPendingCopy.kt, utils/Settings.kt |
| Drivxfnx settings | 11 | utils/Settings.kt |
| Device state (radios, settings screens) | 4 | utils/DeviceStatus.kt |
| Logging and diagnostics | 8 | utils/AppLog.kt, AppLogRingBuffer.kt, LogExporter.kt, WifiSnapshot.kt, connection/StageStallPolicy.kt |

---

## Lyrics lookup and timing

| Function | Location | Does what | Params |
|----------|----------|-----------|--------|
| `LyricsRepository.init()` | lyrics/LyricsRepository.kt:85 | Keeps the app context; call once | `(context)` |
| `LyricsRepository.onTrack()` | lyrics/LyricsRepository.kt:91 | New song from the phone: lookup (cached, with retries) | `(title?, artist?, album?, durationSec?)` |
| `LyricsRepository.onPlayback()` | lyrics/LyricsRepository.kt:153 | Feeds playback position / playing state | `(positionMs?, isPlaying)` |
| `LyricsRepository.positionMs()` | lyrics/LyricsRepository.kt:161 | Current extrapolated song position | `()` |
| `LyricsRepository.retry()` | lyrics/LyricsRepository.kt:121 | Retries a failed lookup now | `()` |
| `LyricsRepository.reset()` | lyrics/LyricsRepository.kt:164 | Clears on disconnect | `()` |
| `LyricsRepository.state` | lyrics/LyricsRepository.kt:73 | StateFlow of the lookup state | — |
| `LyricsRepository.statusText()` / `statusWithNetwork()` | lyrics/LyricsRepository.kt:193,178 | Human status line (+ network line) | `(context, state)` |
| `LrclibClient.get()` / `search()` | lyrics/LrclibClient.kt:35,48 | LRCLIB HTTP get/search, bound to `networkProvider` (via `LyricsNetworks.open`) | `(track, artist[, album, durationSec])` |
| `LyricsMatchPolicy.pick()` | lyrics/LyricsMatchPolicy.kt:28 | Best LRCLIB candidate by duration/album | `(candidates, durationSec?, album?)` |
| `LrcParser.parse()` / `indexAt()` | lyrics/LrcParser.kt:17,44 | Parses LRC; line index at a position | `(lrc)` / `(lines, positionMs)` |
| `PlaybackClock` | lyrics/PlaybackClock.kt:10 | Position extrapolation from updates | `update/setPlaying/positionMs/reset` |
| `LyricsFailure.classify()` | lyrics/LyricsFailure.kt:33 | Exception → NO_INTERNET/TIMEOUT/CLOCK/TLS/HTTP/OTHER | `(e, nowMs)` |

## Network choice (internet for lyrics/weather)

| Function | Location | Does what | Params |
|----------|----------|-----------|--------|
| `LyricsNetworkPolicy.pick()` | lyrics/LyricsNetworkPolicy.kt:29 | Pure: validated default network first, else by transport order | `(candidates)` |
| `LyricsNetworks.snapshot()` | lyrics/LyricsNetworks.kt:21 | All Android networks as candidates | `(context)` |
| `LyricsNetworks.pick()` | lyrics/LyricsNetworks.kt:45 | Network that reaches the internet, or null | `(context)` |
| `LyricsNetworks.describe()` / `label()` | lyrics/LyricsNetworks.kt:50,56 | Log text / localized transport name | — |
| `LyricsNetworks.open()` | lyrics/LyricsNetworks.kt:75 | Opens a URL over the given network, else the system default; used by LrclibClient and WeatherRepository | `(url, network?)` |
| `LyricsNetworks.openWifiSettings()` | lyrics/LyricsNetworks.kt:79 | Opens Wi-Fi settings (join the phone's hotspot), via `DeviceStatus.openSettings` | `(context)` |
| `LyricsRepository.noInternet()` / `networkLine()` | lyrics/LyricsRepository.kt:182,184 | No usable network? / "Internet via …" line | `(context)` |

## Lyrics on screen

| Function | Location | Does what | Params |
|----------|----------|-----------|--------|
| `LyricsStripView` | lyrics/LyricsStripView.kt:44 | Pill over the projection; draggable; tap opens Wi-Fi when offline | view |
| `LyricsStripView.reloadSettings()` | lyrics/LyricsStripView.kt:151 | Re-reads mode/position/offset/drag | `()` |
| `LyricsStripView.consumesTouchAt()` | lyrics/LyricsStripView.kt:163 | Whether a touch belongs to the pill | `(x, y)` |
| `LyricsTextFit.fit()` / `splitHalves()` | lyrics/LyricsTextFit.kt:22,58 | Text size to fit N lines; split very long lines | — |

## Dashboard data sources

| Function | Location | Does what | Params |
|----------|----------|-----------|--------|
| `NowPlayingRepository.init()` / `song` | main/dash/NowPlayingRepository.kt:41,36 | Last/now playing song (persisted with art) | `(context)` |
| `NowPlayingRepository.onMetadata()` / `onPlaying()` / `onDisconnected()` | main/dash/NowPlayingRepository.kt:68,77,83 | Fed from AapService | — |
| `WeatherRepository.start()` / `stop()` / `weather` | main/dash/WeatherRepository.kt:47,61,43 | Open-Meteo weather for current location | `(context)` |
| `OpenMeteo.url()` / `parse()` / `icon()` / `iconTint()` | main/dash/Weather.kt:27,34,67,79 | Open-Meteo request/parse; weather code → icon | — |

## Dashboard views and style

| Function | Location | Does what | Params |
|----------|----------|-----------|--------|
| `DashboardView` + `Hooks` | main/dash/DashboardView.kt:47-59 | Home: rail, band, now playing, side column, AA bar | view |
| `DashboardView.setFavorites()` / `onBack()` | main/dash/DashboardView.kt:158,134 | Rail favorites; Back closes sheet/edit mode | — |
| `NowPlayingCard.setSong()` / `tick()` | main/dash/NowPlayingCard.kt | Now-playing card: karaoke current line + next dimmed; stacks below 720 dp wide | — |
| `KaraokeLine.setText()` / `fraction` | main/dash/KaraokeLine.kt:38,32 | Current lyric line, largest size that fits, sung part bright | view |
| `KaraokeTiming.fraction()` / `sungChars()` / `fillSpan()` | main/dash/KaraokeLine.kt | Pure: how much of a line is sung; bright span (right-to-left lines fill from the right) | — |
| `NowPlayingCard.StackedFit.plan()` | main/dash/NowPlayingCard.kt | Pure: short stacked card keeps a lyric line + controls (art, next line, times give way) | — |
| `DashboardView.reloadMap()` | main/dash/DashboardView.kt:499 | Rebuild the middle row after the map widget changes | `()` |
| `DashboardView.greetingFor()` | main/dash/DashboardView.kt:73 | Pure: greeting index from the local hour (0 morning 05-11, 1 afternoon 12-17, 2 evening 18-21, 3 night 22-04) | `(hour)` |
| `DashStatusPolicy.wifi()` / `onOff()` / `touchTargetPx()` | main/dash/DashStatusPolicy.kt:11,18,21 | Pure: status pill icon look, touch target size | — |
| `QuickSheet.open()` / `close()` / `isOpen` | main/dash/QuickSheet.kt:117,127,133 | Quick settings: night, Wi-Fi, BT, pause, brightness | — |
| `DashStyle.text()` / `typeface()` / `glass()` / `card()` / `pill()` / `dp()` / `sp()` | main/dash/DashStyle.kt:44,36,65,86,92,98,108 | Shared text styling and drawables | — |
| `DashStyle.clipToRounded()` | main/dash/DashStyle.kt | Rounded-corner clip for cards and art | `(view, radiusDp)` |
| `DashStyle.tinted()` / `tint()` | main/dash/DashStyle.kt:101,105 | Tinted drawable (resource or drawable); every dash view uses these | `(context, res, color)` / `(d, color)` |
| `DashTokens.palette()` / `metrics()` / `rgba()` / `hex()` | main/dash/DashTokens.kt:64,111,17,20 | Day/Night palette, Regular/Compact metrics | — |
| `FavoriteAppsPolicy.move()` / `add(visible)` / `SLOT_COUNT` (8) / `CLASSIC_SLOTS` (4) | main/FavoriteAppsPolicy.kt | Reorder; add only into slots the home on screen shows | — |

## Wireless (basic path, pause, bar status)

| Function | Location | Does what | Params |
|----------|----------|-----------|--------|
| `BasicWirelessPolicy.basic()` / `HIDDEN_ROWS` | connection/wifi/BasicWirelessPolicy.kt:25,32 | Headunit Server + phone hotspot when Advanced is off | `(current)` |
| `Settings.applyBasicWireless()` | utils/Settings.kt:3110 | Writes basic path, stashes own choices once | `()` |
| `Settings.stashedAdvancedWireless()` / `clearAdvancedWirelessStash()` | utils/Settings.kt:3131,3140 | Read/clear stashed choices | `()` |
| `WirelessPause.isPaused()` / `set()` | main/dash/WirelessPause.kt:12,14 | Pause/resume wireless and re-arm | `(context[, paused])` |
| Pause gate (`Drivxfnx:`) | connection/wifi/WifiLauncherManager.kt:116 | No wireless bring-up while paused | — |
| `DashAaStatusPolicy.state()` | main/dash/DashAaStatusPolicy.kt:23 | Pure: AA bar state; a connection under way outranks paused | `(connected, paused, phoneHotspotServer, wifiJoined, stage)` |
| `DashAaStatusPolicy.phoneHotspotServer()` | main/dash/DashAaStatusPolicy.kt:20 | Phone-hotspot steps apply (WiFi chosen + Auto + phone hotspot) | `(showsWifi, mode, network)` |
| `SettingsPendingCopy.previewAdvanced()` | main/SettingsPendingCopy.kt:139 | Toggle preview before Save (basic / stash / stored) | `(advanced, settings)` |
| `WirelessPausePolicy.stillPaused()` | connection/wifi/WirelessPausePolicy.kt | Pause lasts until reboot (boot count / uptime) | `(pausedAt, now)` |
| Classic home Resume (`syncPausedPill()`) | main/HomeFragment.kt:1296 | Resume pill while paused | — |
| Self Mode auto-start gate | app/BtAutoStartRearmPolicy.kt:96 (`selfModeAvailable`), main/HomeFragment.kt | No Self Mode auto-start while hidden | — |
| Self Mode tile hidden (`Drivxfnx:`) | main/HomeFragment.kt:2429 | Hidden unless Advanced is on | — |
| Advanced toggle row (`Drivxfnx:`) | main/SettingsFragment.kt:1279 | Settings → Wireless toggle + preview | — |

## Drivxfnx settings (`drivxfnx-` keys)

| Member | Location | Does what |
|--------|----------|-----------|
| `homeDashboard` | utils/Settings.kt:300 | Dashboard home on/off |
| `lyricsMode` / `lyricsPosition` / `lyricsOffsetMs` / `lyricsDrag` | utils/Settings.kt:306,311,316,324 | Lyrics display settings |
| `advancedExperimental` | utils/Settings.kt:3102 | Show Native/Helper/own hotspot/Self Mode |
| `wirelessPaused` | utils/Settings.kt:3145 | Pause wireless (cleared after a reboot) |
| Backup registration | utils/SettingsBackupManager.kt | Every new key must be registered here |

## Device state (radios, settings screens)

| Function | Location | Does what | Params |
|----------|----------|-----------|--------|
| `DeviceStatus.wifiEnabled()` | utils/DeviceStatus.kt:18 | Wi-Fi radio on | `(context)` |
| `DeviceStatus.bluetoothEnabled()` | utils/DeviceStatus.kt:25 | Bluetooth on; null = no adapter | `()` |
| `DeviceStatus.wifiJoined()` | utils/DeviceStatus.kt:31 | On a Wi-Fi network (IPC: call off the main thread when repeated); the one check, also used by HomeWifiStatus | `(context)` |
| `DeviceStatus.openSettings()` | utils/DeviceStatus.kt:39 | Opens a system settings screen | `(context, action)` |

## CarPlay chip check

| Function | Location | Does what | Params |
|----------|----------|-----------|--------|
| `MfiDeepProbe.run()` | connection/carplaynative/MfiDeepProbe.kt | Read-only I2C read at 0x10/0x11 on every /dev/i2c-N, skips driver-owned addresses, one at a time; logged | `()` |
| `MfiProbePolicy.verdict()` / `looksApple()` / `describe()` / `isAccessError()` | connection/carplaynative/MfiDeepProbe.kt | Pure: Apple chip / unknown / owned by driver / no access / no chip | — |
| `MfiI2cNative.read()` / `lastError()` | connection/carplaynative/MfiI2cNative.kt, cpp/mfi_i2c.c | JNI single READ message (I2C_RDWR), nothing written | `(path, address, count)` |
| `MfiI2cNative.write()` | connection/carplaynative/MfiI2cNative.kt, cpp/mfi_i2c.c | JNI single WRITE message (chip client only) | `(path, address, bytes)` |
| `ChipOnlyI2cTransport` | connection/carplaynative/MfiChipCheck.kt | I2C transport that refuses every address but the verified Apple chip | `(bus, chipAddress)` |
| `MfiChipCheck.run()` | connection/carplaynative/MfiChipCheck.kt | Probe → protocol version → certificate → sign random challenge → verify with cert key | `()` |
| Settings → Debug → chip check (`runMfiChipCheck()`) | main/SettingsFragment.kt | Runs the chip check, shows the steps | — |
| Settings → Debug → probe (`runMfiProbe()`) | main/SettingsFragment.kt:649 | Runs the probe, shows the verdict | — |

## Home and app drawer

| Function | Location | What it does | Signature |
|---|---|---|---|
| `DashboardHealthPolicy.onHomePressed()` / `onResume()` / `broken()` | main/dash/DashboardHealthPolicy.kt | Pure: build, rebuild (Home always; resume when detached, collapsed or under classic) or remove the dashboard | `(Seen)` |
| `AppDrawerListPolicy.rows()` | main/AppDrawerListPolicy.kt | Pure: drawer grid rows - search, hidden apps, shortcuts grouped by app, hidden-apps toggle | `(tab, items, query, hidden, showHidden)` |
| `AppDrawerListPolicy.letterIndex()` / `letterOf()` / `showsLetterStrip()` | main/AppDrawerListPolicy.kt | Pure: A-Z jump strip | `(rows)` |
| `AppDrawerListPolicy.columns()` / `canUninstall()` / `hideKey()` | main/AppDrawerListPolicy.kt | Pure: grid columns (128 dp tiles), uninstall rule, hidden-app key | |
| `Settings.drawerHiddenApps` | utils/Settings.kt | Apps hidden from the drawer (`drivxfnx-drawer-hidden`) | `Set<String>` |

## Projection raise, keyboard, audio stalls

| Function | Location | What it does | Signature |
|---|---|---|---|
| `SettingsLeavePolicy.raisesProjection()` | main/SettingsLeavePolicy.kt | Pure: leaving Settings raises Android Auto only on Back (not Home, share sheet, other apps) | `(connected, finishing, userLeft)` |
| `KeyboardInsetPolicy.padsForKeyboard()` | utils/KeyboardInsetPolicy.kt | Pure: adjustPan windows (Settings) never pad for the keyboard (Android 10 left a stale padding) | `(adjustPan)` |
| `AudioStallLog.onPacket()` / `shouldLog()` / `band()` | aap/AudioStallLog.kt | Logs audio packet gaps of 250 ms to 10 s with WiFi RSSI, link speed and band, at most every 5 s | `(context, channelName, channel, nowMs)` |
| `AudioJitterBufferPolicy.EXTRA_DEEP_MULTIPLIER` | decoder/audio/AudioJitterBufferPolicy.kt | 32x latency choice = 800 ms reserve (only this value exceeds 400 ms) | |

## YouTube audio handoff

| Function | Location | What it does | Signature |
|---|---|---|---|
| `YouTubeHandoffPolicy.onYouTube()` / `onResumeDue()` / `onPhonePlaying()` | media/YouTubeHandoffPolicy.kt | Pure: pause the phone's music when YouTube plays; resume 2 s after it stops only if Drivxfnx paused it | `(playing, enabled, connected, phonePlaying, nowMs)` |
| `YouTubeHandoff.start()` / `stop()` / `hasAccess()` | media/YouTubeHandoff.kt | Watches YouTube's media session while Android Auto is connected; sends PAUSE/PLAY keys to the phone | `(context)` |
| `MediaSessionAccessService` | media/MediaSessionAccessService.kt | Empty notification listener; its access grant lets the app read media sessions | |
| `Settings.pauseMusicForYouTube` | utils/Settings.kt | Toggle, default on (`drivxfnx-pause-music-for-youtube`) | `Boolean` |

## Logging and diagnostics

| Function | Location | Does what | Params |
|----------|----------|-----------|--------|
| `AppLogRingBuffer.isKeyLine()` | utils/AppLogRingBuffer.kt:80 | Lyrics/network line → separate 500-line buffer | `(message)` |
| `AppLog.recentLogSnapshot()` | utils/AppLog.kt:145 | Key buffer + main buffer for export | `()` |
| `AppLog.lastProblem` / `lastProblemAtMs` | utils/AppLog.kt:286 | Last warning for on-screen diagnostics | — |
| `LogExporter.copyToPublicDownloads()` | utils/LogExporter.kt:369 | Copies exported log to Download/ | `(context, file)` |
| `WifiSnapshot.log()` | utils/WifiSnapshot.kt:24 | Logs what this unit's Wi-Fi is doing | `(context)` |
| `StageStallPolicy.limitMs()` / `isStalled()` / `hint()` / `shortProblem()` | connection/StageStallPolicy.kt:15,28,35,47 | Stuck-step notice rules | — |
