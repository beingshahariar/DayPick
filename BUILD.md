# Build and verify

Run these commands in the workspace with the tools listed in [SETUP.md](SETUP.md).

```powershell
.\build-apk.bat
.\build-apk.bat -Mode Test
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\install-apk.ps1
```

The default VS Code build task runs the debug build. The build script verifies the APK signature with Android Build-Tools before copying it to `dist`. Open `dist/index.html` locally or serve the folder with `python -m http.server --directory dist`.

For instrumentation, connect an Android 16+ device or emulator and run `.\gradlew.bat :app:connectedDebugAndroidTest`. For release signing, set `DAYPICK_KEYSTORE`, `DAYPICK_STORE_PASSWORD`, `DAYPICK_KEY_ALIAS`, and `DAYPICK_KEY_PASSWORD` in the current shell and run `.\build-apk.bat -Mode Release`. The build script checks for all four values before preparing a release download.

On a device, test calendar permission denial and grant, recurring and all-day events, timezone changes, tile add and reopen, dismissal gestures and timers, scheduled reminders with exact access enabled and disabled, notification action buttons, overlay fallback, and reboot reconciliation. System notification presentation and timing are subject to Android settings. Force-stop pauses delivery until Day Pick is opened again.

## Initial verification

The debug APK and Android instrumentation APK assembled successfully. Seven JVM tests passed, covering date boundaries, recurrence, reminder identity and offsets, overlap detection, defaults, and palette contrast. Android Lint reported zero errors and 13 available-version warnings.

APK signing and the packaged Android 16 minimum were verified with Android Build-Tools. The local access page serves the signed APK and lists its SHA-256 checksum. ADB found no Android device or emulator. On-device instrumentation and visual, notification, reboot, and Quick Settings checks remain pending.





