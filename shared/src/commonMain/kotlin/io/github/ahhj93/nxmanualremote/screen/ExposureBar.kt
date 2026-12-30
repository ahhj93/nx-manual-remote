package io.github.ahhj93.nxmanualremote.screen

import io.github.ahhj93.nxmanualremote.cam.Setting
import kotlin.math.abs
import kotlin.math.min

/** A setting of the exposure, on the screen. */
internal class Param(val id: Setting) {
    val r = Area()
}

/** Speed, aperture, scale and ISO, side by side. selected: whether a finger is on it, or its dial is open. */
internal class ExposureBar(private val stage: Stage, private val selected: (Setting) -> Boolean) {
    val params = listOf(Param(Setting.SHUTTER), Param(Setting.APERTURE), Param(Setting.EV), Param(Setting.ISO))
    private val weights = floatArrayOf(118f, 80f, 188f, 118f)

    fun clear() {
        for (p in params) {
            p.r.clear()
        }
    }

    /** Between x and x + width. What this camera does not have leaves its place to the others. */
    fun place(from: Float, width: Float, top: Float, bottom: Float) {
        val gap = 4 * stage.u
        var sum = 0f
        for (i in params.indices) {
            sum += weight(i)
        }
        val unit = if (sum == 0f) 0f else min((width + gap) / sum, 1.6f * stage.u)
        var x = from + (width + gap - unit * sum) / 2
        for (i in params.indices) {
            if (weight(i) > 0) {
                params[i].r.set(x, top, x + weight(i) * unit - gap, bottom)
                x += weight(i) * unit
            }
        }
    }

    private fun weight(i: Int): Float = if (stage.cam.has(params[i].id)) weights[i] else 0f

    /** A value that the camera sets itself is greyed, but must stay readable over the image. */
    fun color(id: Setting): Int = when {
        selected(id) -> Colors.ORANGE
        stage.calm() && stage.state.available(id) -> Colors.WHITE
        stage.land -> 0xFFC0C0C6.toInt()
        else -> Colors.GREY
    }

    fun draw(c: Pen) {
        for (p in params) {
            if (!p.r.empty) {
                draw(c, p.id, p.r)
            }
        }
    }

    private fun draw(c: Pen, id: Setting, r: Area) {
        val u = stage.u
        val sel = selected(id)
        val color = color(id)
        c.box(r, if (stage.land) Colors.BLOCK else Colors.TILE, 4 * u)
        c.frame(r, if (sel) Colors.ORANGE else if (stage.land) Colors.EDGE else Colors.LINE, (if (sel) 2f else 1.1f) * u, 4 * u)
        when (id) {
            // in M the scale is the exposure level indicator, so it stays bright
            Setting.EV -> drawScale(c, r, if (!sel && stage.cam.value(Setting.MODE).equals("M", ignoreCase = true)) Colors.WHITE else color)
            Setting.ISO -> drawIso(c, r, color)
            else -> drawValue(c, id, r.centerX, r.centerY, color, r.width - 10 * u)
        }
    }

    private fun drawValue(c: Pen, id: Setting, cx: Float, cy: Float, color: Int, width: Float) {
        val secret = secret(id)
        c.put(if (secret) "AUTO" else Labels.of(id, stage.cam.value(id)), cx, cy, (if (secret) 17 else 23) * stage.u, color, width)
    }

    /** The camera chooses it and does not say what. */
    private fun secret(id: Setting): Boolean = !stage.state.available(id) && !stage.state.known(id) && stage.cam.value(Setting.MODE).isNotEmpty()

    private fun drawIso(c: Pen, r: Area, color: Int) {
        val u = stage.u
        val left = r.left + 6 * u
        val tag = Area(left, r.centerY - 6.5f * u, left + 23 * u, r.centerY + 6.5f * u)
        c.box(tag, color, 2 * u)
        c.put("ISO", tag.centerX, tag.centerY, 11 * u, Colors.BLACK, 21 * u)
        drawValue(c, Setting.ISO, (tag.right + r.right) / 2f, r.centerY, color, r.right - tag.right - 8 * u)
    }

    /** "-3..2..1..0..1..2..3+" and the marker underneath. */
    private fun drawScale(c: Pen, r: Area, color: Int) {
        val u = stage.u
        val mark = stage.calm() && stage.state.available(Setting.EV)
        val left = r.left + 5 * u
        val right = r.right - (if (mark) 24 else 5) * u
        val mid = (left + right) / 2f
        val unit = min((right - left) / 7.2f, 30 * u)
        val cy = r.centerY
        val y = cy - 6 * u
        for (i in -9..9) {
            val x = mid + unit * i / 3f
            if (i == 0) {
                c.triangle(x, y, 9 * u, 90f, color)
            } else if (i % 3 == 0) {
                c.put(abs(i / 3).toString(), x, y, 14 * u, color, unit * 0.7f)
            } else {
                c.box(Area(x - 0.8f * u, y + 3 * u, x + 0.8f * u, y + 4.6f * u), color, 0f)
            }
        }
        c.put("−", mid - unit * 3.42f, y - 3 * u, 10 * u, color, unit)
        c.put("+", mid + unit * 3.42f, y - 3 * u, 10 * u, color, unit)
        if (mark) {
            drawCompensation(c, r.right - 14 * u, y, 6 * u, color)
        }
        val v = Labels.ev(stage.cam.value(Setting.EV))
        if (v.isNaN()) {
            return
        }
        if (abs(v) > 3.05f) {
            // off the scale: arrow at the end
            c.triangle(mid + unit * (if (v > 0) 3.2f else -3.2f), cy + 9 * u, 9 * u, if (v > 0) 0f else 180f, Colors.ORANGE)
        } else {
            val x = mid + unit * v
            c.box(Area(x - 1.8f * u, cy + 4 * u, x + 1.8f * u, min(cy + 14 * u, r.bottom - 2.5f * u)), Colors.ORANGE, 0.8f * u)
        }
    }

    /** The +/- symbol of exposure compensation. */
    private fun drawCompensation(c: Pen, cx: Float, cy: Float, k: Float, color: Int) {
        c.box(Area(cx - k, cy - k, cx + k, cy + k), color, k * 0.2f)
        val w = k * 0.17f
        c.line(cx - k * 0.75f, cy + k * 0.75f, cx + k * 0.75f, cy - k * 0.75f, Colors.BLACK, w)
        c.line(cx - k * 0.72f, cy - k * 0.38f, cx - k * 0.08f, cy - k * 0.38f, Colors.BLACK, w)
        c.line(cx - k * 0.4f, cy - k * 0.7f, cx - k * 0.4f, cy - k * 0.06f, Colors.BLACK, w)
        c.line(cx + k * 0.1f, cy + k * 0.45f, cx + k * 0.7f, cy + k * 0.45f, Colors.BLACK, w)
    }
}
