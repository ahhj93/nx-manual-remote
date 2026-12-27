@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package io.github.ahhj93.nxmanualremote

import io.github.ahhj93.nxmanualremote.Phone.onMain
import io.github.ahhj93.nxmanualremote.cam.AviReader
import io.github.ahhj93.nxmanualremote.cam.Camera
import io.github.ahhj93.nxmanualremote.cam.H264
import io.github.ahhj93.nxmanualremote.cam.Http
import io.github.ahhj93.nxmanualremote.cam.IOException
import io.github.ahhj93.nxmanualremote.cam.InputStream
import io.github.ahhj93.nxmanualremote.cam.Log
import io.github.ahhj93.nxmanualremote.cam.Quiet
import io.github.ahhj93.nxmanualremote.cam.Socket
import io.github.ahhj93.nxmanualremote.cam.inThread
import io.github.ahhj93.nxmanualremote.cam.nanoTime
import io.github.ahhj93.nxmanualremote.cam.sleep
import kotlin.concurrent.Volatile
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.AVFoundation.AVLayerVideoGravityResize
import platform.AVFoundation.AVQueuedSampleBufferRenderingStatusFailed
import platform.AVFoundation.AVSampleBufferDisplayLayer
import platform.AVFoundation.enqueueSampleBuffer
import platform.AVFoundation.error
import platform.AVFoundation.flush
import platform.AVFoundation.flushAndRemoveImage
import platform.AVFoundation.status
import platform.CoreFoundation.CFArrayGetValueAtIndex
import platform.CoreFoundation.CFDictionarySetValue
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.kCFAllocatorDefault
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreGraphics.CGRectMake
import platform.CoreMedia.CMBlockBufferCreateWithMemoryBlock
import platform.CoreMedia.CMBlockBufferRefVar
import platform.CoreMedia.CMBlockBufferReplaceDataBytes
import platform.CoreMedia.CMFormatDescriptionRef
import platform.CoreMedia.CMFormatDescriptionRefVar
import platform.CoreMedia.CMSampleBufferCreateReady
import platform.CoreMedia.CMSampleBufferGetSampleAttachmentsArray
import platform.CoreMedia.CMSampleBufferRefVar
import platform.CoreMedia.CMVideoFormatDescriptionCreateFromH264ParameterSets
import platform.CoreMedia.kCMBlockBufferAssureMemoryNowFlag
import platform.CoreMedia.kCMSampleAttachmentKey_DisplayImmediately
import platform.Foundation.NSData
import platform.Foundation.create
import platform.QuartzCore.CATransaction
import platform.UIKit.UIColor
import platform.UIKit.UIImage
import platform.UIKit.UIView
import platform.posix.size_tVar

/** Where the live view is drawn. The photo fills it: the black bars of the stream fall outside. */
internal class LiveView : UIView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0)) {
    val images = AVSampleBufferDisplayLayer()
    /** On each side, in parts of the stream. */
    private var across = 0.0
    private var down = 0.0

    init {
        backgroundColor = UIColor.blackColor
        clipsToBounds = true
        userInteractionEnabled = false
        images.videoGravity = AVLayerVideoGravityResize
        layer.addSublayer(images)
    }

    /** With the main thread. */
    fun bars(across: Double, down: Double) {
        if (across != this.across || down != this.down) {
            this.across = across
            this.down = down
            setNeedsLayout()
        }
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        val w = bounds.useContents { size.width }
        val h = bounds.useContents { size.height }
        val sw = w / (1 - 2 * across)
        val sh = h / (1 - 2 * down)
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        images.setFrame(CGRectMake(-across * sw, -down * sh, sw, sh))
        CATransaction.commit()
    }
}

/**
 * Receives the live view and shows each image as soon as it is there. The rules are those of
 * LivePlayer.java: see docs/PROTOCOL.md for what the camera wants.
 */
internal class Live(private val camera: Camera, private val told: (Boolean) -> Unit, private val stuck: () -> Unit) {
    val view = LiveView()

    @Volatile
    private var running = true
    @Volatile
    private var allowed = true
    /** The stream has to be opened again. */
    @Volatile
    private var again = false
    @Volatile
    private var socket: Socket? = null
    @Volatile
    private var shotAt = 0L
    private var started = false
    private var on = false
    private var format: CMFormatDescriptionRef? = null

    fun start() = inThread("live", true) { loop() }

