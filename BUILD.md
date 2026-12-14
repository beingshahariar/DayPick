# Build and verify

Run these commands in the workspace with the tools listed in [SETUP.md](SETUP.md).

```powershell
.\build-apk.bat
.\build-apk.bat -Mode Test
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\install-apk.ps1
```

For ordinary installation, use the [published signed APK](https://github.com/beingshahariar/DayPick/releases/latest). A local debug build may use a different signing key and may not install over a production release.

The default VS Code build task runs the debug build. The build script verifies the APK signature with Android Build-Tools before copying it to `dist`. After a successful local build, open the generated `dist/index.html` locally or serve the folder with `python -m http.server --directory dist`.

For instrumentation, connect an Android 16+ device or emulator and run `.\gradlew.bat :app:connectedDebugAndroidTest`. For release signing, set `DAYPICK_KEYSTORE`, `DAYPICK_STORE_PASSWORD`, `DAYPICK_KEY_ALIAS`, and `DAYPICK_KEY_PASSWORD` in the current shell and run `.\build-apk.bat -Mode Release`. The build script checks for all four values before preparing a release download.

On a device, test calendar permission denial and grant, recurring and all-day events, timezone changes, tile add and reopen, dismissal gestures and timers, scheduled reminders with exact access enabled and disabled, notification action buttons, overlay fallback, and reboot reconciliation. System notification presentation and timing are subject to Android settings. Force-stop pauses delivery until Day Pick is opened again.

## Historical initial verification (not current release results)

The debug APK and Android instrumentation APK assembled successfully. Seven JVM tests passed, covering date boundaries, recurrence, reminder identity and offsets, overlap detection, defaults, and palette contrast. Android Lint reported zero errors and 13 available-version warnings.

APK signing and the packaged Android 16 minimum were verified with Android Build-Tools. The local access page serves the signed APK and lists its SHA-256 checksum. ADB found no Android device or emulator. On-device instrumentation and visual, notification, reboot, and Quick Settings checks remain pending.

## GitHub release signing

The release workflow uses JDK 21, Android platform 37.2 and Build-Tools 37.0.0. It runs unit tests and lint, assembles the signed release, verifies its signature and publishes the APK and checksum.

The repository already has working release signing for v1.0.9. Keep the existing production keystore and a secure offline backup; do not generate a replacement key for routine releases. For a new repository, the required Actions secrets are `DAYPICK_KEYSTORE_BASE64`, `DAYPICK_STORE_PASSWORD`, `DAYPICK_KEY_ALIAS` and `DAYPICK_KEY_PASSWORD`. Never commit their values or the keystore.

For each new app release, increase `versionCode` and update `versionName` in `app/build.gradle.kts`. Preserve the application ID and signing identity. The existing workflow skips an already published release tag.

See [PROJECT_STATUS.md](PROJECT_STATUS.md) for current verification.
