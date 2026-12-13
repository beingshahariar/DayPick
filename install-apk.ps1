param([ValidateSet('debug','release')][string]$Variant = 'debug', [string]$Serial)
. "$PSScriptRoot/android-env.ps1"
$apk = Join-Path $PSScriptRoot "dist/DayPick-v1.0.0-$Variant.apk"
if (-not (Test-Path -LiteralPath $apk)) { throw "Build the $Variant APK first." }
$target = if ($Serial) { @('-s', $Serial) } else { @() }
& $dayPickAdb @target install -r $apk
exit $LASTEXITCODE
