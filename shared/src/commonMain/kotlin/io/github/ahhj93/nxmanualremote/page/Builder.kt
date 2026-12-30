package io.github.ahhj93.nxmanualremote.page

import io.github.ahhj93.nxmanualremote.screen.Area
import io.github.ahhj93.nxmanualremote.screen.Colors
import io.github.ahhj93.nxmanualremote.screen.Glyph
import io.github.ahhj93.nxmanualremote.screen.Pen
import io.github.ahhj93.nxmanualremote.screen.Trace
import io.github.ahhj93.nxmanualremote.screen.centred
import io.github.ahhj93.nxmanualremote.screen.fit
import io.github.ahhj93.nxmanualremote.screen.short
import io.github.ahhj93.nxmanualremote.screen.wrap
import kotlin.math.max
import kotlin.math.min

/** Something on a page. act: null when it is only looked at. draw: with whether a finger is on it. */
internal class Item(val at: Area, private val name: String, val act: (() -> Unit)?, val draw: (Pen, Boolean) -> Unit) {
    /** What it says. "" when it only decorates. */
    val words: String get() = says?.invoke() ?: name
    /** When that changes. */
    var says: (() -> String)? = null
    /** For a switch. */
    var on: Boolean? = null
    /** For a photo: what its small image is asked with. */
    var key: Any? = null
    /** It is drawn again and again. */
    var moves = false
}

/** A word to touch in a bar. glyph: a drawing before it, which makes a button of it. */
internal class Action(val words: String, val glyph: Int = Glyph.NONE, val act: () -> Unit)

/** Puts the parts of a page below one another. Sizes are in dp, those of letters too. */
internal class Builder(private val pen: Pen, private val f: Frame, top: Float, private val now: () -> Long) {
    val items = ArrayList<Item>()
    private val d = f.d
    private var left = f.edges.left
    private var right = f.width - f.edges.right
    /** Where the next part goes. */
    var y = top
        private set

    /** Between the sides of the screen. */
    val width: Float get() = (right - left) / d

    fun space(dp: Int) {
        y += dp * d
    }

    /** With this much beside it on each side. */
    fun inside(dp: Int, block: () -> Unit) {
        left += dp * d
        right -= dp * d
        block()
        left -= dp * d
        right += dp * d
    }

    /** On a background of its own. */
    fun panel(pad: Int, block: () -> Unit) {
        val at = Area(left, y, right, y)
        items.add(Item(at, "", null) { c, _ -> c.box(at, Colors.TILE, 10 * d) })
        space(pad)
        inside(pad, block)
        space(pad)
        at.bottom = y
    }

    private fun size(dp: Int): Float = dp * d * f.letters

    /** In a bar there is no room for much larger ones. */
    private fun small(dp: Int): Float = dp * d * min(f.letters, 1.3f)

    // --------------------------------------------------------------------------- words

    /** heard: also by a person who does not see the page, unless what they are on already says it. */
    fun words(s: String, size: Int, color: Int, bold: Boolean = false, centred: Boolean = false, shift: Int = 0, heard: Boolean = true) {
        val px = size(size)
        val from = left + shift * d
        val lines = pen.wrap(s, px, bold, right - from)
        val step = px * LINE
        val at = Area(from, y, right, y + step * lines.size)
        items.add(Item(at, if (heard) s else "", null) { c, _ ->
            for ((i, line) in lines.withIndex()) {
                val base = at.top + step * (i + 0.5f) + c.drop(px, bold)
                c.text(line, if (centred) at.centerX else at.left, base, px, bold, color, !centred)
            }
        })
        y = at.bottom
    }

    /** The title of what is going on: with a wheel that turns. */
    fun busy(s: String, size: Int) {
        val top = y
        words(s, size, Colors.WHITE, true, shift = 34)
        val r = 9 * d
        val x = left + 11 * d
        val cy = top + size(size) * LINE / 2
        items.add(Item(Area(left, top, left + 22 * d, y), "", null) { c, _ ->
            c.trace(Trace().arc(x - r, cy - r, x + r, cy + r, now() % TURN_MS * 360f / TURN_MS, 270f), Colors.ORANGE, 2.5f * d, true)
        }.also { it.moves = true })
    }

    // ------------------------------------------------------------------------- buttons

    /** main: the one that is expected to be used. */
    fun button(s: String, main: Boolean, act: () -> Unit) {
        val px = size(16)
        val at = Area(left, y, right, y + max(48 * d, px * 2))
        items.add(Item(at, s, act) { c, down ->
            c.box(at, if (main) (if (down) Colors.BRIGHT else Colors.ORANGE) else if (down) Colors.LINE else Colors.PRESSED, 8 * d)
            c.centred(s, at.centerX, at.centerY, c.fit(s, px, true, at.width - 16 * d), true, if (main) Colors.BLACK else Colors.ORANGE)
        })
        y = at.bottom
    }

