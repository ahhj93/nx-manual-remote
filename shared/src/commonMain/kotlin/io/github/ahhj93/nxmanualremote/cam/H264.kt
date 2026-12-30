package io.github.ahhj93.nxmanualremote.cam


/**
 * Looks into the images of an H.264 stream.
 *
 * A decoder may keep several images back in case they come in another order than the one
 * they are shown in, which delays the live view. The header can promise that this never
 * happens: live() adds this promise.
 */
object H264 {
    const val SLICE = 1
    const val KEY = 5
    const val SPS = 7
    const val PPS = 8
    /** The most images that a decoder can keep to make others from. */
    internal const val ROOM = 16

    private const val ZERO: Byte = 0

    /** Position of the next start code from i, or len. */
    internal fun start(d: ByteArray, from: Int, len: Int): Int {
        var i = from
        while (i + 3 <= len) {
            if (d[i] == ZERO && d[i + 1] == ZERO && d[i + 2].toInt() == 1) {
                return i
            }
            i++
        }
        return len
    }

    /** Where the unit that starts at i ends: the next start code can have more zeros. */
    private fun end(d: ByteArray, i: Int, next: Int): Int {
        var end = next
        while (end > i + 4 && d[end - 1] == ZERO) {
            end--
        }
        return end
    }

    /** The first unit of this kind, without its start code, or null. */
    fun unit(d: ByteArray, len: Int, kind: Int): ByteArray? {
        var i = start(d, 0, len)
        while (i + 3 < len) {
            val next = start(d, i + 3, len)
            if (d[i + 3].toInt() and 0x1F == kind) {
                return d.copyOfRange(i + 3, end(d, i, next))
            }
            i = next
        }
        return null
    }

    /** Whether the image is made from one before it and one after it: it then has to wait. */
    fun waits(d: ByteArray, len: Int): Boolean {
        var i = start(d, 0, len)
        while (i + 4 < len) {
            val kind = d[i + 3].toInt() and 0x1F
            if (kind == SLICE || kind == KEY) {
                val b = Bits(d.copyOfRange(i + 4, minOf(len, i + 24)))
                b.ue()
                return b.ue() % 5 == 1
            }
            i = start(d, i + 3, len)
        }
        return false
    }

    /**
     * The image with its header replaced, everywhere it is: the first image of an NX3000 has
     * it twice, and a decoder believes the last one.
     */
    fun replace(d: ByteArray, len: Int, sps: ByteArray): ByteArray {
        val out = Bytes(len + 2 * sps.size)
        var from = 0
        var i = start(d, 0, len)
        while (i + 3 < len) {
            val next = start(d, i + 3, len)
            if (d[i + 3].toInt() and 0x1F == SPS) {
                out.write(d, from, i + 3 - from)
                out.write(sps, 0, sps.size)
                from = end(d, i, next)
            }
            i = next
        }
        out.write(d, from, len - from)
        return out.all()
    }

    /** The same header with the promise that no image has to wait. The header itself when it is not understood. */
    fun live(sps: ByteArray): ByteArray = live(sps, false)

    /** roomy: a decoder also takes as much memory as it can, which Nudge needs. */
    fun live(sps: ByteArray, roomy: Boolean): ByteArray = try {
        rewrite(sps, roomy) ?: sps
    } catch (e: RuntimeException) {
        Log.d("SPS: $e")
        sps
    }

    /** These profiles tell more about the colors. */
    internal fun high(profile: Int): Boolean = when (profile) {
        100, 110, 122, 244, 44, 83, 86, 118, 128 -> true
        else -> false
    }

    private fun rewrite(sps: ByteArray, roomy: Boolean): ByteArray? {
        val from = Bits(unescape(sps, 1))
        val out = Writer()
        val profile = from.copy(out, 8)
        from.copy(out, 8)
        val level = from.read(8)
        out.write(if (roomy) 51 else level, 8) // the lower ones do not allow that much memory
        from.copyUe(out)
        if (high(profile) && !colors(from, out)) {
            return null
        }
        from.copyUe(out)
        order(from, out)
        val told = from.ue()
        val references = if (roomy) ROOM else told
        out.ue(references)
        from.copy(out, 1)
        size(from, out)
        val more = from.read(1) == 1
        out.write(1, 1)
        var limits = false
        if (more) {
            details(from, out)
            limits = from.read(1) == 1
        } else {
            out.write(0, 8) // nothing else to say: eight flags
        }
        out.write(1, 1)
        if (limits) {
            from.copy(out, 1)
            for (n in 0 until 4) {
                from.copyUe(out)
            }
        } else {
            out.write(1, 1)
            out.ue(0)
            out.ue(0)
            out.ue(16)
            out.ue(16)
        }
        out.ue(0) // no image out of order
        out.ue(maxOf(1, references)) // images to keep
        out.write(1, 1)
        return escape(sps[0], out.bytes())
    }

