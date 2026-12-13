# Windows setup

Install a 64-bit JDK 17 or newer. Set `JAVA_HOME` for the build shell. Install Android command-line tools into an SDK folder so that `cmdline-tools/latest/bin/sdkmanager.bat` is available. Set `ANDROID_HOME` to the SDK folder for the build shell.

From PowerShell, use the SDK manager and follow the license prompts.

```powershell
& "$env:ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager.bat" --licenses
& "$env:ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager.bat" "platforms;android-37.2" "build-tools;37.0.0" "platform-tools"
```

Gradle Wrapper downloads Gradle and dependencies on the first build. The build scripts also recognize matching tools under the workspace’s `.toolchain` directory. Android Studio is optional.

Verify an attached Android 16+ device with `adb devices -l`. Enable USB debugging on the device for ADB installation. The APK can also be copied to the phone and installed through Files.
