package io.github.ahhj93.nxmanualremote.cam

import kotlin.jvm.JvmStatic

/**
 * Makes a decoder give an image out at once. The one of Android always keeps two: it only
 * looks for what it can show when a new image comes, and decides it one image later. So two
 * images of a few bytes follow each one of the camera. They say that nothing changed, and
 * no other image is made from them.
 *
 * They need room in the decoder, see H264.live(). It is used up when complete images are
 * rare: then only one follows until the next complete image, and one image is kept.
 */
class Nudge private constructor(sps: H264.Bits, pps: Int) {
    private val frameBits: Int
    private val order: Int
    private val orderBits: Int
    private val blocks: Int
    private val zeroDeltas: Boolean
    /** Their own settings, of the simplest kind. Two of them, as this tells one image from the next. */
    private val ids = IntArray(COUNT) { (pps + 1 + it) % 256 }
    private val settings: Array<ByteArray>
    /** Images since the last complete one. */
    private var since = 0

    init {
        val profile = sps.read(8)
        sps.read(16)
        val set = sps.ue()
        if (H264.high(profile)) {
            val chroma = sps.ue()
            check(chroma != 3 || sps.read(1) == 0) { "separate colors" }
            sps.ue()
            sps.ue()
            sps.read(1)
            check(sps.read(1) == 0) { "own scaling lists" }
        }
        frameBits = sps.ue() + 4
        order = sps.ue()
        orderBits = if (order == 0) sps.ue() + 4 else 0
        zeroDeltas = order == 1 && sps.read(1) == 1
        if (order == 1) {
            sps.ue()
            sps.ue()
            for (n in 0 until sps.ue()) {
                sps.ue()
            }
        }
        sps.ue()
        sps.read(1)
        blocks = (sps.ue() + 1) * (sps.ue() + 1)
        check(sps.read(1) == 1) { "fields" }
        settings = Array(COUNT) {
            val w = H264.Writer()
            w.ue(ids[it])
            w.ue(set)
            w.write(0, 2) // no arithmetic coding, no order of the fields
            w.ue(0) // one group
            w.ue(0) // one image to copy from
            w.ue(0)
            w.write(0, 3) // no weights
            w.ue(0)
            w.ue(0)
            w.ue(0)
            w.write(4, 3) // whether to smooth the edges is told, nothing else is special
            w.write(1, 1)
            H264.escape(0x68, w.bytes())
        }
    }

    /** What to give after this image. null when it is not understood. */
    fun after(d: ByteArray, len: Int): Array<ByteArray>? {
        var i = H264.start(d, 0, len)
        while (i + 4 < len) {
            val kind = d[i + 3].toInt() and 0x1F
            if (kind == H264.SLICE || kind == H264.KEY) {
                return try {
                    after(d, i, len, kind)
                } catch (e: RuntimeException) {
                    Log.d("nudge: $e")
                    null
                }
            }
            i = H264.start(d, i + 3, len)
        }
        return null
    }

    private fun after(d: ByteArray, i: Int, len: Int, kind: Int): Array<ByteArray> {
        val b = H264.Bits(H264.unescape(d.copyOfRange(i + 3, minOf(len, i + 40)), 1))
        b.ue()
        b.ue()
        b.ue()
        val frame = b.read(frameBits)
        if (kind == H264.KEY) {
            b.ue()
        }
        val lsb = if (order == 0) b.read(orderBits) else 0
        val copied = d[i + 3].toInt() and 0x60 != 0 // others are made from it
        since = if (kind == H264.KEY) 0 else since + 1
        return Array(if (since < H264.ROOM - 1) COUNT else 1) {
            one(it, frame + (if (copied) 1 else 0) and (1 shl frameBits) - 1, lsb + 1 and (1 shl orderBits) - 1)
        }
    }

    private fun one(n: Int, frame: Int, lsb: Int): ByteArray {
        val w = H264.Writer()
        w.ue(0)
        w.ue(0) // made from the image before
        w.ue(ids[n])
        w.write(frame, frameBits)
        if (order == 0) {
            w.write(lsb, orderBits)
        } else if (order == 1 && !zeroDeltas) {
            w.ue(0)
        }
        w.write(0, 2) // copies from the last image
        w.ue(0)
        w.ue(1) // its edges are smooth already
        w.ue(blocks) // nothing changed in all of them
        w.write(1, 1)
        val start = byteArrayOf(0, 0, 0, 1)
        return start + settings[n] + start + H264.escape(0x01, w.bytes())
    }

    companion object {
        /** How many follow each image, at most. */
        const val COUNT = 2

        /** sps, pps: the headers of the stream, without start code. null when they are too special. */
        @JvmStatic
        fun of(sps: ByteArray, pps: ByteArray?): Nudge? = try {
            Nudge(H264.Bits(H264.unescape(sps, 1)), if (pps == null) 0 else H264.Bits(H264.unescape(pps, 1)).ue())
        } catch (e: RuntimeException) {
            Log.d("nudge: $e")
            null
        }
    }
}
