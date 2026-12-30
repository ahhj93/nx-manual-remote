package io.github.ahhj93.nxmanualremote.screen

import kotlin.math.hypot
import kotlin.math.min

/** Which part of the photo is seen, how large, and which way up. */
internal class Magnifier(private val stage: Stage) {
    /** By how much the image is enlarged, and the middle of what is seen, in parts of the photo. */
    var zoom = 1f
        private set
    private var midX = 0.5f
    private var midY = 0.5f
    /** The same when the image was last enlarged, to come back there. */
    private var keptX = 0.5f
    private var keptY = 0.5f
    /** Of the camera, clockwise. */
    var degrees = 0
        private set
    val turned: Boolean get() = degrees % 180 != 0
    /** The stream around the photo, bars included. */
    private val stream = Area()
    private val pic = stage.pic

    /** The camera was turned: what was seen is somewhere else now. */
    fun turn(to: Int) {
        if (to != degrees) {
            zoom = 1f
            keptX = 0.5f
            keptY = 0.5f
            degrees = to
        }
    }

    /** The photo as large as it can be, and the stream around it: its bars fall outside. */
    fun place() {
        val size = stage.host.streamSize()
        val bars = stage.state.bars()
        val bw = bars[0] * size[0] / 640f
        val bh = bars[1] * size[1] / 480f
        val bx = if (turned) bh else bw
        val by = if (turned) bw else bh
        val sw = (if (turned) size[1] else size[0]) - 2 * bx
        val sh = (if (turned) size[0] else size[1]) - 2 * by
        val img = stage.img
        val k = min(img.width / sw, img.height / sh)
        val pw = sw * k
        val ph = sh * k
        pic.set(img.centerX - pw / 2, img.centerY - ph / 2, img.centerX + pw / 2, img.centerY + ph / 2)
        stream.set(pic.left - bx * k, pic.top - by * k, pic.right + bx * k, pic.bottom + by * k)
        show()
    }

    /** Shows the image with this zoom. */
    private fun show() {
        val half = 0.5f / zoom
        midX = midX.coerceIn(half, 1 - half)
        midY = midY.coerceIn(half, 1 - half)
        val all = Area()
        all.set(stream)
        enlarge(all)
        stage.host.place(all, pic, zoom, degrees)
        stage.redraw()
    }

    /** From its place on the whole image to where it is seen. */
    fun enlarge(a: Area) = a.set(enlargedX(a.left), enlargedY(a.top), enlargedX(a.right), enlargedY(a.bottom))

    private fun enlargedX(x: Float): Float = (x - pic.left - midX * pic.width) * zoom + pic.centerX

    private fun enlargedY(y: Float): Float = (y - pic.top - midY * pic.height) * zoom + pic.centerY

    /** The place in the photo, from 0 to 1, that is under this point of the screen. */
    private fun photoX(x: Float): Float = midX + (x - pic.centerX) / pic.width / zoom

    private fun photoY(y: Float): Float = midY + (y - pic.centerY) / pic.height / zoom

    // ------------------------------------------------------------------ larger, smaller

    /** What was under the first point goes under the second one. */
    private fun magnify(to: Float, fromX: Float, fromY: Float, toX: Float, toY: Float) {
        val x = photoX(fromX)
        val y = photoY(fromY)
        zoom = to.coerceIn(1f, MAX_ZOOM)
        midX = x - (toX - pic.centerX) / pic.width / zoom
        midY = y - (toY - pic.centerY) / pic.height / zoom
        show()
    }

    fun whole() {
        if (zoom != 1f) {
            keptX = midX
            keptY = midY
            zoom = 1f
            show()
        }
    }

    /** Once, twice, four times, and once again. focus: begins where the camera focuses. */
    fun next(focus: Boolean) {
        if (zoom >= 4) {
            whole()
            return
        }
        if (zoom == 1f) {
            midX = if (focus) focusX() else keptX
            midY = if (focus) focusY() else keptY
        }
        zoom = if (zoom < 2) 2f else 4f
        show()
    }