    /** more: what there is to know about it, may be "". */
    fun switch(s: String, more: String, on: Boolean, act: () -> Unit) {
        val top = y
        val i = items.size
        val at = Area(left, top, right, top)
        items.add(Item(at, if (more.isEmpty()) s else "$s. $more", act) { c, down -> if (down) c.box(at, Colors.LINE, 10 * d) }.also { it.on = on })
        space(12)
        inside(16) {
            right -= 66 * d
            words(s, 16, Colors.WHITE, heard = false)
            if (more.isNotEmpty()) {
                space(2)
                words(more, 13, Colors.GREY, heard = false)
            }
            right += 66 * d
        }
        space(12)
        if (y - top < 56 * d) {
            val down = (56 * d - (y - top)) / 2
            for (n in i + 1 until items.size) {
                items[n].at.top += down
                items[n].at.bottom += down
            }
            y = top + 56 * d
        }
        at.bottom = y
        val cy = at.centerY
        val knob = Area(right - 66 * d, cy - 15 * d, right - 16 * d, cy + 15 * d)
        items.add(Item(knob, "", null) { c, _ ->
            c.box(knob, if (on) Colors.ORANGE else Colors.LINE, 15 * d)
            c.disc(if (on) knob.right - 15 * d else knob.left + 15 * d, cy, 12 * d, if (on) Colors.BLACK else Colors.WHITE)
        })
    }

    // ---------------------------------------------------------------------------- bars

    /**
     * What leaves the page, its title, then what else can be done, beside one another. big: the
     * title is that of a page, on one line. Other words can have more, or go above when there is
     * no room for them. narrow: with the letters of the viewfinder.
     */
    fun bar(height: Int, title: String, size: Int, color: Int, leave: Action?, actions: List<Action>, big: Boolean = false, narrow: Boolean = false) {
        val top = y
        val all = if (leave == null) actions else actions + leave
        val letters = small(15).let { it * min(1f, (right - left - 8 * d - padding(all)) / max(1f, long(all, it))) }
        val from = left + if (leave == null) 16 * d else 12 * d + long(listOf(leave), letters) + padding(listOf(leave))
        var to = right - 4 * d - long(actions, letters) - padding(actions)
        val px = small(size)
        val step = px * LINE
        val room = to - from - 4 * d
        if (!big && room < NARROW * d) {
            space(10)
            inside(16) { words(title, size, color) }
            bar(height, "", size, color, leave, actions, true)
            return
        }
        pen.wide(!narrow)
        val lines = if (big) listOf(pen.short(title, px, true, room)) else pen.wrap(title, px, false, room).map { pen.short(it, px, false, room) }
        pen.wide(true)
        y += max(height * d, step * lines.size + 12 * d)
        val at = Area(from, top, to - 4 * d, y)
        items.add(Item(at, title, null) { c, _ ->
            c.wide(!narrow)
            for ((i, line) in lines.withIndex()) {
                c.text(line, at.left, at.centerY + step * (i - (lines.size - 1) / 2f) + c.drop(px, big), px, big, color, true)
            }
            c.wide(true)
        })
        if (leave != null) {
            action(leave, left + 4 * d, top, letters)
        }
        for (a in actions) {
            to = action(a, to, top, letters)
        }
    }

    /** Their words. */
    private fun long(all: List<Action>, px: Float): Float {
        var sum = 0f
        for (a in all) {
            sum += pen.measure(a.words, px, true)
        }
        return sum
    }

    /** And what is around them. */
    private fun padding(all: List<Action>): Float {
        var sum = 0f
        for (a in all) {
            sum += (if (a.glyph == Glyph.NONE) 24 else 62) * d
        }
        return sum
    }

    /** Where it ends. */
    private fun action(a: Action, x: Float, top: Float, px: Float): Float {
        val at = Area(x, top, x + long(listOf(a), px) + padding(listOf(a)), y)
        val cy = at.centerY
        items.add(Item(at, a.words, a.act) { c, down ->
            if (a.glyph == Glyph.NONE) {
                c.centred(a.words, at.centerX, cy, px, true, if (down) Colors.WHITE else Colors.ORANGE)
            } else {
                val r = Area(at.left + 4 * d, cy - 18 * d, at.right - 8 * d, cy + 18 * d)
                c.box(r, if (down) Colors.LINE else Colors.PRESSED, 8 * d)
                Glyph.draw(c, a.glyph, "", r.left + 20 * d, cy, 19 * d, Colors.ORANGE)
                c.text(a.words, r.left + 38 * d, cy + c.drop(px, true), px, true, Colors.ORANGE, true)
            }
        })
        return at.right
    }

    /** part: from 0 to 1. */
    fun progress(part: Float) {
        val at = Area(left, y, right, y + 4 * d)
        items.add(Item(at, "", null) { c, _ ->
            c.box(at, Colors.LINE, 0f)
            c.box(Area(at.left, at.top, at.left + at.width * part, at.bottom), Colors.ORANGE, 0f)
        })
        y = at.bottom
    }

    // -------------------------------------------------------------------------- photos

    /** Photos beside one another, as many in each line. cell: what is there, from a place and its side. */
    fun <T> squares(photos: List<T>, columns: Int, cell: (T, Area) -> Item) {
        val gap = 4 * d
        val side = (right - left - gap * (columns - 1)) / columns
        for ((i, p) in photos.withIndex()) {
            val x = left + i * (side + gap)
            items.add(cell(p, Area(x, y, x + side, y + side)))
        }
        y += side + gap
    }

    private companion object {
        /** Height of a line, for letters of 1. */
        const val LINE = 1.28f
        /** For words beside buttons, in dp. */
        const val NARROW = 90
        const val TURN_MS = 1100
    }
}
