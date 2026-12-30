package io.github.ahhj93.nxmanualremote.page

import io.github.ahhj93.nxmanualremote.screen.Area
import io.github.ahhj93.nxmanualremote.screen.Pen
import io.github.ahhj93.nxmanualremote.screen.Viewfinder.Touch

/** The viewfinder, inside what the system hides. The phone shows the live view under it. */
internal class FinderPage(val scene: Scene) : Page {
    private val finder = scene.finder
    private val edges = scene.edges

    override fun size(f: Frame) = scene.size(f)

    override fun draw(c: Pen) {
        c.save()
        c.move(edges.left, edges.top)
        finder.draw(c)
        c.restore()
    }

    override fun touch(what: Touch, at: FloatArray) = finder.touch(what, FloatArray(at.size) { at[it] - if (it % 2 == 0) edges.left else edges.top })

    override fun back(): Boolean {
        scene.back()
        return true
    }

    override fun spots(): List<Spot> = finder.spots().map { (words, r) ->
        Spot(words, Area(r.left + edges.left, r.top + edges.top, r.right + edges.left, r.bottom + edges.top), null) {
            val middle = floatArrayOf(r.centerX, r.centerY)
            finder.touch(Touch.DOWN, middle)
            finder.touch(Touch.UP, middle)
        }
    }

    override fun show() = scene.show()

    override fun hide() = scene.hide()

    override fun close() = scene.close()
}
