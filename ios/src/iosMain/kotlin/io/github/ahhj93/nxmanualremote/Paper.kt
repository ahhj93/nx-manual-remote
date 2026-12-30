package io.github.ahhj93.nxmanualremote

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import io.github.ahhj93.nxmanualremote.screen.Area
import io.github.ahhj93.nxmanualremote.screen.Pen
import io.github.ahhj93.nxmanualremote.screen.Picture
import io.github.ahhj93.nxmanualremote.screen.Trace
import kotlin.math.roundToInt
import org.jetbrains.skia.Data
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.TextLine
import org.jetbrains.skia.Typeface

/** An image that this pen can draw. */
internal class Bitmap(val image: ImageBitmap) : Picture {
    override val width: Int get() = image.width
    override val height: Int get() = image.height
}

/** Draws the shared screens on an iPhone. */
internal class Paper(private val c: Canvas) : Pen {
    private val fill = Paint()
    private val stroke = Paint().apply { style = PaintingStyle.Stroke }
    private val ink = org.jetbrains.skia.Paint().apply { isAntiAlias = true }

    private var wide = false

    override fun wide(on: Boolean) {
        wide = on
    }

    private fun filled(color: Int): Paint = fill.apply { this.color = Color(color) }

    private fun drawn(color: Int, width: Float, round: Boolean): Paint = stroke.apply {
        this.color = Color(color)
        strokeWidth = width
        strokeCap = if (round) StrokeCap.Round else StrokeCap.Butt
        strokeJoin = if (round) StrokeJoin.Round else StrokeJoin.Miter
    }

    private fun rounded(a: Area, radius: Float, paint: Paint) =
        if (radius > 0) c.drawRoundRect(a.left, a.top, a.right, a.bottom, radius, radius, paint) else c.drawRect(a.left, a.top, a.right, a.bottom, paint)

    override fun box(a: Area, color: Int, radius: Float) {
        if (!a.empty) {
            rounded(a, radius, filled(color))
        }
    }

    override fun frame(a: Area, color: Int, width: Float, radius: Float) = rounded(a, radius, drawn(color, width, false))

    override fun disc(x: Float, y: Float, radius: Float, color: Int) = c.drawCircle(Offset(x, y), radius, filled(color))

    override fun ring(x: Float, y: Float, radius: Float, color: Int, width: Float) = c.drawCircle(Offset(x, y), radius, drawn(color, width, false))

    override fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float) = c.drawLine(Offset(x1, y1), Offset(x2, y2), drawn(color, width, false))

    override fun trace(t: Trace, color: Int, width: Float, round: Boolean) {
        val p = Path()
        for (piece in t.pieces) {
            val a = piece.at
            when (piece.kind) {
                'M' -> p.moveTo(a[0], a[1])
                'L' -> p.lineTo(a[0], a[1])
                'Q' -> p.quadraticTo(a[0], a[1], a[2], a[3])
                'C' -> p.cubicTo(a[0], a[1], a[2], a[3], a[4], a[5])
                'A' -> if (a[5] >= 360) p.addOval(Rect(a[0], a[1], a[2], a[3])) else p.arcTo(Rect(a[0], a[1], a[2], a[3]), a[4], a[5], true)
                else -> p.close()
            }
        }
        c.drawPath(p, if (width == 0f) filled(color) else drawn(color, width, round))
    }

    override fun text(s: String, x: Float, baseline: Float, size: Float, bold: Boolean, color: Int, fromLeft: Boolean) {
        ink.color = color
        c.nativeCanvas.drawString(s, if (fromLeft) x else x - measure(s, size, bold) / 2, baseline, font(size, bold, wide), ink)
    }

    override fun measure(s: String, size: Float, bold: Boolean): Float = length(s, font(size, bold, wide))

    override fun drop(size: Float, bold: Boolean): Float = font(size, bold, wide).metrics.let { -(it.ascent + it.descent) / 2 }

    override fun picture(p: Picture, to: Area) {
        val image = (p as Bitmap).image
        // whole pixels: half of one is not seen here
        val at = IntOffset(to.left.roundToInt(), to.top.roundToInt())
        c.drawImageRect(image, IntOffset.Zero, IntSize(image.width, image.height), at, IntSize(to.right.roundToInt() - at.x, to.bottom.roundToInt() - at.y), fill)
    }

    override fun save() = c.save()

    override fun restore() = c.restore()

    override fun clip(a: Area) = c.clipRect(a.left, a.top, a.right, a.bottom)

    override fun move(x: Float, y: Float) = c.translate(x, y)

    override fun scale(k: Float) = c.scale(k, k)

    override fun rotate(degrees: Float, x: Float, y: Float) {
        c.translate(x, y)
        c.rotate(degrees)
        c.translate(-x, -y)
    }

    override fun stamp(name: String, side: Int, x: Int, y: Int, paint: (Pen) -> Unit) {
        save()
        move(x.toFloat(), y.toFloat())
        paint(this)
        restore()
    }

    companion object {
        /** Letter by letter: measureTextWidth() only counted the first half of a text on an iPhone. */
        private fun length(s: String, f: Font): Float = f.getWidths(f.getStringGlyphs(s)).sum()

        /** For the journal of the tests. */
        fun check(): String {
            val f = font(60f, true, false)
            return listOf("M", "1/125", "Glisse sur l'image").joinToString { "$it ${length(it, f)} / ${TextLine.make(it, f).width} / ${f.measureTextWidth(it)}" }
        }

        /** The narrow ones, then the others. */
        private val faces = listOf("RobotoCondensed-Regular", "RobotoCondensed-Bold", "Roboto-Regular", "Roboto-Medium").map { face(it) }
        private val fonts = HashMap<Int, Font>()

        private fun face(name: String): Typeface? = Phone.file(name, "ttf")?.let { FontMgr.default.makeFromData(Data.makeFromBytes(it)) }

        /** Sizes are rounded to a quarter of a pixel: there are few of them, and each is made once. */
        private fun font(size: Float, bold: Boolean, wide: Boolean): Font {
            val which = (if (wide) 2 else 0) + if (bold) 1 else 0
            return fonts.getOrPut((size * 4).roundToInt() * 4 + which) {
                Font(faces[which], size).apply {
                    isSubpixel = true
                    isLinearMetrics = true
                }
            }
        }
    }
}
