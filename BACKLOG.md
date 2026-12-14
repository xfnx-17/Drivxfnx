# Backlog

Minor review findings that did not block a release (wording, logs, doc comments, small perf,
small duplicates). Fixed in the next round. Serious findings (safety, data loss, crashes, a broken
main feature) are never parked here; they block the release.

## Open

- **Duplicate MFi address loop** - `MfiDeepProbe` repeats the address/retry loop of
  `MfiChipClient.probe()`, whose `I2cTransport` has no implementation yet. Once a chip is found,
  implement `I2cTransport` on `MfiI2cNative` and let both share it. (v0.2.6 review)
- **Unused field** - `MapWidgetStatus.Status.allWidgets` is only used for the log line. (v0.2.7 review)
- **Translations** - new Drivxfnx strings (`dash_*`, `map_widget*`, `mfi_probe*`, `advanced_experimental`,
  `favorites_full_n`, the reworded `lyrics_net_none`) are English only; `advanced_experimental_summary`
  is English in all locales. (v0.2.2 review)
- **Map widget night mode** - the Google Maps widget follows the system/Maps day-night, not the
  dashboard's; forcing a night configuration was not tested (emulator closed). (v0.2.5)

- **Map lookup labels every widget** - `MapWidgetStatus.read` goes through `HomeWidgets.labelledProviders`,
  which loads the label of every installed widget; Settings reads it on every list rebuild. Filter by
  `com.google.android.apps.maps` before loading labels. (v0.2.7 re-review)
- **Map log count** - `allWidgets` / "widget providers on this unit: N" now counts only labelled
  providers from other apps; KDoc says "all". Rename or count all. (v0.2.7 re-review)
- **MapWidgetStatus KDoc** - still has "Every read is logged" next to "Logged when the caller asks". (v0.2.7 re-review)
- **Probe "no access" wording** - when every bus is blocked, `mfi_probe_no_access_n` still says
  "Nothing answered ... on the others"; use the old `mfi_probe_no_access` for blocked == total.
  The `NO_ACCESS` branch inside the `when` is now dead. (v0.2.7 re-review)
- **Probe double tap** - the `isRunning` pre-check races; show "already running" when `run()` returns
  null instead. (v0.2.7 re-review)
- **Hidden favorite message** - a favorite already in hidden slot 5-8 with the 4 visible slots full
  says "All 4 favorites are taken" without telling it is already stored. (v0.2.7 re-review)
- **Unused string** - `home_favorites_full` has no caller now (lint UnusedResources). (v0.2.7 re-review)

- **I2C read size** - the certificate is read in one I2C message of up to 2 KB; adapters that cap a
  message (often 255 bytes) would fail it as "timeout during read at 0x31". If the car check shows
  that, add a chunked read. Also: a count over the native limit should fail at once, not retry for 2 s. (v0.2.8 re-review)
- **Probe address noise** - `ChipOnlyI2cTransport` fixes one address, but `client.probe()` still tries
  both 0x10/0x11 and logs a refusal per round. Start the client at the known address. (v0.2.8 re-review)
- **Legacy widget test** - the `takeLegacyMapWidgetId` test passes whatever happens (try/catch returns 7)
  and never asserts the keys were removed. (v0.2.8 re-review)
- **Legacy widget retry** - the old keys are removed before `HomeWidgets.forget`, so a failed release
  is never retried. (v0.2.8 re-review)
- **App.kt comment order** - the wireless comment now sits above the widget-release block. (v0.2.8 re-review)
- **Restored pending widget page -2** - a bind dialog open across the 0.2.7 -> 0.2.8 upgrade drops its id
  without release (rare). (v0.2.8 review)
- **One I2C fd per operation** - each read/write opens /dev/i2c-N; keep one open per transport. (v0.2.8 review)
- **Chip check re-probes every bus** each run; could reuse the last probe's chip address. (v0.2.8 audit)

- **Live Google Maps in the right half (idea, parked)** - tried in v0.2.8 with launch bounds and the
  freeform windowing mode: this unit's Android 10 ROM reports no freeform feature, and without root or
  ADB the vendor PipLauncher could not be inspected. Revisit only if a future ROM enables freeform
  windows (`android.software.freeform_window_management`) or exposes the vendor PiP. No OSM.

- **Drawer header on narrow screens** - back, title, search and the Apps/Shortcuts control share one row;
  below ~600 dp the search field gets squeezed. `AppDrawerTabsPolicy.tabsInToolbar` is now unused. (v0.2.9 review)
- **Home rebuilds a healthy dashboard** - every Home press rebuilds it (weather loop and receiver restart).
  Deliberate until the car log shows the cause; then rebuild only when `broken()`. (v0.2.9 review)
- **A-Z strip and accented names** - labels starting with an accent sort after Z but are filed under #. (v0.2.9 review)
- **Drawer search cost** - each keystroke rebuilds the letter strip and re-reads the hidden set. (v0.2.9 review)
- **DashboardHealthPolicy** - `onHomePressed`/`onResume` share the REMOVE/BUILD branches; fold into one. (v0.2.9 audit)

- **Home press as a consumed event** - `homePressHandled` dedups in one observer; make it
  `consumeHomePress()` on the view model, and skip `showFirstPage` on replay too. When Home recreates the
  home view, the dashboard is built twice. (v0.2.9 re-review)
- **Drawer small items** - `onlyToggle` means "has toggle"; empty text hidden while the spinner shows over a
  filtered cached list; A-Z strip scrolls on ACTION_CANCEL; skip render when the query is unchanged;
  delete the unused `tabsInToolbar`. (v0.2.9 re-review)

- **Settings start-then-finish** - a Settings action that starts another activity and then finishes
  sets userLeft, so the Back-style raise is skipped. (v0.2.10 review)
- **AudioStallLog shared state** - one process-wide map; two overlapping sessions would share it, and the
  per-packet path takes a lock and boxes a Long (a LongArray by channel would avoid both). (v0.2.10 review)
- **AudioStallLog vs PCM timing monitor** - two per-channel arrival trackers; fold the stall check into
  the existing monitor. (v0.2.10 audit)

- **Call over Settings** - a call screen covering Settings does not raise Android Auto. Reuse the
  projection's call-raise episode (mode watch, own-mic exclusion) for any covered app screen, not an
  inline audio-mode read in onPause. (v0.2.10 re-review)
- **Keyboard padding in other windows** - only adjustPan windows skip the keyboard inset; adjustResize
  windows (onboarding) could still keep a stale padding on Android 10 (as before v0.2.10). (v0.2.10 re-review)
- **Audio choice cleanups** - fully qualified AudioJitterBufferPolicy names; AudioStallLog range check
  reads twice. (v0.2.10 re-review)

- **YouTube handoff edges** - music the phone starts while YouTube already plays is not paused (it cannot
  be told apart from the user starting it); turning the setting on or granting notification access
  mid-drive takes effect at the next connection. (v0.2.11 review)

- **YouTube handoff details** - a resume that hits a transport restart is not retried; onPauseFailed
  marks YouTube as not playing until the next look; stop() and start() order on teardown is only
  guarded by call order; the strings are English in every locale until translated. (v0.2.11 re-review)

## Done

(moved here with the release that fixed them)
