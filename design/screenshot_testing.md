# Screenshot Regression Testing

> **Status: Implemented.** The code lives in
> `app/src/androidTest/.../screenshots/ScreenshotTour.kt` (the tour),
> `buildSrc/src/main/kotlin/screenshots/` (comparison, report and archive tasks) and the
> screenshot section at the end of `app/build.gradle.kts` (task wiring and devices).

The app's UI is checked for visual regressions by running the real app in Android
emulators at three screen sizes, stepping through its main modes, taking a screenshot
of each, and comparing those screenshots to approved **golden images** stored in the
repository. A run fails when any screenshot differs from its golden image by more than
a small tolerance. Each run also produces an HTML report showing the golden image,
the new screenshot and a highlighted diff side by side.

---

## 1. Quick start

```bash
# Check the current code against the approved golden images (run before every PR)
./gradlew verifyScreenshots

# Open the report from the last run
open app/build/reports/screenshots/index.html

# Accept the new screenshots as the golden images (after reviewing the report)
./gradlew recordScreenshots
```

The first run takes several minutes, because Gradle downloads the Android 16 (API 36)
system image and creates the emulators. Later runs reuse them, and a full run of all
three devices takes about 4–5 minutes, since the emulators run one after another.

Prerequisites:

- The Android SDK is installed and `ANDROID_HOME` is set (Android Studio does this).
- A JDK is available to run Gradle. If `java -version` fails in your terminal, use the
  one bundled with Android Studio:
  ```bash
  export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
  ```
- Git LFS is installed (`brew install git-lfs`, then `git lfs install` once).
- The SDK licenses are accepted (`sdkmanager --licenses`).
- About 15 GB of free disk space for the three emulator images and snapshots.
- No emulator window is needed. The emulators run headless.

---

## 2. Devices

The emulators are defined in `app/build.gradle.kts` as Gradle Managed Devices. Gradle
creates, boots and shuts them down as needed, so nobody has to create AVDs by hand.

| Device name         | Profile        | Approx. size    | Why it is included                          |
|---------------------|----------------|-----------------|---------------------------------------------|
| `pixel4aApi36`      | Pixel 4a       | 393 × 851 dp    | Small phone: checks that the console fits    |
| `pixel9ProXlApi36`  | Pixel 9 Pro XL | 448 × 997 dp    | Large phone: main target device             |
| `pixelTabletApi36`  | Pixel Tablet   | 1280 × 800 dp   | Tablet: large-screen layout and orientation |

All three run API 36 with the `google_apis` system image. Older API levels are
deliberately out of scope because the app targets only new devices.

> **Tablet orientation:** with `targetSdk = 36`, Android 16 ignores
> `android:screenOrientation="portrait"` on large screens. The tablet screenshots
> therefore show the console in landscape. This is expected, and it is one of the
> main reasons the tablet is included.

The three devices form the device group `screenshotDevices`. To run on just one
device during iteration:

```bash
./gradlew verifyScreenshots -PscreenshotDevice=pixel4aApi36
```

---

## 3. What gets captured

The test `ScreenshotTour` (in `app/src/androidTest/.../screenshots/`) starts from a
freshly installed app and captures these screens on each device:

| #  | File name                   | Steps                                                            |
|----|-----------------------------|------------------------------------------------------------------|
| 01 | `01_permission_dialog.png`  | First launch: notification permission dialog over the console   |
| 02 | `02_stopped.png`            | Permission granted, default state, not playing                   |
| 03 | `03_playing.png`            | Play pressed: OLED shows RUNNING and a frozen elapsed time       |
| 04 | `04_preset_white.png`       | Stop, then the WHITE preset selected                             |
| 05 | `05_preset_pink.png`        | PINK preset                                                      |
| 06 | `06_preset_brown.png`       | BROWN preset                                                     |
| 07 | `07_preset_blue.png`        | BLUE preset                                                      |
| 08 | `08_preset_grey.png`        | GREY preset                                                      |
| 09 | `09_custom.png`             | Starting from GREY, faders 1 and 7 set to fixed custom values; OLED shows CUSTOM |
| 10 | `10_custom_after_relaunch.png` | App closed and relaunched: all 7 fader values restored        |
| 11 | `11_modulation.png`         | Band toggles 2 and 6 turned off, DEPTH 6 dB, PERIOD 10 s, MOD on, playing; spectrum drawn at the frozen Modulation time |
| 12 | `12_modulation_after_relaunch.png` | Stopped, app closed and relaunched: all Modulation settings restored |

