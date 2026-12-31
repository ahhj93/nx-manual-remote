package io.github.ahhj93.nxmanualremote.cam

import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Writes a position into a JPEG, without touching the image.
 *
 * Nothing moves in the block that says how the photo was taken, as some of its values
 * point to others: a new list with the position is added at its end, with a new copy of the
 * first list that leads to it.
 *
 * tiff, at: where the block starts, and where the next value goes.
 */
class Gps private constructor(private val d: ByteArray, private val little: Boolean, private val tiff: Int, private var at: Int) {
    private var more = 0

    private fun write(x: Exif?, p: Position): Boolean {
        val start = at
        val n = x?.count() ?: 0
        // a photo has about fifteen values in its first list: with many more there is no room
        if (n > 24) {
            return false
        }
        u32(tiff + 4, (at - tiff).toLong())
        val count = at
        at += 2
        var written = 0
        var pointer = -1
        for (i in 0..n) {
            val e = if (x != null && i < n) x.entry(i) else -1
            val tag = if (x == null || e < 0) 0x10000 else x.u16(e)
            if (pointer < 0 && tag >= POINTER) {
                pointer = at
                at += 12
                written++
            }
            if (e >= 0 && tag != POINTER) {
                d.copyInto(d, at, e, e + 12)
                at += 12
                written++
            }
        }
        u16(count, written)
        u32(at, x?.next() ?: 0)
        at += 4
        entry(pointer, POINTER, LONG, 1)
        u32(pointer + 8, (at - tiff).toLong())
        place(p)
        return at - start < ADDED - 1
    }

    private fun place(p: Position) {
        val high = !p.altitude.isNaN()
        val error = p.error > 0
        val n = 8 + (if (high) 2 else 0) + (if (error) 1 else 0)
        u16(at, n)
        var e = at + 2
        more = e + 12 * n + 4
        val seconds = p.time.floorDiv(1000L)
        val day = seconds.mod(86400L)

        entry(e, 0, BYTE, 4)
        d[e + 8] = 2
        d[e + 9] = 3
        e = text(e + 12, 1, if (p.latitude < 0) "S" else "N")
        e = angle(e, 2, p.latitude)
        e = text(e, 3, if (p.longitude < 0) "W" else "E")
        e = angle(e, 4, p.longitude)
        if (high) {
            entry(e, 5, BYTE, 1)
            d[e + 8] = if (p.altitude < 0) 1 else 0
            e = ratios(e + 12, 6, 10, (abs(p.altitude) * 10).roundToLong())
        }
        e = ratios(e, 7, 1, day / 3600, day / 60 % 60, day % 60)
        e = text(e, 0x12, "WGS-84")
        e = text(e, 0x1D, date(seconds.floorDiv(86400L)))
        if (error) {
            ratios(e, 0x1F, 10, (p.error * 10).roundToLong())
        }
        at = more
    }

    /** Degrees, minutes and seconds, to a ten-thousandth of a second. */
    private fun angle(e: Int, tag: Int, degrees: Double): Int {
        val v = (abs(degrees) * 36000000).roundToLong()
        entry(e, tag, RATIONAL, 3)
        u32(e + 8, (more - tiff).toLong())
        ratio(v / 36000000, 1)
        ratio(v / 600000 % 60, 1)
        ratio(v % 600000, 10000)
        return e + 12
    }

    private fun ratios(e: Int, tag: Int, under: Long, vararg over: Long): Int {
        entry(e, tag, RATIONAL, over.size)
        u32(e + 8, (more - tiff).toLong())
        for (v in over) {
            ratio(v, under)
        }
        return e + 12
    }

    private fun text(e: Int, tag: Int, s: String): Int {
        entry(e, tag, ASCII, s.length + 1)
        var to = e + 8
        if (s.length > 3) {
            to = more
            u32(e + 8, (more - tiff).toLong())
            more += s.length + 2 and 1.inv()
        }
        for (i in s.indices) {
            d[to + i] = s[i].code.toByte()
        }
        return e + 12
    }

    private fun ratio(over: Long, under: Long) {
        u32(more, over)
        u32(more + 4, under)
        more += 8
    }

