# NoiseMask

An Android noise generator styled after a hardware mixing console. It plays
continuous noise through a 7-band equalizer that you shape with on-screen faders.
Five presets (White, Pink, Brown, Blue, Grey) set the faders in one tap, and an
OLED-style display and live spectrum view show what you're hearing. Playback
continues in the background through a foreground service with media controls, and
your settings are saved between launches.

## Requirements

- Android Studio (current stable release) or the Android SDK command-line tools
- JDK 17 (Gradle provisions it automatically through the toolchain resolver)
- A device or emulator running Android 7.0 (API 24) or newer

## Build and run

```bash
# Build a debug APK
./gradlew assembleDebug

# Install it on a connected device or running emulator
./gradlew installDebug

# Run unit tests (JVM / Robolectric)
./gradlew test

# Run instrumented tests on a connected device or emulator
./gradlew connectedAndroidTest
```

Or open the project folder in Android Studio and run the `app` configuration.

## Project layout

| Path                                   | Contents                                              |
|----------------------------------------|-------------------------------------------------------|
| `app/src/main/java/.../audio/`         | Noise generation and biquad EQ filter graph           |
| `app/src/main/java/.../service/`       | Foreground audio service and media notification       |
| `app/src/main/java/.../data/`          | Settings persistence (Jetpack DataStore)              |
| `app/src/main/java/.../ui/`            | Compose UI: faders, presets, OLED and spectrum views  |
| `design/`                              | Design documents                                      |

## Design documents

- [Technical design](design/design_doc.md): DSP, UI and architecture
- [Screenshot regression testing](design/screenshot_testing.md): proposed
  golden-image testing on emulators (not yet implemented)

## License

[MIT](LICENSE)
