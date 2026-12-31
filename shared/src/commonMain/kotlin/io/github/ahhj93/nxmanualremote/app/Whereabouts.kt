package io.github.ahhj93.nxmanualremote.app

import io.github.ahhj93.nxmanualremote.cam.Log
import io.github.ahhj93.nxmanualremote.cam.Places
import io.github.ahhj93.nxmanualremote.cam.Position
import io.github.ahhj93.nxmanualremote.screen.Viewfinder.Fix
import kotlin.concurrent.Volatile
import kotlin.math.roundToInt

/**
 * Where the phone is, while the camera takes photos. Only when the option is on. What it
 * finds goes to the photos and to the camera, and nowhere else: never to the journal. Main
 * thread, except where it is said.
 *
 * path: where the places of the last photos are kept.
 */
class Whereabouts(private val device: Device, path: String) {
    /** The part of the phone that knows. It calls take(). */
    interface Source {
        /** Whether the person lets the app know. Any thread. */
        fun allowed(): Boolean

        fun run(on: Boolean)
    }

    val places = Places(path)
    var source: Source? = null
    /** Told when the position becomes known. */
    var watcher: (() -> Unit)? = null
    /** Told each time it changes, or is not looked for any more. */
    var follower: (() -> Unit)? = null
    private var running = false
    @Volatile
    private var last: Position? = null

    /** Any thread. */
    fun wanted(): Boolean = device.on(Option.PLACE) && source?.allowed() == true

    fun run(yes: Boolean) {
        val on = yes && wanted()
        if (on == running) {
            return
        }
        running = on
        Log.d("gps: " + if (on) "on" else "off")
        source?.run(on)
        if (!on) {
            last = null
            follower?.invoke()
        }
    }

    fun fix(): Fix = if (!running) Fix.OFF else if (known()) Fix.KNOWN else Fix.SEARCHING

    fun known(): Boolean = position() != null

    /** Any thread. null when it is not known. */
    fun position(): Position? = last?.let { if (fresh(it)) it else null }

    private fun fresh(p: Position): Boolean = device.date() - p.time < FRESH_MS

    /** by: what found it. Some are more precise than others: they are preferred for a while. */
    fun take(p: Position, by: String) {
        val old = position()
        if (!running || !fresh(p) || old != null && device.date() - old.time < PRECISE_MS && p.error > 2 * old.error) {
            return
        }
        last = p
        if (old == null) {
            Log.d("gps: known by $by, to ${if (p.error.isNaN()) "?" else p.error.roundToInt().toString()} m")
            places.found(p, device.date())
            watcher?.invoke()
        }
        follower?.invoke()
    }

    /** The camera took this photo now. Any thread. */
    fun taken(file: String) {
        if (wanted()) {
            places.taken(file, device.date(), position())
        }
    }

    /** The photo says when it was taken, by the clock of the camera. Any thread. */
    fun dated(file: String, date: String) {
        if (wanted()) {
            places.dated(file, date)
        }
    }

    /** Where this photo was taken, or null. date: as the photo says it. Any thread. */
    fun of(file: String, date: String): Position? = if (device.on(Option.PLACE)) places.of(file, date) else null

    private companion object {
        /** An older position is not the one of the photo. */
        const val FRESH_MS = 180000L
        const val PRECISE_MS = 30000L
    }
}
