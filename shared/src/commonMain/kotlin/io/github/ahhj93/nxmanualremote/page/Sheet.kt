package io.github.ahhj93.nxmanualremote.page

import io.github.ahhj93.nxmanualremote.screen.Area
import io.github.ahhj93.nxmanualremote.screen.Colors
import io.github.ahhj93.nxmanualremote.screen.Pen
import io.github.ahhj93.nxmanualremote.screen.Trail
import io.github.ahhj93.nxmanualremote.screen.Viewfinder.Touch
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot

/** A page that can be longer than the screen: its middle moves with the finger, between a top and a bottom that stay. */
internal abstract class Sheet(protected val host: Front.Host) : Page {
    /** Parts of the page that lie together. Their places are counted from its own top. */
    private class Band {
        var items: List<Item> = emptyList()
        /** On the screen. */
        val at = Area()
        var length = 0f
    }

    private val top = Band()
    private val middle = Band()
    private val bottom = Band()
    private var frame: Frame? = null
    private var stale = true
    private var ends = true
    private var closed = false

    protected abstract fun top(b: Builder)

    protected abstract fun middle(b: Builder)

    /** Nothing when it is left empty. */
    protected open fun bottom(b: Builder) {
    }

    /** The photos that are on the screen, by their keys. */
    protected open fun seen(keys: Set<Any>) {
    }

    /** Something is not the same any more. */
    fun change() {
        stale = true
        changeEnds()
    }

    /** Only at the top or at the bottom, or in how something in the middle is drawn. */
    fun changeEnds() {
        ends = true
        if (!closed) {
            host.redraw()
        }
    }

    override fun size(f: Frame) {
        frame = f
        change()
    }

    override fun back(): Boolean = false

    override fun show() {
    }

    override fun hide() {
    }

    override fun close() {
        closed = true
        speed = 0f
    }

    // ------------------------------------------------------------------- where it all is

    private fun build(c: Pen, f: Frame, band: Band, before: Float, after: Float, what: (Builder) -> Unit) {
        val b = Builder(c, f, before) { host.now() }
        what(b)
        band.items = b.items
        band.length = if (b.items.isEmpty()) 0f else b.y + after
    }

    private fun arrange(c: Pen, f: Frame) {
        if (ends || stale) {
            build(c, f, top, f.edges.top, 0f) { top(it) }
            build(c, f, bottom, 0f, f.edges.bottom) { bottom(it) }
            ends = false
        }
        if (stale) {
            build(c, f, middle, 0f, 0f) { middle(it) }
            stale = false
        }
        top.at.set(0f, 0f, f.width, top.length)
        bottom.at.set(0f, f.height - bottom.length, f.width, f.height)
        under = if (bottom.length == 0f) f.edges.bottom else 0f
        middle.at.set(0f, top.at.bottom, f.width, bottom.at.top)
        scroll = scroll.coerceIn(0f, most())
    }

    /** What the system hides of the middle. */
    private var under = 0f

    /** How far the middle can move. */
    private fun most(): Float = maxOf(0f, middle.length + under - middle.at.height)

    // ------------------------------------------------------------------------- drawing

    private var keys: Set<Any> = HashSet()

    override fun draw(c: Pen) {
        val f = frame ?: return
        c.wide(true)
        arrange(c, f)
        c.box(Area(0f, 0f, f.width, f.height), Colors.PAGE, 0f)
        c.save()
        c.clip(middle.at)
        c.move(0f, middle.at.top - scroll)
        val now = HashSet<Any>()
        var moves = false
        for (i in middle.items) {
            if (i.at.bottom > scroll && i.at.top < scroll + middle.at.height) {
                i.draw(c, i === pressed)
                i.key?.let { now.add(it) }
                moves = moves || i.moves
            }
        }
        c.restore()
        drawPlace(c, f)
        draw(c, top, Colors.PAGE)
        draw(c, bottom, Colors.TILE)
        c.wide(false)
        if (now != keys) {
            keys = now
            seen(now)
        }
        if (moves && !turning) {
            turning = true
            host.later(FRAME_MS) {
                turning = false
                if (!closed) {
                    host.redraw()
                }
            }
        }
    }

    /** The next drawing of what moves is already asked for. */
    private var turning = false

    private fun draw(c: Pen, band: Band, color: Int) {
        if (band.length == 0f) {
            return
        }
        c.box(band.at, color, 0f)
        c.save()
        c.move(0f, band.at.top)
        for (i in band.items) {
            i.draw(c, i === pressed)
        }
        c.restore()
    }

