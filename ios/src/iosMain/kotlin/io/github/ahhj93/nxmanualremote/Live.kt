@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package io.github.ahhj93.nxmanualremote

import io.github.ahhj93.nxmanualremote.Phone.onMain
import io.github.ahhj93.nxmanualremote.app.Stream
import io.github.ahhj93.nxmanualremote.cam.Aim
import io.github.ahhj93.nxmanualremote.cam.H264
import io.github.ahhj93.nxmanualremote.cam.Log
import io.github.ahhj93.nxmanualremote.cam.Monitor
import io.github.ahhj93.nxmanualremote.cam.Peaks
import io.github.ahhj93.nxmanualremote.cam.Worker
import io.github.ahhj93.nxmanualremote.cam.nanoTime
import io.github.ahhj93.nxmanualremote.screen.Area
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
internal class ImageView : UIView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0)) {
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

/** Shows the images of the live view, each as soon as it is there. */
internal class Live(private val stream: Stream, private val contours: (ByteArray, Int, Int) -> Unit) : Stream.Display {
    val view = ImageView()

    /** How much is shown of what is in focus. 0: nothing. */
    @Volatile
    var peaking = 0
    private var format: CMFormatDescriptionRef? = null

    override fun image(d: ByteArray, len: Int, n: Int) {
        if (len > 0) {
            hand(d.copyOf(len))
        }
        if (n % WINDOW == 0) {
            Log.d("live: shown in ${slowest / 1000000} ms at most")
            slowest = 0
        }
    }

    override fun lost() {
        skipping = true
    }

    override fun over() {
    }

    override fun close() {
        worker.execute {
            eye.close()
            format?.let { CFRelease(it) }
            format = null
        }
        worker.shutdown()
        onMain { view.images.flushAndRemoveImage() }
    }

    override fun delay(): Int = -1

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
        skipping = (skipping || lock.hold { waiting } > MANY) && !Stream.jpeg(d, d.size) && H264.unit(d, d.size, H264.SPS) == null
        if (skipping) {
            return
        }
        lock.hold { waiting++ }
        worker.execute {
            val t = nanoTime()
            val shown = show(d, d.size)
            slowest = maxOf(slowest, nanoTime() - t)
            lock.hold { waiting-- }
            if (shown && stream.running()) {
                stream.shown()
            }
        }
    }

    private fun show(d: ByteArray, len: Int): Boolean {
        if (Stream.jpeg(d, len)) {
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
        Phone.later(LOOK_MS) { answer(l, false) }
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
        private const val WINDOW = 300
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
