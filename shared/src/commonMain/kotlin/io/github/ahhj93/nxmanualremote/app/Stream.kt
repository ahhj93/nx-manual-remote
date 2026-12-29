package io.github.ahhj93.nxmanualremote.app

import io.github.ahhj93.nxmanualremote.cam.AviReader
import io.github.ahhj93.nxmanualremote.cam.Camera
import io.github.ahhj93.nxmanualremote.cam.H264
import io.github.ahhj93.nxmanualremote.cam.Http
import io.github.ahhj93.nxmanualremote.cam.IOException
import io.github.ahhj93.nxmanualremote.cam.InputStream
import io.github.ahhj93.nxmanualremote.cam.Late
import io.github.ahhj93.nxmanualremote.cam.Log
import io.github.ahhj93.nxmanualremote.cam.Monitor
import io.github.ahhj93.nxmanualremote.cam.Socket
import io.github.ahhj93.nxmanualremote.cam.buffered
import io.github.ahhj93.nxmanualremote.cam.inThread
import io.github.ahhj93.nxmanualremote.cam.late
import io.github.ahhj93.nxmanualremote.cam.nanoTime
import io.github.ahhj93.nxmanualremote.cam.quiet
import io.github.ahhj93.nxmanualremote.cam.sleep
import io.github.ahhj93.nxmanualremote.screen.Words.tr
import kotlin.concurrent.Volatile

/**
 * Receives the live view of the camera and hands each image to the phone, which shows it. It
 * opens the stream again when the camera ends it, or when it does not arrive well any more.
 */
class Stream(private val camera: Camera, private val listener: Listener) {
    /** Any thread. */
    interface Listener {
        /** Images are shown, or there have been none for a while. */
        fun live(on: Boolean)

        /** The camera took the connection and never sent an image. */
        fun stuck()

        /** The Wi-Fi keeps losing pieces of the stream. */
        fun weak()
    }

    /** How this phone shows the images. Called on the thread of the stream. */
    interface Display {
        /** The first len bytes of d, until this returns: a JPEG, or one image of a H.264 stream. n: how many came since the stream was opened. It calls shown(). */
        fun image(d: ByteArray, len: Int, n: Int)

        /** The next images make no sense before a complete one. */
        fun lost()

        /** The stream ended: another one may follow. */
        fun over()

        /** There are no more images. */
        fun close()

        /** Milliseconds from an image that was received to its place on the screen, or -1. */
        fun delay(): Int
    }

    private var display: Display? = null
    @Volatile
    private var running = false
    @Volatile
    private var allowed = true
    /** The stream must be opened again. */
    @Volatile
    private var again = false
    @Volatile
    private var socket: Socket? = null
    private val lock = Monitor()
    @Volatile
    private var on = false
    /** When the last photo was over, or 0 when there was none since the stream was opened. */
    @Volatile
    private var shotAt = 0L
    private var started = false
    @Volatile
    private var width = 640
    @Volatile
    private var height = 480
    @Volatile
    private var stats = ""

    // ----------------------------------------------------------------- for the screen

    fun start(d: Display) {
        display = d
        running = true
        inThread("live", true) { loop(d) }
    }

    fun close() {
        running = false
        socket?.close()
    }

    /** The camera changed its stream. */
    fun reopen() {
        again = true
        if (allowed) {
            socket?.close()
        }
    }

    /**
     * No while the camera takes a photo: it may end the stream or only pause it, but a
     * stream opened or closed by the phone at that moment can block the camera.
     */
    fun allow(yes: Boolean) {
        allowed = yes
        if (yes) {
            shotAt = nanoTime()
            if (again) {
                socket?.close()
            }
        }
    }

    fun running(): Boolean = running

    fun on(): Boolean = on

    fun width(): Int = width

    fun height(): Int = height

    /** Size, rate and delay in the phone. */
    fun stats(): String = stats

    // ---------------------------------------------------------------- for the display

    /** An image is on the screen. */
    fun shown() = live(true)

    /** What the decoder says of the images. */
    fun size(w: Int, h: Int) {
        if (w > 0 && h > 0) {
            width = w
            height = h
        }
    }

