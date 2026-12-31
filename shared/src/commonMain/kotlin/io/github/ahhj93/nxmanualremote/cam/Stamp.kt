package io.github.ahhj93.nxmanualremote.cam

import kotlin.concurrent.Volatile
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * How the camera learns where a photo is taken, to write it in the file on its card. Nothing
 * says which cameras do that: the first photos that come to the phone tell it.
 *
 * ways: those that this camera declares, the likeliest first.
 */
internal class Stamp(private val ways: List<Way>) {
    enum class Way {
        /** It is told when it is asked for its state, as the existing app does. */
        STATE,
        /** It is told with each photo. */
        SHOT
    }

    @Volatile
    private var at = 0
    private var proven = false
    /** What the camera was told with its state. null: that it is not known. */
    @Volatile
    private var told: Position? = null
    @Volatile
    private var toldAt = 0L

    /** null when none works. */
    val way: Way? get() = ways.getOrNull(at)

    /** What goes with the next question about the state. */
    fun state(p: Position?): String {
        told = if (way == Way.STATE) p else null
        toldAt = nanoTime()
        return text(told)
    }

    /** The camera has to be told again before a photo that is taken there. */
    fun old(p: Position?): Boolean {
        val before = told
        val now = if (way == Way.STATE) p else null
        return if (before == null || now == null) before !== now else metres(before, now) > NEAR
    }

    /** The same while nothing is asked of the camera: a phone in a train moves all the time. */
    fun late(p: Position?): Boolean = old(p) && (told == null || p == null || nanoTime() - toldAt > PAUSE_MS * 1000000L)

    /** The camera does not want it that way. */
    fun refused(why: String) {
        next(why)
    }

    /**
     * A photo that was taken there came to the phone. written: where it says so, or null.
     * whole: a small copy can have less than the photo on the card.
     */
    fun judge(p: Position, written: Position?, whole: Boolean) {
        val now = way
        if (now == null || proven) {
            return
        }
        val far = if (written == null) -1 else metres(p, written).roundToInt()
        if (far in 0..WRONG) {
            Log.d("place: written by the camera ($now), $far m from the phone")
            proven = true
        } else if (far >= 0) {
            next("written far from the phone")
        } else if (whole) {
            next("not written by the camera")
        } else {
            Log.d("place: a small copy does not have it")
        }
    }

    private fun next(why: String) {
        val now = way
        at++
        Log.d("place: $why ($now), next: ${way ?: "none"}")
    }

    companion object {
        const val UNKNOWN = "UNKNOWN"
        /** The GPS moves by itself. */
        private const val NEAR = 40
        private const val WRONG = 1000
        private const val PAUSE_MS = 10000L

        /** "N175890XE8260": seconds of an arc. That is what the existing app sends. */
        fun text(p: Position?): String {
            if (p == null) {
                return UNKNOWN
            }
            val y = (p.latitude * 3600).roundToLong()
            val x = (p.longitude * 3600).roundToLong()
            return (if (y < 0) "S" else "N") + abs(y) + "X" + (if (x < 0) "W" else "E") + abs(x)
        }

        /** Good enough for two places that are not far from one another. */
        fun metres(a: Position, b: Position): Double {
            val degree = 111320.0
            return hypot((a.latitude - b.latitude) * degree, (a.longitude - b.longitude) * degree * cos(a.latitude * PI / 180))
        }
    }
}
