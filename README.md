# waveform4A

Android audio waveform visualizer built with Rust and Kotlin using Material 3 Expressive.

## Overview

The application opens local audio tracks via the Android document picker, decodes them in Rust using Symphonia, and renders an interactive Material 3 Expressive equalizer-style waveform with customizable background, line color, and line thickness.

## Architecture

- `rust/` - Native Rust library (`waveform4a`) using `symphonia` and `jni`. Reads an Android file descriptor in a single streaming pass with bounded memory and outputs normalized peak/RMS bars plus track metadata.
- `app/` - Kotlin and Jetpack Compose UI using `MaterialExpressiveTheme`, `MotionScheme.expressive()`, `LinearWavyProgressIndicator`, `CircularWavyProgressIndicator`, a real-time sliding-window `Canvas` waveform (`Wave` and `Bars`, flat when silent/paused), controls for background, line color, thickness, height, intensity, and smoothness, playback via `MediaPlayer`, and MP4 video export with muxed audio (`MediaCodec` + `MediaMuxer`).

## Supported Audio Formats

MP3, FLAC, WAV, OGG (Vorbis), and M4A (AAC / ALAC).

## Prerequisites (Windows / Linux / macOS)

1. Android SDK (compileSdk 37) and Android NDK
2. JDK 17 or newer
3. Rust toolchain with `cargo-ndk` and Android targets:
   ```powershell
   cargo install cargo-ndk
   rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
   ```

## Build and Test

One-command Windows build (checks prerequisites, runs Rust tests, Kotlin unit tests, and builds the APK):
```powershell
.\build.ps1
```

Or run steps manually:

Run Rust unit tests:
```powershell
cd rust
cargo test
```

Build the Android debug APK (after generating Gradle wrapper or opening in Android Studio; Gradle invokes `cargo ndk` automatically via `buildRustLibs`):
```powershell
.\gradlew.bat assembleDebug
```

Run Kotlin JVM unit tests:
```powershell
.\gradlew.bat testDebugUnitTest
```

## GitHub Actions Release

Push a version tag (`v*`) or run the **Release APK** workflow manually in GitHub Actions to run tests and publish `release` and `debug` APKs to GitHub Releases:
```powershell
git tag v0.1.0
git push origin main v0.1.0
```

Optional repository secrets for custom release signing (`RELEASE_KEYSTORE_BASE64`, `RELEASE_KEYSTORE_PASS`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASS`) fall back to debug signing when unset.
