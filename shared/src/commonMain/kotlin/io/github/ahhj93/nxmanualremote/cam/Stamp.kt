package io.github.ahhj93.nxmanualremote.cam

import kotlin.concurrent.Volatile
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * What the camera is told of where the phone is, to write it in the file on its card. It is told
 * when it is asked for its state, as the existing app does. Nothing says which cameras write it:
 * the first photo that comes to the phone tells it.
 *
 * tells: until the camera shows that it is of no use.
 */
internal class Stamp(@Volatile private var tells: Boolean) {
    private var proven = false
    /** null: the camera was told that it is not known. */
    @Volatile
    private var told: Position? = null
    @Volatile
    private var toldAt = 0L

    /** What goes with the next question about the state. */
    fun state(p: Position?): String {
        told = if (tells) p else null
        toldAt = nanoTime()
        return text(told)
    }

    /** The camera has to be told again before a photo that is taken there. */
    fun old(p: Position?): Boolean {
        val before = told
        val now = if (tells) p else null
        return if (before == null || now == null) before !== now else metres(before, now) > NEAR
    }

    /** The same while nothing is asked of the camera: a phone in a train moves all the time. */
    fun late(p: Position?): Boolean = old(p) && (told == null || p == null || nanoTime() - toldAt > PAUSE_MS * 1000000L)

    /** The camera is not told any more. */
    fun stop(why: String) {
        tells = false
        Log.d("place: $why")
    }

    /**
     * A photo that was taken there came to the phone. written: where it says so, or null.
     * whole: a small copy can have less than the photo on the card.
     */
    fun judge(p: Position, written: Position?, whole: Boolean) {
        if (!tells || proven) {
            return
        }
        if (written == null) {
            if (whole) {
                stop("not written by the camera")
            } else {
                Log.d("place: a small copy does not have it")
            }
            return
        }
        val far = metres(p, written).roundToInt()
        if (far > WRONG) {
            stop("written far from the phone")
        } else {
            Log.d("place: written by the camera, $far m from the phone")
            proven = true
        }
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
