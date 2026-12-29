package io.github.ahhj93.nxmanualremote

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import io.github.ahhj93.nxmanualremote.screen.Area
import java.nio.ByteBuffer

/** The contours in focus, in red over the live image and under the settings. */
internal class PeakingView(c: Context) : View(c) {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { color = COLOR }
    private val matrix = Matrix()
    private val stream = Area()
    private val photo = RectF()
    private val seen = Area()
    private var mask: Bitmap? = null
    private var degrees = 0
    private var some = false

    /** Where the stream and the photo in it go once enlarged, and what is seen of them. */
    fun place(stream: Area, photo: RectF, seen: Area, degrees: Int) {
        this.stream.set(stream)
        this.photo.set(photo)
        this.seen.set(seen)
        if (degrees != this.degrees) {
            some = false // the live image starts again too
        }
        this.degrees = degrees
        invalidate()
    }

    /** A mask of Peaking, one byte per pixel. */
    fun show(peaks: ByteArray, width: Int, height: Int) {
        var m = mask
        if (m == null || m.width != width || m.height != height) {
            m = Bitmap.createBitmap(width, height, Bitmap.Config.ALPHA_8)
            mask = m
        }
        m!!.copyPixelsFromBuffer(ByteBuffer.wrap(peaks))
        some = true
        invalidate()
    }

    fun clear() {
        if (some) {
            some = false
            invalidate()
        }
    }

    override fun onDraw(c: Canvas) {
        val m = mask
        if (!some || stream.empty || m == null) {
            return
        }
        val turned = degrees % 180 != 0
        val w = m.width.toFloat()
        val h = m.height.toFloat()
        val kx = stream.width / if (turned) h else w
        val ky = stream.height / if (turned) w else h
        matrix.setTranslate(-w / 2, -h / 2)
        matrix.postRotate(degrees.toFloat())
        matrix.postScale(kx, ky)
        matrix.postTranslate(stream.centerX, stream.centerY)
        c.save()
        c.clipRect(seen.left, seen.top, seen.right, seen.bottom)
        c.clipRect(photo.left + EDGE * kx, photo.top + EDGE * ky, photo.right - EDGE * kx, photo.bottom - EDGE * ky)
        c.drawBitmap(m, matrix, paint)
        c.restore()
    }

    private companion object {
        const val COLOR = 0xFFFF2A2A.toInt()

        /** The black bars of the stream make a sharp line at the edge of the photo. */
        const val EDGE = 4
    }
}
