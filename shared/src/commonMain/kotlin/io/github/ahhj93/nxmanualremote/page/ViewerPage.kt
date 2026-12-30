package io.github.ahhj93.nxmanualremote.page

import io.github.ahhj93.nxmanualremote.app.Device
import io.github.ahhj93.nxmanualremote.app.Kept
import io.github.ahhj93.nxmanualremote.app.Pages
import io.github.ahhj93.nxmanualremote.screen.Area
import io.github.ahhj93.nxmanualremote.screen.Colors
import io.github.ahhj93.nxmanualremote.screen.Pen
import io.github.ahhj93.nxmanualremote.screen.Picture
import io.github.ahhj93.nxmanualremote.screen.Trail
import io.github.ahhj93.nxmanualremote.screen.Viewfinder.Touch
import io.github.ahhj93.nxmanualremote.screen.Words.tr
import kotlin.math.abs
import kotlin.math.hypot

/** The photos received, one at a time: Pages, and what can be done with the one on the screen. */
internal class ViewerPage(private val front: Front, all: List<Kept>, first: Kept?, private val device: Device, private val host: Front.Host) : Page, Pages.Host {
    private var frame: Frame? = null
    private val pages = Pages(all.filter { !it.movie }, first, this)
    private var bar: List<Item> = emptyList()
    private val barAt = Area()
    private var stale = true
    private var pressed: Item? = null

    fun photos(all: List<Kept>) {
        stale = true // how many there are
        pages.photos(all.filter { !it.movie })
    }

    override fun size(f: Frame) {
        frame = f
        stale = true
        pages.size(f.width.toInt(), f.height.toInt())
    }

    override fun back(): Boolean = false

    override fun show() {
    }

    override fun hide() {
    }

    override fun close() {
    }

    // ----------------------------------------------------------------------- for Pages

    override fun redraw() = host.redraw()

    override fun turned() {
        stale = true
        if (pages.size() == 0) front.leave() else host.redraw()
    }

    override fun next(block: () -> Unit) = host.next(block)

    override fun now(): Long = host.now()

    override fun load(photo: Kept, then: (Picture?) -> Unit) = device.large(photo, then)

    // ------------------------------------------------------------------------- drawing

    override fun draw(c: Pen) {
        val f = frame ?: return
        c.box(Area(0f, 0f, f.width, f.height), Colors.BLACK, 0f)
        pages.draw(c)
        c.wide(true)
        if (stale) {
            stale = false
            val b = Builder(c, f, 0f) { host.now() }
            b.bar(52, pages.title(), 14, Colors.WHITE, if (host.hasEnd()) Action(tr("Fermer", "Close")) { front.leave() } else null,
                listOf(Action(tr("Partager", "Share")) { pages.photo()?.let { host.share(it) } }, Action(tr("Supprimer", "Delete")) { delete() }))
            bar = b.items
            barAt.set(0f, f.height - f.edges.bottom - b.y, f.width, f.height)
        }
        c.box(barAt, 0xA0000000.toInt(), 0f)
        c.save()
        c.move(0f, barAt.top)
        for (i in bar) {
            i.draw(c, i === pressed)
        }
        c.restore()
        c.wide(false)
    }

    private fun delete() {
        val photo = pages.photo() ?: return
        host.delete(photo) { gone ->
            if (gone) {
                pages.remove(photo)
                front.look()
            }
        }
    }

    override fun spots(): List<Spot> = bar.filter { it.words.isNotEmpty() }.map {
        Spot(it.words, Area(it.at.left, it.at.top + barAt.top, it.at.right, it.at.bottom + barAt.top), null, it.act)
    }

    // ------------------------------------------------------------------------- fingers

    private var x = 0f
    private var y = 0f
    private var span = 0f
    /** Where the first finger came down. */
    private var downX = 0f
    private var downY = 0f
    private var moves = false
    /** There was more than one. */
    private var many = false
    private val across = Trail()
    private val down = Trail()
    /** The last tap, which another one can follow. */
    private var tapAt = -TWICE_MS.toLong()
    private var tapX = 0f
    private var tapY = 0f

    /** One finger pushes the photo, or goes to the next one. Two look closer. */
    override fun touch(what: Touch, at: FloatArray) {
        val d = frame?.d ?: return
        when (what) {
            Touch.DOWN -> {
                pressed = if (barAt.contains(at[0], at[1])) bar.lastOrNull { it.act != null && it.at.contains(at[0], at[1] - barAt.top) } else null
                downX = at[0]
                downY = at[1]
                moves = barAt.contains(downX, downY) // what begins there does not push the photo
                many = false
                hold(at)
                across.begin(now(), at[0])
                down.begin(now(), at[1])
            }
            Touch.MORE, Touch.LESS -> {
                many = true
                pressed = null
                hold(at)
            }
            Touch.MOVE -> move(at, d)
            Touch.UP -> up(at, d)
            Touch.CANCEL -> {
                pressed = null
                pages.letGo(0f)
            }
        }
        redraw()
    }

    /** The middle of the fingers, and how far they are from it. */
    private fun hold(at: FloatArray) {
        val n = at.size / 2
        x = 0f
        y = 0f
        span = 0f
        for (i in 0 until n) {
            x += at[2 * i] / n
            y += at[2 * i + 1] / n
        }
        for (i in 0 until n) {
            span += hypot(at[2 * i] - x, at[2 * i + 1] - y) / n
        }
    }

    private fun move(at: FloatArray, d: Float) {
        if (barAt.contains(downX, downY) && !many) {
            if (hypot(at[0] - downX, at[1] - downY) > SLOP * d) {
                pressed = null
            }
            return
        }
        if (at.size > 2) {
            val fromX = x
            val fromY = y
            val before = span
            hold(at)
            if (before > 0 && span > 0) {
                pages.pinch(span / before, x, y)
            }
            if (pages.closer()) {
                pages.push(x - fromX, y - fromY)
            }
            return
        }
        across.add(now(), at[0])
        down.add(now(), at[1])
        if (moves || hypot(at[0] - x, at[1] - y) > SLOP * d) {
            moves = true
            pages.push(at[0] - x, at[1] - y)
            x = at[0]
            y = at[1]
        }
    }

    private fun up(at: FloatArray, d: Float) {
        val i = pressed
        pressed = null
        if (i != null) {
            host.click()
            i.act?.invoke()
            return
        }
        if (barAt.contains(downX, downY) && !many) {
            return
        }
        if (!moves && !many) {
            val twice = now() - tapAt < TWICE_MS && hypot(at[0] - tapX, at[1] - tapY) < NEAR * d
            tapAt = if (twice) -TWICE_MS.toLong() else now()
            tapX = at[0]
            tapY = at[1]
            if (twice) {
                pages.doubleTap(at[0], at[1])
            }
        }
        across.add(now(), at[0])
        down.add(now(), at[1])
        val v = across.speed()
        pages.letGo(if (moves && !many && abs(v) > abs(down.speed())) v / d else 0f)
    }

    private companion object {
        /** In dp. */
        const val SLOP = 8
        const val NEAR = 40
        const val TWICE_MS = 300
    }
}