    /** Which part of the page is seen, while it moves. */
    private fun drawPlace(c: Pen, f: Frame) {
        val most = most()
        if (most > 0 && (dragged || speed != 0f)) {
            val room = middle.at.height
            val long = maxOf(24 * f.d, room * room / middle.length)
            val y = middle.at.top + (room - long) * scroll / most
            c.box(Area(f.width - 5 * f.d, y, f.width - 2 * f.d, y + long), Colors.DIM, 1.5f * f.d)
        }
    }

    // ------------------------------------------------------------------------- fingers

    private var scroll = 0f
    /** Pixels per second, once the finger let go. */
    private var speed = 0f
    private var pressed: Item? = null
    private var downX = 0f
    private var downY = 0f
    private var lastY = 0f
    private var dragged = false
    /** It went away from where it began: nothing is touched. */
    private var moved = false
    private val trail = Trail()

    private fun shift(band: Band): Float = band.at.top - if (band === middle) scroll else 0f

    /** What is there, from the top to the bottom. */
    private fun at(x: Float, y: Float): Item? {
        for (band in arrayOf(bottom, top, middle)) {
            if (band.at.contains(x, y)) {
                val at = y - shift(band)
                return band.items.lastOrNull { it.act != null && it.at.contains(x, at) }
            }
        }
        return null
    }

    override fun touch(what: Touch, at: FloatArray) {
        val x = at[0]
        val y = at[1]
        val d = frame?.d ?: return
        when (what) {
            Touch.DOWN -> {
                // a finger that stops the page touches nothing
                moved = speed != 0f
                speed = 0f
                pressed = if (moved) null else at(x, y)
                downX = x
                downY = y
                lastY = y
                dragged = false
                trail.begin(host.now(), y)
            }
            Touch.MOVE -> {
                trail.add(host.now(), y)
                if (!dragged && hypot(x - downX, y - downY) > SLOP * d) {
                    moved = true
                    pressed = null
                    if (abs(y - downY) > abs(x - downX) && middle.at.contains(downX, downY)) {
                        dragged = true
                        lastY = y
                    }
                }
                if (dragged) {
                    scroll = (scroll + lastY - y).coerceIn(0f, most())
                    lastY = y
                }
            }
            Touch.UP -> {
                trail.add(host.now(), y)
                val i = pressed
                pressed = null
                if (dragged) {
                    dragged = false
                    slide(-trail.speed(), d)
                } else if (i != null && !moved) {
                    host.click()
                    i.act?.invoke()
                }
            }
            Touch.CANCEL -> {
                pressed = null
                dragged = false
            }
            Touch.MORE, Touch.LESS -> {
                // the first finger may be another one now
                moved = true
                pressed = null
                lastY = y
            }
        }
        host.redraw()
    }

    /** The page goes on by itself, slower and slower. */
    private fun slide(first: Float, d: Float) {
        speed = if (abs(first) > SLOW * d) first else 0f
        val mine = ++slides
        var before = host.now()
        fun step() {
            if (mine != slides || speed == 0f) {
                return
            }
            val now = host.now()
            val s = (now - before) / 1000f
            before = now
            val next = scroll + speed * s
            scroll = next.coerceIn(0f, most())
            speed *= exp(-s * FRICTION)
            if (scroll != next || abs(speed) < SLOW * d) {
                speed = 0f
            }
            host.redraw()
            if (speed != 0f) {
                host.next { step() }
            }
        }
        if (speed != 0f) {
            host.next { step() }
        }
    }

    private var slides = 0

    override fun spots(): List<Spot> {
        val all = ArrayList<Spot>()
        for (band in arrayOf(top, middle, bottom)) {
            val by = shift(band)
            for (i in band.items) {
                val at = Area(i.at.left, maxOf(i.at.top + by, band.at.top), i.at.right, minOf(i.at.bottom + by, band.at.bottom))
                if (i.words.isNotEmpty() && !at.empty) {
                    all.add(Spot(i.words, at, i.on, i.act))
                }
            }
        }
        return all
    }

    /** For a person who does not see the screen: a screen further, or back. False at the end. */
    fun further(on: Boolean): Boolean {
        val to = (scroll + middle.at.height * if (on) 0.9f else -0.9f).coerceIn(0f, most())
        val more = to != scroll
        scroll = to
        host.redraw()
        return more
    }

    private companion object {
        /** How far a finger goes, in dp, before it is no longer a touch. */
        const val SLOP = 8
        /** In dp per second. */
        const val SLOW = 40
        const val FRICTION = 2.4f
        const val FRAME_MS = 40
    }
}
