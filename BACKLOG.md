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

## Done

(moved here with the release that fixed them)
