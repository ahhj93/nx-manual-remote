package io.github.ahhj93.nxmanualremote.app

import io.github.ahhj93.nxmanualremote.cam.Album
import io.github.ahhj93.nxmanualremote.cam.Copier
import io.github.ahhj93.nxmanualremote.cam.IOException
import io.github.ahhj93.nxmanualremote.cam.Log
import io.github.ahhj93.nxmanualremote.cam.Push
import io.github.ahhj93.nxmanualremote.screen.Card
import io.github.ahhj93.nxmanualremote.screen.Picture
import io.github.ahhj93.nxmanualremote.screen.Words.tr

/**
 * The photos on the card, or those that the camera sends by itself, and their page. This
 * belongs to the connection: it goes on when the page is not shown. Main thread only.
 */
class Transfer internal constructor(private val link: Link, private val device: Device, internal val copier: Copier,
        private val album: Album?, private val push: Push?, val name: String) : Card.Host {
    interface Page {
        /** Something of what card tells changed. */
        fun redraw()

        /** Something to say for a moment. */
        fun say(words: String)
    }

    val card = Card(album, copier, this)
    var page: Page? = null
        set(p) {
            field = p
            if (p != null) {
                val s = link.notice()
                if (s.isNotEmpty()) {
                    p.say(s)
                }
            }
        }
    private var asked = 0L

    init {
        look()
    }

    /** Whether the camera sends them. */
    fun sends(): Boolean = push != null

    fun running(): Boolean = copier.running()

    /** A small image of the card. Not on the main thread. */
    fun small(i: Album.Item): Picture? {
        try {
            return album?.thumbnail(i)?.let { device.picture(it) }
        } catch (e: IOException) {
            Log.d("small image of ${i.name}: ${e.message}")
        } catch (e: RuntimeException) {
            Log.d("small image of ${i.name}: $e")
        }
        return null
    }

    /** Whether to go on with what ends a copy: it has to be asked twice. */
    private fun sure(): Boolean {
        val now = device.now()
        if (running() && now - asked > TWICE_MS) {
            asked = now
            page?.say(tr("Encore une fois pour arrêter la copie", "Once more to stop copying"))
            return false
        }
        return true
    }

    /** The person wants to leave the camera. False when it has to be asked once more. */
    fun end(): Boolean {
        val yes = sure()
        if (yes) {
            link.quit()
        }
        return yes
    }

    /** The camera goes to its viewfinder, as with the button of its own menu. */
    fun finder() {
        if (sure()) {
            link.change()
        }
    }

    fun switches(): Boolean = link.switches()

    internal fun stop() = copier.stop()

    /** Not on the main thread. */
    internal fun change() {
        album?.change()
    }

    internal fun copying() = card.copying()

    /** The connection goes on without it. */
    internal fun over() {
        page = null
    }

    internal fun close(goodbye: Boolean) {
        over()
        copier.stop()
        album?.close(goodbye)
        push?.close(goodbye)
    }

    override fun redraw() {
        page?.redraw()
    }

    override fun look() = device.files { all ->
        val marks = HashSet<String>()
        for (f in all) {
            marks.addAll(Copier.marks(f.name, f.size))
        }
        card.marks(marks)
    }

    override fun leave() = link.quit()

    override fun where(): String = device.where()

    private companion object {
        const val TWICE_MS = 2500
    }
}
