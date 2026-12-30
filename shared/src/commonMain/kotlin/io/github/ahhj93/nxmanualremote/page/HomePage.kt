package io.github.ahhj93.nxmanualremote.page

import io.github.ahhj93.nxmanualremote.app.Device
import io.github.ahhj93.nxmanualremote.app.Kept
import io.github.ahhj93.nxmanualremote.app.Panel
import io.github.ahhj93.nxmanualremote.screen.Colors
import io.github.ahhj93.nxmanualremote.screen.Picture
import io.github.ahhj93.nxmanualremote.screen.Words.tr

/** The first page: the camera, then the photos received. */
internal class HomePage(private val front: Front, private val device: Device, host: Front.Host) : Sheet(host), Photos.About<Kept> {
    private val photos = Photos(device, this) { host.redraw() }
    private var d = 1f
    private var known = false

    /** What is on the phone. */
    fun photos(all: List<Kept>) {
        known = true
        photos.all = all
        change()
    }

    override fun size(f: Frame) {
        d = f.d
        super.size(f)
    }

    override fun close() {
        super.close()
        photos.close()
    }

    override fun top(b: Builder) = b.bar(56, Panel.APP, 21, Colors.WHITE, null, listOf(Action("Options") { front.options() }), true, true)

    override fun middle(b: Builder) {
        b.space(4)
        b.inside(12) { b.panel(16) { camera(b) } }
        b.space(8)
        photos.put(b, d)
        b.space(20)
        b.inside(16) {
            val note = host.note()
            if (note != null) {
                b.words(note.words, 15, Colors.GREY)
                b.space(12)
                b.button(note.button, false, note.act)
                b.space(12)
            } else if (known && photos.all.isEmpty()) {
                b.words(Panel.empty(host.also()), 15, Colors.GREY)
                b.space(12)
            }
            b.words(Panel.foot(host.version()), 12, Colors.DIM, centred = true)
        }
        b.space(20)
    }

    private fun camera(b: Builder) {
        val panel = Panel.of(front.link, host)
        if (panel.busy) b.busy(panel.title, 19) else b.words(panel.title, 19, Colors.WHITE, true)
        if (panel.body.isNotEmpty()) {
            b.space(8)
            b.words(panel.body, 15, if (panel.problem) Colors.ORANGE else Colors.GREY)
        }
        for ((i, button) in panel.buttons.withIndex()) {
            b.space(if (i == 0) 14 else 8)
            b.button(button.text, button.main, button.act)
        }
    }

    override fun seen(keys: Set<Any>) = photos.seen(keys)

    // ------------------------------------------------------------------------- photos

    override fun day(i: Kept): String = device.day(i.time)

    override fun name(i: Kept): String = if (i.movie) i.name + ", " + tr("vidéo", "movie") else i.name

    override fun movie(i: Kept): Boolean = i.movie

    override fun picked(i: Kept): Boolean = false

    override fun here(i: Kept): Boolean = false

    override fun touched(i: Kept) = front.open(i)

    override fun load(i: Kept, side: Int): Picture? = device.square(i, side)
}