    /** Twice as large around this point, or the whole image again. */
    fun closer(x: Float, y: Float) = if (zoom > 1) whole() else magnify(2f, x, y, x, y)

    // ---------------------------------------------------------------- where it focuses

    /** Where the camera focuses, in the photo as it is shown. */
    fun focusX(): Float {
        val a = stage.cam.focusX() / 100f
        val b = stage.cam.focusY() / 100f
        return when (degrees) {
            90 -> 1 - b
            180 -> 1 - a
            270 -> b
            else -> a
        }
    }

    fun focusY(): Float {
        val a = stage.cam.focusX() / 100f
        val b = stage.cam.focusY() / 100f
        return when (degrees) {
            90 -> a
            180 -> 1 - b
            270 -> 1 - a
            else -> b
        }
    }

    /** The way back: this point of the screen in the image as the camera sees it, x then y, in percent. */
    fun seen(x: Float, y: Float): IntArray {
        val a = photoX(x)
        val b = photoY(y)
        val fx = when (degrees) {
            90 -> b
            180 -> 1 - a
            270 -> 1 - b
            else -> a
        }
        val fy = when (degrees) {
            90 -> 1 - a
            180 -> 1 - b
            270 -> a
            else -> b
        }
        return intArrayOf((fx * 100).toInt().coerceIn(0, 99), (fy * 100).toInt().coerceIn(0, 99))
    }

    // ------------------------------------------------------------ the fingers on the image

    /** Their middle, and how far they are from it. */
    private var handX = 0f
    private var handY = 0f
    private var handSpan = 0f

    /** at: x and y of each finger that stays. */
    fun hold(at: FloatArray) {
        val hands = at.size / 2
        handX = 0f
        handY = 0f
        handSpan = 0f
        for (i in 0 until hands) {
            handX += at[2 * i] / hands
            handY += at[2 * i + 1] / hands
        }
        for (i in 0 until hands) {
            handSpan += hypot(at[2 * i] - handX, at[2 * i + 1] - handY) / hands
        }
    }

    /** They moved: the image follows them. */
    fun drag(at: FloatArray) {
        val x = handX
        val y = handY
        val span = handSpan
        hold(at)
        magnify(if (at.size > 2 && span > 4 * stage.d) zoom * handSpan / span else zoom, x, y, handX, handY)
    }

    /** They are gone. */
    fun letGo() {
        if (zoom < NEARLY) {
            whole()
        }
    }

    // --------------------------------------------------------------------------- drawing

    /** Which part of the photo is seen, in a corner of this place. */
    fun drawMap(c: Pen, x: Float, y: Float) {
        val u = stage.u
        var mw = 60 * u
        var mh = mw * pic.height / pic.width
        if (mh > 60 * u) {
            mw *= 60 * u / mh
            mh = 60 * u
        }
        val left = x + 8 * u
        val bottom = y - 8 * u
        val r = Area(left, bottom - mh, left + mw, bottom)
        c.box(r, Colors.DENSE, 0f)
        c.frame(r, 0xB0FFFFFF.toInt(), 1.1f * u, 0f)
        val half = 0.5f / zoom
        r.set(left + (midX - half) * mw, bottom - mh + (midY - half) * mh, left + (midX + half) * mw, bottom - mh + (midY + half) * mh)
        c.frame(r, Colors.ORANGE, 1.8f * u, 0f)
        r.set(left + mw + 5 * u, bottom - 20 * u, left + mw + 45 * u, bottom)
        c.box(r, Colors.DENSE, 3 * u)
        c.put(Choice.times(zoom), r.centerX, r.centerY, 14 * u, Colors.WHITE, 36 * u)
    }

    private companion object {
        const val MAX_ZOOM = 5f
        /** Below that the person wanted the whole image. */
        const val NEARLY = 1.15f
    }
}