    /** Two threads say it. */
    private fun live(yes: Boolean) = lock.hold {
        if (yes != on && (running || !yes)) {
            on = yes
            listener.live(yes)
        }
    }

    // ------------------------------------------------------------------------- stream

    private fun loop(d: Display) {
        var failures = 0
        var ever = false
        while (running) {
            if (!allowed) {
                sleep(10)
                continue
            }
            again = false
            var images = 0
            val t = nanoTime()
            try {
                images = play(d)
            } catch (e: IOException) {
                if (running && !again) {
                    Log.d("live: $e")
                }
            } catch (e: RuntimeException) {
                Log.e("live", e)
            } finally {
                d.over()
            }
            if (!running || again || !allowed) {
                failures = 0
                continue
            }
            failures = if (images > 0) 1 else failures + 1
            ever = ever || images > 0
            if (!ever && camera.recent() && nanoTime() - t >= START_MS * MS) {
                listener.stuck()
            }
            if (failures > 2) {
                live(false)
            }
            if (images == 0 && failures % 3 == 1) {
                camera.wake()
            }
            if (failures % 5 == 4) {
                camera.check() // it may have left
            }
            sleep(minOf(1000L, 120L * failures))
        }
        live(false)
        d.close()
    }

    /** Waits as long as the camera takes a photo, then a moment more for the next image. */
    private inner class Patient(private val from: InputStream) : InputStream() {
        private var since = nanoTime()

        /** Whether what did not come in time may still come. */
        private fun wait(e: IOException) {
            val patience = if (!camera.recent()) QUIET_OLD_MS else if (started) QUIET_MS else START_MS
            if (!quiet(e) || !running || allowed && nanoTime() - maxOf(since, shotAt) > patience * MS) {
                throw e
            }
        }

        override fun read(): Int {
            while (true) {
                try {
                    return from.read().also { since = nanoTime() }
                } catch (e: IOException) {
                    wait(e)
                }
            }
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            while (true) {
                try {
                    return from.read(b, off, len).also { since = nanoTime() }
                } catch (e: IOException) {
                    wait(e)
                }
            }
        }

        override fun available(): Int = from.available()
    }

    /**
     * How the images arrive. After a photo, an NX3000 went on in the same connection, but by
     * bursts, with gaps of one or two seconds. The stream is then opened again.
     */
    private inner class Flow(private val s: Socket) {
        /** What waits behind each image. */
        val behind = Late()
        private val waits = IntArray(WINDOW)
        private var n = 0
        private var complete = 0
        private var last = 0L
        private var gaps = 0
        private var firstGap = 0L
        /** Bytes that waited for a lost piece: until the last gap, and until the last line of the journal. */
        private var late = 0L
        private var written = 0L
        /** When such pieces were lost. */
        private val losses = ArrayList<Long>()

        fun image(alone: Boolean) {
            complete += if (alone) 1 else 0
            val now = nanoTime()
            val ms = ((now - last) / MS).toInt()
            val calm = last > 0 && allowed && (shotAt == 0L || now - shotAt > SOON_MS * MS)
            last = now
            if (!calm) {
                return
            }
            waits[n++ % WINDOW] = ms
            var lost = false
            if (ms > NOTED_MS) {
                // whether the images were on their way: then only a piece of them was lost
                val all = s.late()
                lost = all > late
                Log.d("live: nothing for $ms ms" + if (lost) ", ${(all - late) / 1024} KB waited for a lost piece" else "")
                late = all
            }
            if (n % SHORT == 0) {
                tell()
            }
            if (n % WINDOW == 0) {
                write()
            }
            if (ms < GAP_MS) {
                return
            }
            if (lost) {
                // the camera sends that piece again after a second: to open its stream again would not help
                losses.add(now)
                losses.removeAll { now - it > WITHIN_MS * MS }
                if (losses.size == MANY_LOSSES) {
                    listener.weak()
                }
                return
            }
            if (gaps == 0 || now - firstGap > WITHIN_MS * MS) {
                gaps = 0
                firstGap = now
            }
            if (++gaps >= 2 && shotAt > 0 && camera.recent() && camera.phase() == Camera.Phase.READY) {
                Log.d("live: gaps since the photo, the last one of $ms ms, opened again")
                again = true
            }
        }

        /** For the person, of the last images. */
        private fun tell() {
            var all = 0
            for (i in n - SHORT until n) {
                all += waits[i % WINDOW]
            }
            val delay = display?.delay() ?: -1
            stats = "${width}x$height, ${(SHORT * 1000 + all / 2) / maxOf(1, all)}" +
                if (delay < 0) tr(" images/s", " fps") else tr(" images/s, ", " fps, ") + (delay + behind.ms()) + tr(" ms dans le téléphone", " ms in the phone")
        }

        private fun write() {
            val sorted = waits.copyOf()
            sorted.sort()
            val all = s.late()
            Log.d("live: received every ${sorted[WINDOW / 2]} ms, 95% ${sorted[WINDOW * 95 / 100]}, worst ${sorted[WINDOW - 1]}, " +
                "waiting ${behind.average()} ms, $complete complete" + if (all > written) ", ${(all - written) / 1024} KB waited for a lost piece" else "")
            complete = 0
            written = all
            late = all
        }
    }

