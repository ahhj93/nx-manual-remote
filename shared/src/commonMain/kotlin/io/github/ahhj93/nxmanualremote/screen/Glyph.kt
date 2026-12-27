package io.github.ahhj93.nxmanualremote.screen

import kotlin.jvm.JvmStatic
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The small drawings of the settings, on a grid of 24 units. Most of them come from
 * Aube (github.com/ahhj93/aube-camera), by the same author.
 */
class Glyph private constructor(private val pen: Pen, private val color: Int) {
    private fun paint(icon: Int, tag: String) {
        val tagged = tag.isNotEmpty()
        when (icon) {
            SINGLE -> {
                rect(4f, 6f, 20f, 18f, 1.5f)
            }
            BURST -> {
                rect(2.5f, 9.5f, 14.5f, 19f, 1f)
                poly(6f, 9f, 6f, 6.5f, 18f, 6.5f, 18f, 15.5f, 15f, 15.5f)
                poly(9.5f, 6f, 9.5f, 3.5f, 21.5f, 3.5f, 21.5f, 12.5f, 18.5f, 12.5f)
            }
            TIMER -> {
                ring(7f, 13f, 5.2f)
                poly(7f, 10.3f, 7f, 13f, 9f, 14f)
                line(5.5f, 5f, 8.5f, 5f)
                text(tag, if (tag.length > 1) 19.6f else 18f, 12.5f, 11f)
            }
            METER_MULTI -> {
                rect(2.5f, 5f, 21.5f, 19f, 1.5f)
                disc(12f, 12f, 1.6f)
                arc(7f, 7f, 17f, 17f, 125f, 110f)
                arc(7f, 7f, 17f, 17f, -55f, 110f)
            }
            METER_SPOT -> {
                rect(2.5f, 5f, 21.5f, 19f, 1.5f)
                disc(12f, 12f, 2f)
            }
            METER_CENTER -> {
                rect(2.5f, 5f, 21.5f, 19f, 1.5f)
                arc(6.5f, 8f, 17.5f, 16f, 0f, 360f)
            }
            AF_POINT -> {
                corners(2.5f, 4.5f, 21.5f, 19.5f, 3.5f)
                rect(9f, 9f, 15f, 15f, 0.5f)
            }
            AF_WHOLE -> {
                corners(2.5f, 4.5f, 21.5f, 19.5f, 3.5f)
                for (x in 8..16 step 4) {
                    for (y in 9..15 step 3) {
                        dot(x.toFloat(), y.toFloat())
                    }
                }
            }
            AF_FACE -> {
                corners(2.5f, 4.5f, 21.5f, 19.5f, 3.5f)
                ring(12f, 10f, 2.6f)
                arc(7.2f, 14f, 16.8f, 22f, 180f, 180f)
            }
            SUN -> {
                ring(12f, 12f, 4f)
                for (i in 0 until 8) {
                    val c = cos(i * PI / 4).toFloat()
                    val s = sin(i * PI / 4).toFloat()
                    line(12f + 6.8f * c, 12f + 6.8f * s, 12f + 9.4f * c, 12f + 9.4f * s)
                }
            }
            CLOUD -> {
                drawn(Trace().move(6.5f, 18f).cubic(1f, 18f, 1.5f, 11f, 6.5f, 11.5f).cubic(7f, 4.5f, 16.5f, 4.5f, 17f, 10.5f).cubic(23f, 10f, 23f, 18f, 17.5f, 18f).close())
            }
            BULB -> {
                arc(6.5f, 3f, 17.5f, 14f, 125f, 290f)
                poly(9f, 13.3f, 9.2f, 17f, 14.8f, 17f, 15f, 13.3f)
                line(9.8f, 20f, 14.2f, 20f)
            }
            TUBE -> {
                // the letter of the tube takes the right side
                val x1 = if (tagged) 14f else 21f
                rect(2f, 9.5f, x1, 14.5f, 1.5f)
                for (i in 0 until 3) {
                    val x = 4f + i * (x1 - 6f) / 2f
                    line(x, 6.5f, x, 4f)
                    line(x, 17.5f, x, 20f)
                }
                if (tagged) {
                    text(tag, 19.8f, 12f, if (tag.length > 1) 8f else 11f)
                }
            }
            FLASH -> {
                bolt(if (tagged) -4f else 0f)
                if (tagged) {
                    text(tag, 18f, 12f, 11f)
                }
            }
            FLASH_OFF -> {
                bolt(0f)
                line(4f, 4f, 20f, 20f)
            }
            TOUCH, TOUCH_OFF, TOUCH_POINT, TOUCH_SHOT -> {
                rect(2f, 3.5f, 22f, 16f, 1.5f)
                finger()
                if (icon == TOUCH_OFF) {
                    line(3f, 22f, 21f, 2f)
                } else if (icon == TOUCH_POINT) {
                    corners(8.2f, 5.6f, 15.8f, 12.6f, 1.6f)
                } else if (icon == TOUCH_SHOT) {
                    disc(17.5f, 8f, 2f)
                }
            }
            PHOTO, PHOTO_OFF -> {
                rect(2.5f, 4.5f, 21.5f, 19.5f, 1.5f)
                disc(7.6f, 9f, 1.6f)
                filled(Trace().move(4.5f, 17.5f).line(9f, 12.5f).line(11.5f, 15f).line(15f, 9.8f).line(19.5f, 17.5f).close())
                if (icon == PHOTO_OFF) {
                    line(3f, 22f, 21f, 2f)
                }
            }
            CARD -> {
                card(6f)
            }
            PHONE_CARD -> {
                rect(2f, 3f, 10f, 20.5f, 1.6f)
                line(5f, 17.8f, 7f, 17.8f)
                card(12.5f)
            }
            CAMERA -> {
                drawn(Trace().move(3.8f, 19.5f).quad(2.3f, 19.5f, 2.3f, 18f).line(2.3f, 8.5f).quad(2.3f, 7f, 3.8f, 7f).line(7.2f, 7f).line(9f, 4.3f).line(15f, 4.3f).line(16.8f, 7f).line(20.2f, 7f).quad(21.7f, 7f, 21.7f, 8.5f).line(21.7f, 18f).quad(21.7f, 19.5f, 20.2f, 19.5f).close())
                ring(12f, 13f, 3.7f)
            }
            MAGNIFIER -> {
                ring(10.2f, 10.2f, 7f)
                line(15.4f, 15.4f, 21f, 21f)
                line(7.2f, 10.2f, 13.2f, 10.2f)
                line(10.2f, 7.2f, 10.2f, 13.2f)
            }
            PEAKING, PEAKING_OFF -> {
                // the outline of what a photo shows, in a focus frame
                corners(2.5f, 4f, 21.5f, 20f, 3.5f)
                poly(5.5f, 16.5f, 9.6f, 9.6f, 12.2f, 13.4f, 14.4f, 10.8f, 18.5f, 16.5f, 5.5f, 16.5f)
                if (icon == PEAKING_OFF) {
                    line(3f, 22f, 21f, 2f)
                }
            }
        }
    }

