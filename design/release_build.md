# Release Build

How the release build of TX-NOISE is made small, fast to start and safe to ship, and how
it is checked. Signing and uploading are covered separately (Play readiness §1).

## 1. Code and resource shrinking (R8)

`app/build.gradle.kts` enables, for the `release` build type:

| Setting                   | Effect                                                          |
|---------------------------|-----------------------------------------------------------------|
| `isMinifyEnabled = true`  | R8 removes unused code, optimizes and obfuscates the rest        |
| `isShrinkResources = true`| Resources no remaining code refers to are dropped                |

The release APK is about 1.3 MB; the debug APK is about 13 MB.

**Keep rules.** `app/proguard-rules.pro` adds none beyond keeping file and line numbers in
stack traces. The app uses no reflection, serialization or JNI, the AndroidX libraries ship
their own consumer rules, and manifest components (`MainActivity`, `AudioService`) are kept
automatically. Add a rule only together with the failure that made it necessary.

**Crash reports.** R8 writes `app/build/outputs/mapping/release/mapping.txt`. An App Bundle
(`bundleRelease`) includes it, so Play Console deobfuscates crash stack traces without a
manual upload.

**Logging.** The only log call is `Log.e` for an unexpected exception in the playback loop,
which is worth keeping in release builds.

## 2. Baseline Profile

A Baseline Profile lists the classes and methods the app uses at startup and in everyday
use. Play (or `androidx.profileinstaller` for sideloaded installs) compiles them ahead of
time, so they don't start out interpreted, which shortens cold start and the first
interactions.

The `:baselineprofile` module (an `com.android.test` module targeting `:app`) holds:

| File                          | Purpose                                                        |
|-------------------------------|----------------------------------------------------------------|
| `Journey.kt`                  | The everyday journey, shared by both tests                      |
| `BaselineProfileGenerator.kt` | Records the profile while running the journey                   |
| `StartupBenchmarks.kt`        | Cold start with no precompilation vs. with the profile          |
| `ReleaseSmokeTest.kt`         | Runs the journey once on the minified build                     |

The journey: cold start, Play, every preset, drag two faders (the preset becomes Custom),
toggle Modulation, Stop, then kill the process and cold start again. It finds controls by
their Compose test tags, which the app exposes as resource IDs (`testTagsAsResourceId` on
the root `Scaffold`), and checks the OLED's accessibility text (`PRESET: …, STATE: …`) at
each step.

### Regenerating

```bash
./gradlew :app:generateReleaseBaselineProfile
```

This runs the generator on the `pixel6Api36` Gradle Managed Device and writes
`app/src/release/generated/baselineProfiles/` (`baseline-prof.txt` and
`startup-prof.txt`), which are committed. Regenerate after changes to startup, the console
UI or the audio service.

### Measuring startup

```bash
./gradlew :baselineprofile:pixel6Api36BenchmarkReleaseAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=io.github.micahcatlin.txnoise.baselineprofile.StartupBenchmarks
```

Measure on a real phone, connected over USB (add a connected-device run, or run the test
from Android Studio). Emulator timings are too noisy to use: on the `pixel6Api36` managed
device, cold starts within a single mode ranged from 520 ms to 1.9 s, and the two modes'
medians (about 1.06 s and 1.08 s) were indistinguishable.

### Smoke test of the minified build

The baseline-profile plugin derives two variants from `release`: `nonMinifiedRelease`, which
the generator uses (so the profile names unobfuscated classes), and `benchmarkRelease`, with
the same R8 rules as `release` but signed with the debug key. `ReleaseSmokeTest` runs the
journey once on `benchmarkRelease`, so it checks that the shrunk app starts, binds to its
service, plays, changes presets and faders, and restores settings from DataStore after a
cold start. It runs with the startup benchmarks:

```bash
./gradlew :baselineprofile:pixel6Api36BenchmarkReleaseAndroidTest
```

Run it before every release build that changes dependencies or `proguard-rules.pro`.

## 3. Store screenshots

```bash
./gradlew storeScreenshots
```

exports four golden images (playing, Brown preset, custom faders, Modulation) for the
phone (Pixel 9 Pro XL) and 10-inch tablet (Pixel Tablet) listings to
`app/build/store-screenshots/<phone|tablet-10in>/`.

Play requires each side to be 320–3840 px, the long side at most twice the short one, and
no transparency. The phone goldens are taller than 2:1 (1344 × 2992), so the task widens
them to exactly 2:1 by repeating their edge colour, the console's near-black background,
which leaves the picture unchanged. The tablet goldens (2560 × 1600) already fit.

The goldens are taken in screenshot mode (fixed clock, frozen spectrum, demo-mode status
bar at 12:00 with full battery), so they are already clean for a store listing. Rerun
`recordScreenshots` before a release if the UI has changed.
