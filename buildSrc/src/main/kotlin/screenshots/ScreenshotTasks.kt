package screenshots

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import org.gradle.work.DisableCachingByDefault
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.text.SimpleDateFormat
import java.util.Date
import javax.inject.Inject

/** Files that make up one device's screenshot set. */
/** Tour screenshots are named NN_description.png; anything else (e.g. failure.png) is ignored. */
private fun File.isScreenshotFile() = isFile && (name.matches(Regex("""\d\d_.+\.png""")) || name == DEVICE_INFO)
private const val DEVICE_INFO = "device.txt"

private fun File.deviceDirs(): List<File> =
    listFiles { f -> f.isDirectory }?.sortedBy { it.name } ?: emptyList()

/**
 * Compares a candidate screenshot set with a baseline set (both laid out as
 * `<device>/<name>.png`) and writes the HTML report.
 */
@DisableCachingByDefault(because = "Compares freshly captured screenshots")
abstract class CompareScreenshotsTask : DefaultTask() {
    @get:Internal abstract val baselineDir: DirectoryProperty
    @get:Internal abstract val candidateDir: DirectoryProperty
    @get:Internal abstract val reportDir: DirectoryProperty
    @get:Input abstract val baselineLabel: Property<String>
    @get:Input abstract val candidateLabel: Property<String>
    @get:Input abstract val pixelTolerance: Property<Int>
    @get:Input abstract val maxDiffRatio: Property<Double>
    @get:Input abstract val failOnDiff: Property<Boolean>
    /** Devices to compare; empty means every device found in either set. */
    @get:Input abstract val onlyDevices: ListProperty<String>

    init {
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun compare() {
        val baseline = baselineDir.get().asFile
        val candidate = candidateDir.get().asFile
        if (!candidate.isDirectory) throw GradleException("No screenshots to compare at $candidate")

        val only = onlyDevices.get().toSet()
        val devices = (baseline.deviceDirs() + candidate.deviceDirs()).map { it.name }.toSortedSet()
            .filter { only.isEmpty() || it in only }

        val results = mutableListOf<ImageResult>()
        val warnings = mutableListOf<String>()
        if (!baseline.isDirectory) warnings += "No baseline images found at $baseline. Run recordScreenshots to create them."

        for (device in devices) {
            val bDir = File(baseline, device)
            val cDir = File(candidate, device)
            deviceWarning(device, File(bDir, DEVICE_INFO), File(cDir, DEVICE_INFO))?.let { warnings += it }
            val names = (pngs(bDir) + pngs(cDir)).toSortedSet()
            for (name in names) {
                val b = File(bDir, name)
                val c = File(cDir, name)
                results += when {
                    !b.exists() -> ImageResult(device, name, Status.NEW, "no baseline image", candidate = c)
                    !c.exists() -> ImageResult(device, name, Status.MISSING, "not produced by this run", baseline = b)
                    else -> ImageDiff.compare(device, name, b, c, pixelTolerance.get(), maxDiffRatio.get())
                }
            }
        }

        val sorted = results.sortedWith(compareBy({ it.status.ordinal }, { it.device }, { it.name }))
        val report = Report.write(reportDir.get().asFile, sorted, baselineLabel.get(), candidateLabel.get(), warnings)

        val deviceWidth = (results.maxOfOrNull { it.device.length } ?: 6) + 2
        val nameWidth = (results.maxOfOrNull { it.name.length } ?: 10) + 2
        results.sortedWith(compareBy({ it.device }, { it.name })).forEach { r ->
            logger.lifecycle(r.device.padEnd(deviceWidth) + r.name.padEnd(nameWidth) + r.status.name.padEnd(9) +
                if (r.status == Status.PASS) "" else r.message)
        }
        warnings.forEach { logger.warn("Warning: $it") }

        val notPassing = results.count { it.status != Status.PASS }
        val summary = "${results.size - notPassing}/${results.size} screenshots match. Report: file://${report.absolutePath}"
        if (results.isEmpty()) throw GradleException("No screenshots found to compare.")
        if (notPassing > 0 && failOnDiff.get()) {
            throw GradleException("$notPassing screenshot(s) differ from the baseline. $summary")
        }
        logger.lifecycle(summary)
    }

    private fun pngs(dir: File) = dir.listFiles { f -> f.isFile && f.extension == "png" }?.map { it.name } ?: emptyList()

    private fun deviceWarning(device: String, baseline: File, candidate: File): String? {
        if (!baseline.exists() || !candidate.exists()) return null
        fun fingerprint(f: File) = f.readLines().firstOrNull { it.startsWith("fingerprint=") }
        val b = fingerprint(baseline)
        val c = fingerprint(candidate)
        return if (b != c) {
            "$device: emulator system image differs from the baseline ($b vs $c). Expect widespread small diffs; re-record goldens if intended."
        } else null
    }
}

/**
 * Copies screenshots pulled off the managed devices into `actualDir/<device>/` and archives
 * the run under `runsDir/<run-id>/`, updating `runsDir/latest`.
 */
@DisableCachingByDefault(because = "Copies files")
abstract class CollectScreenshotsTask @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    /** Folders AGP may copy the devices' additional test output into (it isn't consistent). */
    @get:Internal abstract val sourceDirs: ConfigurableFileCollection
    @get:Internal abstract val actualDir: DirectoryProperty
    @get:Internal abstract val runsDir: DirectoryProperty
    /** Devices this run must produce screenshots for; collection fails if any is missing. */
    @get:Input abstract val expectedDevices: ListProperty<String>
    @get:Internal abstract val repoDir: DirectoryProperty
    /** Managed device name -> device profile (e.g. "pixel4aApi36" -> "Pixel 4a"). */
    @get:Input abstract val deviceProfiles: MapProperty<String, String>