    /** A memory card, 10 units wide. */
    private fun card(x: Float) {
        drawn(Trace().move(x, 20.5f).line(x, 7f).line(x + 3.2f, 3.5f).line(x + 9.8f, 3.5f).line(x + 9.8f, 20.5f).close())
        for (i in 0 until 3) {
            line(x + 3.6f + i * 2.1f, 6.3f, x + 3.6f + i * 2.1f, 9f)
        }
    }

    private fun finger() = filled(Trace().move(10.5f, 21.5f).line(10.5f, 9.6f).cubic(10.5f, 7.6f, 13.5f, 7.6f, 13.5f, 9.6f)
        .line(13.5f, 14.5f).line(17.5f, 15.8f).line(17f, 21.5f).close())

    private fun bolt(dx: Float) = filled(Trace().move(14f + dx, 2f).line(6.5f + dx, 13.5f).line(11.5f + dx, 13.5f)
        .line(9.5f + dx, 22f).line(17.5f + dx, 10f).line(12.3f + dx, 10f).close())

    private fun drawn(t: Trace) = pen.trace(t, color, THICK, true)

    private fun filled(t: Trace) = pen.trace(t, color, 0f, false)

    private fun rect(l: Float, t: Float, r: Float, b: Float, radius: Float) = pen.frame(Area(l, t, r, b), color, THICK, radius)

    private fun dot(x: Float, y: Float) = pen.box(Area(x - 1f, y - 0.9f, x + 1f, y + 0.9f), color, 0f)

    private fun ring(x: Float, y: Float, radius: Float) = pen.ring(x, y, radius, color, THICK)

    private fun disc(x: Float, y: Float, radius: Float) = pen.disc(x, y, radius, color)

    private fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawn(Trace().move(x1, y1).line(x2, y2))

    private fun arc(l: Float, t: Float, r: Float, b: Float, start: Float, sweep: Float) = drawn(Trace().arc(l, t, r, b, start, sweep))

    private fun poly(vararg v: Float) {
        val t = Trace().move(v[0], v[1])
        for (i in 2 until v.size step 2) {
            t.line(v[i], v[i + 1])
        }
        drawn(t)
    }

    private fun corners(l: Float, t: Float, r: Float, b: Float, s: Float) {
        poly(l, t + s, l, t, l + s, t)
        poly(r - s, t, r, t, r, t + s)
        poly(r, b - s, r, b, r - s, b)
        poly(l + s, b, l, b, l, b - s)
    }

    private fun text(s: String, x: Float, cy: Float, size: Float) = pen.text(s, x, cy + pen.drop(size, true), size, true, color, false)

    companion object {
        const val NONE = 0
        const val SINGLE = 1
        const val BURST = 2
        const val TIMER = 3
        const val METER_MULTI = 4
        const val METER_SPOT = 5
        const val METER_CENTER = 6
        const val AF_POINT = 7
        const val AF_WHOLE = 8
        const val AF_FACE = 9
        const val SUN = 10
        const val CLOUD = 11
        const val BULB = 12
        const val TUBE = 13
        const val FLASH = 14
        const val FLASH_OFF = 15
        const val TOUCH = 16
        const val TOUCH_OFF = 17
        const val TOUCH_POINT = 18
        const val TOUCH_SHOT = 19
        const val PHOTO = 20
        const val PHOTO_OFF = 21
        const val CARD = 22
        const val PHONE_CARD = 23
        const val CAMERA = 24
        const val PEAKING = 25
        const val PEAKING_OFF = 26
        const val MAGNIFIER = 27

        private const val THICK = 1.7f

        /** Room around the grid, for thick lines and long tags. */
        private const val MARGIN = 3

        /** tag: a letter or a number beside the drawing, may be empty. */
        @JvmStatic
        fun draw(pen: Pen, icon: Int, tag: String, cx: Float, cy: Float, size: Float, color: Int) {
            val side = (size * (24 + 2 * MARGIN) / 24f).roundToInt()
            if (side <= 0) {
                return
            }
            pen.stamp("$icon/$tag/$side/$color", side, (cx - side / 2f).roundToInt(), (cy - side / 2f).roundToInt()) {
                it.scale(side / (24f + 2 * MARGIN))
                it.move(MARGIN.toFloat(), MARGIN.toFloat())
                Glyph(it, color).paint(icon, tag)
            }
        }
    }
}
