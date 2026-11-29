plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
  alias(libs.plugins.baselineprofile)
}

/** Gradle Managed Device name -> device profile used for screenshot regression tests. */
val screenshotDevices = linkedMapOf(
    "pixel4aApi36" to "Pixel 4a",
    "pixel9ProXlApi36" to "Pixel 9 Pro XL",
    "pixelTabletApi36" to "Pixel Tablet",
)

android {
    namespace = "io.github.micahcatlin.txnoise"
    compileSdk = 36
    defaultConfig {
        applicationId = "io.github.micahcatlin.txnoise"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            // R8 shrinks, optimizes and obfuscates code; unused resources are then removed.
            // The mapping file is packaged in the bundle so Play deobfuscates crash reports.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
      compose = true
      aidl = false
      buildConfig = false
      shaders = false
    }

    packaging {
      resources {
        excludes += "/META-INF/{AL2.0,LGPL2.1}"
      }
    }
    
    testOptions {
        // Screenshot regression devices: see design/screenshot_testing.md
        managedDevices {
            allDevices {
                screenshotDevices.forEach { (deviceName, profile) ->
                    create<com.android.build.api.dsl.ManagedVirtualDevice>(deviceName) {
                        device = profile
                        apiLevel = 36
                        systemImageSource = "google"
                    }
                }
            }
            groups {
                create("screenshotDevices") {
                    screenshotDevices.keys.forEach { targetDevices.add(allDevices[it]) }
                }
            }
        }
        unitTests {
            isIncludeAndroidResources = true
            all { test ->
                test.testLogging {
                    events("passed", "skipped", "failed", "standardOut", "standardError")
                }
            }
        }
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  androidTestImplementation(composeBom)
  testImplementation(composeBom)

  // Core Android dependencies
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.activity.compose)

  // Arch Components
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)

  // Compose
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  // Tooling
  debugImplementation(libs.androidx.compose.ui.tooling)
  // Instrumented tests
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  debugImplementation(libs.androidx.compose.ui.test.manifest)

  // Local tests: jUnit, coroutines, Android runner
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation("org.robolectric:robolectric:4.12.1")
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.compose.ui.test.manifest)
  testImplementation(libs.androidx.test.ext.junit)
  testImplementation(libs.androidx.test.core)

  // Instrumented tests: jUnit rules and runners
  androidTestImplementation(libs.androidx.test.core)
  androidTestImplementation(libs.androidx.test.ext.junit)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.androidx.test.espresso.core)
  androidTestImplementation(libs.androidx.test.uiautomator)

  // Navigation
  implementation(libs.androidx.navigation3.ui)
  implementation(libs.androidx.navigation3.runtime)
  implementation(libs.androidx.lifecycle.viewmodel.navigation3)

  // Data Persistence (DataStore)
  implementation(libs.androidx.datastore.preferences)

  // Media Controls (MediaStyle Notification)
  implementation(libs.androidx.media)

  // Installs the baseline profile on devices where Play hasn't (sideloads, older Play Store).
  implementation(libs.androidx.profileinstaller)
  "baselineProfile"(project(":baselineprofile"))
}
// ---------------------------------------------------------------------------------------
// Screenshot regression tasks. Usage is documented in design/screenshot_testing.md.
// ---------------------------------------------------------------------------------------

val screenshotDevice: String? = providers.gradleProperty("screenshotDevice").orNull
val screenshotTestTask = screenshotDevice?.let { "${it}DebugAndroidTest" } ?: "screenshotDevicesGroupDebugAndroidTest"
val goldensPath = "app/screenshots/goldens"
val goldens: Directory = providers.gradleProperty("goldensDir")
    .map { rootProject.layout.projectDirectory.dir(it) }
    .getOrElse(rootProject.layout.projectDirectory.dir(goldensPath))
// AGP copies each device's additional test output into one of these trees, but not
// consistently (some devices land only in outputs/, under another device's name).
// ScreenshotTour names its folder after the emulator's AVD, which is what collect relies on.
val managedDeviceOutput = listOf(
    layout.buildDirectory.dir("intermediates/managed_device_android_test_additional_output"),
    layout.buildDirectory.dir("outputs/managed_device_android_test_additional_output"),
)
val actualScreenshots = layout.buildDirectory.dir("screenshots/actual")
val screenshotReport = layout.buildDirectory.dir("reports/screenshots")

val cleanScreenshotOutput = tasks.register<Delete>("cleanScreenshotOutput") {
    description = "Deletes screenshots left on disk by an earlier managed-device run."
    delete(managedDeviceOutput)
}

tasks.configureEach {
    if (name == screenshotTestTask) {
        dependsOn(cleanScreenshotOutput)
        outputs.upToDateWhen { false }
        outputs.cacheIf { false }
    }
}