Screenshots cover the **full emulator screen**, including the status and navigation
bars and system dialogs. They are taken with `UiAutomation.takeScreenshot()`, not
Compose's own capture, which misses system UI.

The background-playback notification is not captured on purpose. It is assumed to
work if the screens above are correct.

### Adding a new screen

1. Add a step to `ScreenshotTour` that brings the app into the new state, then calls
   `capture("11_my_new_state")`. Keep the two-digit prefix so files sort in tour order.
2. Run `./gradlew recordScreenshots` to create its golden images on all three devices.
3. Review the new images in the report, then commit them with the code change.

---

## 4. Where files live

| Path                                               | In git? | Contents                                        |
|----------------------------------------------------|---------|-------------------------------------------------|
| `app/screenshots/goldens/<device>/*.png`           | Yes     | Approved golden images                          |
| `app/build/screenshots/actual/<device>/*.png`      | No      | Screenshots from the most recent run            |
| `app/build/reports/screenshots/index.html`         | No      | Diff report for the most recent run             |
| `app/build/reports/screenshots/summary.json`       | No      | Machine-readable pass/fail per image            |
| `.screenshots/runs/<run-id>/<device>/*.png`        | No      | Archive of past runs (gitignored), see §6        |

Golden images are stored with **Git LFS** so re-recording doesn't bloat the
repository history (`app/screenshots/goldens/**/*.png` is tracked in
`.gitattributes`). Run `git lfs install` once per machine.

---

## 5. Reviewing changes you've made

This is the everyday workflow when you have pending changes, committed or not,
and want to see how they affect the UI.

1. **Run the check:**
   ```bash
   ./gradlew verifyScreenshots
   ```
   The task builds the debug APK and test APK, runs `ScreenshotTour` on all three
   devices, then compares every screenshot with its golden image. The goldens in your
   working tree are the "previous" state; the new screenshots are the "current" state.

2. **Read the result.** The console prints one line per image, for example:
   ```
   pixel4aApi36      05_preset_pink.png         PASS
   pixel9ProXlApi36  09_custom.png              FAIL  1.82% pixels differ (limit 0.00%)
   pixelTabletApi36  12_eq_detail.png           NEW   no golden image
   ```
   If any image is `FAIL` or `NEW`, the task fails and lists the report path. A golden
   image the tour no longer produces is reported as `MISSING` and also fails.

3. **Open the report** at `app/build/reports/screenshots/index.html`. Failed images
   are listed first and grouped by device. For each failure the report shows:
   - **Golden**: the approved image
   - **Actual**: the new screenshot
   - **Diff**: the golden image dimmed, with differing pixels painted magenta
   - **Swipe**: a slider that wipes between golden and actual, for spotting small shifts
   - The differing-pixel percentage and the bounding box of the changed area

   Passing images can be expanded too, so you can sanity-check the whole tour.

4. **Decide:**
   - **The change is a bug:** fix the code and run `verifyScreenshots` again.
   - **The change is intended:** accept it as the new golden image:
     ```bash
     ./gradlew recordScreenshots
     ```
     This runs the tour again and overwrites the goldens. To accept the run you just
     reviewed without rerunning the emulators, use:
     ```bash
     ./gradlew acceptScreenshots
     ```
     This copies `app/build/screenshots/actual/` over the goldens.

5. **Commit the updated goldens together with the code change** that caused them, so a
   reviewer sees the image changes in the same PR. GitHub's image diff view (2-up,
   swipe, onion skin) works for LFS-tracked PNGs.

---

## 6. Comparing any two runs

Sometimes you want to compare two runs that aren't the golden images, for example
before and after a refactor that shouldn't change anything, or two branches.

Every `verifyScreenshots` or `recordScreenshots` run is archived under
`.screenshots/runs/<run-id>/`, where `<run-id>` is
`<yyyyMMdd-HHmmss>-<short git sha>` with `-dirty` appended if the working tree had
uncommitted changes. `.screenshots/runs/latest` always points to the newest run.

```bash
# List archived runs
ls .screenshots/runs/

# Compare two archived runs (no emulator needed; takes seconds)
./gradlew compareScreenshots \
  -Pbaseline=.screenshots/runs/20261107-101500-e797f77 \
  -Pcandidate=.screenshots/runs/latest

# Compare the latest run with the goldens as committed on another branch or commit
./gradlew compareScreenshots -Pbaseline=git:main -Pcandidate=.screenshots/runs/latest
```

`-Pbaseline` and `-Pcandidate` each accept:
- a directory laid out as `<device>/*.png`
- `git:<ref>`, which reads `app/screenshots/goldens/` as it is at that git ref

