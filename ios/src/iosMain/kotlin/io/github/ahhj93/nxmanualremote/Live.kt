@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package io.github.ahhj93.nxmanualremote

import io.github.ahhj93.nxmanualremote.Phone.onMain
import io.github.ahhj93.nxmanualremote.cam.Aim
import io.github.ahhj93.nxmanualremote.cam.AviReader
import io.github.ahhj93.nxmanualremote.cam.Camera
import io.github.ahhj93.nxmanualremote.cam.Echo
import io.github.ahhj93.nxmanualremote.cam.H264
import io.github.ahhj93.nxmanualremote.cam.Http
import io.github.ahhj93.nxmanualremote.cam.IOException
import io.github.ahhj93.nxmanualremote.cam.InputStream
import io.github.ahhj93.nxmanualremote.cam.Log
import io.github.ahhj93.nxmanualremote.cam.Monitor
import io.github.ahhj93.nxmanualremote.cam.Peaks
import io.github.ahhj93.nxmanualremote.cam.Quiet
import io.github.ahhj93.nxmanualremote.cam.Socket
import io.github.ahhj93.nxmanualremote.cam.Worker
import io.github.ahhj93.nxmanualremote.cam.inThread
import io.github.ahhj93.nxmanualremote.cam.nanoTime
import io.github.ahhj93.nxmanualremote.cam.sleep
import io.github.ahhj93.nxmanualremote.screen.Area
import io.github.ahhj93.nxmanualremote.screen.Words.tr
import kotlin.concurrent.Volatile
import kotlin.math.PI
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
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
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFDictionarySetValue
import platform.CoreFoundation.CFNumberCreate
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.kCFAllocatorDefault
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFNumberSInt32Type
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.CoreGraphics.CGAffineTransformMakeRotation
import platform.CoreGraphics.CGPointMake
import platform.CoreGraphics.CGRectMake
import platform.CoreMedia.CMBlockBufferCreateWithMemoryBlock
import platform.CoreMedia.CMBlockBufferRefVar
import platform.CoreMedia.CMBlockBufferReplaceDataBytes
import platform.CoreMedia.CMFormatDescriptionRef
import platform.CoreMedia.CMFormatDescriptionRefVar
import platform.CoreMedia.CMSampleBufferCreateReady
import platform.CoreMedia.CMSampleBufferGetSampleAttachmentsArray
import platform.CoreMedia.CMSampleBufferRef
import platform.CoreMedia.CMSampleBufferRefVar
import platform.CoreMedia.CMVideoFormatDescriptionCreateFromH264ParameterSets
import platform.CoreMedia.kCMBlockBufferAssureMemoryNowFlag
import platform.CoreMedia.kCMSampleAttachmentKey_DisplayImmediately
import platform.CoreVideo.CVPixelBufferGetBaseAddressOfPlane
import platform.CoreVideo.CVPixelBufferGetBytesPerRowOfPlane
import platform.CoreVideo.CVPixelBufferGetHeight
import platform.CoreVideo.CVPixelBufferGetWidth
import platform.CoreVideo.CVPixelBufferLockBaseAddress
import platform.CoreVideo.CVPixelBufferUnlockBaseAddress
import platform.CoreVideo.kCVPixelBufferLock_ReadOnly
import platform.CoreVideo.kCVPixelBufferPixelFormatTypeKey
import platform.CoreVideo.kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange
import platform.Foundation.NSData
import platform.Foundation.create
import platform.QuartzCore.CATransaction
import platform.UIKit.UIColor
import platform.UIKit.UIImage
import platform.UIKit.UIScreen
import platform.UIKit.UIView
import platform.VideoToolbox.VTDecompressionSessionCreate
import platform.VideoToolbox.VTDecompressionSessionDecodeFrameWithOutputHandler
import platform.VideoToolbox.VTDecompressionSessionInvalidate
import platform.VideoToolbox.VTDecompressionSessionRef
import platform.VideoToolbox.VTDecompressionSessionRefVar
import platform.VideoToolbox.VTDecompressionSessionWaitForAsynchronousFrames
import platform.posix.memcpy
import platform.posix.size_tVar

/** Where the live view is drawn, as large as the photo: the black bars of the stream fall outside. */
internal class LiveView : UIView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0)) {
    val images = AVSampleBufferDisplayLayer()

    init {
        backgroundColor = UIColor.blackColor
        clipsToBounds = true
        userInteractionEnabled = false
        images.videoGravity = AVLayerVideoGravityResize
        layer.addSublayer(images)
    }