val collectScreenshots = tasks.register<screenshots.CollectScreenshotsTask>("collectScreenshots") {
    group = "verification"
    description = "Runs ScreenshotTour on the managed devices and collects the screenshots."
    dependsOn(screenshotTestTask)
    sourceDirs.from(managedDeviceOutput)
    expectedDevices.set(screenshotDevice?.let { listOf(it) } ?: screenshotDevices.keys.toList())
    actualDir.set(actualScreenshots)
    runsDir.set(rootProject.layout.projectDirectory.dir(".screenshots/runs"))
    repoDir.set(rootProject.layout.projectDirectory)
    deviceProfiles.set(screenshotDevices)
}

fun screenshots.CompareScreenshotsTask.thresholds() {
    // Runs on the same host are pixel-identical, so any changed pixel is a real change. The
    // per-channel tolerance only absorbs rounding noise. See design/screenshot_testing.md §7.
    pixelTolerance.set(3)
    maxDiffRatio.set(0.0)
    reportDir.set(screenshotReport)
}

tasks.register<screenshots.CompareScreenshotsTask>("verifyScreenshots") {
    group = "verification"
    description = "Captures screenshots on the managed devices and fails if any differ from the golden images."
    dependsOn(collectScreenshots)
    thresholds()
    baselineDir.set(goldens)
    candidateDir.set(actualScreenshots)
    baselineLabel.set(goldens.asFile.relativeTo(rootDir).path.ifEmpty { "." })
    candidateLabel.set("this run (app/build/screenshots/actual)")
    failOnDiff.set(true)
    onlyDevices.set(listOfNotNull(screenshotDevice))
}

tasks.register<screenshots.AcceptScreenshotsTask>("recordScreenshots") {
    group = "verification"
    description = "Captures screenshots on the managed devices and saves them as the golden images."
    dependsOn(collectScreenshots)
    actualDir.set(actualScreenshots)
    goldensDir.set(goldens)
}

tasks.register<screenshots.AcceptScreenshotsTask>("acceptScreenshots") {
    group = "verification"
    description = "Saves the screenshots from the last run as the golden images, without rerunning the emulators."
    actualDir.set(actualScreenshots)
    goldensDir.set(goldens)
}

/** A screenshot set to compare, and the task that extracts it from git (if any). */
class ScreenshotSource(val dir: Provider<Directory>, val label: String, val producer: TaskProvider<*>?)

/** Resolves a -Pbaseline / -Pcandidate value: a directory, or git:<ref> for committed goldens. */
fun screenshotSource(propertyName: String): ScreenshotSource? {
    val value = providers.gradleProperty(propertyName).orNull ?: return null
    if (!value.startsWith("git:")) return ScreenshotSource(provider { rootProject.layout.projectDirectory.dir(value) }, value, null)
    val ref = value.removePrefix("git:")
    val extract = tasks.register<screenshots.ExtractGitGoldensTask>("extract${propertyName.replaceFirstChar { it.uppercase() }}Goldens") {
        this.ref.set(ref)
        this.goldensPath.set(goldensPath)
        repoDir.set(rootProject.layout.projectDirectory)
        outputDir.set(layout.buildDirectory.dir("screenshots/git-$propertyName"))
    }
    return ScreenshotSource(extract.flatMap { it.outputDir }, value, extract)
}

tasks.register<screenshots.CompareScreenshotsTask>("compareScreenshots") {
    group = "verification"
    description = "Compares two screenshot sets: -Pbaseline=<dir|git:ref> -Pcandidate=<dir|git:ref>. No emulator needed."
    thresholds()
    val baseline = screenshotSource("baseline")
    val candidate = screenshotSource("candidate")
    if (baseline != null && candidate != null) {
        baselineDir.set(baseline.dir)
        candidateDir.set(candidate.dir)
        listOfNotNull(baseline.producer, candidate.producer).forEach { dependsOn(it) }
        baselineLabel.set(baseline.label)
        candidateLabel.set(candidate.label)
    } else {
        doFirst { throw GradleException("Pass both -Pbaseline=<dir|git:ref> and -Pcandidate=<dir|git:ref>") }
        baselineLabel.set(""); candidateLabel.set("")
    }
    failOnDiff.set(providers.gradleProperty("failOnDiff").map { it.toBoolean() }.orElse(false))
    onlyDevices.set(listOfNotNull(screenshotDevice))
}

tasks.register<screenshots.StoreScreenshotsTask>("storeScreenshots") {
    group = "distribution"
    description = "Exports Google Play store screenshots from the golden images to build/store-screenshots."
    goldensDir.set(goldens)
    // Play's 10-inch tablet slot takes the Pixel Tablet; the 7-inch slot is optional.
    devices.set(mapOf("pixel9ProXlApi36" to "phone", "pixelTabletApi36" to "tablet-10in"))
    screenshots.set(listOf("03_playing", "06_preset_brown", "09_custom", "11_modulation"))
    outputDir.set(layout.buildDirectory.dir("store-screenshots"))
}