`compareScreenshots` writes the same HTML report as `verifyScreenshots`, at
`app/build/reports/screenshots/index.html`. It reports differences without failing
the build unless you pass `-PfailOnDiff=true`.

A typical "did my refactor change anything?" sequence:

```bash
git stash                       # back to the clean state
./gradlew recordScreenshots -PgoldensDir=.screenshots/runs/before   # capture without touching goldens
git stash pop                   # bring the refactor back
./gradlew verifyScreenshots -PgoldensDir=.screenshots/runs/before   # compare against that capture
```

`-PgoldensDir` points either task at a different golden directory, so you can use
`recordScreenshots` and `verifyScreenshots` for scratch comparisons without changing
the committed goldens.

Old runs are not pruned automatically. Delete `.screenshots/runs/` whenever you like.

---

## 7. How the comparison decides pass or fail

Each image pair is compared pixel by pixel:

- **Image sizes must match exactly.** A size change always fails, since it means a device
  or orientation change.
- A pixel **differs** if any RGB channel differs by more than **3/255**. This absorbs
  rounding noise only.
- An image **fails** if **any** pixel differs.

There's deliberately no allowance for a share of changed pixels. Runs on the same host
are pixel-identical (measured: 0 differing pixels across separate emulator boots), so
every differing pixel is a real change. A percentage allowance would hide real
regressions: changing one fader label from `14kHz` to `15kHz` changes only 137 pixels,
which is 0.005% of a Pixel 4a screen and well under the 0.05% allowance first proposed.

The thresholds are set in `thresholds()` near the end of `app/build.gradle.kts`. Change them
only with a comment explaining why.

---

## 8. Determinism: what makes the screenshots repeatable

Golden comparison only works if the same code produces the same pixels every run. These
are the sources of variation and how each is controlled.

### 8.1 Controlled by the test harness (no app changes)

| Source of variation             | Control                                                                  |
|---------------------------------|--------------------------------------------------------------------------|
| Saved state from earlier runs   | Each run installs the app fresh on a clean emulator boot, so the permission is not yet granted; the tour also deletes saved settings before it starts |
| Status bar clock, battery, signal | SystemUI demo mode, enabled by the test: clock 12:00, battery 100% not charging, Wi-Fi and mobile icons hidden, no notification icons |
| Host CPU contention              | The emulators run one at a time (`maxConcurrentDevices=1` in `gradle.properties`). Running three software-rendered emulators at once starved System UI, leaving "isn't responding" dialogs and bug-report toasts in screenshots |
| System animations               | Window, transition and animator scales set to 0                          |
| Button press and spring animations | Test waits for Compose idle and then a fixed 500 ms before each capture |
| Locale, font size, dark mode    | Forced to `en-US`, font scale 1.0, light system UI                       |
| GPU rendering differences       | Emulators use hardware rendering on the host GPU (`gpu=host` in `gradle.properties`), which is pixel-identical between runs on the same Mac. Software rendering (`swiftshader_indirect`) was tried first, but it was too slow for the large-screen emulators: System UI froze and left dialogs and toasts in screenshots |
| System image updates            | Each run records the emulator's build fingerprint in `device.txt`; the report warns when it differs from the goldens' (see §9) |

### 8.2 Requires app changes

| Source of variation                         | Where                          | Planned change                                          |
|---------------------------------------------|--------------------------------|---------------------------------------------------------|
| OLED elapsed-time counter ticks every second | `OledDisplayView`              | Freeze the counter at a fixed value in screenshot mode  |
| Modulation moves the spectrum curve over time | `MixerConsoleScreen`, `SpectrumDisplayView` | In screenshot mode, draw the curve from the effective gains at a fixed time (5 s, full depth) instead of the live values |
| Fader positions set by touch drags           | `FaderView`                    | Add a semantics `setProgress` action, so tests (and accessibility services) can set exact values |
| Controls can't be found by tests             | Preset, fader, transport composables | Add stable `testTag`s, e.g. `preset_pink`, `fader_3`, `transport_play` |

**Screenshot mode** is a single flag, `DeterministicUi`, provided through a
`CompositionLocal` from `MainActivity`. It's on only when the activity is started
with the intent extra `io.github.micahcatlin.txnoise.DETERMINISTIC_UI=true` **and** the app is
a debuggable build, so release builds can never enter it. Audio keeps playing
normally in screenshot mode. Only what the UI *draws* is fixed.

