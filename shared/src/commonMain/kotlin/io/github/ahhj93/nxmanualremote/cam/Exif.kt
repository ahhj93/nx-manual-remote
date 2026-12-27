package io.github.ahhj93.nxmanualremote.cam

import kotlin.math.roundToLong

/** What a JPEG says about how it was taken. Never fails: a value that is not there is "" or 0. */
internal class Exif(private val d: ByteArray) {
    /** Where the TIFF header is, or -1. */
    private var t = -1
    private var little = false
    /** The image was reached without finding any. */
    private var none = false

    init {
        var p = 2
        while (p + 18 < d.size && t < 0 && u8(p) == 0xFF && u8(p + 1) >= 0xE0) {
            if (u8(p + 1) == 0xE1 && u8(p + 4) == 'E'.code && u8(p + 5) == 'x'.code) {
                t = p + 10
                little = u8(t) == 'I'.code
            } else {
                p += 2 + (u8(p + 2) shl 8 or u8(p + 3))
            }
        }
        none = t < 0 && p + 18 < d.size
    }

    /** Degrees to turn the photo clockwise. */
    fun rotation(): Int {
        val e = entry(first(), ORIENTATION)
        return when (if (e < 0) 0 else u16(e + 8)) {
            3 -> 180
            6 -> 90
            8 -> 270
            else -> 0
        }
    }

    /** "1/125", "0.5" or "13", as in the list of the speeds. */
    fun shutter(): String {
        val s = value(EXPOSURE)
        if (s <= 0) {
            return ""
        }
        // 1/4 is the longest one that is written this way
        return if (s < 0.29) "1/" + (1 / s).roundToLong() else tenths(s).replace(".0", "")
    }

    /** "F4.0" or "F11" */
    fun aperture(): String {
        val f = value(APERTURE)
        return if (f <= 0) "" else if (f < 9.95) "F" + tenths(f) else "F" + f.roundToLong()
    }

    fun iso(): String {
        val e = entry(more(), ISO)
        val v = if (e < 0) 0 else if (u16(e + 2) == 4) u32(e + 8).toInt() else u16(e + 8)
        return if (v <= 0 || v == 0xFFFF) "" else v.toString()
    }

    /** When it was taken, "2026:12:26 15:28:14", or "". */
    fun date(): String {
        val e = entry(more(), DATE)
        val at = if (e < 0) -1 else t + u32(e + 8)
        if (at < 0 || at + 19 > d.size) {
            return ""
        }
        val s = StringBuilder()
        for (i in 0 until 19) {
            s.append((d[at.toInt() + i].toInt() and 0x7F).toChar())
        }
        return if (WRITTEN.matches(s)) s.toString() else ""
    }

    /** Where it was taken, or null. */
    fun place(): Position? {
        val e = entry(first(), PLACE)
        val list = if (e < 0) 0 else u32(e + 8)
        val latitude = angle(entry(list, 2))
        val longitude = angle(entry(list, 4))
        if (latitude.isNaN() || longitude.isNaN()) {
            return null
        }
        return Position(if (says(entry(list, 1), 'S')) -latitude else latitude, if (says(entry(list, 3), 'W')) -longitude else longitude,
            Double.NaN, Double.NaN, 0)
    }

    private fun says(e: Int, c: Char): Boolean = e >= 0 && u8(e + 8) == c.code

    private fun angle(e: Int): Double {
        val at = if (e < 0 || u32(e + 4) != 3L) -1 else t + u32(e + 8)
        if (at < 0 || at + 24 > d.size) {
            return Double.NaN
        }
        val i = at.toInt()
        return ratio(i) + ratio(i + 8) / 60 + ratio(i + 16) / 3600
    }

    // -------------------------------------------------------------------------- TIFF

    /** Where the block starts, or -1. */
    fun start(): Int = t

    /** For sure: the photo says nothing of itself. */
    fun none(): Boolean = none

    fun little(): Boolean = little

    /** How many values the first list has. */
    fun count(): Int {
        val list = first()
        return if (list < 8 || t + list + 2 > d.size) 0 else u16(t + list.toInt())
    }

    /** Where its value i is. */
    fun entry(i: Int): Int = t + first().toInt() + 2 + 12 * i

    /** The list after it, or 0. */
    fun next(): Long {
        val e = entry(count())
        return if (count() == 0 || e + 4 > d.size) 0 else u32(e)
    }

    private fun first(): Long = if (t < 0 || t + 8 > d.size) 0 else u32(t + 4)

    /** The second list, where the exposure is. */
    private fun more(): Long {
        val e = entry(first(), MORE)
        return if (e < 0) 0 else u32(e + 8)
    }

    /** Where this entry of the list at this offset starts, or -1. */
    private fun entry(list: Long, tag: Int): Int {
        if (list < 8 || t + list + 2 > d.size) {
            return -1
        }
        var p = t + list.toInt()
        val n = u16(p)
        p += 2
        for (i in 0 until n) {
            if (p + 12 > d.size) {
                break
            }
            if (u16(p) == tag) {
                return p
            }
            p += 12
        }
        return -1
    }

    private fun value(tag: Int): Double {
        val e = entry(more(), tag)
        val at = if (e < 0) -1 else t + u32(e + 8)
        return if (at < 0 || at + 8 > d.size) 0.0 else ratio(at.toInt())
    }

    private fun ratio(i: Int): Double {
        val under = u32(i + 4)
        return if (under == 0L) 0.0 else u32(i).toDouble() / under
    }

    private fun u8(i: Int): Int = d[i].toInt() and 0xFF

    fun u16(i: Int): Int = if (little) u8(i + 1) shl 8 or u8(i) else u8(i) shl 8 or u8(i + 1)

    private fun u32(i: Int): Long {
        val a = u16(i).toLong()
        val b = u16(i + 2).toLong()
        return if (little) b shl 16 or a else a shl 16 or b
    }

    private companion object {
        const val ORIENTATION = 0x112
        const val MORE = 0x8769
        const val EXPOSURE = 0x829A
        const val APERTURE = 0x829D
        const val ISO = 0x8827
        const val DATE = 0x9003
        const val PLACE = 0x8825

        val WRITTEN = Regex("\\d{4}(:\\d\\d){2} \\d\\d(:\\d\\d){2}")

        /** "4.0" */
        fun tenths(v: Double): String {
            val n = (v * 10).roundToLong()
            return "${n / 10}.${n % 10}"
        }
    }
}
