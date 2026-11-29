package screenshots

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/**
 * Turns golden screenshots into Google Play store screenshots (design/release_build.md §3).
 *
 * Play requires each side to be 320–3840 px with the long side at most twice the short side,
 * and no transparency. Modern phones are taller than 2:1, so each image is widened to exactly
 * 2:1 by extending its left and right edge colour (the console's near-black background).
 */
abstract class StoreScreenshotsTask : DefaultTask() {
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val goldensDir: DirectoryProperty
    /** Golden device folder -> store listing folder (e.g. pixel9ProXlApi36 -> phone). */
    @get:Input abstract val devices: MapProperty<String, String>
    /** Screenshot names, in listing order, without .png. */
    @get:Input abstract val screenshots: ListProperty<String>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun export() {
        val out = outputDir.get().asFile.apply { deleteRecursively(); mkdirs() }
        devices.get().forEach { (device, listing) ->
            val dir = File(out, listing).apply { mkdirs() }
            screenshots.get().forEachIndexed { i, name ->
                val source = goldensDir.file("$device/$name.png").get().asFile
                if (!source.isFile) throw GradleException("Missing golden $source")
                val image = fitPlayAspect(ImageIO.read(source))
                ImageIO.write(image, "png", File(dir, "%d_%s.png".format(i + 1, name.substringAfter('_'))))
            }
        }
        logger.lifecycle("Store screenshots written to $out")
    }

    private fun fitPlayAspect(src: BufferedImage): BufferedImage {
        val long = maxOf(src.width, src.height)
        val short = minOf(src.width, src.height)
        if (long > 3840 || short < 320) throw GradleException("${src.width}x${src.height} is outside Play's 320–3840 px range")
        val portrait = src.height >= src.width
        val (width, height) = when {
            long <= 2 * short -> src.width to src.height
            portrait -> (src.height + 1) / 2 to src.height
            else -> src.width to (src.width + 1) / 2
        }
        val result = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val dx = (width - src.width) / 2
        val dy = (height - src.height) / 2
        for (y in 0 until height) for (x in 0 until width) {
            // Pixels outside the source repeat its nearest edge pixel.
            val sx = (x - dx).coerceIn(0, src.width - 1)
            val sy = (y - dy).coerceIn(0, src.height - 1)
            result.setRGB(x, y, src.getRGB(sx, sy) and 0xFFFFFF)
        }
        return result
    }
}
