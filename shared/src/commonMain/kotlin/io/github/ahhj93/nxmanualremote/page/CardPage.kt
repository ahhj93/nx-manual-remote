package io.github.ahhj93.nxmanualremote.page

import io.github.ahhj93.nxmanualremote.app.Device
import io.github.ahhj93.nxmanualremote.app.Link
import io.github.ahhj93.nxmanualremote.app.Transfer
import io.github.ahhj93.nxmanualremote.cam.Album
import io.github.ahhj93.nxmanualremote.screen.Colors
import io.github.ahhj93.nxmanualremote.screen.Glyph
import io.github.ahhj93.nxmanualremote.screen.Picture
import io.github.ahhj93.nxmanualremote.screen.Words.tr

/** The photos on the card, to be copied, or those that the camera sends by itself. */
internal class CardPage(private val link: Link, val transfer: Transfer, private val device: Device, host: Front.Host) :
        Sheet(host), Transfer.Page, Photos.About<Album.Item> {
    private val card = transfer.card
    private val photos = Photos(device, this) { host.redraw() }
    private var d = 1f
    /** Something to say for a moment. */
    private var notice = ""

    init {
        transfer.page = this
        redraw() // it may already know what is on the card
    }

    override fun size(f: Frame) {
        d = f.d
        super.size(f)
    }

    override fun show() = link.here(this, true)

    override fun hide() = link.here(this, false)

    override fun close() {
        super.close()
        hide()
        photos.close()
        if (transfer.page === this) {
            transfer.page = null
        }
    }

    override fun back(): Boolean {
        transfer.end()
        return true
    }

    override fun redraw() {
        photos.pause(transfer.running())
        if (photos.all !== card.items) {
            photos.all = card.items
            change()
        } else {
            changeEnds()
        }
    }

    override fun say(words: String) {
        notice = words
        device.later(SAID_MS) {
            if (notice == words) {
                notice = ""
                changeEnds()
            }
        }
        changeEnds()
    }

    override fun top(b: Builder) {
        val leave = if (host.hasEnd()) Action(tr("Quitter", "Leave")) { transfer.end() } else null
        b.bar(56, transfer.name, 19, Colors.WHITE, leave,
            if (transfer.switches()) listOf(Action(tr("Viseur", "Live"), Glyph.CAMERA) { transfer.finder() }) else emptyList(), true)
        if (card.choosing()) {
            b.bar(48, card.body(), 15, Colors.GREY, null, listOf(Action(tr("Nouvelles", "New ones")) { card.pick(false) }, Action(card.all()) { card.pick(true) }))
        } else {
            b.space(14)
            b.inside(16) { b.words(card.body(), 15, Colors.GREY) }
            b.space(14)
        }
    }

    override fun middle(b: Builder) = photos.put(b, d)

    override fun bottom(b: Builder) {
        val status = notice.ifEmpty { card.status() }
        val progress = card.progress()
        val button = card.button()
        if (status.isEmpty() && progress < 0 && button.isEmpty()) {
            return
        }
        b.inside(16) {
            b.space(10)
            if (status.isNotEmpty()) {
                b.words(status, 15, if (notice.isEmpty()) Colors.WHITE else Colors.ORANGE)
                b.space(10)
            }
            if (progress >= 0) {
                b.progress(progress)
                b.space(10)
            }
            if (button.isNotEmpty()) {
                b.button(button, true) { card.press() }
                b.space(10)
            }
        }
    }

    override fun seen(keys: Set<Any>) = photos.seen(keys)

    // ------------------------------------------------------------------------- photos

    override fun day(i: Album.Item): String = device.day(i.date)

    override fun name(i: Album.Item): String = i.name + (if (i.movie()) ", " + tr("vidéo", "movie") else "") +
        if (card.picked(i)) ", " + tr("choisie", "chosen") else if (card.here(i)) ", " + tr("copiée", "copied") else ""

    override fun movie(i: Album.Item): Boolean = i.movie()

    override fun picked(i: Album.Item): Boolean = card.picked(i)

    override fun here(i: Album.Item): Boolean = card.here(i)

    override fun touched(i: Album.Item) = card.touch(i)

    override fun load(i: Album.Item, side: Int): Picture? = transfer.small(i)

    private companion object {
        const val SAID_MS = 2500
    }
}
