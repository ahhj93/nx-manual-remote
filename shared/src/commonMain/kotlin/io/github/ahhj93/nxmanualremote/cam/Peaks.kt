package io.github.ahhj93.nxmanualremote.cam

import kotlin.math.abs

/**
 * Finds the contours that are in focus in the brightness of an image.
 *
 * A strong contour is not always a sharp one. So the step over two pixels is compared with
 * the whole difference over seven: a sharp contour makes nearly all of it at once, a blurred
 * one only a part, whatever the contrast is.
 */
class Peaks {
    private var hits = ByteArray(0)
    private val steps = IntArray(256)

    /**
     * Writes 255 in out for each pixel of a sharp contour and 0 for the others.
     *
     * @param y the brightness, from start, one byte per pixel and stride bytes per line
     * @return how many pixels are on a contour
     */
    fun find(y: ByteArray, start: Int, stride: Int, width: Int, height: Int, level: Int, out: ByteArray, outStride: Int): Int {
        val step = maxOf(STEP[level], OVER_NOISE[level] * usual(y, start, stride, width, height) / 10)
        val share = SHARE[level]
        if (hits.size != width * height) {
            hits = ByteArray(width * height)
        } else {
            hits.fill(0)
        }
        val hits = hits
        for (v in REACH until height - REACH) {
            var i = start + v * stride + REACH
            var o = v * width + REACH
            for (u in REACH until width - REACH) {
                val across = abs((y[i + 1].toInt() and 0xFF) - (y[i - 1].toInt() and 0xFF))
                val down = abs((y[i + stride].toInt() and 0xFF) - (y[i - stride].toInt() and 0xFF))
                if (across >= step && across * 100 >= share * difference(y, i, 1)
                    || down >= step && down * 100 >= share * difference(y, i, stride)) {
                    hits[o] = 1
                }
                i++
                o++
            }
        }
        // a contour goes on over several pixels, noise does not
        var n = 0
        out.fill(0)
        for (v in REACH until height - REACH) {
            var o = v * width + REACH
            for (u in REACH until width - REACH) {
                if (hits[o].toInt() != 0 && around(o, width) >= 6) {
                    out[v * outStride + u] = -1
                    n++
                }
                o++
            }
        }
        return n
    }

    /** The step that half of the pixels do not reach. One line out of four is enough to know. */
    private fun usual(y: ByteArray, start: Int, stride: Int, width: Int, height: Int): Int {
        steps.fill(0)
        var n = 0
        var v = height / 8
        while (v < height * 7 / 8) {
            val i = start + v * stride
            for (u in 1 until width - 1) {
                steps[abs((y[i + u + 1].toInt() and 0xFF) - (y[i + u - 1].toInt() and 0xFF))]++
                n++
            }
            v += 4
        }
        var step = 0
        var left = n / 2
        while (step < 255 && left > steps[step]) {
            left -= steps[step]
            step++
        }
        return step
    }

    /** The marked pixels of the 5 x 5 around this one. */
    private fun around(o: Int, width: Int): Int {
        val hits = hits
        var n = 0
        var line = o - 2 * width
        while (line <= o + 2 * width) {
            n += hits[line - 2] + hits[line - 1] + hits[line] + hits[line + 1] + hits[line + 2]
            line += width
        }
        return n
    }

    companion object {
        /** From the strictest to the most generous. */
        const val LOW = 1
        const val NORMAL = 2
        const val HIGH = 3

        private const val REACH = 3
        /** The smallest step, in general and in tenths of the usual one of the image, which is its noise. */
        private val STEP = intArrayOf(0, 32, 22, 14)
        private val OVER_NOISE = intArrayOf(0, 60, 45, 35)
        /** The share of the whole difference that the step must make, in percent. */
        private val SHARE = intArrayOf(0, 72, 60, 50)

        private fun difference(y: ByteArray, i: Int, step: Int): Int {
            var low = 255
            var high = 0
            var k = i - REACH * step
            while (k <= i + REACH * step) {
                val v = y[k].toInt() and 0xFF
                if (v < low) {
                    low = v
                }
                if (v > high) {
                    high = v
                }
                k += step
            }
            return high - low
        }
    }
}
