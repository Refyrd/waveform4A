# waveform4A

Android-приложение для визуализации waveform аудио на Rust и Kotlin в стиле Material 3 Expressive.

## Обзор

Приложение открывает локальные аудиотреки через системный выбор файлов Android, декодирует их в Rust с помощью Symphonia и рисует интерактивный эквалайзер-waveform в стиле Material 3 Expressive с настройкой фона, цвета и толщины линии.

## Архитектура

- `rust/` - Нативная библиотека на Rust (`waveform4a`) на базе `symphonia` и `jni`. Читает файловый дескриптор Android за один потоковый проход с ограниченным потреблением памяти и возвращает нормализованные значения амплитуды и метаданные трека.
- `app/` - Интерфейс на Kotlin и Jetpack Compose с использованием `MaterialExpressiveTheme`, `MotionScheme.expressive()`, `LinearWavyProgressIndicator`, `CircularWavyProgressIndicator`, живой Canvas-визуализации по реальному скользящему окну аудио (`Wave` и `Bars`, плоская линия в тишине/на паузе), настройкой фона, цвета, толщины линии, высоты, силы и плавности колебаний, воспроизведением через `MediaPlayer` и экспортом видео в MP4 со звуком (`MediaCodec` + `MediaMuxer`).

## Поддерживаемые форматы

MP3, FLAC, WAV, OGG (Vorbis), M4A (AAC / ALAC).

## Требования (Windows / Linux / macOS)

1. Android SDK (compileSdk 37) и Android NDK
2. JDK 17 или новее
3. Rust toolchain с `cargo-ndk` и целями Android:
   ```powershell
   cargo install cargo-ndk
   rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
   ```

## Сборка и тестирование

Сборка одной командой на Windows (проверяет окружение, запускает тесты Rust, JVM-тесты Kotlin и собирает APK):
```powershell
.\build.ps1
```

Либо вручную по шагам:

Запуск модульных тестов Rust:
```powershell
cd rust
cargo test
```

Сборка debug APK (после открытия в Android Studio или генерации Gradle wrapper; Gradle автоматически запускает `cargo ndk` через задачу `buildRustLibs`):
```powershell
.\gradlew.bat assembleDebug
```

Запуск JVM-тестов Kotlin:
```powershell
.\gradlew.bat testDebugUnitTest
```

## Релиз через GitHub Actions

Отправьте тег версии (`v*`) или запустите workflow **Release APK** вручную во вкладке Actions на GitHub, чтобы прогнать тесты и опубликовать `release` и `debug` APK в GitHub Releases:
```powershell
git tag v0.1.0
git push origin main v0.1.0
```

При желании можно добавить секреты репозитория для релизной подписи (`RELEASE_KEYSTORE_BASE64`, `RELEASE_KEYSTORE_PASS`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASS`); без них используется debug-подпись.
