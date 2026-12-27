package io.github.ahhj93.nxmanualremote.cam

import kotlin.math.abs

/**
 * Takes the images out of the live view, an AVI file without end. The sizes of its RIFF
 * and LIST blocks are 0, so it goes into them and only trusts those of the others.
 */
class AviReader(private val from: InputStream) {
    private val head = ByteArray(8)
    private var data = ByteArray(128 * 1024)
    /** A byte read too far, or -1. */
    private var ahead = -1
    private var codec = ""
    private var width = 0
    private var height = 0
    /** Bytes skipped to find an image again after damaged data. */
    private var skipped = 0L

    /** "H264", "MJPG"... once the first image is there. */
    fun codec(): String = codec

    fun width(): Int = width

    fun height(): Int = height

    fun skipped(): Long = skipped

    /** The last image, valid until the next one is read. */
    fun data(): ByteArray = data

    /** Reads the next image. Returns its length, or -1 at the end. */
    @Throws(IOException::class)
    fun next(): Int {
        while (true) {
            if (!fill(head, 0, 8)) {
                return -1
            }
            while (!known()) {
                // damaged data: move on until something makes sense again
                head.copyInto(head, 0, 1, 8)
                if (!fill(head, 7, 1)) {
                    return -1
                }
                skipped++
            }
            val size = le32(head, 4)
            if (starts("RIFF") || starts("LIST")) {
                if (!fill(head, 0, 4)) {
                    return -1
                }
                continue
            }
            if (data.size < size) {
                data = ByteArray(maxOf(size, minOf(MAX, data.size * 2)))
            }
            if (!fill(data, 0, size)) {
                return -1
            }
            if (size % 2 == 1) {
                // blocks are aligned on two bytes, if the camera does it
                val c = from.read()
                ahead = if (c == 0) -1 else c
            }
            if (starts("strh") && size >= 8) {
                codec = ascii(data, 4).uppercase()
            } else if (starts("strf") && size >= 20 && width == 0) {
                width = le32(data, 4)
                height = abs(le32(data, 8))
            } else if (image() && size > 0) {
                return size
            }
        }
    }

    private fun at(i: Int): Char = (head[i].toInt() and 0xFF).toChar()

    private fun image(): Boolean = at(0) in '0'..'9' && at(1) in '0'..'9' && at(2) == 'd' && (at(3) == 'c' || at(3) == 'b')

    /** Whether the 8 bytes look like the start of a block. */
    private fun known(): Boolean {
        if (starts("RIFF") || starts("LIST")) {
            return true
        }
        for (i in 0 until 4) {
            if (at(i) !in ' '..'z') {
                return false
            }
        }
        return le32(head, 4) in 0..MAX && (image() || BLOCKS.any { starts(it) } || at(2) == 'w' && at(3) == 'b' || at(2) == 't' && at(3) == 'x')
    }

    private fun starts(s: String): Boolean = at(0) == s[0] && at(1) == s[1] && at(2) == s[2] && at(3) == s[3]

    private fun fill(b: ByteArray, off: Int, len: Int): Boolean {
        var to = off
        var left = len
        if (left > 0 && ahead >= 0) {
            b[to++] = ahead.toByte()
            ahead = -1
            left--
        }
        while (left > 0) {
            val n = from.read(b, to, left)
            if (n < 0) {
                return false
            }
            to += n
            left -= n
        }
        return true
    }

    private companion object {
        const val MAX = 4 * 1024 * 1024
        val BLOCKS = arrayOf("JUNK", "avih", "strh", "strf", "strd", "strn", "vprp", "idx1", "INFO", "ISFT")

        fun ascii(b: ByteArray, at: Int): String {
            val s = StringBuilder()
            for (i in at until at + 4) {
                if (b[i] > ' '.code) {
                    s.append(b[i].toInt().toChar())
                }
            }
            return s.toString()
        }

        fun le32(b: ByteArray, i: Int): Int =
            b[i].toInt() and 0xFF or (b[i + 1].toInt() and 0xFF shl 8) or (b[i + 2].toInt() and 0xFF shl 16) or (b[i + 3].toInt() and 0xFF shl 24)
    }
}