    fun close() {
        running = false
        socket?.close()
    }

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

    private fun live(yes: Boolean) {
        if (yes != on) {
            on = yes
            told(yes)
        }
    }

    private fun loop() {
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
                images = play()
            } catch (e: IOException) {
                if (running && !again) {
                    Log.d("live: $e")
                }
            }
            if (!running || again || !allowed) {
                failures = 0
                continue
            }
            failures = if (images > 0) 1 else failures + 1
            ever = ever || images > 0
            if (!ever && camera.recent() && nanoTime() - t >= START_MS * 1000000L) {
                stuck()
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
        format?.let { CFRelease(it) }
        format = null
        onMain { view.images.flushAndRemoveImage() }
    }

    /** Waits as long as the camera takes a photo, then a moment more for the next image. */
    private inner class Patient(private val from: InputStream) : InputStream() {
        private var since = nanoTime()

        private fun <T> wait(read: () -> T): T {
            while (true) {
                try {
                    val got = read()
                    since = nanoTime()
                    return got
                } catch (e: Quiet) {
                    val patience = if (!camera.recent()) QUIET_OLD_MS else if (started) QUIET_MS else START_MS
                    if (!running || allowed && nanoTime() - maxOf(since, shotAt) > patience * 1000000L) {
                        throw e
                    }
                }
            }
        }

        override fun read(): Int = wait { from.read() }

        override fun read(b: ByteArray, off: Int, len: Int): Int = wait { from.read(b, off, len) }
    }

    /**
     * After a photo, an NX3000 went on in the same connection, but by bursts, with gaps of one
     * or two seconds. The stream is then opened again.
     */
    private inner class Flow {
        private val waits = ArrayList<Int>()
        private var last = 0L
        private var gaps = 0
        private var firstGap = 0L

        fun image() {
            val now = nanoTime()
            val ms = ((now - last) / 1000000).toInt()
            val calm = last > 0 && allowed && (shotAt == 0L || now - shotAt > SOON_MS * 1000000L)
            last = now
            if (!calm) {
                return
            }
            waits.add(ms)
            if (ms > NOTED_MS) {
                Log.d("live: nothing for $ms ms")
            }
            if (waits.size == WINDOW) {
                waits.sort()
                Log.d("live: received every ${waits[WINDOW / 2]} ms, 95% ${waits[WINDOW * 95 / 100]}, worst ${waits[WINDOW - 1]}")
                waits.clear()
            }
            if (ms < GAP_MS) {
                return
            }
            if (gaps == 0 || now - firstGap > WITHIN_MS * 1000000L) {
                gaps = 0
                firstGap = now
            }
            if (++gaps >= 2 && shotAt > 0 && camera.recent() && camera.phase() == Camera.Phase.READY) {
                Log.d("live: gaps since the photo, the last one of $ms ms, opened again")
                again = true
            }
        }
    }