    /** False when it has its own scaling lists: not worth it. */
    private fun colors(from: Bits, out: Writer): Boolean {
        val chroma = from.copyUe(out)
        if (chroma == 3) {
            from.copy(out, 1)
        }
        from.copyUe(out)
        from.copyUe(out)
        from.copy(out, 1)
        return from.copy(out, 1) == 0
    }

    /** How the images are numbered. */
    private fun order(from: Bits, out: Writer) {
        val kind = from.copyUe(out)
        if (kind == 0) {
            from.copyUe(out)
        } else if (kind == 1) {
            from.copy(out, 1)
            from.copyUe(out)
            from.copyUe(out)
            for (n in 0 until from.copyUe(out)) {
                from.copyUe(out)
            }
        }
    }

    /** With what is cut off its sides. */
    private fun size(from: Bits, out: Writer) {
        from.copyUe(out)
        from.copyUe(out)
        if (from.copy(out, 1) == 0) {
            from.copy(out, 1)
        }
        from.copy(out, 1)
        if (from.copy(out, 1) == 1) {
            for (n in 0 until 4) {
                from.copyUe(out)
            }
        }
    }

    /** What is not needed to decode, up to how many images have to wait: proportions, colors, times. */
    private fun details(from: Bits, out: Writer) {
        if (from.copy(out, 1) == 1 && from.copy(out, 8) == 255) {
            from.copy(out, 32)
        }
        if (from.copy(out, 1) == 1) {
            from.copy(out, 1)
        }
        if (from.copy(out, 1) == 1) {
            from.copy(out, 4)
            if (from.copy(out, 1) == 1) {
                from.copy(out, 24)
            }
        }
        if (from.copy(out, 1) == 1) {
            from.copyUe(out)
            from.copyUe(out)
        }
        if (from.copy(out, 1) == 1) {
            from.copy(out, 32)
            from.copy(out, 32)
            from.copy(out, 1)
        }
        val nal = hrd(from, out)
        val vcl = hrd(from, out)
        if (nal || vcl) {
            from.copy(out, 1)
        }
        from.copy(out, 1)
    }

    private fun hrd(from: Bits, out: Writer): Boolean {
        if (from.copy(out, 1) == 0) {
            return false
        }
        val n = from.copyUe(out) + 1
        from.copy(out, 8)
        for (i in 0 until n) {
            from.copyUe(out)
            from.copyUe(out)
            from.copy(out, 1)
        }
        from.copy(out, 20)
        return true
    }

    /** Without the 3 that keeps two zeros from looking like a start code. */
    internal fun unescape(d: ByteArray, from: Int): ByteArray {
        val out = ByteArray(d.size)
        var n = 0
        var zeros = 0
        for (i in from until d.size) {
            if (zeros >= 2 && d[i].toInt() == 3) {
                zeros = 0
                continue
            }
            zeros = if (d[i] == ZERO) zeros + 1 else 0
            out[n++] = d[i]
        }
        return out.copyOf(n)
    }

    internal fun escape(first: Byte, d: ByteArray): ByteArray {
        val out = ByteArray(d.size * 3 / 2 + 2)
        var n = 0
        out[n++] = first
        var zeros = 0
        for (b in d) {
            if (zeros >= 2 && b.toInt() and 0xFF <= 3) {
                out[n++] = 3
                zeros = 0
            }
            zeros = if (b == ZERO) zeros + 1 else 0
            out[n++] = b
        }
        return out.copyOf(n)
    }

    internal class Bits(private val d: ByteArray) {
        private var at = 0

        fun read(n: Int): Int {
            var v = 0
            for (i in 0 until n) {
                v = v shl 1 or (d[at shr 3].toInt() shr 7 - (at and 7) and 1)
                at++
            }
            return v
        }

        fun ue(): Int {
            var zeros = 0
            while (read(1) == 0) {
                check(++zeros <= 31) { "too long" }
            }
            return (1 shl zeros) - 1 + read(zeros)
        }

        fun copy(out: Writer, n: Int): Int {
            val v = read(n)
            out.write(v, n)
            return v
        }

        fun copyUe(out: Writer): Int {
            val v = ue()
            out.ue(v)
            return v
        }
    }

    internal class Writer {
        private var d = ByteArray(64)
        private var at = 0

        fun write(v: Int, n: Int) {
            for (i in n - 1 downTo 0) {
                if (at shr 3 == d.size) {
                    d = d.copyOf(d.size * 2)
                }
                d[at shr 3] = (d[at shr 3].toInt() or ((v shr i and 1) shl 7 - (at and 7))).toByte()
                at++
            }
        }

        fun ue(v: Int) {
            val n = 32 - (v + 1).countLeadingZeroBits()
            write(0, n - 1)
            write(v + 1, n)
        }

        fun bytes(): ByteArray = d.copyOf(at + 7 shr 3)
    }
}
