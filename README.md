# Day Pick

**Your day, one swipe away.**

Day Pick is a native, offline-first Android agenda for device calendars, local tasks and recurring routines, built with Kotlin, Jetpack Compose and Material 3 / Material You.

[![Latest release](https://img.shields.io/github/v/release/beingshahariar/DayPick?label=release)](https://github.com/beingshahariar/DayPick/releases/latest)
[![Android](https://img.shields.io/badge/Android-16%2B-3DDC84)](#requirements)
[![Android Release](https://github.com/beingshahariar/DayPick/actions/workflows/android-release.yml/badge.svg)](https://github.com/beingshahariar/DayPick/actions/workflows/android-release.yml)

**Designed & Developed by [Shahariar Shakib](https://github.com/beingshahariar).**

## Download

[**Download the latest signed APK**](https://github.com/beingshahariar/DayPick/releases/latest)

| Release | Download |
| --- | --- |
| v1.0.9 — focused reminder popups | [APK](https://github.com/beingshahariar/DayPick/releases/download/v1.0.9/DayPick-v1.0.9.apk) · [SHA-256](https://github.com/beingshahariar/DayPick/releases/download/v1.0.9/DayPick-v1.0.9.apk.sha256) |
| v1.0.8 — previous release | [APK](https://github.com/beingshahariar/DayPick/releases/download/v1.0.8/DayPick-v1.0.8.apk) |
| Earlier versions | [Release archive](https://github.com/beingshahariar/DayPick/releases) |

## Requirements

- Android 16 or newer (API 36+).
- Calendar access for events synced to Android's Calendar Provider.
- Notification, exact-alarm and optional floating-reminder access for the corresponding features. Android may restrict timing or presentation.

## Features

- **Quick Settings agenda:** Open a bottom-anchored popup over your current screen, browse the full day's schedule, pin it, swipe to dismiss and configure height and auto-dismiss duration.
- **Compact date navigation:** One date row, a circular selected-date badge containing the item count, adjacent dates and a date-aware agenda label.
- **Live event status:** Ongoing timed items use the selected-date highlight and a Now label; upcoming and past items retain regular styling.
- **Focused reminders:** Advance, snoozed and event-start popups focus on the triggering occurrence. Quick Settings retains the full selected-day agenda.
- **Calendar and local plans:** Synced calendar entries, local tasks, recurring routines and JSON backup/restore.
- **Reminder controls:** Calendar offsets, optional five-minute and event-start reminders, snooze, notification fallback and previews.
- **Material You:** Wallpaper-based dynamic colors, light/dark/system themes, AMOLED, custom palettes and appearance settings.

## Install

1. Download the signed APK from GitHub Releases.
2. Open it on Android and allow installation from that source if requested.
3. Open Day Pick and grant permissions for the features you use.
4. Add Day Pick via Android Quick Settings Edit or the shortcut in app Settings.

For updates, install the newer compatible signed release over the existing installation. Do not uninstall just to upgrade; uninstalling can remove local data. Back up local plans before changing installations or signing keys.

## Development

Kotlin · Jetpack Compose · Material 3 · Room · DataStore · WorkManager

```powershell
git clone https://github.com/beingshahariar/DayPick.git
cd DayPick
.\build-apk.bat -Mode Test
.\build-apk.bat
```

- [Environment setup](SETUP.md)
- [Build and test instructions](BUILD.md)
- [Physical-device checklist](DEVICE_TEST_CHECKLIST.md)

The [Android Release workflow](.github/workflows/android-release.yml) runs unit tests and lint, builds and verifies a signed APK, and publishes a versioned release without overwriting existing releases. Preserve the existing production keystore and signing secrets.

## Release verification

[v1.0.9 release CI](https://github.com/beingshahariar/DayPick/actions/runs/49317837826) passed unit tests, Android Lint, signed APK build, signature verification and publication. Physical-device verification is still required. Older QA and project-status documents are historical development snapshots, not current release results.

## Feedback

[Report a bug](https://github.com/beingshahariar/DayPick/issues/new). Include the app version, device model, Android version, steps to reproduce and a redacted screenshot if useful. Do not post personal calendar details, signing keys or tokens.
