package io.github.ahhj93.nxmanualremote

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.Build
import android.view.Surface
import io.github.ahhj93.nxmanualremote.app.Stream
import io.github.ahhj93.nxmanualremote.cam.H264
import io.github.ahhj93.nxmanualremote.cam.Log
import io.github.ahhj93.nxmanualremote.cam.Nudge
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.concurrent.thread

/**
 * Shows the live view of the camera, with as little delay as possible: an image is drawn
 * as soon as it is decoded, and only the newest one.
 *
 * Decoders like to keep images back. The stream is changed to tell them not to, and when
 * the decoder of the phone still does, the one of Android takes its place. That one keeps
 * two images whatever the stream says, so it is nudged: see Nudge.
 */
internal class LivePlayer(c: Context, private val stream: Stream, private val peaking: Peaking) : Stream.Display {
    private val options = c.getSharedPreferences("options", Context.MODE_PRIVATE)
    /** Held while the surface or the decoder is used. */
    private val lock = Any()
    private var surface: Surface? = null
    private var decoder: Decoder? = null
    @Volatile
    private var rotation = 0
    @Volatile
    private var delay = -1
    /** The least time that an image needed in the decoder, and how often it was started again since. */
    private var best = Int.MAX_VALUE
    private var restarts = 0

    // what was learned about the decoders of this phone

    /** The decoder to use, or null for the one of the phone. */
    private var name: String? = options.getString(DECODER, null)?.ifEmpty { null }
    private var settled = options.contains(DECODER)
    private var firstDelay = -1
    /** The stream has images that wait for others: it must not be changed. */
    private var untouched = false
    /** What makes the decoder give its images at once, or null. */
    private var nudge: Nudge? = null
    /** It did not like that. */
    private var plain = options.getBoolean(PLAIN, false)

    /**
     * null: there is no place to draw any more. The stream goes on without being shown, as
     * the camera does not like to see it closed. Nothing is drawn there after the return.
     */
    fun show(s: Surface?) = synchronized(lock) {
        surface = s
        drop()
    }

    /** Degrees, clockwise. */
    fun turn(degrees: Int) {
        rotation = degrees
    }

    override fun delay(): Int = delay

    override fun lost() = synchronized(lock) { peaking.lost() }

    override fun over() = synchronized(lock) { drop() }

    override fun close() {
    }

    override fun image(d: ByteArray, len: Int, n: Int) = synchronized(lock) {
        val s = surface
        if (s != null) {
            if (Stream.jpeg(d, len)) draw(d, len, s) else decode(d, len, n, s)
        }
    }

    /** With the lock. */
    private fun drop() {
        peaking.lost()
        decoder?.close()
        decoder = null
    }

    /** One image of a H.264 stream, with the lock. */
    private fun decode(image: ByteArray, length: Int, n: Int, to: Surface) {
        var d = image
        var len = length
        var sps = H264.unit(d, len, H264.SPS)
        val pps = if (sps == null) null else H264.unit(d, len, H264.PPS)
        decoder?.let {
            if (it.failed && nudge != null && !plain && it.stopped()) {
                Log.d("live: goes on without empty images")
                plain = true
                options.edit().putBoolean(PLAIN, true).apply()
            }
            if (it.failed || it.turned != rotation) {
                drop()
            }
        }
        var now = decoder
        if (now == null) {
            if (sps == null) {
                if (n == 90) {
                    Log.d("live: no header in 90 images, " + Stream.units(d, len))
                }
                return // a decoder can only start there
            }
            now = Decoder(sps, pps, to)
            decoder = now
            nudge = if (now.nudged) Nudge.of(sps, pps) else null
        }
        if (!untouched && H264.waits(d, len)) {
            Log.d("live: some images wait for others")
            untouched = true
            drop()
            return
        }
        if (sps != null && !untouched) {
            sps = H264.live(sps, nudge != null)
            d = H264.replace(d, len, sps)
            len = d.size
        }
        val empty = nudge?.after(d, len)
        peaking.feed(d, len, sps, pps, stream.width(), stream.height(), empty)
        now.feed(d, len, sps != null)
        for (i in 0 until (empty?.size ?: 0)) {
            if (!now.failed) {
                now.nudge(empty!![i], i)
            }
        }
    }

    // ------------------------------------------------------------------- JPEG streams

