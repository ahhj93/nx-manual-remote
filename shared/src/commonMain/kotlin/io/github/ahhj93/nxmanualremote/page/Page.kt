package io.github.ahhj93.nxmanualremote.page

import io.github.ahhj93.nxmanualremote.screen.Area
import io.github.ahhj93.nxmanualremote.screen.Pen
import io.github.ahhj93.nxmanualremote.screen.Viewfinder.Touch

/** What fills the screen. The phone draws it, and tells it what the fingers do. Main thread only. */
interface Page {
    fun size(f: Frame)

    fun draw(c: Pen)

    /** As in Viewfinder. */
    fun touch(what: Touch, at: FloatArray)

    /** The back key. False when there was nothing to go back from. */
    fun back(): Boolean

    /** What there is now, for a person who does not see the screen. */
    fun spots(): List<Spot>

    /** The app is on the screen, or no longer. */
    fun show()

    fun hide()

    /** It does not come back. */
    fun close()
}

/** The screen of the phone, in pixels. */
class Frame(
    val width: Float,
    val height: Float,
    /** Pixels of a dp. */
    val d: Float,
    /** How much larger than usual the person wants the letters. */
    val letters: Float,
    /** How much the system hides or needs on each side. */
    val edges: Area
)

/** Something on the screen, and what it says. on: null when it is not a switch. act: null when it is not to be touched. */
class Spot(val words: String, val at: Area, val on: Boolean?, val act: (() -> Unit)?)
