$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $MyInvocation.MyCommand.Path

function Require-Cmd($name, $hint) {
    if (-not (Get-Command $name -ErrorAction SilentlyContinue)) {
        Write-Host "Missing '$name'. Install: $hint" -ForegroundColor Red
        exit 1
    }
}

Require-Cmd "cargo" "winget install Rustlang.Rustup (then reopen PowerShell)"
Require-Cmd "rustup" "winget install Rustlang.Rustup"

$ndkInstalled = cargo ndk --version 2>$null
if ($LASTEXITCODE -ne 0) {
    Write-Host "Installing cargo-ndk and Android Rust targets..."
    cargo install cargo-ndk
    rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
}

$sdk = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, "$env:LOCALAPPDATA\Android\Sdk") |
    Where-Object { $_ -and (Test-Path $_) } | Select-Object -First 1
if (-not $sdk) {
    Write-Host "Missing Android SDK. Install Android Studio or Android cmdline-tools (SDK 37 + NDK) and set ANDROID_HOME." -ForegroundColor Red
    exit 1
}
$env:ANDROID_HOME = $sdk

if (-not (Test-Path "$root\gradlew.bat")) {
    Require-Cmd "gradle" "Open project in Android Studio once, or install Gradle (winget install Gradle.Gradle)"
    gradle -p $root wrapper
}

cargo test --manifest-path "$root\rust\Cargo.toml"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

& "$root\gradlew.bat" -p $root testDebugUnitTest assembleDebug
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

Write-Host "APK ready: $root\app\build\outputs\apk\debug\app-debug.apk" -ForegroundColor Green
