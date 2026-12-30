package io.github.ahhj93.nxmanualremote.screen

import io.github.ahhj93.nxmanualremote.cam.Camera
import io.github.ahhj93.nxmanualremote.cam.Setting
import io.github.ahhj93.nxmanualremote.screen.Words.tr
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Where the camera focuses: four corners on the image, and what a touch there does. say: shows
 * a message. hush: takes it away.
 */
internal class FocusFrame(private val stage: Stage, private val magnifier: Magnifier, private val say: (String) -> Unit, private val hush: () -> Unit) {
    private val cam = stage.cam
    private var last = Camera.Focus.NONE
    private var shownUntil = 0L
    private val over = stage.Alarm { stage.redraw() }

    /** Whether a finger can choose where to focus. */
    fun pointed(): Boolean = cam.can("touchAF") || cam.can("touchAFPoint")

    /** The camera may have focused. */
    fun follow() {
        val f = cam.focus()
        if (f != last) {
            if (f == Camera.Focus.GOOD) {
                stage.host.tick(false)
            }
            last = f
            shownUntil = stage.host.now() + SHOWN_MS
            over.set(SHOWN_MS + 50)
        }
    }

    // --------------------------------------------------------------------------- a touch

    /** Where and when a touch only warned that there is nothing to focus on. */
    private var warnedX = 0
    private var warnedY = 0
    private var warnedAt = 0L
    private var looks = 0

    /**
     * An NX3000 sometimes closes the link while it focuses, the more so the longer it takes.
     * Where there is nothing to see it searches for long, and in vain. So the first touch
     * there only warns. px and py: in percent of the photo.
     */
    fun at(px: Int, py: Int, x: Float, y: Float) {
        val sure = warnedAt > 0 && stage.host.now() - warnedAt < SURE_MS && abs(px - warnedX) < NEAR && abs(py - warnedY) < NEAR
        if (warnedAt > 0) {
            warnedAt = 0
            hush()
        }
        val look = ++looks
        if (sure || magnifier.degrees != 0 || cam.value(Setting.TOUCH).uppercase().replace(" ", "") == "AFPOINT") {
            cam.focusAt(px, py)
            return
        }
        stage.host.look(x, y) { poor ->
            if (look == looks && !stage.closed) { // or else another place was touched since
                if (poor) {
                    warnedAt = stage.host.now()
                    cam.focusPoint(px, py) // shows where
                    warnedX = px
                    warnedY = py
                    say(tr("Trop sombre ou trop uni ici. Retouche pour essayer quand même.", "Too dark or too plain here. Touch again to try anyway."))
                } else {
                    cam.focusAt(px, py)
                }
            }
        }
    }

    // --------------------------------------------------------------------------- drawing

    private fun color(): Int {
        val f = cam.focus()
        val recent = stage.host.now() < shownUntil || cam.phase() == Camera.Phase.FOCUSED
        return when {
            f == Camera.Focus.BUSY -> Colors.ORANGE
            f == Camera.Focus.GOOD && recent -> Colors.GREEN
            f == Camera.Focus.BAD && recent -> Colors.RED
            else -> PLAIN
        }
    }

    fun draw(c: Pen) {
        if (stage.state.manualFocus() || !stage.host.live()) {
            return
        }
        val u = stage.u
        val pic = stage.pic
        val color = color()
        val at = Area()
        if (!pointed() || stage.state.current(Setting.AREA).uppercase().startsWith("MULTI")) {
            if (color == PLAIN) {
                return // it chooses the place itself, and only when it focuses
            }
            val hw = pic.width * 0.3f
            val hh = pic.height * 0.3f
            at.set(pic.centerX - hw, pic.centerY - hh, pic.centerX + hw, pic.centerY + hh)
        } else {
            val hw = (if (magnifier.turned) 18 else 24) * u
            val hh = (if (magnifier.turned) 24 else 18) * u
            val cx = max(pic.left + hw, min(pic.right - hw, pic.left + magnifier.focusX() * pic.width))
            val cy = max(pic.top + hh, min(pic.bottom - hh, pic.top + magnifier.focusY() * pic.height))
            at.set(cx - hw, cy - hh, cx + hw, cy + hh)
        }
        magnifier.enlarge(at)
        // a dark line under it keeps it visible on a bright image
        drawCorners(c, at, 0x80000000.toInt(), 3.4f * u)
        drawCorners(c, at, color, 1.8f * u)
    }

    private fun drawCorners(c: Pen, at: Area, color: Int, width: Float) {
        val cx = at.centerX
        val cy = at.centerY
        val hw = at.width / 2
        val hh = at.height / 2
        val s = min(min(hw, hh) * 0.55f, 16 * stage.u)
        for (i in 0 until 4) {
            val sx = if (i % 2 == 0) -1 else 1
            val sy = if (i < 2) -1 else 1
            c.trace(Trace().move(cx + sx * hw, cy + sy * (hh - s)).line(cx + sx * hw, cy + sy * hh).line(cx + sx * (hw - s), cy + sy * hh), color, width, false)
        }
    }

    private companion object {
        const val SHOWN_MS = 2000
        /** A second touch at the same place, in percent of the photo, means that it is wanted. */
        const val SURE_MS = 6000
        const val NEAR = 12

        /** When nothing happens. */
        const val PLAIN = 0xB0FFFFFF.toInt()
    }
}
