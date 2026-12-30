package io.github.ahhj93.nxmanualremote

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.util.LruCache
import io.github.ahhj93.nxmanualremote.screen.Area
import io.github.ahhj93.nxmanualremote.screen.Pen
import io.github.ahhj93.nxmanualremote.screen.Picture
import io.github.ahhj93.nxmanualremote.screen.Trace

/** Draws the shared screens on Android. Main thread only. */
internal class Paper : Pen {
    /** An image that this pen can draw. */
    class Image(val bitmap: Bitmap) : Picture {
        override val width: Int get() = bitmap.width
        override val height: Int get() = bitmap.height
    }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val photo = Paint(Paint.FILTER_BITMAP_FLAG)
    private val copy = Paint()
    private val path = Path()
    private val r = RectF()
    private val whole = Rect()
    private lateinit var c: Canvas

    /** Before each drawing. */
    fun on(canvas: Canvas): Paper {
        c = canvas
        return this
    }

    private fun rect(a: Area): RectF {
        r.set(a.left, a.top, a.right, a.bottom)
        return r
    }

    private fun filled(color: Int): Paint {
        fill.color = color
        return fill
    }

    private fun drawn(color: Int, width: Float, round: Boolean): Paint {
        stroke.color = color
        stroke.strokeWidth = width
        stroke.strokeCap = if (round) Paint.Cap.ROUND else Paint.Cap.BUTT
        stroke.strokeJoin = if (round) Paint.Join.ROUND else Paint.Join.MITER
        return stroke
    }

    private fun rounded(a: Area, radius: Float, p: Paint) = if (radius > 0) c.drawRoundRect(rect(a), radius, radius, p) else c.drawRect(rect(a), p)

    override fun box(a: Area, color: Int, radius: Float) {
        if (!a.empty) {
            rounded(a, radius, filled(color))
        }
    }

    override fun frame(a: Area, color: Int, width: Float, radius: Float) = rounded(a, radius, drawn(color, width, false))

    override fun disc(x: Float, y: Float, radius: Float, color: Int) = c.drawCircle(x, y, radius, filled(color))

    override fun ring(x: Float, y: Float, radius: Float, color: Int, width: Float) = c.drawCircle(x, y, radius, drawn(color, width, false))

    override fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float) = c.drawLine(x1, y1, x2, y2, drawn(color, width, false))

    override fun trace(t: Trace, color: Int, width: Float, round: Boolean) {
        path.rewind()
        for (piece in t.pieces) {
            val a = piece.at
            when (piece.kind) {
                'M' -> path.moveTo(a[0], a[1])
                'L' -> path.lineTo(a[0], a[1])
                'Q' -> path.quadTo(a[0], a[1], a[2], a[3])
                'C' -> path.cubicTo(a[0], a[1], a[2], a[3], a[4], a[5])
                'A' -> {
                    r.set(a[0], a[1], a[2], a[3])
                    path.addArc(r, a[4], a[5])
                }
                else -> path.close()
            }
        }
        c.drawPath(path, if (width == 0f) filled(color) else drawn(color, width, round))
    }

    private var wide = false

    override fun wide(on: Boolean) {
        wide = on
    }

    private fun letters(size: Float, bold: Boolean): Paint {
        ink.typeface = if (wide) (if (bold) MEDIUM else REGULAR) else if (bold) NARROW_BOLD else NARROW
        ink.textSize = size
        return ink
    }

    override fun text(s: String, x: Float, baseline: Float, size: Float, bold: Boolean, color: Int, fromLeft: Boolean) {
        val p = letters(size, bold)
        p.textAlign = if (fromLeft) Paint.Align.LEFT else Paint.Align.CENTER
        p.color = color
        c.drawText(s, x, baseline, p)
    }

    override fun measure(s: String, size: Float, bold: Boolean): Float = letters(size, bold).measureText(s)

    override fun drop(size: Float, bold: Boolean): Float = letters(size, bold).let { -(it.ascent() + it.descent()) / 2 }

    override fun picture(p: Picture, to: Area) = c.drawBitmap((p as Image).bitmap, null, rect(to), photo)

    override fun save() {
        c.save()
    }

    override fun restore() = c.restore()

    override fun clip(a: Area) {
        c.clipRect(rect(a))
    }

    override fun move(x: Float, y: Float) = c.translate(x, y)

    /** Only in a stamp: before Android 9 the graphics card draws a path at its first size, then stretches it. */
    override fun scale(k: Float) = c.scale(k, k)

    override fun rotate(degrees: Float, x: Float, y: Float) = c.rotate(degrees, x, y)

    /** Drawn once into a bitmap of the right size, without the graphics card, and copied from there. */
    override fun stamp(name: String, side: Int, x: Int, y: Int, paint: (Pen) -> Unit) {
        var b = stamps.get(name)
        if (b == null) {
            b = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
            paint(Paper().on(Canvas(b)))
            stamps.put(name, b)
        }
        // whole pixels, and the size of the bitmap: nothing to stretch
        whole.set(x, y, x + side, y + side)
        c.drawBitmap(b, null, whole, copy)
    }

    private companion object {
        val stamps = LruCache<String, Bitmap>(96)
        val NARROW: Typeface = Typeface.create("sans-serif-condensed", Typeface.NORMAL)
        val NARROW_BOLD: Typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        val REGULAR: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        val MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
}
