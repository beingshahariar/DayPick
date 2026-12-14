# Day Pick QA report

> Historical development report. This is not the current v1.0.9 release assessment. See [current project status](PROJECT_STATUS.md).

## Initial defect inventory

| ID | Severity | Expected behavior | Initial finding |
|---|---|---|---|
| QA-01 | High | Pending reminders should occupy the alarm budget. Reconciliation should keep valid overdue alarms, cancel obsolete ones, and avoid rearming unchanged alarms. | Delivered records could consume the 350-slot budget. Reconciliation replaced every pending alarm, including freshly queued inexact alarms. |
| QA-02 | High | One snooze per action, with revalidation if the event is deleted, edited, disabled, or filtered out. | Each tap generated a new snooze UUID. Obsolete snoozes stayed scheduled until delivery. Old test alarms could be restored well after the test session. |
| QA-03 | High | An active floating reminder should have the full display interval. A concurrent reminder should still reach a presentation surface. | A second reminder immediately removed the first window, and neither action launch failure nor an unsupported window context was handled reliably. |
| QA-04 | Medium | A slow calendar load should leave enough time to read the popup. Rotation and backgrounding should preserve selection and pause the timer. | The timer could expire while the calendar was still loading or the popup was backgrounded. Rotation reset selection, pin, and expansion. |
| QA-05 | Medium | Next-event lookups and reminder reconciliation should stay responsive and handle edits without misclassifying calendar events. | The calendar source queried reminder rows per event. Calendar display names could be mistaken for local task types. Popup data did not observe changes to local plans. |
| QA-06 | Medium | Calendar changes should coalesce and the passive tile should query only when displayed. | Background refreshes could build a delayed WorkManager chain. Reconciliation asked Android to refresh a passive tile through an API reserved for active tiles. |
| QA-07 | Medium | The Calendar sources shortcut should open the calendar source controls. | The shortcut opened the top-level Settings list. |
| QA-08 | Low | Backup and scheduling reviews should document platform and device test boundaries. | The workspace recorded initial tests but lacked an executable physical-device checklist and end-to-end results. |

No Critical defect has been established at intake. Platform-dependent behavior remains unverified until device tests run.

## Audit environment

- Windows, Microsoft JDK 21, Gradle Wrapper 9.6.0, AGP 9.4.0, Android compile SDK 37.2, and Build-Tools 37.0.0.
- Android 16 API 36 AOSP emulator `DayPick_QA_36`, x86_64, 1080 × 2400, 420 dpi, 60 Hz, using Windows Hypervisor Platform and software graphics.
- Google’s emulator and Android system image archives were verified against their SDK repository checksums. The test calendar fixture is a separate workspace-local APK installed only on the emulator. The Day Pick APK retains read-only calendar access.
- No physical phone or Android 17 runtime was tested. There were no configured release-signing credentials.

## Additional findings during execution

| ID | Severity | Observed result | Correction |
|---|---|---|---|
| QA-09 | Medium | The first clean build failed on a Windows file lock in the Lint cache. | Stopped the workspace-local reusable Gradle daemon, reran clean and all build gates, and switched the Windows Clean and Test tasks to single-use daemons. |
| QA-10 | Medium | The first connected run passed five tests and failed the task UI test because multiple task controls matched the selector. Those controls also lacked row-specific accessibility descriptions. | Added task- and routine-specific labels and selected the unique label in the test. The subsequent connected suite passed six tests. |
| QA-11 | Medium | Emulator timing initially showed 5.29 s and 6.61 s whole-window lifetimes for the 3 s and 4 s preferences. The measurement included activity launch, calendar loading and both animations. | Removed duplicate preference bootstrap and frequent launch-time work requests. Moved changing backdrop opacity to the graphics layer. The countdown remains tied to sheet readiness and pauses on interaction or backgrounding. |
| QA-12 | Low | The first system tile return probe did not confirm its intended foreground app. Another run started after Gradle’s default instrumentation cleanup had removed the installed app. | Retained the APK after connected tests and repeated the probe from verified Android Settings. The real shade tile opened a single popup and Back returned to Settings. |

The permission harness initially looked for a straight-apostrophe button label. The emulator displayed a curly apostrophe. The corrected harness verified actual denial and grant. The first edit/delete harness exposed a Windows lock on its own SQLite snapshot. Closing that connection before cleanup allowed a successful repeat of the provider checks. These are test-harness issues.

## Commands and methods

Commands were run from the workspace with the workspace-local JDK, SDK, Gradle cache, and dedicated ADB serial. The main build and validation commands included:

```powershell
.\gradlew.bat --version
.\gradlew.bat --stop
.\build-apk.bat -Mode Clean
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest --no-daemon --console=plain --max-workers=6
.\gradlew.bat :app:connectedDebugAndroidTest '-Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true' --no-daemon --console=plain --max-workers=6
.\build-apk.bat -Mode Test
.\build-apk.bat
```

The SDK `apksigner verify --print-certs`, `aapt2 dump badging`, `Get-FileHash -Algorithm SHA256`, and a localhost HTTP download checked the final APK and access page. ADB commands used the isolated serial `emulator-5564` for package installation, permission prompts, System UI, and runtime diagnostics.

---