    /** How many images came before the stream ended. */
    private fun play(): Int {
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
            val from = Patient(s.getInputStream())
            val head = Http.readHead(from)
            if (Http.status(head) / 100 != 2) {
                throw IOException("${at[2]}: HTTP ${Http.status(head)}")
            }
            val avi = AviReader(from)
            val flow = Flow()
            var len = avi.next()
            while (len >= 0 && running && !again) {
                if (n++ == 0) {
                    Log.d("live: ${at[2]}, ${avi.codec()} ${avi.width()}x${avi.height()}, first image after ${(nanoTime() - t) / 1000000} ms")
                    started = true
                }
                flow.image()
                if (len > 0 && show(avi.data(), len)) {
                    live(true)
                }
                len = avi.next()
            }
            return n
        } finally {
            socket = null
            s.close()
        }
    }

    // ------------------------------------------------------------------------ images

    private fun show(d: ByteArray, len: Int): Boolean {
        if (len > 2 && d[0] == 0xFF.toByte() && d[1] == 0xD8.toByte()) {
            val image = d.usePinned { UIImage(data = NSData.create(bytes = it.addressOf(0), length = len.convert())) }
            onMain { view.images.contents = image.CGImage }
            return true
        }
        val sps = H264.unit(d, len, H264.SPS)
        val pps = H264.unit(d, len, H264.PPS)
        if (sps != null && pps != null) {
            describe(H264.live(sps), pps)
        }
        val f = format ?: return false // the first ones may need an image that was not received
        val image = lengths(d, len)
        if (image.isEmpty()) {
            return false
        }
        if (view.images.status == AVQueuedSampleBufferRenderingStatusFailed) {
            Log.d("live: ${view.images.error?.localizedDescription}, starts again")
            view.images.flush()
        }
        return memScoped {
            val block = alloc<CMBlockBufferRefVar>()
            val size = image.size
            CMBlockBufferCreateWithMemoryBlock(kCFAllocatorDefault, null, size.convert(), kCFAllocatorDefault, null, 0u, size.convert(),
                    kCMBlockBufferAssureMemoryNowFlag, block.ptr)
            if (block.value == null) {
                return@memScoped false
            }
            image.usePinned { CMBlockBufferReplaceDataBytes(it.addressOf(0), block.value, 0u, size.convert()) }
            val sample = alloc<CMSampleBufferRefVar>()
            val sizes = alloc<size_tVar>()
            sizes.value = size.convert()
            CMSampleBufferCreateReady(kCFAllocatorDefault, block.value, f, 1, 0, null, 1, sizes.ptr, sample.ptr)
            CFRelease(block.value)
            val ready = sample.value ?: return@memScoped false
            // there is no clock to wait for: the newest image is the right one
            val all = CMSampleBufferGetSampleAttachmentsArray(ready, true)
            CFDictionarySetValue(CFArrayGetValueAtIndex(all, 0)?.reinterpret(), kCMSampleAttachmentKey_DisplayImmediately, kCFBooleanTrue)
            view.images.enqueueSampleBuffer(ready)
            CFRelease(ready)
            true
        }
    }

    private var known = ByteArray(0)

    /** What the decoder has to know before the first image. */
    private fun describe(sps: ByteArray, pps: ByteArray) {
        val both = sps + pps
        if (format != null && both.contentEquals(known)) {
            return
        }
        known = both
        format?.let { CFRelease(it) }
        format = memScoped {
            sps.usePinned { s ->
                pps.usePinned { p ->
                    val sets = allocArray<CPointerVar<UByteVar>>(2)
                    sets[0] = s.addressOf(0).reinterpret()
                    sets[1] = p.addressOf(0).reinterpret()
                    val sizes = allocArray<size_tVar>(2)
                    sizes[0] = sps.size.convert()
                    sizes[1] = pps.size.convert()
                    val made = alloc<CMFormatDescriptionRefVar>()
                    val error = CMVideoFormatDescriptionCreateFromH264ParameterSets(kCFAllocatorDefault, 2u, sets, sizes, 4, made.ptr)
                    if (error != 0) {
                        Log.d("live: the iPhone does not take these headers: $error")
                    }
                    made.value
                }
            }
        }
    }

    companion object {
        private const val QUIET_MS = 3000
        private const val QUIET_OLD_MS = 30000
        private const val START_MS = 5000
        private const val WINDOW = 300
        private const val GAP_MS = 700
        private const val NOTED_MS = 200
        private const val SOON_MS = 1500
        private const val WITHIN_MS = 15000

        /** The slices of an image, each behind its length instead of a start code: what Apple wants. */
        fun lengths(d: ByteArray, len: Int): ByteArray {
            val out = ByteArray(len + 64)
            var size = 0
            var i = code(d, 0, len)
            while (i < len) {
                val from = i + 3
                val next = code(d, from, len)
                var end = next
                while (end > from && d[end - 1] == 0.toByte()) {
                    end-- // of the next start code, or filling
                }
                val kind = if (from < end) d[from].toInt() and 0x1F else 0
                if (kind in 1..5 && size + 4 + end - from <= out.size) {
                    val n = end - from
                    out[size] = (n shr 24).toByte()
                    out[size + 1] = (n shr 16).toByte()
                    out[size + 2] = (n shr 8).toByte()
                    out[size + 3] = n.toByte()
                    d.copyInto(out, size + 4, from, end)
                    size += 4 + n
                }
                i = next
            }
            return out.copyOf(size)
        }

        /** Where the next 0 0 1 is, or len. */
        private fun code(d: ByteArray, from: Int, len: Int): Int {
            for (i in from until len - 2) {
                if (d[i + 2] == 1.toByte() && d[i] == 0.toByte() && d[i + 1] == 0.toByte()) {
                    return i
                }
            }
            return len
        }
    }
}
