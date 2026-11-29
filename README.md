# TxNoise

An Android noise generator styled after a hardware mixing console. It plays
continuous noise through a 7-band equalizer that you shape with on-screen faders.
Five presets (White, Pink, Brown, Blue, Grey) set the faders in one tap, and an
OLED-style display and live spectrum view show what you're hearing. Playback
continues in the background through a foreground service with media controls, and
your settings are saved between launches.

## Requirements

- Android Studio (current stable release) or the Android SDK command-line tools
- A JDK to run Gradle. If `java -version` fails, use Android Studio's bundled one:
  `export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"`
  (Gradle then provisions JDK 17 for compiling through the toolchain resolver)
- [Git LFS](https://git-lfs.com) (`brew install git-lfs && git lfs install`) for the
  screenshot golden images
- A device or emulator running Android 7.0 (API 24) or newer

## Build and run

```bash
# Build a debug APK
./gradlew assembleDebug

# Install it on a connected device or running emulator
./gradlew installDebug

# Run unit tests (JVM / Robolectric)
./gradlew test

# Screenshot regression check on three emulators (phone, large phone, tablet)
./gradlew verifyScreenshots

# Regenerate the Baseline Profile (also smoke-tests the minified release build)
./gradlew :app:generateReleaseBaselineProfile

# Export Google Play store screenshots from the golden images
./gradlew storeScreenshots
```

See [Screenshot regression testing](design/screenshot_testing.md) for reviewing
differences and updating the golden images.

Or open the project folder in Android Studio and run the `app` configuration.

## Project layout

| Path                                   | Contents                                              |
|----------------------------------------|-------------------------------------------------------|
| `app/src/main/java/.../audio/`         | Noise generation and biquad EQ filter graph           |
| `app/src/main/java/.../service/`       | Foreground audio service and media notification       |
| `app/src/main/java/.../data/`          | Settings persistence (Jetpack DataStore)              |
| `app/src/main/java/.../ui/`            | Compose UI: faders, presets, OLED and spectrum views  |
| `baselineprofile/`                     | Baseline Profile generator and startup benchmark      |
| `design/`                              | Design documents                                      |

## Design documents

- [Technical design](design/design_doc.md): DSP, UI and architecture
- [Screenshot regression testing](design/screenshot_testing.md): golden-image
  tests on emulators: how to run them, review diffs and compare runs
- [Release build](design/release_build.md): code shrinking, the Baseline Profile and
  store screenshots

## License

[MIT](LICENSE)
