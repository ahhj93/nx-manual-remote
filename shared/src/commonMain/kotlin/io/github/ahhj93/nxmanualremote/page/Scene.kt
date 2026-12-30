package io.github.ahhj93.nxmanualremote.page

import io.github.ahhj93.nxmanualremote.app.Device
import io.github.ahhj93.nxmanualremote.app.Link
import io.github.ahhj93.nxmanualremote.app.Option
import io.github.ahhj93.nxmanualremote.app.Stream
import io.github.ahhj93.nxmanualremote.cam.Camera
import io.github.ahhj93.nxmanualremote.cam.Setting
import io.github.ahhj93.nxmanualremote.cam.nanoTime
import io.github.ahhj93.nxmanualremote.screen.Area
import io.github.ahhj93.nxmanualremote.screen.Viewfinder
import io.github.ahhj93.nxmanualremote.screen.Words.tr

/**
 * The viewfinder of a connection: what its screen asks for, the live view under it, and the
 * camera. Main thread only.
 */
class Scene(private val link: Link, val camera: Camera, private val device: Device, private val view: View, private val front: Front, private val host: Front.Host) :
        Link.Screen, Viewfinder.Host, Stream.Listener {
    /** The live view of this phone. */
    interface View {
        /** For this viewfinder, until end(). Where the images of its stream go. */
        fun begin(scene: Scene, camera: Camera): Stream.Display

        fun end()

        /** As in Viewfinder.Host, but from the corner of the screen. */
        fun place(stream: Area, photo: Area, zoom: Float, degrees: Int)

        /** Shows this much of what is in focus over the live view. 0: nothing. */
        fun peaking(level: Int)

        /** The live view stopped: nothing may stay over it. */
        fun stopped()

        /** The same. */
        fun look(x: Float, y: Float, then: (Boolean) -> Unit)
    }

    val stream = Stream(camera, this)
    val finder = Viewfinder(camera, this)
    private val size = intArrayOf(640, 480)
    /** What the system hides on each side of the screen. */
    val edges = Area()
    private var closed = false
    private var started = false
    private var last: Viewfinder.Review? = null
    private var ticks = 0
    private var backAt = -LEAVE_MS.toLong()
    private var advised = false
    /** The phone knows where it is. */
    private val found = { redraw() }

    fun size(f: Frame) {
        edges.set(f.edges)
        finder.size((f.width - edges.left - edges.right).toInt(), (f.height - edges.top - edges.bottom).toInt(), f.d)
    }

    /** The live view begins. */
    fun open(display: Stream.Display) {
        finder.refresh()
        view.peaking(peaking())
        stream.start(display)
        // the last photo of the phone, before there is a new one
        device.files { all ->
            val photo = all.firstOrNull { !it.movie }
            if (photo != null && !closed) {
                device.thumb(photo) { p ->
                    if (p != null && last == null && !closed) {
                        finder.last(p)
                    }
                }
            }
        }
        val notice = link.notice()
        if (notice.isNotEmpty()) {
            finder.say(notice)
        }
    }

    /** It is on the screen. */
    fun show() {
        link.show(this)
        link.whereabouts.watcher = found
        finder.refresh()
        listen(++ticks)
    }

    fun hide() {
        ticks++
        if (link.whereabouts.watcher === found) {
            link.whereabouts.watcher = null
        }
        link.hide(this)
    }

    /** The camera only speaks to the phone for some minutes after it was asked to. */
    private fun listen(now: Int): Unit = device.later(TICK_MS) {
        if (now == ticks) {
            camera.keepListening()
            listen(now)
        }
    }

    fun close() {
        if (closed) {
            return
        }
        closed = true
        hide()
        finder.close()
        stream.close()
        view.peaking(0)
    }

    /** The back key. The camera is left once it was asked twice. */
    fun back() {
        if (finder.back()) {
            return
        }
        val now = device.now()
        if (now - backAt > LEAVE_MS) {
            backAt = now
            finder.say(tr("Encore une fois pour quitter le viseur", "Once more to leave the viewfinder"))
        } else {
            end()
        }
    }

    // ------------------------------------------------------------------- the live view

    override fun live(on: Boolean) = device.onMain {
        if (!closed) {
            if (size[0] != stream.width() || size[1] != stream.height()) {
                size[0] = stream.width()
                size[1] = stream.height()
                finder.resized()
            }
            if (!on) {
                view.stopped()
            }
            if (on && !started) {
                started = true
                camera.settle()
                link.live()
                largeStream()
            }
            finder.refresh()
        }
    }

    override fun stuck() = device.onMain {
        if (!closed && link.camera === camera && link.step == Link.Step.READY) {
            if (link.restart()) {
                stream.close()
            } else {
                finder.say(Link.noImage())
            }
        }
    }

    /** Said once, as the person may not want to. */
    override fun weak() = device.onMain {
        if (!closed && !advised) {
            advised = true
            finder.say(device.advice(), ADVICE_MS)
        }
    }

    /** The camera can start with the small stream: the large one is better, unless the small one was chosen. */
    private fun largeStream() {
        val wanted = device.text(Option.STREAM) ?: "high"
        if (wanted in camera.state().values(Setting.STREAM) && camera.value(Setting.STREAM) != wanted) {
            camera.set(Setting.STREAM, wanted)
        }
    }

    // ---------------------------------------------------------------------- the camera

    override fun changed() = finder.refresh()

    override fun reopen() = stream.reopen()

    override fun liveView(allowed: Boolean) = stream.allow(allowed)

    override fun photo(review: Viewfinder.Review) {
        finder.photo(review)
        val p = review.picture
        if (p != null) {
            last = review
            finder.last(device.small(p))
        }
    }

    override fun coming(review: Viewfinder.Review) = finder.coming(review)

    override fun failed(problem: Camera.Problem) = finder.failed(problem)

    // ------------------------------------------------------------- for the viewfinder

    override fun now(): Long = nanoTime() / 1000000

    override fun redraw() = host.redraw()

    override fun later(ms: Int, block: () -> Unit) = device.later(ms, block)

    override fun place(stream: Area, photo: Area, zoom: Float, degrees: Int) = view.place(shifted(stream), shifted(photo), zoom, degrees)

    private fun shifted(a: Area) = Area(a.left + edges.left, a.top + edges.top, a.right + edges.left, a.bottom + edges.top)

    override fun streamSize(): IntArray = size

    override fun live(): Boolean = stream.on()

    override fun stats(): String = stream.stats()

    override fun openPhotos() = device.files { all ->
        val photo = all.firstOrNull { !it.movie }
        val r = last
        if (closed) {
            // too late
        } else if (photo != null) {
            front.open(photo)
        } else if (r != null) {
            finder.show(r)
        } else {
            finder.say(tr("Aucune photo gardée sur le téléphone (tuile Stockage)", "No photo kept on the phone (Storage tile)"))
        }
    }

    override fun hasCard(): Boolean = link.switches()

    /** The photos on the card: the camera has to leave its viewfinder. */
    override fun openCard() {
        stream.close()
        link.change()
    }

    override fun hasEnd(): Boolean = host.hasEnd()

    override fun end() {
        stream.close()
        link.quit()
    }

    override fun peaks(): Boolean = true

    override fun peaking(): Int = device.number(Option.PEAKING)

    override fun peaking(level: Int) {
        device.number(Option.PEAKING, level)
        view.peaking(level)
    }

    /** This phone cannot do it after all. */
    fun noPeaks() {
        if (!closed) {
            peaking(0)
            finder.say(tr("Le peaking ne marche pas sur ce téléphone", "Focus peaking does not work on this phone"))
        }
    }

    override fun look(x: Float, y: Float, then: (Boolean) -> Unit) = view.look(x + edges.left, y + edges.top, then)

    override fun fix(): Viewfinder.Fix = link.whereabouts.fix()

    override fun on(option: String): Boolean = device.on(option)

    override fun turn(option: String, on: Boolean) = device.turn(option, on)

    override fun keeps(): Boolean = Link.keeps(camera)

    override fun click() = host.click()

    override fun tick(strong: Boolean) = host.tick(strong)

    private companion object {
        const val TICK_MS = 10000
        const val LEAVE_MS = 2500
        const val ADVICE_MS = 8000
    }
}