    init {
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun collect() {
        // ScreenshotTour writes into a folder named after the emulator's AVD, which ends with
        // the device profile, e.g. dev36_google_apis_arm64-v8a_Pixel_4a. AGP's own folder names
        // around it are unreliable, so the AVD folder is what identifies the device.
        val bySuffix = deviceProfiles.get().entries.associate { (name, profile) -> "_" + profile.replace(' ', '_') to name }
        val found = sourceDirs.files.filter { it.isDirectory }
            .flatMap { root -> root.walkTopDown().filter { it.isScreenshotFile() }.toList() }
        val byDevice = found.groupBy { file ->
            val avd = file.parentFile.name
            bySuffix.entries.firstOrNull { avd.endsWith(it.key) }?.value
                ?: throw GradleException("Can't tell which device produced $file (AVD folder '$avd')")
        }.mapValues { (_, files) ->
            // The same file can appear in more than one AGP folder; keep the newest copy.
            files.groupBy { it.name }.values.map { copies -> copies.maxBy { it.lastModified() } }
        }

        val missing = expectedDevices.get().filter { it !in byDevice }
        if (missing.isNotEmpty()) {
            throw GradleException("No screenshots were produced for ${missing.joinToString()}. Searched: ${sourceDirs.files.joinToString()}")
        }

        val actual = actualDir.get().asFile
        // Start clean so a device that didn't run can never be compared using stale images.
        actual.deleteRecursively()
        val runId = SimpleDateFormat("yyyyMMdd-HHmmss").format(Date()) + "-" + gitRevision()
        val runDir = File(runsDir.get().asFile, runId)

        for ((device, files) in byDevice) {
            val dest = File(actual, device)
            dest.mkdirs()
            files.forEach { f ->
                f.copyTo(File(dest, f.name), overwrite = true)
                f.copyTo(File(runDir, "$device/${f.name}"), overwrite = true)
            }
            logger.lifecycle("Collected ${files.count { it.extension == "png" }} screenshots from $device")
        }

        val latest = File(runsDir.get().asFile, "latest").toPath()
        Files.deleteIfExists(latest)
        Files.createSymbolicLink(latest, runDir.toPath().fileName)
        logger.lifecycle("Archived run as ${runDir.relativeTo(repoDir.get().asFile)}")
    }

    private fun gitRevision(): String {
        val repo = repoDir.get().asFile
        val sha = git(repo, "rev-parse", "--short", "HEAD").ifBlank { "nogit" }
        val dirty = git(repo, "status", "--porcelain").isNotBlank()
        return if (dirty) "$sha-dirty" else sha
    }

    private fun git(repo: File, vararg args: String): String {
        val out = ByteArrayOutputStream()
        exec.exec {
            workingDir = repo
            commandLine("git", *args)
            standardOutput = out
            errorOutput = ByteArrayOutputStream()
            isIgnoreExitValue = true
        }
        return out.toString().trim()
    }
}

/** Replaces each device's golden images with the latest collected screenshots. */
@DisableCachingByDefault(because = "Copies files")
abstract class AcceptScreenshotsTask : DefaultTask() {
    @get:Internal abstract val actualDir: DirectoryProperty
    @get:Internal abstract val goldensDir: DirectoryProperty

