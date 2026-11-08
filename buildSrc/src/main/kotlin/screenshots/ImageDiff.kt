package screenshots

import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

enum class Status { FAIL, NEW, MISSING, PASS }

/** Outcome of comparing one screenshot with its baseline. */
data class ImageResult(
    val device: String,
    val name: String,
    val status: Status,
    val message: String,
    val diffRatio: Double = 0.0,
    /** Bounding box of differing pixels as x, y, width, height. */
    val changedArea: IntArray? = null,
    val baseline: File? = null,
    val candidate: File? = null,
    val diffImage: BufferedImage? = null,
)

object ImageDiff {
    private const val MAGENTA = 0xFFFF00FF.toInt()

    /**
     * Compares two images pixel by pixel. A pixel differs when any RGB channel differs by
     * more than [pixelTolerance]. The image fails when the differing fraction exceeds
     * [maxDiffRatio] or the sizes differ.
     */
    fun compare(
        device: String,
        name: String,
        baseline: File,
        candidate: File,
        pixelTolerance: Int,
        maxDiffRatio: Double,
    ): ImageResult {
        val a = ImageIO.read(baseline)
        val b = ImageIO.read(candidate)
        if (a.width != b.width || a.height != b.height) {
            return ImageResult(
                device, name, Status.FAIL,
                "size changed ${a.width}x${a.height} -> ${b.width}x${b.height}",
                diffRatio = 1.0, baseline = baseline, candidate = candidate,
            )
        }

        val w = a.width
        val h = a.height
        val pa = a.getRGB(0, 0, w, h, null, 0, w)
        val pb = b.getRGB(0, 0, w, h, null, 0, w)
        val out = IntArray(pa.size)
        var differing = 0L
        var minX = Int.MAX_VALUE; var minY = Int.MAX_VALUE; var maxX = -1; var maxY = -1

        for (i in pa.indices) {
            val ca = pa[i]
            val cb = pb[i]
            val differs = channelDelta(ca, cb, 16) > pixelTolerance ||
                channelDelta(ca, cb, 8) > pixelTolerance ||
                channelDelta(ca, cb, 0) > pixelTolerance
            if (differs) {
                differing++
                out[i] = MAGENTA
                val x = i % w; val y = i / w
                if (x < minX) minX = x; if (x > maxX) maxX = x
                if (y < minY) minY = y; if (y > maxY) maxY = y
            } else {
                out[i] = dim(ca)
            }
        }

        val ratio = differing.toDouble() / pa.size
        val area = if (maxX >= 0) intArrayOf(minX, minY, maxX - minX + 1, maxY - minY + 1) else null
        val diffImage = if (differing > 0) {
            BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB).apply { setRGB(0, 0, w, h, out, 0, w) }
        } else null
        val limit = maxDiffRatio * 100
        return if (ratio > maxDiffRatio) {
            ImageResult(
                device, name, Status.FAIL,
                "%.2f%% pixels differ (limit %.2f%%)".format(ratio * 100, limit),
                ratio, area, baseline, candidate, diffImage,
            )
        } else {
            val note = if (differing > 0) "%.3f%% pixels differ, within limit".format(ratio * 100) else "identical"
            ImageResult(device, name, Status.PASS, note, ratio, area, baseline, candidate, diffImage)
        }
    }

    private fun channelDelta(a: Int, b: Int, shift: Int): Int =
        kotlin.math.abs(((a shr shift) and 0xFF) - ((b shr shift) and 0xFF))

    /** Fades a pixel toward white so magenta differences stand out. */
    private fun dim(c: Int): Int {
        fun fade(v: Int) = (v * 0.3 + 255 * 0.7).toInt()
        val r = fade((c shr 16) and 0xFF)
        val g = fade((c shr 8) and 0xFF)
        val b = fade(c and 0xFF)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}
