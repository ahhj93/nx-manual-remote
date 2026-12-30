package io.github.ahhj93.nxmanualremote.app

import io.github.ahhj93.nxmanualremote.cam.Copier
import io.github.ahhj93.nxmanualremote.cam.Photo
import io.github.ahhj93.nxmanualremote.screen.Picture

/** What the shared part of the app asks from the phone it runs on. Any thread, except where it is said. */
interface Device {
    fun onMain(block: () -> Unit)

    /** On the main thread, after that long. */
    fun later(ms: Int, block: () -> Unit)

    /** Milliseconds, to measure how long something takes. They also count while the phone sleeps. */
    fun now(): Long

    /** Milliseconds since 1970. */
    fun date(): Long

    // ----------------------------------------- what is kept from one time to the next

    fun on(option: String): Boolean

    fun turn(option: String, on: Boolean)

    /** 0 before there is one. */
    fun number(option: String): Int

    fun number(option: String, value: Int)

    /** null before there is one. */
    fun text(option: String): String?

    fun text(option: String, value: String)

    // ------------------------------------------------------------------------- photos

    /** What was received from the cameras, the newest first. then: on the main thread. */
    fun files(then: (List<Kept>) -> Unit)

    /** A small image of a photo that is on the phone. then: on the main thread, null when it cannot be read. */
    fun thumb(photo: Kept, then: (Picture?) -> Unit)

    /** The same, a square about that many pixels wide, for a page of them. Not on the main thread. */
    fun square(photo: Kept, side: Int): Picture?

    /** The photo, large enough to judge the focus. then: on the main thread, null when it cannot be read. */
    fun large(photo: Kept, then: (Picture?) -> Unit)

    /** For the person, where they are: "dans Photos". */
    fun where(): String

    /** Files are about to come: the person may have to allow it first. */
    fun expects()

    /** "24 décembre 2026", from milliseconds. Main thread, as the next one. */
    fun day(ms: Long): String

    /** From "2026-12-24" and what follows. "" when it is not a date. */
    fun day(date: String): String

    /** Where a file of the camera goes. Not on the main thread. */
    fun create(name: String, type: String): Copier.File

    /** The phone may not fall asleep while files are copied. */
    fun busy(on: Boolean)

    /**
     * Upright, and as large as it is worth on this screen. null when it cannot be read. Not on
     * the main thread. coming: only the small image that a photo carries, which does not say
     * itself how the camera was held.
     */
    fun picture(photo: Photo, coming: Boolean): Picture?

    /** A small image of the card, or null when it cannot be read. Not on the main thread. */
    fun picture(jpeg: ByteArray): Picture?

    /** The same, to be drawn beside the release button. */
    fun small(p: Picture): Picture

    /** Whether the small copy that a camera makes is enough for a photo that is only looked at. */
    fun wantsSmall(): Boolean

    // ---------------------------------------------------------------------- connection

    /** What the person can do when the Wi-Fi keeps losing pieces of the live view. */
    fun advice(): String

    /** There is a camera to say goodbye to, or no longer. Main thread. */
    fun linked(on: Boolean)
}

/** A photo or a movie on the phone. */
open class Kept(
    /** The one the phone gives it. */
    val id: String,
    val name: String,
    /** -1 when it is not known. */
    val size: Long,
    /** Milliseconds: when it arrived. */
    val time: Long,
    val movie: Boolean
) {
    override fun equals(other: Any?): Boolean = other is Kept && other.id == id

    override fun hashCode(): Int = id.hashCode()
}
