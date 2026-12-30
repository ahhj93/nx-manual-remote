package io.github.ahhj93.nxmanualremote.screen

import kotlin.math.max
import kotlin.math.min

/** The values of a tile, over the bottom of the screen. close: it is not needed any more. */
internal class Strip(private val stage: Stage, val tile: Tile, private val close: () -> Unit) {
    private val values: List<String> = if (tile.id == null) listOf("0", "1", "2", "3") else stage.state.values(tile.id)
    private val choices = values.map { if (tile.id == null) Choice.peaking(it.toInt()) else Choice.of(tile.id, it) }
    val r = Area()
    private val cell = Area()
    private var cols = 1
    private var cw = 0f
    private var ch = 0f
    private var down = -1

    init {
        place()
    }

    private fun value(): String = if (tile.id == null) stage.host.peaking().toString() else stage.cam.value(tile.id)

    private fun choose(v: String) {
        if (tile.id == null) {
            stage.host.peaking(v.toInt())
        } else if (v != value()) {
            stage.cam.set(tile.id, v)
        }
    }

    fun place() {
        val u = stage.u
        val left = if (stage.land) stage.columns else 4 * u
        val right = if (stage.land) stage.img.right - stage.columns else stage.w - 4 * u
        val n = max(1, choices.size)
        val fit = max(1, ((right - left - 8 * u) / (54 * u)).toInt())
        val rows = (n + fit - 1) / fit
        cols = (n + rows - 1) / rows
        cw = min(78 * u, (right - left - 8 * u) / cols)
        ch = 48 * u
        val bottom = stage.h - 4 * u
        r.set(left, bottom - 34 * u - rows * ch, right, bottom)
    }

    private fun cell(i: Int) {
        val u = stage.u
        val x = r.centerX - cols * cw / 2f + i % cols * cw
        val y = r.top + 30 * u + i / cols * ch
        cell.set(x + 2 * u, y + 2 * u, x + cw - 2 * u, y + ch - 2 * u)
    }

    private fun at(x: Float, y: Float): Int {
        for (i in choices.indices) {
            cell(i)
            cell.inset(-2 * stage.u)
            if (cell.contains(x, y)) {
                return i
            }
        }
        return -1
    }

    /** Its values, for a person who does not see them. */
    fun spots(): List<Pair<String, Area>> = choices.indices.map { i ->
        cell(i)
        Pair(choices[i].name, Area(cell.left, cell.top, cell.right, cell.bottom))
    }

    fun draw(c: Pen) {
        val u = stage.u
        c.box(r, if (stage.land) 0xEE121214.toInt() else 0xFF121214.toInt(), 5 * u)
        c.frame(r, Colors.EDGE, 1.1f * u, 5 * u)
        val chosen = values.indexOf(value())
        val y = r.top + 16 * u
        val size = c.fit(tile.label, 14 * u, false, r.width * 0.4f)
        c.text(tile.label, r.left + 12 * u, y + c.drop(size, false), size, false, Colors.GREY, true)
        val x = r.left + 22 * u + c.measure(tile.label, size, false)
        if (chosen >= 0) {
            val name = choices[chosen].name
            val s = c.fit(name, 15 * u, true, r.right - 44 * u - x)
            c.text(name, x, y + c.drop(s, true), s, true, Colors.WHITE, true)
        }
        c.cross(r.right - 18 * u, y, u, Colors.GREY)
        for (i in choices.indices) {
            cell(i)
            val on = i == chosen
            c.box(cell, if (on || i == down) Colors.PRESSED else 0xFF26262A.toInt(), 4 * u)
            if (on) {
                c.frame(cell, Colors.ORANGE, 2.2f * u, 4 * u)
            }
            c.choice(choices[i], cell.centerX, cell.centerY, cell.width, u, Colors.WHITE)
        }
    }

    fun down(x: Float, y: Float) {
        down = at(x, y)
        if (x > r.right - 44 * stage.u && y < r.top + 32 * stage.u) {
            close()
        }
        stage.redraw()
    }

    /** done: false when the system took the finger away. */
    fun up(x: Float, y: Float, done: Boolean) {
        val i = down
        down = -1
        if (done && i >= 0 && i == at(x, y) && tile.usable()) {
            stage.host.click()
            choose(values[i])
            close()
        }
        stage.redraw()
    }
}