    init {
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun accept() {
        val actual = actualDir.get().asFile
        val devices = actual.deviceDirs()
        if (devices.isEmpty()) throw GradleException("No collected screenshots at $actual. Run verifyScreenshots or recordScreenshots first.")
        val goldens = goldensDir.get().asFile
        for (deviceDir in devices) {
            val dest = File(goldens, deviceDir.name)
            dest.deleteRecursively()
            deviceDir.copyRecursively(dest, overwrite = true)
            logger.lifecycle("Saved ${deviceDir.listFiles { f -> f.extension == "png" }?.size ?: 0} golden images for ${deviceDir.name}")
        }
        logger.lifecycle("Golden images updated in $goldens. Review and commit them with your change.")
    }
}

/**
 * Extracts the golden images as they are at a git ref (resolving Git LFS pointers), so
 * they can be used as a comparison baseline.
 */
@DisableCachingByDefault(because = "Reads from git")
abstract class ExtractGitGoldensTask @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:Input abstract val ref: Property<String>
    /** Golden directory path relative to the repository root. */
    @get:Input abstract val goldensPath: Property<String>
    @get:Internal abstract val repoDir: DirectoryProperty
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    init {
        outputs.upToDateWhen { false }
    }

    @TaskAction
    fun extract() {
        val repo = repoDir.get().asFile
        val prefix = goldensPath.get().trimEnd('/') + "/"
        val out = outputDir.get().asFile.apply { deleteRecursively(); mkdirs() }

        val files = String(run(repo, null, "git", "ls-tree", "-r", "--name-only", ref.get(), "--", prefix))
            .lines().filter { it.isNotBlank() }
        if (files.isEmpty()) throw GradleException("No golden images at ${ref.get()}:$prefix")

        for (path in files) {
            var bytes = run(repo, null, "git", "show", "${ref.get()}:$path")
            if (bytes.decodeToString(endIndex = minOf(bytes.size, 40)).startsWith("version https://git-lfs")) {
                bytes = run(repo, bytes, "git", "lfs", "smudge", "--", path)
            }
            File(out, path.removePrefix(prefix)).apply { parentFile.mkdirs() }.writeBytes(bytes)
        }
        logger.lifecycle("Extracted ${files.size} golden files from ${ref.get()}")
    }

    private fun run(repo: File, input: ByteArray?, vararg command: String): ByteArray {
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()
        val result = exec.exec {
            workingDir = repo
            commandLine(*command)
            standardOutput = out
            errorOutput = err
            if (input != null) standardInput = ByteArrayInputStream(input)
            isIgnoreExitValue = true
        }
        if (result.exitValue != 0) throw GradleException("${command.joinToString(" ")} failed: ${err.toString().trim()}")
        return out.toByteArray()
    }
}
