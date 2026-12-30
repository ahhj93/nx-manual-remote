package io.github.ahhj93.nxmanualremote.page

import io.github.ahhj93.nxmanualremote.app.Device
import io.github.ahhj93.nxmanualremote.app.Kept
import io.github.ahhj93.nxmanualremote.app.Link
import io.github.ahhj93.nxmanualremote.app.Panel
import io.github.ahhj93.nxmanualremote.screen.Pen
import io.github.ahhj93.nxmanualremote.screen.Viewfinder.Touch

/**
 * Which page is on the screen: it follows the connection. The phone has one screen, on which
 * it draws this, and to which it gives what the fingers do. Main thread only.
 *
 * live: the live view of this phone, under the viewfinder.
 */
class Front(val link: Link, private val device: Device, private val host: Host, private val live: Scene.View) : Link.Watcher {
    /** What the pages ask from the phone, besides Device. */
    interface Host : Panel.Host {
        /** Something has to be drawn again. */
        fun redraw()

        /** Milliseconds, that never go back. */
        fun now(): Long

        fun later(ms: Int, block: () -> Unit)

        /** Before the next image of the screen. */
        fun next(block: () -> Unit)

        /** Another page is there. viewfinder: the live view is under it. black: it wants nothing bright around it. */
        fun turned(viewfinder: Boolean, black: Boolean)

        /** A phone without a back key needs buttons to leave. */
        fun hasEnd(): Boolean

        fun click()

        /** strong: for a long press. */
        fun tick(strong: Boolean)

        fun version(): String

        /** The options of this phone, in their order. */
        fun options(): List<String>

        /** What to do when the live view is choppy, or "". */
        fun advice(): String

        /** Something wrong with where the photos go, or null. */
        fun note(): Note?

        /** Where else than in this app the photos are: " et dans l'app Photos", or "". */
        fun also(): String

        /** Asks the person whether the photos may tell where they were taken, when that is not known yet. */
        fun place(then: (Place) -> Unit)

        fun shareJournal()

        fun share(photo: Kept)

        /** Once the person is sure. then: whether it is gone. */
        fun delete(photo: Kept, then: (Boolean) -> Unit)

        fun play(movie: Kept)
    }

    /** Something to know, and what to do about it. */
    class Note(val words: String, val button: String, val act: () -> Unit)

    /** Whether the phone may know where it is, and what is wrong with that. */
    class Place(val allowed: Boolean, val trouble: Note?)

    private val home = HomePage(this, device, host)
    /** What the connection asks for. */
    private var page: Page = home
    /** Over it: the options, or a photo. */
    private var over: Page? = null
    private var frame: Frame? = null
    private var shown = false
    private var closed = false
    private var photos = link.photos
    private var files: List<Kept> = emptyList()

    init {
        link.watch(this, true)
        look()
        link()
    }

    private fun top(): Page = over ?: page

    /** The viewfinder, when it is what the person sees: for the keys of the phone. */
    fun scene(): Scene? = if (over == null) (page as? FinderPage)?.scene else null

    // ------------------------------------------------------------------- the connection

    override fun link() {
        val ready = link.step == Link.Step.READY
        val camera = link.camera
        val transfer = link.transfer
        val now = page
        if (ready && camera != null) {
            if (now !is FinderPage || now.scene.camera !== camera) {
                if (now is FinderPage) {
                    turn(home) // its live view has to end first
                }
                val scene = Scene(link, camera, device, live, this, host)
                val display = live.begin(scene, camera)
                turn(FinderPage(scene))
                scene.open(display)
            }
        } else if (ready && transfer != null) {
            if ((now as? CardPage)?.transfer !== transfer) {
                turn(CardPage(link, transfer, device, host))
                if (transfer.sends()) {
                    device.expects()
                }
            }
        } else if (now !== home) {
            turn(home)
            look() // some may have been copied
        }
        if (photos != link.photos) {
            photos = link.photos
            look()
        }
        home.change()
    }

    private fun turn(to: Page) {
        val before = page
        page = to
        if (before !== home) {
            before.close()
            if (before is FinderPage) {
                live.end()
            }
        }
        frame?.let { to.size(it) }
        if (shown) {
            to.show()
        } else {
            to.hide() // nobody may ever look at it
        }
        tell()
    }

    private fun tell() {
        val viewfinder = page is FinderPage && over == null
        host.turned(viewfinder, viewfinder || over is ViewerPage)
        host.redraw()
    }

    /** The files on the phone may have changed. */
    fun look() = device.files { all ->
        if (!closed) {
            files = all
            home.photos(all)
            (over as? ViewerPage)?.photos(all)
        }
    }

    // ------------------------------------------------------------------------ the pages

    internal fun options() = cover(OptionsPage(this, device, host))

    fun open(photo: Kept) {
        if (photo.movie) {
            host.play(photo)
            return
        }
        if (files.none { it.id == photo.id }) {
            files = listOf(photo) + files
        }
        cover(ViewerPage(this, files, photo, device, host))
        look() // some may have been copied
    }

    private fun cover(with: Page) {
        over?.close()
        over = with
        frame?.let { with.size(it) }
        tell()
    }

    /** What lies over the page of the connection is not needed any more. */
    internal fun leave() {
        over?.close()
        over = null
        tell()
    }

    // ------------------------------------------------------------------------ the phone

    fun size(f: Frame) {
        frame = f
        home.size(f)
        if (page !== home) {
            page.size(f)
        }
        over?.size(f)
        host.redraw()
    }

    /** The app is on the screen. */
    fun show() {
        if (!shown) {
            shown = true
            page.show()
            over?.show()
        }
        look() // the person may have deleted some
    }

    fun hide() {
        shown = false
        page.hide()
    }

    /** It does not come back. The connection stays. */
    fun close() {
        closed = true
        link.watch(this, false)
        over?.close()
        if (page !== home) {
            page.close()
        }
        if (page is FinderPage) {
            live.end()
        }
        home.close()
    }

    fun draw(c: Pen) = top().draw(c)

    fun touch(what: Touch, at: FloatArray) = top().touch(what, at)

    /** The back key. False when the app itself has to be left. */
    fun back(): Boolean {
        if (over != null) {
            leave()
            return true
        }
        return page.back()
    }

    fun spots(): List<Spot> = top().spots()

    /** For a person who does not see the screen: see Sheet. */
    fun further(on: Boolean): Boolean = (top() as? Sheet)?.further(on) == true
}
