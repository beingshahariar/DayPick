$ErrorActionPreference = 'Stop'
$localJdk = @(Get-ChildItem -LiteralPath "$PSScriptRoot/.toolchain/jdk" -Directory -ErrorAction SilentlyContinue |
    Where-Object { Test-Path -LiteralPath "$($_.FullName)/bin/java.exe" } | Select-Object -First 1)
if (-not $env:JAVA_HOME -and $localJdk.Count) { $env:JAVA_HOME = $localJdk[0].FullName }
if (-not $env:ANDROID_HOME) {
    $sdkCandidates = @($env:ANDROID_SDK_ROOT, "$PSScriptRoot/.toolchain/sdk", "$env:LOCALAPPDATA/Android/Sdk")
    $env:ANDROID_HOME = $sdkCandidates | Where-Object { $_ -and (Test-Path -LiteralPath "$_/platforms") } | Select-Object -First 1
}
if (Test-Path -LiteralPath "$PSScriptRoot/.toolchain/sdk/platforms") {
    if (-not $env:GRADLE_USER_HOME) { $env:GRADLE_USER_HOME = "$PSScriptRoot/.toolchain/gradle-cache" }
    if (-not $env:ANDROID_USER_HOME) {
        $env:ANDROID_USER_HOME = "$PSScriptRoot/.toolchain/android-user"
        New-Item -ItemType Directory -Force $env:ANDROID_USER_HOME | Out-Null
    }
}
$dayPickGradle = "$PSScriptRoot/gradlew.bat"
$dayPickAdb = if ($env:ANDROID_HOME -and (Test-Path -LiteralPath "$env:ANDROID_HOME/platform-tools/adb.exe")) {
    "$env:ANDROID_HOME/platform-tools/adb.exe"
} elseif (Test-Path -LiteralPath "$PSScriptRoot/.toolchain/adb/platform-tools/adb.exe") {
    "$PSScriptRoot/.toolchain/adb/platform-tools/adb.exe"
} else { 'adb.exe' }