    /** In pixels. With the main thread. */
    fun place(stream: Area, photo: Area, degrees: Int) {
        val k = UIScreen.mainScreen.scale
        val turned = degrees % 180 != 0
        val w = stream.width / k
        val h = stream.height / k
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        images.setAffineTransform(CGAffineTransformMakeRotation(degrees * PI / 180))
        images.setBounds(CGRectMake(0.0, 0.0, if (turned) h else w, if (turned) w else h))
        images.setPosition(CGPointMake((stream.centerX - photo.left) / k, (stream.centerY - photo.top) / k))
        CATransaction.commit()
    }
}

/** Decodes the same images again, to look at them: what is on the screen cannot be read. On the thread of the live view. */
private class Eye {
    private var session: VTDecompressionSessionRef? = null
    private var made: CMFormatDescriptionRef? = null
    /** The brightness of the last image, stride bytes per line. */
    var luma = ByteArray(0)
        private set
    var stride = 0
        private set
    var width = 0
        private set
    var height = 0
        private set

    fun see(sample: CMSampleBufferRef, format: CMFormatDescriptionRef): Boolean {
        if (session == null || made != format) {
            close()
            session = open(format)
            made = format
        }
        val s = session ?: return false
        var seen = false
        val error = VTDecompressionSessionDecodeFrameWithOutputHandler(s, sample, 0u, null) { status, _, image, _, _ ->
            if (status == 0 && image != null) {
                CVPixelBufferLockBaseAddress(image, kCVPixelBufferLock_ReadOnly)
                val from = CVPixelBufferGetBaseAddressOfPlane(image, 0u)
                if (from != null) {
                    stride = CVPixelBufferGetBytesPerRowOfPlane(image, 0u).toInt()
                    width = CVPixelBufferGetWidth(image).toInt()
                    height = CVPixelBufferGetHeight(image).toInt()
                    if (luma.size != stride * height) {
                        luma = ByteArray(stride * height)
                    }
                    luma.usePinned { memcpy(it.addressOf(0), from, luma.size.convert()) }
                    seen = true
                }
                CVPixelBufferUnlockBaseAddress(image, kCVPixelBufferLock_ReadOnly)
            }
        }
        VTDecompressionSessionWaitForAsynchronousFrames(s)
        if (error != 0) {
            close() // the system takes it away from an app in the background
        }
        return seen
    }

    private fun open(format: CMFormatDescriptionRef): VTDecompressionSessionRef? = memScoped {
        val kind = alloc<IntVar>()
        kind.value = kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange.toInt()
        val number = CFNumberCreate(kCFAllocatorDefault, kCFNumberSInt32Type, kind.ptr)
        val wanted = CFDictionaryCreateMutable(kCFAllocatorDefault, 1, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)
        CFDictionarySetValue(wanted, kCVPixelBufferPixelFormatTypeKey, number)
        val out = alloc<VTDecompressionSessionRefVar>()
        val error = VTDecompressionSessionCreate(kCFAllocatorDefault, format, null, wanted, null, out.ptr)
        CFRelease(wanted)
        CFRelease(number)
        if (error != 0) {
            Log.d("live: no second decoder, $error")
        }
        out.value
    }

    fun close() {
        session?.let {
            VTDecompressionSessionInvalidate(it)
            CFRelease(it)
        }
        session = null
        made = null
    }
}

/**
 * Receives the live view and shows each image as soon as it is there. The rules are those of
 * LivePlayer.java: see docs/PROTOCOL.md for what the camera wants.
 */
