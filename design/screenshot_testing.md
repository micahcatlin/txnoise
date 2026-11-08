# Screenshot Regression Testing

> **Status: Proposed, not yet implemented.** This document describes the intended
> engineer workflow. Commands and paths below do not work until the build work in
> [Implementation plan](#implementation-plan) is done.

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
system image and creates the emulators. Later runs reuse them.

Prerequisites:

- The Android SDK is installed and `ANDROID_HOME` is set (Android Studio does this).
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
| 03 | `03_playing.png`            | Play pressed: OLED shows RUNNING with its waveform              |
| 04 | `04_preset_white.png`       | Stop, then the WHITE preset selected                             |
| 05 | `05_preset_pink.png`        | PINK preset                                                      |
| 06 | `06_preset_brown.png`       | BROWN preset                                                     |
| 07 | `07_preset_blue.png`        | BLUE preset                                                      |
| 08 | `08_preset_grey.png`        | GREY preset                                                      |
| 09 | `09_custom.png`             | Starting from GREY, faders 1 and 7 set to fixed custom values; OLED shows CUSTOM |
| 10 | `10_custom_after_relaunch.png` | App closed and relaunched: all 7 fader values restored        |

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
   pixel9ProXlApi36  09_custom.png              FAIL  1.82% pixels differ (limit 0.05%)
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
  tiny anti-aliasing noise.
- An image **fails** if more than **0.05%** of its pixels differ. That's about 1,250
  pixels on a Pixel 4a screen (1080 × 2340), enough to absorb noise but far too few to hide a moved,
  missing or recoloured control.

The thresholds are set in `app/build.gradle.kts` (`screenshots { pixelTolerance;
maxDiffRatio }`). Per-image overrides are possible but should be rare and must have a
comment explaining why.

---

## 8. Determinism: what makes the screenshots repeatable

Golden comparison only works if the same code produces the same pixels every run. These
are the sources of variation and how each is controlled.

### 8.1 Controlled by the test harness (no app changes)

| Source of variation             | Control                                                                  |
|---------------------------------|--------------------------------------------------------------------------|
| Saved state from earlier runs   | Android Test Orchestrator with `clearPackageData=true`: each run starts from a fresh install, including revoked permissions |
| Status bar clock, battery, signal | SystemUI demo mode, enabled by the test: clock 12:00, battery 100% not charging, full Wi-Fi, no notification icons |
| System animations               | Window, transition and animator scales set to 0                          |
| Button press and spring animations | Test waits for Compose idle and then a fixed 500 ms before each capture |
| Locale, font size, dark mode    | Forced to `en-US`, font scale 1.0, light system UI                       |
| GPU rendering differences       | Emulators use software rendering (`swiftshader_indirect`), set in `gradle.properties` |
| System image updates            | The system image revision is pinned; changing it means re-recording all goldens (see §9) |

### 8.2 Requires app changes

| Source of variation                         | Where                          | Planned change                                          |
|---------------------------------------------|--------------------------------|---------------------------------------------------------|
| OLED waveform follows live audio RMS         | `OledDisplayView`, `AudioService.audioLevel` | Render a fixed, precomputed waveform in screenshot mode |
| OLED waveform jitter uses unseeded `Random`  | `OledDisplayView`              | Inject the random source; seeded in screenshot mode     |
| OLED elapsed-time counter ticks every second | `OledDisplayView`              | Freeze the counter at a fixed value in screenshot mode  |
| Fader positions set by touch drags           | `FaderView`                    | Add a semantics `setProgress` action, so tests (and accessibility services) can set exact values |
| Controls can't be found by tests             | Preset, fader, transport composables | Add stable `testTag`s, e.g. `preset_pink`, `fader_3`, `transport_play` |

**Screenshot mode** is a single flag, `DeterministicUi`, provided through a
`CompositionLocal` from `MainActivity`. It's on only when the activity is started
with the intent extra `com.example.noisemask.DETERMINISTIC_UI=true` **and** the app is
a debuggable build, so release builds can never enter it. Audio keeps playing
normally in screenshot mode. Only what the UI *draws* is fixed.

The noise texture itself (`NoiseGenerator`) already uses a fixed seed, and the
spectrum curve is computed from fader gains only, so neither needs changes.

---

## 9. When golden images must be re-recorded

Re-record all goldens with `./gradlew recordScreenshots`, review the report, and
commit them in their own commit when any of these change:

- The pinned emulator system image revision
- The Gradle Managed Device definitions, such as device profile or API level
- Comparison or rendering settings, such as the GPU mode
- The reference host type. Goldens are recorded on **Apple Silicon macOS**. Software
  rendering on other hosts, such as Linux x86 CI runners, may differ by a few pixels.
  Running on CI will need either its own golden set or a looser tolerance, to be
  decided when CI is set up.

---

## 10. Troubleshooting

| Symptom                                           | Likely cause / fix                                                    |
|---------------------------------------------------|-----------------------------------------------------------------------|
| Every image fails with a small, even diff          | A different rendering setup or system image revision; check §9         |
| Only the status bar area differs                   | Demo mode didn't apply; check the test log for `sysui demo` errors     |
| `03_playing` differs but no others                 | The app isn't in screenshot mode; check the intent extra and that the build is debug |
| Emulator fails to boot / "license not accepted"   | Run `sdkmanager --licenses`; free disk space                           |
| Run is slow every time                             | Don't run `./gradlew clean` or delete the device snapshots; `cleanManagedDevices` forces a full re-create |
| Want to watch the emulator during a run            | Add `-Pandroid.testoptions.manageddevices.emulator.showKernelLogging=true` for logs, or run `ScreenshotTour` from Android Studio on a normal AVD (images won't match goldens, but you can watch the steps) |

---

## Implementation plan

This is the work needed to make the workflow above real, in rough order:

1. **App testability changes** (§8.2): add `testTag`s, the `setProgress` semantics on
   `FaderView`, and the `DeterministicUi` screenshot mode in `OledDisplayView` and
   `MainActivity`.
2. **Fix the fader restore bug**: `MainActivity.onServiceConnected` restores only
   faders 0–4 (`for (i in 0 until 5)`), but there are 7. Bands 6 and 7 are lost on relaunch,
   so `10_custom_after_relaunch` would record the bug into a golden image. Also bring
   `design_doc.md` up to date with 7 bands.
3. **Remove the template leftovers**: delete `ui/main/MainScreen*`, `DataRepository` and
   the matching tests if nothing else uses them, so the androidTest source set holds only
   real tests.
4. **Gradle setup**: Gradle Managed Device definitions and the `screenshotDevices` group,
   Test Orchestrator with `clearPackageData`, the pinned system image, and the GPU
   setting in `gradle.properties`.
5. **`ScreenshotTour` instrumented test**: harness setup (demo mode, animation scales,
   locale) and the capture steps in §3. Screenshots are written to the test's additional
   output directory, which AGP copies off the device.
6. **Comparison and report tasks**: `verifyScreenshots`, `recordScreenshots`,
   `acceptScreenshots` and `compareScreenshots`, written in Kotlin in `buildSrc` (or an
   included build) using `javax.imageio`, so no external tools such as ImageMagick are needed.
   Plus the HTML report and the run archive.
7. **Repository setup**: Git LFS rule for goldens, `.screenshots/` added to
   `.gitignore`, and the first recorded golden set.
