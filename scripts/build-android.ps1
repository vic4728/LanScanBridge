# Builds the Android scanner app: runs JVM unit tests, assembles the debug APK and copies it to dist.
param(
    [string]$ApkName = "LanScanBridge-1.0.1-debug.apk"
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$android = Join-Path $root "android"
$dist = Join-Path $root "dist\android"

if (-not $env:ANDROID_HOME) {
    $sdk = Join-Path $env:LOCALAPPDATA "Android\Sdk"
    if (Test-Path $sdk) {
        $env:ANDROID_HOME = $sdk
    } else {
        Write-Warning "ANDROID_HOME is not set and $sdk was not found. Set ANDROID_HOME or edit android\local.properties."
    }
}

Push-Location $android
try {
    & ".\gradlew.bat" --console=plain testDebugUnitTest assembleDebug
    if ($LASTEXITCODE -ne 0) { throw "Gradle build failed." }
} finally {
    Pop-Location
}

New-Item -ItemType Directory -Force -Path $dist | Out-Null
$apk = Join-Path $android "app\build\outputs\apk\debug\app-debug.apk"
Copy-Item $apk (Join-Path $dist $ApkName) -Force
Write-Host "Done: $(Join-Path $dist $ApkName)" -ForegroundColor Green
