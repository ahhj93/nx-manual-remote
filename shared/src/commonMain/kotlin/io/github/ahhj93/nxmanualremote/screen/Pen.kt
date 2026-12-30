package io.github.ahhj93.nxmanualremote.screen

/** A place on the screen, in pixels. */
class Area(var left: Float = 0f, var top: Float = 0f, var right: Float = 0f, var bottom: Float = 0f) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2
    val centerY: Float get() = (top + bottom) / 2
    val empty: Boolean get() = left >= right || top >= bottom

    fun set(l: Float, t: Float, r: Float, b: Float) {
        left = l
        top = t
        right = r
        bottom = b
    }

    fun set(a: Area) = set(a.left, a.top, a.right, a.bottom)

    fun clear() = set(0f, 0f, 0f, 0f)

    /** A square around this point. */
    fun square(x: Float, y: Float, size: Float) = set(x - size / 2, y - size / 2, x + size / 2, y + size / 2)

    fun inset(by: Float) = set(left + by, top + by, right - by, bottom - by)

    fun contains(x: Float, y: Float): Boolean = !empty && x >= left && x < right && y >= top && y < bottom

    fun near(x: Float, y: Float, more: Float): Boolean =
        !empty && x >= left - more && x < right + more && y >= top - more && y < bottom + more
}

/** An image of this system. */
interface Picture {
    val width: Int
    val height: Int
}

/** A line made of several pieces. */
class Trace {
    class Piece(val kind: Char, val at: FloatArray)

    val pieces = ArrayList<Piece>()

    private fun add(kind: Char, vararg at: Float): Trace {
        pieces.add(Piece(kind, at))
        return this
    }

    fun move(x: Float, y: Float): Trace = add('M', x, y)

    fun line(x: Float, y: Float): Trace = add('L', x, y)

    fun quad(x1: Float, y1: Float, x: Float, y: Float): Trace = add('Q', x1, y1, x, y)

    fun cubic(x1: Float, y1: Float, x2: Float, y2: Float, x: Float, y: Float): Trace = add('C', x1, y1, x2, y2, x, y)

    /** A part of the oval that fits there. Degrees, clockwise from the right. */
    fun arc(l: Float, t: Float, r: Float, b: Float, start: Float, sweep: Float): Trace = add('A', l, t, r, b, start, sweep)

    fun close(): Trace = add('Z')
}

/** What a screen draws with. Colours are 0xAARRGGBB. The letters are narrow ones, unless wide() says otherwise. */
interface Pen {
    /** From now on: the letters of the phone, for longer texts, or the narrow ones again. */
    fun wide(on: Boolean)

    fun box(a: Area, color: Int, radius: Float)

    fun frame(a: Area, color: Int, width: Float, radius: Float)

    fun disc(x: Float, y: Float, radius: Float, color: Int)

    fun ring(x: Float, y: Float, radius: Float, color: Int, width: Float)

    fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float)

    /** width: 0 to fill it. round: at its ends and corners. */
    fun trace(t: Trace, color: Int, width: Float, round: Boolean)

    fun text(s: String, x: Float, baseline: Float, size: Float, bold: Boolean, color: Int, fromLeft: Boolean)

    fun measure(s: String, size: Float, bold: Boolean): Float

    /** From the middle of a line of text down to its baseline. */
    fun drop(size: Float, bold: Boolean): Float

    fun picture(p: Picture, to: Area)

    fun save()

    fun restore()

    fun clip(a: Area)

    fun move(x: Float, y: Float)

    fun scale(k: Float)

    fun rotate(degrees: Float, x: Float, y: Float)

    /**
     * A small drawing of side x side pixels at this place, always the same for this name: it may
     * be made once and copied. paint: draws it from (0, 0).
     */
    fun stamp(name: String, side: Int, x: Int, y: Int, paint: (Pen) -> Unit)
}

/** The colours of the app. */
object Colors {
    const val BLACK = 0xFF000000.toInt()
    /** Behind everything, then what lies on it. */
    const val PAGE = 0xFF0E0E10.toInt()
    const val TILE = 0xFF1B1B1E.toInt()
    const val LINE = 0xFF4C4C52.toInt()
    const val WHITE = 0xFFF4F4F4.toInt()
    const val GREY = 0xFF9C9CA3.toInt()
    const val DIM = 0xFF62626A.toInt()
    const val ORANGE = 0xFFF08A1D.toInt()
    const val RED = 0xFFE5322D.toInt()
    const val GREEN = 0xFF43C463.toInt()
    const val PRESSED = 0xFF3A2610.toInt()
    /** ORANGE under a finger. */
    const val BRIGHT = 0xFFFFB05C.toInt()

    // over the live image
    /** Tiles. */
    const val GLASS = 0xA0242428.toInt()
    /** Blocks of the exposure bar, then the frame of all that lies there. */
    const val BLOCK = 0xA0000000.toInt()
    const val EDGE = 0x96C8C8CD.toInt()
    /** What has to be read whatever is under it. */
    const val DENSE = 0xD8141416.toInt()
}