    private val matrix = Matrix()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    /** The older models send a series of JPEG images. */
    private fun draw(d: ByteArray, len: Int, to: Surface) {
        val b = BitmapFactory.decodeByteArray(d, 0, len) ?: return
        stream.size(b.width, b.height)
        val c = to.lockCanvas(null)
        try {
            val turned = rotation % 180 != 0
            matrix.reset()
            matrix.postTranslate(-b.width / 2f, -b.height / 2f)
            matrix.postRotate(rotation.toFloat())
            matrix.postScale(c.width / (if (turned) b.height else b.width).toFloat(), c.height / (if (turned) b.width else b.height).toFloat())
            matrix.postTranslate(c.width / 2f, c.height / 2f)
            c.drawColor(Color.BLACK)
            c.drawBitmap(b, matrix, paint)
        } finally {
            to.unlockCanvasAndPost(c)
        }
        peaking.feed(b)
        stream.shown()
    }

    // ------------------------------------------------------------------------ decoder

    private inner class Decoder(sps: ByteArray, pps: ByteArray?, to: Surface) {
        private val codec: MediaCodec
        private val out: Thread
        /** When each image was given to the decoder, by its number. */
        private val given = LongArray(256)
        private val delays = IntArray(WINDOW)
        private var fed = 0
        private var measured = 0
        private var stuck = 0
        @Volatile
        private var drawn = 0
        @Volatile
        private var closing = false
        @Volatile
        var failed = false
            private set
        @Volatile
        private var broke = false
        /** The number of the last image that came out. */
        @Volatile
        private var last = 0L
        val nudged: Boolean
        val turned = rotation

        init {
            val f = MediaFormat.createVideoFormat("video/avc", stream.width(), stream.height())
            f.setInteger("rotation-degrees", turned)
            if (Build.VERSION.SDK_INT >= 23) {
                f.setInteger("priority", 0)
            }
            if (Build.VERSION.SDK_INT >= 30) {
                f.setInteger("low-latency", 1)
            }
            codec = name?.let { byName(it, "live") } ?: MediaCodec.createDecoderByType("video/avc")
            nudged = !untouched && !plain && codec.name in ANDROID_DECODERS && Nudge.of(sps, pps) != null
            f.setByteBuffer("csd-0", unit(if (untouched) sps else H264.live(sps, nudged)))
            if (pps != null) {
                f.setByteBuffer("csd-1", unit(pps))
            }
            try {
                codec.configure(f, to, null, 0)
                codec.start()
            } catch (e: RuntimeException) {
                codec.release()
                throw e
            }
            Log.d("live: decoder ${codec.name}, turned by $turned" + if (nudged) ", with empty images" else "")
            out = thread(name = "live out") {
                try {
                    output()
                } catch (e: RuntimeException) {
                    if (!closing) {
                        broken(e)
                    }
                }
            }
        }

        private fun broken(e: RuntimeException) {
            Log.e("decoder", e)
            broke = true
            failed = true
        }

        /** An image that only makes the ones before it come out. n: which one. */
        fun nudge(d: ByteArray, n: Int) {
            try {
                val i = codec.dequeueInputBuffer(20000)
                if (i < 0) {
                    return
                }
                val b = codec.getInputBuffer(i)!!
                b.clear()
                b.put(d)
                codec.queueInputBuffer(i, 0, d.size, (fed - 1) * FRAME_US + (n + 1) * EMPTY_US, 0)
            } catch (e: IllegalStateException) {
                broken(e)
            }
        }

        /** Whether it broke, or images go in and none comes out. */
        fun stopped(): Boolean = broke || fed - last > SILENT

        fun feed(d: ByteArray, len: Int, key: Boolean) {
            try {
                var i = -1
                var turn = 0
                while (i < 0 && turn++ < 25 && stream.running() && !failed) {
                    i = codec.dequeueInputBuffer(20000)
                }
                if (i < 0) {
                    Log.d("live: the decoder takes nothing more")
                    failed = true
                    return
                }
                val b = codec.getInputBuffer(i)!!
                b.clear()
                if (b.capacity() < len) {
                    Log.d("live: image of $len bytes, too large")
                    codec.queueInputBuffer(i, 0, 0, 0, 0)
                    failed = true
                    return
                }
                b.put(d, 0, len)
                given[fed and 255] = System.nanoTime()
                codec.queueInputBuffer(i, 0, len, fed * FRAME_US, if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                fed++
                if (nudged && stopped()) {
                    failed = true
                } else if (fed == 45 && drawn == 0) {
                    Log.d("live: no image out of $fed")
                    other(Int.MAX_VALUE)
                }
            } catch (e: IllegalStateException) {
                broken(e)
                if (drawn == 0) {
                    other(Int.MAX_VALUE)
                }
            }
        }

        private fun output() {
            val info = MediaCodec.BufferInfo()
            var held = -1
            while (!closing) {
                // with one image in hand, only look whether a newer one is there
                val i = codec.dequeueOutputBuffer(info, if (held < 0) 100000 else 0)
                if (i >= 0 && nudged && info.presentationTimeUs % FRAME_US != 0L) {
                    codec.releaseOutputBuffer(i, false) // an empty one shows the same again
                } else if (i >= 0) {
                    if (held >= 0) {
                        codec.releaseOutputBuffer(held, false)
                    }
                    held = i
                    val number = (info.presentationTimeUs + FRAME_US / 2) / FRAME_US
                    last = number
                    took(((System.nanoTime() - given[(number and 255).toInt()]) / 1000000).toInt())
                } else if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    format(codec.outputFormat)
                } else if (held >= 0) {
                    codec.releaseOutputBuffer(held, true)
                    held = -1
                    drawn++
                    stream.shown()
                }
            }
        }

        private fun format(f: MediaFormat) {
            Log.d("live: $f")
            if (f.containsKey("crop-right") && f.containsKey("crop-bottom")) {
                stream.size(f.getInteger("crop-right") - f.getInteger("crop-left") + 1, f.getInteger("crop-bottom") - f.getInteger("crop-top") + 1)
            } else {
                stream.size(f.getInteger(MediaFormat.KEY_WIDTH), f.getInteger(MediaFormat.KEY_HEIGHT))
            }
        }

        private fun took(ms: Int) {
            delays[measured % WINDOW] = ms
            if (++measured % WINDOW > 0 || failed) {
                return
            }
            val sorted = delays.copyOf()
            sorted.sort()
            val middle = sorted[WINDOW / 2]
            delay = middle
            if (measured / WINDOW % 5 == 2) {
                Log.d("live: $middle ms in ${codec.name}, 95% ${sorted[WINDOW * 95 / 100]}, worst ${sorted[WINDOW - 1]}")
            }
            restart(middle)
            if (!settled && measured > WINDOW) {
                if (middle > SLOW_MS && firstDelay < 0) {
                    other(middle)
                } else if (firstDelay >= 0 && middle >= firstDelay) {
                    name = null // the first one was better
                    keep()
                    failed = true
                } else {
                    keep()
                }
            }
        }

        /** When the decoder keeps many images, or many more than it did before. */
        private fun restart(middle: Int) {
            if (middle < best) {
                best = middle
                restarts = 0
            }
            stuck = if (middle > STUCK_MS || middle > 2 * best + SLOW_MS) stuck + 1 else 0
            if (stuck == 3 && settled && restarts < RESTARTS) {
                restarts++
                Log.d("live: $middle ms in the decoder, $best at best, starts it again")
                failed = true
            }
        }

        /** Tries the decoder of Android instead of the one of the phone. */
        private fun other(took: Int) {
            if (firstDelay >= 0 || codec.name in ANDROID_DECODERS) {
                keep()
                return
            }
            Log.d("live: ${codec.name} needs $took ms, trying another decoder")
            firstDelay = took
            settled = false
            name = ANDROID_DECODERS[if (Build.VERSION.SDK_INT >= 29) 1 else 0]
            failed = true
        }

        private fun keep() {
            settled = true
            options.edit().putString(DECODER, name ?: "").apply()
        }

        fun close() {
            closing = true
            try {
                out.join(1000)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            try {
                codec.stop()
            } catch (e: IllegalStateException) {
                Log.d("decoder: $e")
            } finally {
                codec.release()
            }
        }
    }

    companion object {
        /** The options. */
        private const val DECODER = "live decoder"
        private const val PLAIN = "live plain"

        val ANDROID_DECODERS = arrayOf("OMX.google.h264.decoder", "c2.android.avc.decoder")

        private const val WINDOW = 60

        /** Time between two images, for the decoder. The empty ones have a time of their own. */
        private const val FRAME_US = 33333L
        private const val EMPTY_US = 11111L
        private const val SILENT = 30
        private const val SLOW_MS = 60

        /** A decoder can keep more images than it did before. Started again, it often does not. */
        private const val STUCK_MS = 200
        private const val RESTARTS = 3

        /** null when this phone does not have it. who: for the journal. */
        fun byName(name: String, who: String): MediaCodec? {
            try {
                return MediaCodec.createByCodecName(name)
            } catch (e: IOException) {
                Log.d("$who: no $name")
            } catch (e: IllegalArgumentException) {
                Log.d("$who: no $name")
            }
            return null
        }

        fun unit(u: ByteArray): ByteBuffer {
            val b = ByteBuffer.allocateDirect(u.size + 4)
            b.putInt(1)
            b.put(u)
            b.flip()
            return b
        }
    }
}
