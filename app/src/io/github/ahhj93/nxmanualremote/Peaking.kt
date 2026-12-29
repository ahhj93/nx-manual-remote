package io.github.ahhj93.nxmanualremote

import android.graphics.Bitmap
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.SystemClock
import io.github.ahhj93.nxmanualremote.cam.Log
import io.github.ahhj93.nxmanualremote.cam.Peaks
import java.io.IOException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Finds what is in focus in the live view. It decodes the stream a second time, on its own
 * thread and without drawing it: the live view does not wait for it, and goes on without
 * it when something fails here. While it is off, nothing is done.
 */
internal class Peaking(private val listener: Listener) {
    /** Both are called on the thread of the peaking. */
    interface Listener {
        /** The array does not change before taken() is called. */
        fun peaks(mask: ByteArray, width: Int, height: Int)

        /** This phone cannot do it. */
        fun noPeaks()
    }

    @Volatile
    private var worker: Worker? = null
    @Volatile
    private var level = 0

    /** 0: off, or a level of Peaks. */
    @Synchronized
    fun level(l: Int) {
        level = l
        if (l == 0) {
            worker = null // it ends by itself
        } else if (worker == null) {
            worker = Worker().also { it.start() }
        }
    }

    /** The mask was copied: the next one can come. */
    fun taken() {
        worker?.taken = true
    }

    /** Some images were not given: the next ones make no sense before a complete one. */
    fun lost() {
        worker?.broken = true
    }

    /**
     * One image of the stream, which is copied. sps: null unless the image stands alone.
     * empty: the images that make it come out of the decoder, or null.
     */
    fun feed(d: ByteArray, len: Int, sps: ByteArray?, pps: ByteArray?, width: Int, height: Int, empty: Array<ByteArray>?) {
        val w = worker ?: return
        if (sps != null || !w.broken) {
            w.give(Frame(d.copyOf(len), sps, pps, null, width, height))
            for (e in empty ?: return) {
                if (!w.broken) {
                    w.give(Frame(e, null, null, null, width, height))
                }
            }
        }
    }

    /** One image of a series of JPEG images. */
    fun feed(b: Bitmap) {
        val w = worker ?: return
        if (w.frames.isEmpty()) {
            w.give(Frame(NONE, null, null, b, b.width, b.height))
        }
    }

    private class Frame(val d: ByteArray, val sps: ByteArray?, val pps: ByteArray?, val image: Bitmap?, val width: Int, val height: Int)