The noise texture itself (`NoiseGenerator`) already uses a fixed seed, and the
spectrum curve depends only on fader gains and Modulation settings once the Modulation time is frozen, so neither needs further changes.

---

## 9. When golden images must be re-recorded

Re-record all goldens with `./gradlew recordScreenshots`, review the report, and
commit them in their own commit when any of these change:

- The emulator system image. Gradle can't pin a revision, so an SDK update can bring a
  new one. The report then shows a fingerprint warning for each device.
- The Gradle Managed Device definitions, such as device profile or API level
- Comparison or rendering settings, such as the GPU mode. Host and software rendering differ
  by about 17% of pixels on the Pixel 9 Pro XL.
- The reference host type. Goldens are recorded on **Apple Silicon macOS**, and hardware
  rendering depends on the host's GPU and driver. Other Macs, or Linux CI runners, may
  render slightly differently. Whether every engineer's Mac produces identical pixels
  hasn't been tested yet. If it doesn't, the options are a shared reference machine for
  recording, per-host golden sets, or a small tolerance. This needs deciding before CI is
  set up.

---

## 10. Troubleshooting

| Symptom                                           | Likely cause / fix                                                    |
|---------------------------------------------------|-----------------------------------------------------------------------|
| Every image fails with a small, even diff          | A different rendering setup or system image revision; check §9         |
| Only the status bar area differs                   | Demo mode didn't apply; check the test log for `sysui demo` errors     |
| `03_playing` differs but no others                 | The app isn't in screenshot mode; check the intent extra and that the build is debug |
| Emulator fails to boot / "license not accepted"   | Run `sdkmanager --licenses`; free disk space                           |
| Run is slow every time                             | Don't run `./gradlew clean` or delete the device snapshots; `cleanManagedDevices` forces a full re-create |
| Want to watch the emulator during a run            | Add `-Pandroid.experimental.testOptions.managedDevices.emulator.showKernelLogging=true` for logs, or run `ScreenshotTour` from Android Studio on a normal AVD with a fresh install (images won't match goldens, but you can watch the steps) |
| `java` / "Unable to locate a Java Runtime"         | Set `JAVA_HOME` as shown in §1                                         |
| Test fails with "Permission dialog did not appear" | Find `failure.png` under `app/build/intermediates/` or `app/build/outputs/` in a `managed_device_android_test_additional_output/.../<AVD>/` folder. A persistent System UI dialog means the host is overloaded; close other emulators or run one device at a time with `-PscreenshotDevice` |

---

## How it is built

- **Devices:** the `screenshotDevices` map at the top of `app/build.gradle.kts` defines
  the Gradle Managed Devices and the `screenshotDevices` group.
- **Tour:** `ScreenshotTour` launches `MainActivity` with the screenshot-mode intent
  extra. It drives the UI through Compose test tags (`preset_*`, `fader_0`…`fader_6`,
  `transport_play`, `transport_stop`) and UiAutomator for the permission dialog. It saves
  PNGs to the instrumentation's `additionalTestOutputDir`, in a folder named after the
  emulator's AVD (`ro.boot.qemu.avd_name`). AGP copies them off the device into
  `app/build/intermediates/managed_device_android_test_additional_output/` or
  `app/build/outputs/managed_device_android_test_additional_output/`. It isn't
  consistent about which, and sometimes files one device's output under another device's
  name. `collectScreenshots` therefore searches both trees, identifies each device by its
  AVD folder name (using the profile names in `screenshotDevices`), keeps the newest copy
  of any duplicate, and **fails if a device that ran produced no screenshots**. It also
  clears `app/build/screenshots/actual/` first, so a missing device can never be compared
  (or accepted) using stale images from an earlier run.
- **Slow emulators:** a freshly booted emulator, especially under load, can show "System
  UI isn't responding". The tour taps **Wait** on such dialogs
  until none has appeared for 5 seconds, before configuring demo mode and while waiting for
  the permission dialog. If the tour fails, it saves `failure.png` next to the device's
  screenshots in one of the folders above.
- **Screenshot mode:** `ui/DeterministicUi.kt` holds the `LocalDeterministicUi` flag,
  the intent extra and the frozen OLED elapsed time. `OledDisplayView` reads the flag.
- **Tasks:** `collectScreenshots` copies pulled images to `app/build/screenshots/actual/`
  and archives the run. `verifyScreenshots`, `recordScreenshots`, `acceptScreenshots` and
  `compareScreenshots` are built on the classes in `buildSrc/src/main/kotlin/screenshots/`,
  with thresholds set in `thresholds()` in `app/build.gradle.kts`.
