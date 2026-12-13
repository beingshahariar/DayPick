# Day Pick — Bug Fix Report

## Summary
This report records defects and gaps identified during continuation of the Codex workspace, along with root causes, implemented fixes, and verification results. (Prior Codex-era QA items QA-01 through QA-12 are preserved in [QA_REPORT.md](QA_REPORT.md).)

---

## Defects & Gaps Addressed in This Session

### BUG-01: Missing Developer Attribution in About Screen & README
- **Severity:** Medium (Requirement Compliance)
- **Status:** FIXED
- **Root Cause:** `SettingsPage.ABOUT` in `app/src/main/java/com/daypick/app/SettingsUi.kt` and `README.md` omitted the required `"Designed & Developed by Shahariar Shakib"` credit, GitHub profile URL (`https://github.com/beingshahariar`), and GitHub Releases download link.
- **Fix:** Added `"Designed & Developed by Shahariar Shakib"` and a clickable `OutlinedButton` opening `https://github.com/beingshahariar` in `SettingsUi.kt`, and updated `README.md` with developer attribution, GitHub profile, and Releases link.
- **Verification:** Compiled and verified in `:app:assembleDebug`, `:app:testDebugUnitTest`, `:app:lintDebug`, and `dist/DayPick-v1.0.0-debug.apk`.

### BUG-02: Light-Mode Navigation Bar Icon Contrast in `PopupActivity`
- **Severity:** Low (UI/UX Polish)
- **Status:** FIXED
- **Root Cause:** `DayTheme` in `app/src/main/java/com/daypick/app/Theme.kt` only updated `WindowInsetsController` when `context as? MainActivity` was non-null, leaving `PopupActivity` without `isAppearanceLightNavigationBars = !dark` in Light theme.
- **Fix:** Updated `Theme.kt` to check `context as? androidx.activity.ComponentActivity`, applying `isAppearanceLightNavigationBars = !dark` for both `MainActivity` and `PopupActivity` while keeping `isAppearanceLightStatusBars = !dark` scoped to `MainActivity`.
- **Verification:** Verified via `:app:assembleDebug`, `:app:lintDebug`, and emulator instrumentation run.

### BUG-03: Missing GitHub Actions Release Workflow
- **Severity:** Medium (Release Engineering)
- **Status:** FIXED
- **Root Cause:** `.github/workflows/android-release.yml` was not present in the workspace.
- **Fix:** Created `.github/workflows/android-release.yml` to run `:app:testDebugUnitTest` and `:app:lintDebug`, decode persistent signing secrets (`DAYPICK_KEYSTORE_BASE64`, `DAYPICK_STORE_PASSWORD`, `DAYPICK_KEY_ALIAS`, `DAYPICK_KEY_PASSWORD`), build and verify `:app:assembleRelease` with `apksigner`, generate SHA-256 checksum, check for existing release tags to prevent duplicate releases, and create a versioned GitHub Release attaching the APK. Documented one-time secret setup in `README.md`.
- **Verification:** Workflow YAML validated against `app/build.gradle.kts` signing environment variables and SDK 37.2 / Build-Tools 37.0.0 configuration. Live GitHub Actions execution is `PENDING` push to GitHub.

### QA Observation: `CalendarFixtureTest` Stale Emulator Fixture Date
- **Severity:** Low (Test Environment)
- **Status:** NOT AN APP BUG (Test Fixture Drift)
- **Observation:** During `:app:connectedDebugAndroidTest` on `emulator-5564` (Android 16), `DeviceFlowsTest` (3/3) and `StorageTest` (2/2) passed, while `CalendarFixtureTest#readsRealCalendarProviderInstancesOffsetsAndFilters` failed with `NoSuchElementException` because the pre-existing `Day Pick QA Secondary` emulator calendar fixture events were seeded on an earlier date outside `LocalDate.now()..LocalDate.now().plusDays(9)`.
- **Resolution:** Preserved the test unmodified (did not weaken or disable assertions) and recorded the environment condition honestly in `QA_REPORT.md`.
