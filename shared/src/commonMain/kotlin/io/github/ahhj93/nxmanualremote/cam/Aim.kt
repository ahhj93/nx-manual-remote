package io.github.ahhj93.nxmanualremote.cam

import kotlin.jvm.JvmStatic
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Whether there is something to focus on, in a part of the live view. */
object Aim {
    /**
     * Below that the camera has little to work with: a plain wall, or the dark. Between the
     * dark and the bright parts of the place, of 255. Up to 32, an NX3000 took 1.4 s or
     * more six times out of six, failed five times, and closed the link the other time. From
     * 115 on it took that long once out of ten. Nothing was seen in between.
     */
    const val POOR = 40

    /** Half the side of the place, for an image that is 100 wide. */
    private const val HALF = 8

    /**
     * The difference between the bright and the dark parts around x and y, from 0 to 1. The
     * extremes are left out, as the dark is full of noise. pixels: ARGB. photo: left, top,
     * right and bottom of the photo in the image, from 0 to 1, without its black bars. Then
     * the brightness.
     */
    @JvmStatic
    fun look(pixels: IntArray, width: Int, height: Int, photo: FloatArray, x: Float, y: Float): IntArray {
        val half = maxOf(1, width * HALF / 100)
        val cx = (x * (width - 1)).roundToInt()
        val cy = (y * (height - 1)).roundToInt()
        val many = IntArray(256)
        var count = 0
        var sum = 0L
        for (v in maxOf(ceil(photo[1] * height).toInt(), cy - half)..minOf((photo[3] * height).toInt() - 1, cy + half)) {
            for (u in maxOf(ceil(photo[0] * width).toInt(), cx - half)..minOf((photo[2] * width).toInt() - 1, cx + half)) {
                val c = pixels[v * width + u]
                val l = ((c shr 16 and 0xFF) * 77 + (c shr 8 and 0xFF) * 151 + (c and 0xFF) * 28) shr 8
                many[l]++
                sum += l
                count++
            }
        }
        if (count == 0) {
            return intArrayOf(255, 255)
        }
        return intArrayOf(level(many, count, 95) - level(many, count, 5), (sum / count).toInt())
    }

    private fun level(many: IntArray, count: Int, percent: Int): Int {
        var seen = 0
        var l = -1
        while (l < 255 && seen * 100L <= count.toLong() * percent) {
            seen += many[++l]
        }
        return l
    }
}