internal class Live(private val camera: Camera, private val told: (Boolean) -> Unit, private val contours: (ByteArray, Int, Int) -> Unit, private val stuck: () -> Unit,
        /** The Wi-Fi keeps losing pieces of the stream. */
        private val weak: () -> Unit) {
    val view = LiveView()

    @Volatile
    var width = 640
        private set
    @Volatile
    var height = 480
        private set
    /** Size and rate. */
    @Volatile
    var stats = ""
        private set
    /** How much is shown of what is in focus. 0: nothing. */
    @Volatile
    var peaking = 0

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

    private var echo: Echo? = null

    fun start() {
        try {
            echo = Echo(camera.stream()[0]).also { it.start() }
        } catch (e: IOException) {
            Log.d("echo: ${e.message}")
        }
        inThread("live", true) { loop() }
    }

    fun close() {
        running = false
        socket?.close()
        echo?.close()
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

    /** Images arrive, or no longer. Two threads say it. */
    private fun live(yes: Boolean) = lock.hold {
        if (yes != on && (running || !yes)) {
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
        worker.execute {
            eye.close()
            format?.let { CFRelease(it) }
            format = null
        }
        worker.shutdown()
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

        private var late = 0L
        private var lateBefore = 0L
        /** When a piece of the stream was last lost by the Wi-Fi. */
        private val losses = ArrayList<Long>()

        fun image(s: Socket) {
            val now = nanoTime()
            val ms = ((now - last) / 1000000).toInt()
            val calm = last > 0 && allowed && (shotAt == 0L || now - shotAt > SOON_MS * 1000000L)
            last = now
            if (!calm) {
                return
            }
            waits.add(ms)
            var lost = false
            if (ms > NOTED_MS) {
                // whether the images were on their way: then only a piece of them was lost
                val t = s.traffic()?.late ?: 0
                lost = t > late
                Log.d("live: nothing for $ms ms, ${(t - late) / 1024} KB waited for a lost piece")
                late = t
            }
            if (waits.size == WINDOW) {
                stats = "${width}x$height, ${(WINDOW * 1000L / maxOf(1, waits.sum()))}" + tr(" images/s", " fps")
                waits.sort()
                Log.d("live: received every ${waits[WINDOW / 2]} ms, 95% ${waits[WINDOW * 95 / 100]}, worst ${waits[WINDOW - 1]}, " +
                    "${((s.traffic()?.late ?: 0) - lateBefore) / 1024} KB waited for a lost piece, shown in ${slowest / 1000000} ms at most")
                lateBefore = s.traffic()?.late ?: 0
                late = lateBefore
                slowest = 0
                waits.clear()
            }
            if (ms < GAP_MS) {
                return
            }
            if (lost) {
                // the camera sends that piece again after a second: to open its stream again would not help
                losses.add(now)
                losses.removeAll { now - it > WITHIN_MS * 1000000L }
                if (losses.size == MANY_LOSSES) {
                    weak()
                }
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
                    if (avi.width() > 0 && avi.height() > 0) {
                        width = avi.width()
                        height = avi.height()
                    }
                }
                flow.image(s)
                if (len > 0) {
                    hand(avi.data().copyOf(len))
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

    /** Shows them, so that a slow one does not keep the next ones from being received. */
    private val worker = Worker("images")
    private val lock = Monitor()
    private var waiting = 0
    private var skipping = false
    /** How long the slowest of the last ones took. */
    @Volatile
    private var slowest = 0L

    private fun hand(d: ByteArray) {
        // too many wait: goes on with the next one that needs no other
        skipping = (skipping || lock.hold { waiting } > MANY) && H264.unit(d, d.size, H264.SPS) == null
        if (skipping) {
            return
        }
        lock.hold { waiting++ }
        worker.execute {
            val t = nanoTime()
            val shown = show(d, d.size)
            slowest = maxOf(slowest, nanoTime() - t)
            lock.hold { waiting-- }
            if (shown && running) {
                live(true)
            }
        }
    }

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
            if (eye.see(ready, f)) {
                seen()
            }
            CFRelease(ready)
            true
        }
    }

    // --------------------------------------------------------------- what is in them

    private val eye = Eye()
    private val peaks = Peaks()
    private var lookedAt = 0L

    private class Look(val x: Float, val y: Float, val photo: FloatArray, val then: (Boolean) -> Unit) {
        var done = false
    }

    @Volatile
    private var look: Look? = null

    /** Whether there is too little to focus on around this place of the stream, from 0 to 1. photo: its sides there. Main thread. */
    fun look(x: Float, y: Float, photo: FloatArray, then: (Boolean) -> Unit) {
        val l = Look(x, y, photo, then)
        look = l
        Link.after(LOOK_MS) { answer(l, false) }
    }

    private fun answer(l: Look, poor: Boolean) {
        if (!l.done) {
            l.done = true
            l.then(poor)
        }
    }

    private fun seen() {
        val w = eye.width
        val h = eye.height
        look?.let { l ->
            look = null
            val pixels = IntArray(w * h)
            for (y in 0 until h) {
                for (x in 0 until w) {
                    // from the range of a movie to that of a screen
                    val v = (((eye.luma[y * eye.stride + x].toInt() and 0xFF) - 16) * 255 / 219).coerceIn(0, 255)
                    pixels[y * w + x] = v shl 16 or (v shl 8) or v
                }
            }
            val got = Aim.look(pixels, w, h, l.photo, l.x, l.y)
            Log.d("aim: contrast ${got[0]}, brightness ${got[1]}")
            onMain { answer(l, got[0] < Aim.POOR) }
        }
        val level = peaking
        val now = nanoTime()
        if (level > 0 && now - lookedAt > PEAKING_MS * 1000000L) {
            lookedAt = now
            val mask = ByteArray(w * h)
            peaks.find(eye.luma, 0, eye.stride, w, h, level, mask, w)
            contours(mask, w, h)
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
        private const val MANY_LOSSES = 4
        private const val NOTED_MS = 200
        private const val SOON_MS = 1500
        private const val WITHIN_MS = 15000
        private const val LOOK_MS = 400
        private const val MANY = 45
        private const val PEAKING_MS = 50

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
