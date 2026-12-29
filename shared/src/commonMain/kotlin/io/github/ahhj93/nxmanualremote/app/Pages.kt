package io.github.ahhj93.nxmanualremote.app

import io.github.ahhj93.nxmanualremote.screen.Area
import io.github.ahhj93.nxmanualremote.screen.Pen
import io.github.ahhj93.nxmanualremote.screen.Picture
import io.github.ahhj93.nxmanualremote.screen.Words.tr
import kotlin.math.abs

/**
 * The photos received, one at a time. A finger goes to the next one, two fingers or a double
 * tap look closer. The phone tells what the fingers do, and loads the photos. Main thread only.
 */
class Pages(photos: List<Kept>, first: Kept?, private val host: Host) {
    interface Host {
        fun redraw()

        /** The page is another one. */
        fun turned()

        /** Before the next image of the screen. */
        fun next(block: () -> Unit)

        /** Milliseconds, to measure how long something takes. */
        fun now(): Long

        /** then: on the main thread, null when it cannot be read. */
        fun load(photo: Kept, then: (Picture?) -> Unit)
    }

    private val all = ArrayList(photos)
    var index = maxOf(0, all.indexOf(first))
        private set
    private val loaded = HashMap<Kept, Picture>()
    private val asked = HashSet<Kept>()
    private var w = 0f
    private var h = 0f
    /** Enlargement, then the place of the photo from the middle of the screen. */
    private var zoom = 1f
    private var dx = 0f
    private var dy = 0f
    /** How far the finger pushed the page. */
    private var slide = 0f
    private var moving = false

    fun size(): Int = all.size

    /** The one on the screen, or null when there are none. */
    fun photo(): Kept? = if (index < all.size) all[index] else null

    /** "2/14   SAM_0420.JPG" */
    fun title(): String = photo()?.let { "${index + 1}/${all.size}   ${it.name}" } ?: ""

    /** Of the screen, in pixels. */
    fun size(width: Int, height: Int) {
        w = width.toFloat()
        h = height.toFloat()
        show()
    }

    /** What is on the phone now. */
    fun photos(now: List<Kept>) {
        val was = photo()
        all.clear()
        all.addAll(now)
        val at = all.indexOf(was)
        index = if (at >= 0) at else minOf(index, maxOf(0, all.size - 1))
        if (at < 0) {
            show()
            host.turned()
        } else {
            host.redraw()
        }
    }

    /** It is no longer on the phone. */
    fun remove(photo: Kept) = photos(all.filter { it != photo })

    // ------------------------------------------------------------------------- fingers

    /** Whether the photo is enlarged. */
    fun closer(): Boolean = zoom > CLOSER

    /** One finger, or the middle of two, moved by that much. */
    fun push(x: Float, y: Float) {
        if (moving) {
            return
        }
        if (closer()) {
            dx += x
            dy += y
            limit()
        } else {
            // at both ends it goes more slowly: there is nothing behind
            slide += if (index == 0 && slide + x > 0 || index == all.size - 1 && slide + x < 0) x / 3 else x
        }
        host.redraw()
    }

    /** Two fingers around this place. */
    fun pinch(by: Float, x: Float, y: Float) {
        if (!moving && slide == 0f) {
            scale(by, x, y)
        }
    }

    fun doubleTap(x: Float, y: Float) {
        if (!moving) {
            scale(if (closer()) 1 / zoom else 3f, x, y)
        }
    }

    /** No finger is left. vx: how fast the last one went, in dp per second, 0 when it did not. */
    fun letGo(vx: Float) {
        if (moving || closer()) {
            return
        }
        val by = if (abs(vx) > FAST) (if (vx > 0) -1 else 1) else if (slide > w / 3) -1 else if (slide < -w / 3) 1 else 0
        if (slide != 0f || by != 0) {
            go(by)
        }
    }

    private fun scale(by: Float, x: Float, y: Float) {
        val now = (zoom * by).coerceIn(1f, MOST)
        val k = now / zoom
        zoom = now
        dx = (dx - (x - w / 2)) * k + x - w / 2
        dy = (dy - (y - h / 2)) * k + y - h / 2
        limit()
        host.redraw()
    }

    /** The photo does not leave the screen. */
    private fun limit() {
        val p = loaded[photo() ?: return] ?: return
        val k = fit(p) * zoom
        val mx = maxOf(0f, (p.width * k - w) / 2)
        val my = maxOf(0f, (p.height * k - h) / 2)
        dx = dx.coerceIn(-mx, mx)
        dy = dy.coerceIn(-my, my)
    }

    private fun fit(p: Picture): Float = minOf(w / p.width, h / p.height)

    private fun go(by: Int) {
        val to = (index + by).coerceIn(0, all.size - 1)
        val from = slide
        val end = (index - to) * w
        val start = host.now()
        moving = true
        fun step() {
            val t = minOf(1f, (host.now() - start) / GOES_MS)
            if (t < 1) {
                slide = from + (end - from) * (1 - (1 - t) * (1 - t))
                host.next { step() }
            } else {
                moving = false
                index = minOf(to, maxOf(0, all.size - 1))
                show()
                host.turned()
            }
            host.redraw()
        }
        step()
    }

    // -------------------------------------------------------------------------- photos

    private fun show() {
        zoom = 1f
        dx = 0f
        dy = 0f
        slide = 0f
        // this one and its neighbours stay in memory
        val near = ArrayList<Kept>()
        for (i in intArrayOf(index, index + 1, index - 1)) {
            if (i >= 0 && i < all.size) {
                near.add(all[i])
            }
        }
        for (k in ArrayList(loaded.keys)) {
            if (k !in near) {
                loaded.remove(k)
            }
        }
        if (w > 0) {
            for (k in near) {
                if (!loaded.containsKey(k) && asked.add(k)) {
                    load(k)
                }
            }
        }
        host.redraw()
    }

    private fun load(k: Kept) = host.load(k) { p ->
        asked.remove(k)
        if (p != null && abs(all.indexOf(k) - index) <= 1) {
            loaded[k] = p
            host.redraw()
        }
    }

    fun draw(pen: Pen) {
        for (i in index - 1..index + 1) {
            val at = slide + (i - index) * w
            if (i < 0 || i >= all.size || abs(at) >= w) {
                continue
            }
            val p = loaded[all[i]] ?: continue
            val k = fit(p) * if (i == index) zoom else 1f
            val x = w / 2 + at + if (i == index) dx else 0f
            val y = h / 2 + if (i == index) dy else 0f
            pen.picture(p, Area(x - p.width * k / 2, y - p.height * k / 2, x + p.width * k / 2, y + p.height * k / 2))
        }
    }

    companion object {
        private const val MOST = 6f

        /** Not only by accident. */
        private const val CLOSER = 1.01f
        private const val FAST = 300f
        private const val GOES_MS = 220f

        /** Before a photo is deleted. */
        fun sure(): String = tr("Supprimer cette photo du téléphone ? Celle de la carte de l'appareil photo reste.",
            "Delete this photo from the phone? The one on the card of the camera stays.")
    }
}