## Master Refinement QA Verification (v1.0.1, `versionCode = 3`, 2026-12-14)

### Automated Test & Lint Results (After Final Edits)
| Check | Scope | Result | Details |
|---|---|---|---|
| `.\build-apk.bat -Mode Test` (`:app:testDebugUnitTest`) | `ScheduleTest` (7), `AuditRegressionTest` (17) | **PASS (24/24)** | 0 failures, 0 errors, 0 skipped |
| `.\build-apk.bat -Mode Test` (`:app:lintDebug`) | Full app + test lint | **PASS** | 0 errors, 17 dependency-version warnings |
| `am instrument` (`DeviceFlowsTest,StorageTest` on `emulator-5564`, API 36) | `DeviceFlowsTest` (3), `StorageTest` (2) | **PASS (5/5)** | Verified on final `dist/DayPick-v1.0.1-debug.apk` (`18.998s`) |
| `CalendarFixtureTest` (`emulator-5564`) | Live Calendar Provider fixture | **PENDING** (fresh fixture) | Pre-existing emulator calendar fixture dates expired past `LocalDate.now()..plusDays(9)` |

### Final APK Verification
- **File:** `dist/DayPick-v1.0.1-debug.apk`
- **Package / Version:** `com.daypick.app`, `versionName='1.0.1'`, `versionCode='3'`, `minSdkVersion='36'`, `targetSdkVersion='37'`
- **Signature:** `apksigner verify --verbose` **PASS** (APK Signature Scheme v2, 1 signer)
- **SHA-256:** `292E346A420AF8CB8773D2BED261E04F856F5331A08F4B339044139D5A0C6787`

### Physical-Device & Release Status
- Physical-device acceptance checks (60/90/120 Hz visual smoothness, real phone Quick Settings tile, Doze/Battery Saver, reboot recovery, and live overlay screenshots) remain **PENDING** per [DEVICE_TEST_CHECKLIST.md](DEVICE_TEST_CHECKLIST.md).
- GitHub push for `v1.0.1` is **PENDING** explicit user approval.

### Automated Test & Lint Results (After Final Code Edits)
| Check | Scope | Result | Details |
|---|---|---|---|
| `.\build-apk.bat -Mode Test` (`:app:testDebugUnitTest`) | `ScheduleTest` (7), `AuditRegressionTest` (15) | **PASS (22/22)** | 0 failures, 0 errors, 0 skipped |
| `.\build-apk.bat -Mode Test` (`:app:lintDebug`) | Full app + test lint | **PASS** | 0 errors, 15 dependency-version warnings |
| `:app:connectedDebugAndroidTest` (full suite on `emulator-5564`, API 36) | `DeviceFlowsTest` (3), `StorageTest` (2), `CalendarFixtureTest` (1) | **FAIL (5/6 passed)** | `DeviceFlowsTest` (3/3) and `StorageTest` (2/2) **PASS**; `CalendarFixtureTest` **FAIL** (`NoSuchElementException`: pre-existing emulator calendar fixture events expired past `LocalDate.now()..plusDays(9)`) |
| `am instrument` (`DeviceFlowsTest,StorageTest` on final `dist/DayPick-v1.0.0-debug.apk`) | `DeviceFlowsTest` (3), `StorageTest` (2) | **PASS (5/5)** | Verified on final rebuilt APK (`20.996s`) |

### Final APK Verification
- **File:** `dist/DayPick-v1.0.0-debug.apk`
- **Package / Version:** `com.daypick.app`, `versionName='1.0.0'`, `versionCode='2'`, `minSdkVersion='36'`, `targetSdkVersion='37'`
- **Signature:** `apksigner verify --verbose` **PASS** (APK Signature Scheme v2, 1 signer)
- **SHA-256:** `CA083F601E92D23AF0392CE65E8EFF46FEC189370E742C422CCE4F74D5C511C4`

### Security, Privacy, Animation & Performance Audit
- **Security & Privacy:** **PASS** — No `INTERNET` permission; `allowBackup="false"`; only `MainActivity` and `ScheduleTile` exported (`BIND_QUICK_SETTINGS_TILE` protected); `PendingIntent.FLAG_IMMUTABLE` throughout; `FLAG_SECURE` on floating overlay; `VISIBILITY_PRIVATE` default on notifications; `.gitignore` excludes `*.jks`, `*.keystore`, `local.properties`, `dist/*.apk`.
- **Animation & Performance:** **PASS** — `PopupIdle` timer starts only after entrance animation settles and pauses on touch/scroll/background/dialog; `ReminderOverlay.remove()` runs only after exit animation completes (or `ACTION_SCREEN_OFF`); `DayTheme` now updates `isAppearanceLightNavigationBars` for `PopupActivity` as well as `MainActivity`.
- **Physical-Device & Release Signing Status:** Physical-device system checks (Doze, Battery Saver, real reboot, physical Quick Settings shade, wallpaper dynamic color) remain **PENDING** per [DEVICE_TEST_CHECKLIST.md](DEVICE_TEST_CHECKLIST.md). Local signed release APK is **BLOCKED** (no release keystore configured locally); CI release workflow is ready in [.github/workflows/android-release.yml](.github/workflows/android-release.yml) pending GitHub push and repository signing secrets.
