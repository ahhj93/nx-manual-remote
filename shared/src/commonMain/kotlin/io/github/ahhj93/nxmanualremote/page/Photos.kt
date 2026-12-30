package io.github.ahhj93.nxmanualremote.page

import io.github.ahhj93.nxmanualremote.app.Device
import io.github.ahhj93.nxmanualremote.app.Line
import io.github.ahhj93.nxmanualremote.app.Loader
import io.github.ahhj93.nxmanualremote.screen.Cell
import io.github.ahhj93.nxmanualremote.screen.Colors
import io.github.ahhj93.nxmanualremote.screen.Picture

/** Photos in rows of squares, with a title for each day, somewhere on a page. */
internal class Photos<T : Any>(device: Device, private val about: About<T>, private val redraw: () -> Unit) {
    interface About<T> {
        /** "" when nobody knows. */
        fun day(i: T): String

        fun name(i: T): String

        fun movie(i: T): Boolean

        /** Whether it will be copied. */
        fun picked(i: T): Boolean

        /** Whether it already was. */
        fun here(i: T): Boolean

        fun touched(i: T)

        /** A small image of it, about that many pixels wide. Not on the main thread. */
        fun load(i: T, side: Int): Picture?
    }

    /** They come sorted. */
    var all: List<T> = emptyList()
        set(photos) {
            field = photos
            lines = null
        }
    private var lines: List<Line<T>>? = null
    private var columns = 0
    private val images = HashMap<Any, Picture>()
    private var side = 0
    @Suppress("UNCHECKED_CAST")
    private val thumbs = Loader(device, images, { MEMORY / maxOf(1, side * side * 4) }) { about.load(it as T, side) }
    private var seen: Set<Any> = HashSet()

    init {
        thumbs.loaded = { key, _ -> if (key in seen) redraw() }
    }

    fun close() = thumbs.close()

    /** While something more important needs the camera. */
    fun pause(yes: Boolean) = thumbs.pause(yes)

    fun put(b: Builder, d: Float) = b.inside(12) {
        val n = Line.columns(b.width + 24)
        val rows = lines.let { if (it == null || n != columns) Line.all(all, n) { i -> about.day(i) } else it }
        lines = rows
        columns = n
        for (line in rows) {
            if (line.title != null) {
                b.space(16)
                b.words(line.title, 14, Colors.GREY, true, shift = 4)
                b.space(8)
            } else {
                b.squares(line.photos, n) { i, at ->
                    side = at.width.toInt()
                    Item(at, "", { about.touched(i) }) { c, down ->
                        c.save()
                        c.move(at.left, at.top)
                        c.wide(false)
                        Cell.draw(c, at.width, d, thumbs[i], about.movie(i), about.picked(i), about.here(i), down)
                        c.wide(true)
                        c.restore()
                    }.also {
                        it.key = i
                        it.says = { about.name(i) }
                    }
                }
            }
        }
    }

    /** Those that are on the screen now. */
    fun seen(keys: Set<Any>) {
        for (k in seen) {
            if (k !in keys) {
                thumbs.leave(k)
            }
        }
        for (k in keys) {
            if (k !in seen) {
                thumbs.want(k)
            }
        }
        seen = keys
    }

    private companion object {
        /** For the small images. */
        const val MEMORY = 32 * 1024 * 1024
    }
}
