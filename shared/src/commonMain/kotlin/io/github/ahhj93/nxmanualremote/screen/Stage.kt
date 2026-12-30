package io.github.ahhj93.nxmanualremote.screen

import io.github.ahhj93.nxmanualremote.cam.Camera
import io.github.ahhj93.nxmanualremote.cam.Setting
import kotlin.math.roundToInt

/** What the parts of the viewfinder share: the camera, the phone, and where things are on its screen. */
internal class Stage(val cam: Camera, val host: Viewfinder.Host) {
    val state = cam.state()
    /** The screen is no longer there. */
    var closed = false

    var w = 0
    var h = 0
    /** Pixels of a dp. */
    var d = 1f
    /** The unit of the drawings: about 1 dp on a phone. */
    var u = 1f
    /** On its side: wider than high. */
    var land = false
    /** Place for the image, then the photo in it, without the black bars of the stream. */
    val img = Area()
    val pic = Area()
    /** The camera lets the phone choose at least one of the speed, the aperture, the exposure and the ISO. */
    var exposure = false

    /** Width of a column of settings over the image, with its margins. */
    val columns: Float get() = 60 * u

    fun px(v: Int): Int = (v * d).roundToInt()

    fun redraw() = host.redraw()

    fun idle(): Boolean = cam.phase() == Camera.Phase.READY

    fun recording(): Boolean = cam.phase() == Camera.Phase.RECORDING

    /** Taking a photo is short: nothing is greyed for it. */
    fun calm(): Boolean = when (cam.phase()) {
        Camera.Phase.READY, Camera.Phase.FOCUSING, Camera.Phase.FOCUSED, Camera.Phase.SHOOTING -> true
        else -> false
    }

    fun editable(s: Setting): Boolean = idle() && state.available(s)

    /** Calls run once, later, unless it is stopped or set again meanwhile. */
    inner class Alarm(private val run: () -> Unit) {
        private var turn = 0

        fun set(ms: Int) {
            val mine = ++turn
            host.later(ms) {
                if (mine == turn && !closed) {
                    turn++
                    run()
                }
            }
        }

        fun stop() {
            turn++
        }
    }
}
