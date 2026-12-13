$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$tools = Join-Path $root ".tools"

if (Test-Path "$tools\jdk-21\bin") {
    $env:JAVA_HOME = "$tools\jdk-21"
    $env:PATH = "$tools\jdk-21\bin;$env:PATH"
}
if (Test-Path "$tools\cargo\bin") {
    $env:CARGO_HOME = "$tools\cargo"
    $env:RUSTUP_HOME = "$tools\rustup"
    $env:PATH = "$tools\cargo\bin;$env:PATH"
}
if (Test-Path "$tools\gradle\bin") {
    $env:GRADLE_USER_HOME = "$tools\gradle-home"
    $env:PATH = "$tools\gradle\bin;$env:PATH"
}
if (Test-Path "$tools\android-sdk") {
    $env:ANDROID_HOME = "$tools\android-sdk"
    $env:ANDROID_SDK_ROOT = "$tools\android-sdk"
}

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
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}

cargo test --manifest-path "$root\rust\Cargo.toml"
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

& "$root\gradlew.bat" -p $root testDebugUnitTest assembleDebug
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

Write-Host "APK ready: $root\app\build\outputs\apk\debug\app-debug.apk" -ForegroundColor Green
