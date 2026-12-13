# Day Pick — Project Status

**Assessment Date:** 2026-12-14  
**Repository State:** Workspace-only (no `.git` directory initialized yet; ready to commit & push to `https://github.com/beingshahariar/DayPick`)  
**Final Build & Test Gate:**
- `.\build-apk.bat -Mode Test`: **PASS** (`:app:testDebugUnitTest` 22/22 PASS; `:app:lintDebug` 0 errors, 15 dependency-version warnings).
- `.\build-apk.bat`: **PASS** (APK Signature Scheme v2 verified; `dist/DayPick-v1.0.0-debug.apk` SHA-256 `CA083F601E92D23AF0392CE65E8EFF46FEC189370E742C422CCE4F74D5C511C4`).
- Emulator (`emulator-5564`, Android 16 API 36): `DeviceFlowsTest` (3/3) and `StorageTest` (2/2) **PASS** on final APK; `CalendarFixtureTest` (0/1) **FAIL** due to stale emulator calendar fixture dates.

---

## Feature Classification

| Category | Feature | Status | Evidence |
|---|---|---|---|
| **Core Android** | Android 16+ compatibility (`minSdk = 36`, `targetSdk = 37`) | **VERIFIED** | `aapt2 dump badging`, `emulator-5564` (Android 16) |
| **Core Android** | Quick Settings Tile & direct popup opening | **VERIFIED** (code + prior probe) / **PENDING** (physical device) | `ScheduleTile.kt`, `PopupActivity.kt` |
| **Core Android** | Calendar Provider, multiple calendars, recurring events, offsets | **VERIFIED** (unit + code) / **PENDING** (fresh fixture) | `CalendarSource.kt`, `ScheduleTest.kt`, `AuditRegressionTest.kt` |
| **Core Android** | Exact alarm scheduling, inexact fallback, native notification fallback, floating overlay | **VERIFIED** (unit + code) / **PENDING** (physical device) | `Reminders.kt`, `AlarmPlan.kt`, `ReminderOverlay.kt` |
| **Calendar Popup** | Slide-up/down, date navigation, DateStrip, highlights, counts, Today/Pin, swipe/outside/auto-dismiss, return to prior app | **VERIFIED** (code + `DeviceFlowsTest`) | `PopupActivity.kt`, `Agenda.kt`, `PopupTimer.kt`, `DeviceFlowsTest.kt` |
| **Automatic Reminders** | Top/Bottom slide-in/out, 3/4/5/10/15/30s timer after entrance, Snooze/Dismiss/View, duplicate prevention, reboot recovery | **VERIFIED** (unit + code) / **PENDING** (physical device) | `ReminderOverlay.kt`, `Reminders.kt`, `AlarmPlan.kt`, `AuditRegressionTest.kt` |
| **UI & Customization** | M3 Expressive, dynamic colors, System/Light/Dark, AMOLED, 9 palettes, seed, corners, icons, text scale, launcher icon | **VERIFIED** (unit contrast + code + `Theme.kt` nav bar fix) | `Theme.kt`, `SettingsUi.kt`, `ScheduleTest.kt`, `launcher_foreground.xml` |
| **Productivity** | Today dashboard, Calendar agenda, Local tasks, Recurring routines, JSON backup/restore, offline Room persistence | **VERIFIED** (unit + `StorageTest` + `DeviceFlowsTest`) | `MainActivity.kt`, `PlansUi.kt`, `Backup.kt`, `StorageTest.kt`, `DeviceFlowsTest.kt` |
| **Attribution** | `"Designed & Developed by Shahariar Shakib"` + `https://github.com/beingshahariar` in About screen & `README.md` | **VERIFIED** | `SettingsUi.kt` (`SettingsPage.ABOUT`), `README.md` |
| **Release** | Signed debug APK (`dist/DayPick-v1.0.0-debug.apk`) | **VERIFIED** | `apksigner verify --verbose`, `aapt2`, `Get-FileHash` |
| **Release** | GitHub Actions automatic release (`.github/workflows/android-release.yml`) | **IMPLEMENTED (CI run PENDING push & GitHub Secrets)** | `.github/workflows/android-release.yml`, `README.md` |
| **Release** | Signed release APK locally | **BLOCKED (no local release keystore env vars)** | `DAYPICK_KEYSTORE` etc. not set locally |
