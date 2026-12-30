package io.github.ahhj93.nxmanualremote.screen

import io.github.ahhj93.nxmanualremote.cam.Setting
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The values of a setting on a wheel: they move under a frame that stays in the middle. */
internal class Dial(private val stage: Stage) {
    /** The setting it shows, or null when it is closed. */
    var id: Setting? = null
        private set
    val r = Area()
    private var values: List<String> = emptyList()
    /** The one in the middle, with what is left to turn. */
    private var pos = 0f
    /** The one that ticked last. */
    private var tick = 0
    private var target = 0
    /** The camera has not been told yet. */
    private var pending = false
    private val commit = stage.Alarm { commit() }
    private val autoClose = stage.Alarm { close() }

    fun open(what: Setting) {
        close()
        val all = stage.state.values(what)
        if (all.isEmpty()) {
            return
        }
        id = what
        values = all
        pos = max(0, all.indexOf(stage.cam.value(what))).toFloat()
        tick = pos.roundToInt()
        autoClose.set(CLOSE_MS)
        stage.redraw()
    }

    fun close() {
        if (id == null) {
            return
        }
        slide = null
        autoClose.stop()
        commit()
        dragged = false
        id = null
        stage.redraw()
    }

    /** Follows the camera: a value it refused or corrected snaps back here. */
    fun sync() {
        val what = id
        if (what == null || dragged || pending || slide != null) {
            return
        }
        if (!stage.editable(what)) {
            close()
            return
        }
        values = stage.state.values(what)
        val i = max(0, values.indexOf(stage.cam.value(what)))
        if (i.toFloat() != pos) {
            pos = i.toFloat()
            tick = i
            stage.redraw()
        }
    }

    private fun turn(to: Float) {
        pos = max(0f, min(values.size - 1f, to))
        val t = pos.roundToInt()
        if (t != tick) {
            tick = t
            stage.host.tick(false)
        }
        stage.redraw()
    }

    private fun commit() {
        commit.stop()
        val what = id
        if (what == null || !pending || values.isEmpty()) {
            return
        }
        pending = false
        val v = values[target.coerceIn(0, values.size - 1)]
        if (stage.idle() && v != stage.cam.value(what)) {
            stage.cam.set(what, v)
        }
    }

    // ----------------------------------------------------------------- it turns by itself

    /** On its way to a value, slower and slower. */
    private class Slide(val from: Float, val to: Int, val start: Long, val ms: Int)

    private var slide: Slide? = null
    private val step = stage.Alarm { slideOn() }

    private fun settle(to: Int) {
        val last = to.coerceIn(0, max(0, values.size - 1))
        pending = true
        target = last
        slide = Slide(pos, last, stage.host.now(), (120 + 40 * abs(last - pos)).roundToInt().coerceIn(120, 420))
        slideOn()
    }

    private fun slideOn() {
        val s = slide ?: return
        val part = min(1f, (stage.host.now() - s.start) / s.ms.toFloat())
        if (part < 1) {
            turn(s.from + (s.to - s.from) * (1 - (1 - part) * (1 - part)))
            step.set(8)
        } else {
            slide = null
            turn(s.to.toFloat())
            commit.set(COMMIT_MS)
        }
    }

    // ------------------------------------------------------------------------- the finger

    private var dragged = false
    /** It moved, so it does not point at a value. */
    private var moved = false
    private var downX = 0f
    private var lastX = 0f
    /** The last places of the finger, and when, for its speed. */
    private val trail = ArrayList<Pair<Long, Float>>()

    fun down(x: Float) {
        autoClose.set(CLOSE_MS)
        slide = null
        commit.stop()
        dragged = true
        moved = false
        downX = x
        lastX = x
        trail.clear()
        trail.add(Pair(stage.host.now(), x))
    }

    fun move(x: Float) {
        if (!dragged) {
            return
        }
        trail.add(Pair(stage.host.now(), x))
        if (!moved && abs(x - downX) > 8f * stage.d) {
            moved = true
            lastX = x
        }
        if (moved) {
            turn(pos - (x - lastX) / spacing())
            lastX = x
        }
    }

    /** done: false when the system took the finger away. */
    fun up(x: Float, done: Boolean) {
        if (!dragged) {
            return
        }
        dragged = false
        autoClose.set(CLOSE_MS)
        val near = pos.roundToInt()
        if (!done) {
            settle(near)
        } else if (moved) {
            trail.add(Pair(stage.host.now(), x))
            settle((pos - speed() * 0.12f / spacing()).roundToInt())
        } else if (x < r.left + arrow()) {
            settle(near - 1)
        } else if (x > r.right - arrow()) {
            settle(near + 1)
        } else {
            settle((pos + (x - r.centerX) / spacing()).roundToInt())
        }
    }

    /** Pixels per second, over the last tenth of a second. */
    private fun speed(): Float {
        val end = trail.last()
        val start = trail.first { end.first - it.first <= 100 }
        val ms = end.first - start.first
        return if (ms < 5) 0f else (end.second - start.second) * 1000 / ms
    }

    // --------------------------------------------------------------------------- drawing

    /** An odd number of values fits exactly between the arrows, so none is cut in half. */
    private fun spacing(): Float {
        val free = r.width - 2 * arrow()
        val n = (free / (56 * stage.u)).toInt()
        return free / max(3, if (n % 2 == 0) n - 1 else n)
    }

    private fun arrow(): Float = 32 * stage.u

    fun draw(c: Pen) {
        val what = id ?: return
        val u = stage.u
        c.box(r, if (stage.land) 0xB4000000.toInt() else 0xD20C0C0E.toInt(), 5 * u)
        val cx = r.centerX
        val cy = r.centerY
        val sp = spacing()
        val left = r.left + arrow()
        val right = r.right - arrow()
        val near = pos.roundToInt()
        c.save()
        c.clip(Area(left, r.top, right, r.bottom))
        for (i in values.indices) {
            val x = cx + (i - pos) * sp
            if (x < left - sp || x > right + sp) {
                continue
            }
            val s = Labels.of(what, values[i])
            val size = (21f - 5f * min(1f, abs(i - pos))) * u
            c.centred(s, x, cy, c.fit(s, size, i == near, sp - 8 * u), i == near, if (i == near) Colors.ORANGE else Colors.WHITE)
        }
        c.restore()
        c.frame(Area(cx - sp / 2f + u, r.top + 5 * u, cx + sp / 2f - u, r.bottom - 5 * u), Colors.ORANGE, 1.8f * u, 4 * u)
        c.frame(r, Colors.EDGE, 1.1f * u, 5 * u)
        c.triangle(r.left + arrow() / 2f, cy, 12 * u, 180f, if (near > 0) Colors.ORANGE else Colors.DIM)
        c.triangle(r.right - arrow() / 2f, cy, 12 * u, 0f, if (near < values.size - 1) Colors.ORANGE else Colors.DIM)
    }

    private companion object {
        /** After the wheel stopped: it may still turn on. */
        const val COMMIT_MS = 350
        const val CLOSE_MS = 6000
    }
}
