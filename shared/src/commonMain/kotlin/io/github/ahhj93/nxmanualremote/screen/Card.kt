package io.github.ahhj93.nxmanualremote.screen

import io.github.ahhj93.nxmanualremote.cam.Album
import io.github.ahhj93.nxmanualremote.cam.Copier
import io.github.ahhj93.nxmanualremote.screen.Words.tr
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * The page of the photos on the card, or of those that the camera sends by itself: what it
 * says, and what its buttons do. How it looks is left to each phone. Main thread only.
 *
 * album: null when the camera sends them.
 */
class Card(private val album: Album?, private val copier: Copier, private val host: Host) {
    interface Host {
        /** Something of this page changed. */
        fun redraw()

        /** The files on the phone changed: marks() is expected. */
        fun look()

        /** To the photos on the phone. */
        fun leave()

        /** Where the copies are, for the person: "dans Photos". */
        fun where(): String
    }

    /** The newest first. */
    var items: List<Album.Item> = ArrayList()
        private set
    private var picked = HashSet<Album.Item>()
    private var here: Set<String> = HashSet()
    private var complete = false
    /** How far the copier was when this page last looked. */
    private var results = copier.results()

    fun sends(): Boolean = album == null

    // ------------------------------------------------------------------------- the list

    /** The photos found on the card, each time there are more. */
    fun found(more: List<Album.Item>, all: Boolean) {
        val list = ArrayList(items)
        list.addAll(more)
        items = list.sortedWith { a, b -> if (a.date != b.date) b.date.compareTo(a.date) else b.name.compareTo(a.name) }
        complete = complete || all
        host.redraw()
    }

    /** What Copier.marks() says of the files on the phone. */
    fun marks(all: Set<String>) {
        here = all
        host.redraw()
    }

    fun here(i: Album.Item): Boolean = Copier.mark(i.name, i.size) in here

    fun picked(i: Album.Item): Boolean = i in picked

    fun touch(i: Album.Item) {
        if (copier.running()) {
            return
        }
        if (!picked.remove(i)) {
            picked.add(i)
        }
        host.redraw()
    }

    /** every: everything, or nothing when everything was. Otherwise what is not on the phone yet. */
    fun pick(every: Boolean) {
        if (copier.running()) {
            return
        }
        picked = HashSet(if (!every) items.filter { !here(it) } else if (picked.size == items.size) emptyList() else items)
        host.redraw()
    }

    // ------------------------------------------------------------------------- the copy

    /** The large button. */
    fun press() {
        if (copier.running() && copier.total() > 0) {
            copier.stop()
        } else if (album == null) {
            host.leave()
        } else if (picked.isNotEmpty()) {
            // the oldest first, so that the phone sorts them as the camera did
            copier.copy(album, items.filter { it in picked }.reversed())
        }
    }

    /** To be called on this thread each time the copier tells something. */
    fun copying() {
        if (results != copier.results()) {
            results = copier.results()
            if (copier.failed() == 0) {
                picked = HashSet()
            }
            host.look()
        }
        host.redraw()
    }

    // ------------------------------------------------------------------------- the words

    /** Whether all of them, or the new ones, can be chosen at once. */
    fun choosing(): Boolean = album != null && !copier.running() && items.isNotEmpty()

    fun all(): String = if (picked.size == items.size) tr("Aucune", "None") else tr("Toutes", "All")

    /** At the top. */
    fun body(): String {
        if (album == null) {
            return if (copier.over()) tr("L'appareil photo a tout envoyé.", "The camera sent everything.")
                else tr("Choisis les photos sur l'écran de l'appareil photo, puis envoie-les.", "Choose the photos on the screen of the camera, then send them.")
        }
        if (!complete) {
            return tr("Lecture de la carte… ", "Reading the card… ") + if (items.isEmpty()) "" else files(items.size)
        }
        if (items.isEmpty()) {
            return tr("La carte est vide, ou l'appareil photo ne partage rien.", "The card is empty, or the camera shares nothing.")
        }
        val left = items.count { !here(it) }
        return files(items.size) + when (left) {
            items.size -> ""
            0 -> tr(", tous déjà copiés", ", all copied already")
            else -> ", $left" + tr(if (left > 1) " pas encore copiés" else " pas encore copié", " not copied yet")
        }
    }

    /** Above the button, or "". */
    fun status(): String {
        if (copier.running()) {
            return if (copier.total() > 0) "${copier.done() + copier.failed() + 1}" + tr(" sur ", " of ") + "${copier.total()}   ${copier.name()}" else copier.name()
        }
        if (album == null) {
            return if (copier.done() == 0) tr("En attente de l'appareil photo…", "Waiting for the camera…") else files(copier.done()) + " " + host.where()
        }
        if (picked.isNotEmpty()) {
            return if (copier.failed() > 0) files(copier.failed()) + tr(" en échec, à réessayer", " failed, try again") else ""
        }
        return if (copier.done() > 0) files(copier.done()) + " " + host.where() else tr("Touche les photos à copier.", "Tap the photos to copy.")
    }

    /** From 0 to 1, or -1 when nothing is being copied. */
    fun progress(): Float = if (copier.running()) copier.progress() else -1f

    /** On the large button, or "" without it. */
    fun button(): String {
        if (album == null) {
            return if (!copier.running() && copier.done() > 0) tr("Voir les photos", "See the photos") else ""
        }
        if (copier.running()) {
            return tr("Arrêter", "Stop")
        }
        if (picked.isEmpty()) {
            return ""
        }
        var bytes = 0L
        for (i in picked) {
            bytes += maxOf(0, i.size)
        }
        return tr("Copier ", "Copy ") + files(picked.size) + if (bytes > 0) "  (${megabytes(bytes)})" else ""
    }

    private companion object {
        fun files(n: Int): String = "$n" + if (n > 1) tr(" fichiers", " files") else tr(" fichier", " file")

        fun megabytes(b: Long): String {
            if (b < 1000000000L) {
                return "${maxOf(1, (b / 1e6).roundToLong())}" + tr(" Mo", " MB")
            }
            val tenths = (b / 1e8).roundToInt()
            return "${tenths / 10}" + tr(",", ".") + "${tenths % 10}" + tr(" Go", " GB")
        }
    }
}