    private inner class Worker : Thread("peaking") {
        val frames = ArrayBlockingQueue<Frame>(WAITING)
        @Volatile
        var broken = true
        @Volatile
        var taken = true

        private var codec: MediaCodec? = null
        private var opened: ByteArray? = null
        private var fed = 0
        private var blind = 0
        private val peaks = Peaks()
        private var luma = ByteArray(0)
        private var mask = ByteArray(0)
        private var pixels = IntArray(0)
        private var next = 0L
        private var count = 0
        private var spent = 0L
        private var found = 0L

        fun give(f: Frame) {
            broken = !frames.offer(f)
            if (broken) {
                Log.d("peaking: too slow, starts again")
                frames.clear()
            }
        }

        private fun running(): Boolean = worker === this

        override fun run() {
            var failures = 0
            while (running()) {
                try {
                    work()
                } catch (e: InterruptedException) {
                    Log.d("peaking: $e")
                } catch (e: IOException) {
                    Log.d("peaking: $e")
                    failures++
                } catch (e: RuntimeException) {
                    Log.e("peaking", e)
                    failures++
                } finally {
                    drop()
                }
                broken = true
                frames.clear()
                if (failures == TRIES && running()) {
                    level(0)
                    listener.noPeaks()
                }
            }
        }

        private fun work() {
            var f: Frame? = null
            var since = SystemClock.elapsedRealtime()
            while (running()) {
                val now = f ?: frames.poll(if (codec == null) 200 else 8, TimeUnit.MILLISECONDS)
                f = now
                if (now != null) {
                    since = SystemClock.elapsedRealtime()
                    if (now.image != null) {
                        still(now.image)
                        f = null
                    } else if (decode(now)) {
                        f = null
                    }
                } else if (codec != null && SystemClock.elapsedRealtime() - since > IDLE_MS) {
                    drop()
                    broken = true
                }
                codec?.let { output(it) }
            }
        }

        // ------------------------------------------------------------------- decoder

        /** Returns false when the decoder has no room yet. */
        private fun decode(f: Frame): Boolean {
            if (codec != null && f.sps != null && !f.sps.contentEquals(opened)) {
                drop() // another kind of images
            }
            val c = codec ?: open(f) ?: return true
            val i = c.dequeueInputBuffer(2000)
            if (i < 0) {
                return false
            }
            val b = c.getInputBuffer(i)!!
            b.clear()
            b.put(f.d, 0, minOf(b.capacity(), f.d.size))
            c.queueInputBuffer(i, 0, b.position(), fed++ * 33333L, if (f.sps != null) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
            return true
        }

        /** null when it cannot start with this image. */
        private fun open(f: Frame): MediaCodec? {
            val sps = f.sps ?: return null
            val m = MediaFormat.createVideoFormat("video/avc", f.width, f.height)
            m.setByteBuffer("csd-0", LivePlayer.unit(sps))
            if (f.pps != null) {
                m.setByteBuffer("csd-1", LivePlayer.unit(f.pps))
            }
            m.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            // rather the decoder of Android: the one of the phone can keep its images to itself
            val c = LivePlayer.byName(LivePlayer.ANDROID_DECODERS[0], "peaking") ?: LivePlayer.byName(LivePlayer.ANDROID_DECODERS[1], "peaking")
                ?: MediaCodec.createDecoderByType("video/avc")
            codec = c
            c.configure(m, null, null, 0)
            c.start()
            opened = sps
            blind = 0
            Log.d("peaking: decoder ${c.name}")
            return c
        }

        private fun drop() {
            val c = codec ?: return
            codec = null
            try {
                c.stop()
            } catch (e: IllegalStateException) {
                Log.d("peaking: $e")
            } finally {
                c.release()
            }
        }

        /** Looks at the newest image only. */
        private fun output(c: MediaCodec) {
            val info = MediaCodec.BufferInfo()
            var held = -1
            while (true) {
                val i = c.dequeueOutputBuffer(info, if (held < 0) 8000 else 0)
                if (i >= 0) {
                    if (held >= 0) {
                        c.releaseOutputBuffer(held, false)
                    }
                    held = i
                } else if (i == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    break
                }
            }
            if (held < 0) {
                return
            }
            if (due()) {
                val image = c.getOutputImage(held)
                if (image != null) {
                    look(image)
                    image.close()
                } else if (++blind == 10) {
                    throw IllegalStateException("${c.name} does not show its images")
                }
            }
            c.releaseOutputBuffer(held, false)
        }

        // ------------------------------------------------------------------- contours

        private fun due(): Boolean = taken && SystemClock.elapsedRealtime() >= next

        private fun look(image: Image) {
            val p = image.planes[0]
            val crop = image.cropRect
            val stride = p.rowStride
            val b = p.buffer
            val size = b.remaining()
            check(p.pixelStride == 1 && size >= (crop.bottom - 1) * stride + crop.right) { "brightness: $size bytes, ${p.pixelStride} apart, $stride per line" }
            if (luma.size < size) {
                luma = ByteArray(size)
            }
            b.get(luma, 0, size)
            find(crop.top * stride + crop.left, stride, crop.width(), crop.height())
        }

        private fun still(b: Bitmap) {
            if (!due()) {
                return
            }
            val w = b.width
            val h = b.height
            if (pixels.size != w * h) {
                pixels = IntArray(w * h)
                luma = ByteArray(w * h)
            }
            b.getPixels(pixels, 0, w, 0, 0, w, h)
            for (i in pixels.indices) {
                val c = pixels[i]
                luma[i] = ((c shr 16 and 0xFF) * 77 + (c shr 8 and 0xFF) * 151 + (c and 0xFF) * 28 shr 8).toByte()
            }
            find(0, w, w, h)
        }

        private fun find(start: Int, stride: Int, w: Int, h: Int) {
            val l = level
            if (l == 0) {
                return
            }
            val t = System.nanoTime()
            val line = w + 3 and 3.inv() // as the lines of a Bitmap
            if (mask.size != line * h) {
                mask = ByteArray(line * h)
            }
            found += peaks.find(luma, start, stride, w, h, l, mask, line) * 10000L / (w * h)
            val us = (System.nanoTime() - t) / 1000
            next = SystemClock.elapsedRealtime() + maxOf(EVERY_MS - us / 1000, (REST - 1) * us / 1000)
            spent += us
            if (++count == 1 || count % REPORT == 0) {
                val n = if (count == 1) 1 else REPORT
                Log.d("peaking: level $l, ${w}x$h, ${spent / n} us each, contours ${found / n}/10000")
                spent = 0
                found = 0
            }
            taken = false
            listener.peaks(mask, line, h)
        }
    }

    private companion object {
        /** About one second, with the empty ones. When more images wait, it is too slow and starts again. */
        const val WAITING = 90
        const val TRIES = 3

        /** Without images for this long, the decoder is given back to the phone. */
        const val IDLE_MS = 2000

        /** Time between two searches: at least this, and four times what one needs. */
        const val EVERY_MS = 30L
        const val REST = 4
        const val REPORT = 300
        val NONE = ByteArray(0)
    }
}