    private fun entry(e: Int, tag: Int, type: Int, n: Int) {
        u16(e, tag)
        u16(e + 2, type)
        u32(e + 4, n.toLong())
    }

    private fun u16(i: Int, v: Int) {
        d[i + (if (little) 0 else 1)] = v.toByte()
        d[i + (if (little) 1 else 0)] = (v shr 8).toByte()
    }

    private fun u32(i: Int, v: Long) {
        u16(i + (if (little) 0 else 2), (v and 0xFFFF).toInt())
        u16(i + (if (little) 2 else 0), (v shr 16 and 0xFFFF).toInt())
    }

    companion object {
        /** Every photo grows by this, so that a copy can still be compared with the one on the card. */
        const val ADDED = 640
        /** The first bytes of a photo that are enough. */
        internal const val HEAD = 65535 + 64

        private const val POINTER = 0x8825
        private const val BYTE = 1
        private const val ASCII = 2
        private const val LONG = 4
        private const val RATIONAL = 5

        /** Where a photo says it was taken, or null. */
        fun of(jpeg: ByteArray): Position? = Exif(jpeg).place()

        /**
         * The first len bytes of a photo with the position. null when it has no room for it, or
         * when it has one already. over: this one is better.
         */
        fun tag(jpeg: ByteArray, len: Int, p: Position, over: Boolean = false): ByteArray? {
            if (len < 4 || jpeg[0].toInt() and 0xFF != 0xFF || jpeg[1].toInt() and 0xFF != 0xD8) {
                return null
            }
            val x = Exif(if (jpeg.size == len) jpeg else jpeg.copyOf(len))
            if (!over && x.place() != null) {
                return null
            }
            if (x.start() < 0) {
                return if (x.none()) fresh(jpeg, len, p) else null
            }
            val tiff = x.start()
            val size = jpeg[tiff - 8].toInt() and 0xFF shl 8 or (jpeg[tiff - 7].toInt() and 0xFF)
            val end = tiff - 8 + size
            if (end > len || size + ADDED > 65535) {
                return null
            }
            val out = ByteArray(len + ADDED)
            jpeg.copyInto(out, 0, 0, end)
            jpeg.copyInto(out, end + ADDED, end, len)
            out[tiff - 8] = (size + ADDED shr 8).toByte()
            out[tiff - 7] = (size + ADDED).toByte()
            // the lists start at an even place
            return if (Gps(out, x.little(), tiff, end + (end - tiff and 1)).write(x, p)) out else null
        }

        /** For a photo that says nothing of itself. */
        private fun fresh(jpeg: ByteArray, len: Int, p: Position): ByteArray? {
            val out = ByteArray(len + ADDED)
            jpeg.copyInto(out, 0, 0, 2)
            jpeg.copyInto(out, 2 + ADDED, 2, len)
            val head = intArrayOf(0xFF, 0xE1, ADDED - 2 shr 8, ADDED - 2, 'E'.code, 'x'.code, 'i'.code, 'f'.code, 0, 0, 'I'.code, 'I'.code, 42, 0)
            for (i in head.indices) {
                out[2 + i] = head[i].toByte()
            }
            return if (Gps(out, true, 12, 20).write(null, p)) out else null
        }

        /** "2026:12:26", of a number of days since 1970. */
        internal fun date(days: Long): String {
            // years that start in March have their odd day at the end, and repeat every 400
            val z = days + 719468
            val era = z.floorDiv(146097L)
            val inEra = z.mod(146097L)
            val year = (inEra - inEra / 1460 + inEra / 36524 - inEra / 146096) / 365
            val inYear = inEra - (365 * year + year / 4 - year / 100)
            val m = (5 * inYear + 2) / 153
            val day = inYear - (153 * m + 2) / 5 + 1
            val month = if (m < 10) m + 3 else m - 9
            return "${pad(year + era * 400 + (if (month <= 2) 1 else 0), 4)}:${pad(month, 2)}:${pad(day, 2)}"
        }

        private fun pad(v: Long, digits: Int): String = v.toString().padStart(digits, '0')
    }
}