    /** Returns how many images came before the stream ended. */
    private fun play(d: Display): Int {
        val at = camera.stream()
        val t = nanoTime()
        val s = Http.open(at[0], at[1].toInt(), 500)
        socket = s
        started = false
        shotAt = 0
        var n = 0
        try {
            val ask = Http.bytes("GET ${at[2]} HTTP/1.0\r\nHost: ${at[0]}:${at[1]}\r\n\r\n")
            s.getOutputStream().write(ask, 0, ask.size)
            val from = buffered(Patient(s.getInputStream()))
            val head = Http.readHead(from)
            if (Http.status(head) / 100 != 2) {
                throw IOException("${at[2]}: HTTP ${Http.status(head)}")
            }
            val avi = AviReader(from)
            val flow = Flow(s)
            var len = avi.next()
            while (len >= 0 && running && !again) {
                if (n++ == 0) {
                    Log.d("live: ${at[2]}, ${avi.codec()} ${avi.width()}x${avi.height()}, first image after ${(nanoTime() - t) / MS} ms, ${units(avi.data(), len)}")
                    size(avi.width(), avi.height())
                    started = true
                }
                val alone = alone(avi.data(), len)
                flow.image(alone)
                val skipping = flow.behind.skips()
                if (flow.behind.take(len, from.available(), alone)) {
                    d.image(avi.data(), len, n)
                } else {
                    if (!skipping) {
                        Log.d("live: ${flow.behind.ms()} ms behind, goes on with the newest image")
                    }
                    d.lost()
                }
                len = avi.next()
            }
            return n
        } finally {
            socket = null
            s.close()
        }
    }

    companion object {
        private const val MS = 1000000L

        /**
         * Silence after which the stream is opened again. The older cameras need time to start
         * it, and do not like it closed.
         */
        private const val QUIET_MS = 3000
        private const val QUIET_OLD_MS = 30000

        /** Before the first image. */
        private const val START_MS = 5000

        /** Images between two lines of the journal, and between two texts for the person. */
        private const val WINDOW = 300
        private const val SHORT = 60
        private const val NOTED_MS = 200
        private const val GAP_MS = 700
        private const val SOON_MS = 1500
        private const val WITHIN_MS = 15000
        private const val MANY_LOSSES = 4

        /** The older models send a series of JPEG images. */
        fun jpeg(d: ByteArray, len: Int): Boolean = len > 2 && d[0] == 0xFF.toByte() && d[1] == 0xD8.toByte()

        /** Whether the image needs no other one. */
        private fun alone(d: ByteArray, len: Int): Boolean = jpeg(d, len) || H264.unit(d, len, H264.SPS) != null

        /** The kinds of the units of an image, for the journal. */
        fun units(d: ByteArray, len: Int): String {
            val s = StringBuilder("$len bytes, units")
            var i = 0
            while (i + 3 < len && s.length < 80) {
                if (d[i] == 0.toByte() && d[i + 1] == 0.toByte() && d[i + 2] == 1.toByte()) {
                    s.append(' ').append(d[i + 3].toInt() and 0x1F)
                }
                i++
            }
            return s.toString()
        }
    }
}
