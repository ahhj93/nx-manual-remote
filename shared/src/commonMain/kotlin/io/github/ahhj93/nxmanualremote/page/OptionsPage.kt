package io.github.ahhj93.nxmanualremote.page

import io.github.ahhj93.nxmanualremote.app.Device
import io.github.ahhj93.nxmanualremote.app.Option
import io.github.ahhj93.nxmanualremote.screen.Colors
import io.github.ahhj93.nxmanualremote.screen.Words.tr

/** What the person chose once and for all. The rest is in the viewfinder. */
internal class OptionsPage(private val front: Front, private val device: Device, host: Front.Host) : Sheet(host) {
    /** Why the position cannot be in the photos, or null. */
    private var trouble: Front.Note? = null

    /** The person may come from the settings of the phone. */
    override fun show() {
        if (trouble != null && device.on(Option.PLACE)) {
            host.place { placed(it) }
        }
    }

    override fun top(b: Builder) = b.bar(56, "Options", 21, Colors.WHITE, null, listOf(Action(tr("Fermer", "Close")) { front.leave() }), true)

    override fun middle(b: Builder) = b.inside(12) {
        b.space(4)
        b.panel(0) {
            for (o in host.options()) {
                b.switch(Option.name(o), Option.about(o), device.on(o)) { turn(o, !device.on(o)) }
            }
        }
        trouble?.let {
            b.space(12)
            b.inside(4) { b.words(it.words, 15, Colors.ORANGE) }
            b.space(12)
            b.button(it.button, false, it.act)
        }
        val advice = host.advice()
        if (advice.isNotEmpty()) {
            b.space(12)
            b.panel(16) {
                b.words(tr("Si l'image est saccadée", "When the image is choppy"), 16, Colors.WHITE)
                b.space(4)
                b.words(advice, 13, Colors.GREY)
            }
        }
        b.space(12)
        b.button(tr("Partager le journal", "Share the journal"), false) { host.shareJournal() }
        b.space(20)
    }

    private fun turn(option: String, on: Boolean) {
        device.turn(option, on)
        if (option == Option.PLACE) {
            trouble = null
            if (on) host.place { placed(it) }
            front.link.locate()
        }
        change()
    }

    /** The phone answered whether it may know where it is. */
    private fun placed(why: Front.Place) {
        if (!why.allowed) {
            device.turn(Option.PLACE, false)
        }
        trouble = why.trouble
        front.link.locate()
        change()
    }
}
