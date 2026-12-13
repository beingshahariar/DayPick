param([ValidateSet('Debug', 'Release', 'Test', 'Clean')][string]$Mode = 'Debug')
. "$PSScriptRoot/android-env.ps1"
Push-Location -LiteralPath $PSScriptRoot
try {
    if ($Mode -eq 'Release') {
        foreach ($name in 'DAYPICK_KEYSTORE', 'DAYPICK_STORE_PASSWORD', 'DAYPICK_KEY_ALIAS', 'DAYPICK_KEY_PASSWORD') {
            if (-not [Environment]::GetEnvironmentVariable($name)) { throw "Missing release signing variable $name." }
        }
    }
    $tasks = @(switch ($Mode) {
        'Debug' { ':app:assembleDebug' }
        'Release' { ':app:assembleRelease' }
        'Test' { ':app:testDebugUnitTest'; ':app:lintDebug' }
        'Clean' { 'clean' }
    })
    $gradleArgs = $tasks + '--console=plain'
    if ($Mode -in @('Test', 'Clean')) { $gradleArgs += '--no-daemon' }
    & $dayPickGradle @gradleArgs
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    if ($Mode -notin @('Debug','Release')) { return }
    $variant = $Mode.ToLowerInvariant()
    $source = "app/build/outputs/apk/$variant/app-$variant.apk"
    $verifier = Join-Path $env:ANDROID_HOME 'build-tools/37.0.0/apksigner.bat'
    if (-not (Test-Path -LiteralPath $verifier)) { throw "APK verifier not found in Android Build-Tools 37.0.0." }
    & $verifier verify --verbose $source
    if ($LASTEXITCODE -ne 0) { throw "APK signature verification failed." }
    New-Item -ItemType Directory -Force dist | Out-Null
    $versionMatch = [regex]::Match((Get-Content -Raw 'app/build.gradle.kts'), 'versionName\s*=\s*"([^"]+)"')
    $version = if ($versionMatch.Success) { $versionMatch.Groups[1].Value } else { '1.0.1' }
    $filename = "DayPick-v$version-$variant.apk"
    $apk = Copy-Item -LiteralPath $source -Destination "dist/$filename" -Force -PassThru
    $page = Get-Content -Raw -Encoding UTF8 'apk-page.html'
    $replacements = @{
        '__APK__' = $filename
        '__TYPE__' = $Mode
        '__BYTES__' = ('{0:N0} bytes ({1:N2} MiB)' -f $apk.Length, ($apk.Length / 1MB))
        '__DATE__' = [TimeZoneInfo]::ConvertTimeBySystemTimeZoneId([DateTimeOffset]::UtcNow, 'Bangladesh Standard Time').ToString('yyyy-MM-dd HH:mm zzz')
        '__SHA__' = (Get-FileHash -LiteralPath $apk.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
    }
    foreach ($token in $replacements.Keys) { $page = $page.Replace($token, $replacements[$token]) }
    [IO.File]::WriteAllText((Join-Path $PSScriptRoot 'dist/index.html'), $page)
    Write-Output $apk.FullName
} finally {
    Pop-Location
}
