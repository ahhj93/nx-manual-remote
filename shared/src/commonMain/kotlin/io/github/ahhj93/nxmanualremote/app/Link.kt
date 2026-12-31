package io.github.ahhj93.nxmanualremote.app

import io.github.ahhj93.nxmanualremote.cam.Album
import io.github.ahhj93.nxmanualremote.cam.Camera
import io.github.ahhj93.nxmanualremote.cam.Contact
import io.github.ahhj93.nxmanualremote.cam.Copier
import io.github.ahhj93.nxmanualremote.cam.Gps
import io.github.ahhj93.nxmanualremote.cam.IOException
import io.github.ahhj93.nxmanualremote.cam.Log
import io.github.ahhj93.nxmanualremote.cam.Photo
import io.github.ahhj93.nxmanualremote.cam.Position
import io.github.ahhj93.nxmanualremote.cam.Push
import io.github.ahhj93.nxmanualremote.cam.Setting
import io.github.ahhj93.nxmanualremote.cam.Worker
import io.github.ahhj93.nxmanualremote.cam.inThread
import io.github.ahhj93.nxmanualremote.cam.sleep
import io.github.ahhj93.nxmanualremote.screen.Viewfinder
import io.github.ahhj93.nxmanualremote.screen.Words.tr
import kotlin.concurrent.Volatile

/**
 * The connection with the camera, from the search to the goodbye. It belongs to the app,
 * not to a page, so it goes on when the phone turns or shows something else for a while.
 * Main thread only, except where it is said.
 */
class Link(private val device: Device, val whereabouts: Whereabouts, network: (Network.Listener) -> Network) : Network.Listener, Camera.Listener {
    enum class Step { IDLE, SEARCHING, CHOOSING, JOINING, CONTACT, PERMISSION, READY, CHANGING }

    /** What a button under a message does. */
    enum class Help { NONE, RETRY, WIFI, LOCATION, ALLOW, PASSWORD }

    interface Watcher {
        /** Something that the first page shows changed. */
        fun link()
    }

    /** The viewfinder. */
    interface Screen {
        fun changed()

        /** Any thread. */
        fun reopen()

        /** Any thread. */
        fun liveView(allowed: Boolean)

        fun photo(review: Viewfinder.Review)

        fun coming(review: Viewfinder.Review)

        fun failed(problem: Camera.Problem)
    }

    val network: Network = network(this)
    private val watchers = ArrayList<Watcher>()
    private val disk = Worker("disk")

    var step = Step.IDLE
        private set
    /** The cameras to choose from. */
    var spots: List<Network.Spot> = ArrayList()
        private set
    /** The one being joined, or null. */
    var spot: Network.Spot? = null
        private set
    /** What went wrong last, or "". */
    var message = ""
        private set
    var help = Help.NONE
        private set
    /** Something to know while it searches, or "". */
    var hint = ""
        private set
    @Volatile
    private var contact: Contact? = null
    /** The one that is being made: nobody else may greet the camera meanwhile. */
    @Volatile
    private var opening: Contact? = null
    /** Its viewfinder, or null in the other modes. */
    @Volatile
    var camera: Camera? = null
        private set
    /** The photos on its card, or those it sends. null in the other mode. */
    var transfer: Transfer? = null
        private set
    @Volatile
    private var screen: Screen? = null
    /** The page that needs the camera now, or null. */
    private var present: Any? = null
    private var notice = ""
    /** The camera that left and is expected to come back, or "". */
    var expected = ""
        private set
    private var leftAt = 0L
    private var readyAt = 0L
    /** The viewfinder of the camera was started again, as no image came. Once for each connection. */
    private var restarted = false
    private var restarting = false
    private var times = 0
    /** What was chosen before it left. */
    private var choices: Map<Setting, String> = HashMap()
    /** Changes with each attempt: old answers do not count. */
    @Volatile
    private var round = 0
    /** Changes each time a photo arrives on the phone. */
    var photos = 0
        private set

    init {
        whereabouts.follower = { camera?.moved() }
    }

    // ---------------------------------------------------------------------- for pages

    fun watch(w: Watcher, on: Boolean) {
        watchers.remove(w)
        if (on) {
            watchers.add(w)
        }
    }

    private fun tell() {
        for (w in ArrayList(watchers)) {
            w.link()
        }
    }

    /** Of the camera. */
    fun name(): String {
        val s = contact?.name() ?: ""
        return s.ifEmpty { spot?.name() ?: tr("Appareil photo", "Camera") }
    }

    /** Something of the files on the phone changed. */
    internal fun arrived() {
        photos++
        tell()
    }

    fun connect() = connect(true)

    private fun connect(goodbye: Boolean) {
        expected = ""
        end(goodbye)
        round++
        message = ""
        help = Help.NONE
        go(Step.SEARCHING)
        network.start()
    }

    /** password: null for an open network, or for the one used last time. */
    fun choose(s: Network.Spot, password: String?) {
        spot = s
        message = ""
        help = Help.NONE
        go(Step.JOINING)
        if (password != null) {
            device.text(PASSWORD + s.ssid, password)
        }
        network.join(s, password ?: if (s.secured) password(s) else null)
    }

    /** The password used last time, or null. */
    fun password(s: Network.Spot): String? = device.text(PASSWORD + s.ssid)

    /** For a camera with a password, when only the phone may look for it. */
    fun ask(password: String) {
        message = ""
        help = Help.NONE
        go(Step.SEARCHING)
        network.ask(password)
    }

    fun quit() {
        expected = ""
        message = ""
        help = Help.NONE
        end(true)
        go(Step.IDLE)
    }

    private fun end(goodbye: Boolean) {
        if (!drop(goodbye)) {
            network.stop()
            return
        }
        // the goodbye still needs the network
        val now = round
        device.later(if (goodbye) GOODBYE_MS else 0) {
            if (now == round) {
                network.stop()
            }
        }
    }

    /** Ends the session, but stays on the network. Whether there was one. */
    private fun drop(goodbye: Boolean): Boolean {
        round++
        val unfinished = opening
        if (unfinished != null) {
            inThread("give up", true) { unfinished.giveUp() }
        }
        val there = contact
        spot = null
        spots = ArrayList()
        notice = ""
        val viewfinder = camera
        val page = transfer
        camera = null
        transfer = null
        contact = null
        there?.giveUp()
        if (viewfinder != null) {
            viewfinder.close(goodbye)
        } else {
            page?.close(goodbye)
        }
        return there != null || unfinished != null
    }

    /** The live view runs. */
    fun live() {
        network.signal() // for the journal: a camera that is hard to hear can leave too
        // chosen while the live view was opening, the mode once left an NX3000 without images
        val c = camera
        if (c != null && choices.isNotEmpty()) {
            c.choose(choices)
        }
        choices = HashMap()
        restarted = false
    }

    /**
     * The live view is open but no image ever came. After an NX3000 left during a focus, this
     * lasts until its viewfinder is started again. The camera can do that without being
     * touched, by way of the photos on its card. False when this was already tried.
     */
    fun restart(): Boolean {
        val c = camera
        if (step != Step.READY || c == null || restarted || !switches()) {
            return false
        }
        Log.d("link: no image, starts the viewfinder of the camera again")
        restarted = true
        choices = merged(c)
        change(true)
        return true
    }

    /** Whether the viewfinder is being started again. */
    fun restarting(): Boolean = step == Step.CHANGING && restarting

    /** What was chosen here. The older choices count too when the live view did not run since. */
    private fun merged(c: Camera): Map<Setting, String> {
        val all = HashMap(choices)
        all.putAll(c.choices())
        return all
    }

    // ------------------------------------------------------------ the camera comes back

    /**
     * The viewfinder was cut although its owner did not ask for it. Waits for the camera, and
     * goes on where it was. leave: its network is about to close. False: it is not worth it.
     */
    private fun follow(ms: Int, leave: Boolean): Boolean {
        val c = camera
        if (c == null || step != Step.READY || present == null) {
            return false
        }
        leftAt = device.now()
        network.signal()
        times = if (leftAt - readyAt < SHORT_MS) times + 1 else 1
        if (times > TIMES) {
            Log.d("back: it left $times times")
            return false
        }
        expected = name()
        choices = merged(c)
        greetIn(ms, leave)
        return true
    }

    private fun greetIn(ms: Int, leave: Boolean) {
        drop(false)
        go(Step.SEARCHING)
        val now = round
        device.later(ms) {
            if (now == round && step == Step.SEARCHING && (leave && network.leave() || !network.again())) {
                network.start()
            }
        }
    }

    /** Whether the camera is still expected, after an attempt that failed. */
    private fun retry(ms: Int): Boolean {
        if (expected.isEmpty()) {
            return false
        }
        val gone = device.now() - leftAt
        Log.d("back: not yet, after ${gone / 1000} s")
        if (network.asks() || gone > BACK_MS) {
            val more = network.rejoin()
            stopped(tr("L'appareil photo n'est pas revenu. Relance « Remote Viewfinder » dessus, puis réessaie.",
                "The camera did not come back. Start “Remote Viewfinder” on it again, then retry.") + if (more.isEmpty()) "" else " $more", Help.RETRY)
        } else {
            greetIn(ms, false)
        }
        return true
    }

    private fun back() {
        readyAt = device.now()
        if (expected.isEmpty()) {
            choices = HashMap()
            return
        }
        Log.d("back: after ${(readyAt - leftAt) / 1000} s")
        expected = ""
        if (camera != null) {
            notice = tr("Liaison reprise", "Connected again")
        }
    }

    private fun go(s: Step) {
        if (s != step) {
            Log.d("link: $s")
        }
        if (s == Step.CONTACT || s == Step.IDLE) {
            device.linked(s == Step.CONTACT)
        }
        step = s
        hint = ""
        locate()
        look()
        tell()
    }

    /** The phone needs some time to know where it is, so it starts with the connection. Copies do not need it. */
    fun locate() = whereabouts.run(step != Step.IDLE && transfer == null)

    private fun stopped(why: String, what: Help, goodbye: Boolean = false) {
        Log.d("link: $why")
        message = why
        help = what
        expected = ""
        end(goodbye)
        go(Step.IDLE)
    }

    fun show(s: Screen) {
        screen = s
        here(s, true)
    }

    fun hide(s: Screen) {
        if (screen === s) {
            screen = null
        }
        here(s, false)
    }

    /** Whether somebody looks at this page, which needs the camera. A page can end after the next one began. */
    fun here(who: Any, yes: Boolean) {
        if (yes) {
            present = who
        } else if (present === who) {
            present = null
        }
        look()
    }

    private var away = 0

    private fun look() {
        val now = ++away
        if (present == null && step == Step.READY) {
            device.later(AWAY_MS) {
                if (now != away) {
                    // somebody came back
                } else if (transfer?.running() == true) {
                    look() // later
                } else {
                    leave()
                }
            }
        }
    }

    /** Whether there is a camera that has to hear goodbye before the phone stops the app. */
    fun busy(): Boolean = step == Step.CONTACT || step == Step.PERMISSION || step == Step.READY || step == Step.CHANGING

    /** The app is no longer on the screen. */
    fun leave() {
        Log.d("in the background: ends")
        stopped(if (transfer?.running() == true) tr("La copie s'est arrêtée parce que l'app n'était plus à l'écran. Reconnecte-toi pour copier le reste.",
                "The copy stopped because the app was no longer on the screen. Connect again to copy the rest.")
            else tr("La liaison s'est arrêtée parce que l'app n'était plus à l'écran.", "The link ended because the app was no longer on the screen."), Help.NONE, true)
    }

    // -------------------------------------------------------------------------- Wi-Fi

    override fun found(spots: List<Network.Spot>) {
        if (step != Step.SEARCHING && step != Step.CHOOSING) {
            return
        }
        this.spots = spots
        val one = spots[0]
        if (spots.size == 1 && step == Step.SEARCHING && (!one.secured || password(one) != null)) {
            choose(one, null)
        } else {
            go(Step.CHOOSING)
        }
    }

    override fun searching() {
        if (step == Step.JOINING) {
            go(Step.SEARCHING)
        }
    }

    override fun hint(words: String) {
        if (step == Step.SEARCHING && words != hint) {
            hint = words
            tell()
        }
    }

    override fun problem(what: Network.Problem, words: String) {
        when (what) {
            Network.Problem.OFF -> stopped(words, Help.WIFI)
            Network.Problem.NO_PERMISSION -> stopped(words, Help.ALLOW)
            Network.Problem.LOCATION_OFF -> stopped(words, Help.LOCATION)
            Network.Problem.PASSWORD -> {
                val s = spot
                stopped(words, Help.PASSWORD)
                spot = s
                tell()
            }
            Network.Problem.NOTHING, Network.Problem.NOT_JOINED -> if (!retry(1000)) {
                stopped(words, Help.RETRY)
            }
        }
    }

    override fun lost() {
        if (step == Step.CHANGING) {
            connect(false) // its network starts again too
        } else if (expected.isNotEmpty() && device.now() - leftAt < BACK_MS) {
            greetIn(GONE_MS, false) // it closes its network before it comes back
        } else if (!follow(BY_ITSELF_MS, false)) {
            stopped(tr("Le Wi-Fi de l'appareil photo a disparu.", "The Wi-Fi of the camera is gone."), Help.RETRY)
        }
    }

    /** What the camera is ready for: its viewfinder, or its photos. */
    private class Found(val contact: Contact, val camera: Camera?, val push: Push?, val hands: Hands) {
        /** Nobody wants it any more. */
        fun close() {
            if (camera != null) camera.close(true) else if (push != null) push.close(true) else Album(contact).close(true)
        }
    }

    /** The copier of a connection: it can be needed before there is a page. */
    private inner class Hands : Copier.Host {
        val copier = Copier(this)

        override fun create(name: String, type: String): Copier.File = device.create(name, type)

        override fun place(name: String, date: String): Position? = whereabouts.of(name, date)

        override fun busy(on: Boolean) = device.busy(on)

        override fun copying() = device.onMain {
            val t = transfer
            if (t != null && t.copier === copier) {
                t.copying()
            }
        }
    }

    override fun joined(camera: String, phone: String) {
        if (busy()) {
            return
        }
        restarted = false
        go(Step.CONTACT)
        network.stayAwake()
        val now = round
        inThread("connect", false) {
            var found: Found? = null
            var why: IOException? = null
            var turn = 0
            while (turn++ < 2 && found == null && now == round && why !is Contact.Refused) {
                val next = Contact(camera, phone, Option.id(device))
                opening = next
                try {
                    if (now != round) {
                        next.giveUp()
                    }
                    found = greet(next, now)
                } catch (e: IOException) {
                    Log.d("connect: $e")
                    why = e
                } finally {
                    if (opening === next) {
                        opening = null
                    }
                }
            }
            val result = found
            val reason = why
            device.onMain {
                if (now != round) {
                    result?.close()
                } else if (result == null) {
                    refused(reason)
                } else {
                    ready(result)
                    if (now == round) {
                        back()
                        go(Step.READY)
                    }
                }
            }
        }
    }

    private fun greet(next: Contact, now: Int): Found {
        next.open(progress(now))
        Log.d("connected: ${next.name()}, ${next.mode()}")
        val hands = Hands()
        if (next.mode() == Contact.Mode.VIEWFINDER) {
            return Found(next, Camera.connect(next, place()), null, hands) // closes it when it fails
        }
        if (next.mode() != Contact.Mode.PUSH) {
            return Found(next, null, null, hands)
        }
        val push = Push(next)
        try {
            push.start(hands.copier)
        } catch (e: IOException) {
            push.close(false)
            throw e
        }
        return Found(next, null, push, hands)
    }

    private fun progress(now: Int) = object : Contact.Progress {
        override fun waitingForPermission() = device.onMain {
            if (now == round && (step == Step.CONTACT || step == Step.CHANGING)) {
                go(Step.PERMISSION)
            }
        }
    }

    private fun ready(f: Found) {
        val now = round
        contact = f.contact
        val c = f.camera
        if (c != null) {
            camera = c
            size(c)
            c.start(this)
            c.moved()
            return
        }
        val album = if (f.push == null) Album(f.contact) else null
        val page = Transfer(this, device, f.hands.copier, album, f.push, name())
        transfer = page
        album?.start(object : Album.Listener {
            override fun found(more: List<Album.Item>, all: Boolean) = device.onMain {
                if (now == round) {
                    page.card.found(more, all)
                }
            }

            override fun failed(detail: String) {
                Log.d("album: $detail")
                found(ArrayList(), true) // what was read can still be copied
            }

            override fun gone(detail: String) = left(now, detail)
        })
    }

    // ------------------------------------------------------------------ the other page

    /** Whether the camera can go from the viewfinder to the photos on its card, and back, without being touched. */
    fun switches(): Boolean = contact?.switches() == true

    /**
     * Goes from the one to the other. The live view must be closed. While this lasts,
     * camera or transfer is still the one to be left.
     */
    fun change() = change(false)

    /** back: only to come back at once. */
    private fun change(back: Boolean) {
        val there = contact
        if (step != Step.READY || there == null || !there.switches()) {
            return
        }
        restarting = back
        val viewfinder = camera
        val card = transfer
        card?.stop()
        go(Step.CHANGING)
        val now = round
        inThread("change", false) {
            var changed = false
            var ready: Camera? = null
            var why: IOException? = null
            try {
                if (viewfinder != null) {
                    sleep(CLOSED_MS)
                    viewfinder.change()
                } else {
                    card?.change()
                }
                changed = true
                there.again(progress(now))
                Log.d("changed: ${there.mode()}")
                if (back) {
                    Album(there).change()
                    there.again(progress(now))
                    Log.d("changed: ${there.mode()}")
                }
                if (back || viewfinder == null) {
                    ready = Camera.connect(there, place())
                }
            } catch (e: IOException) {
                Log.d("change: $e")
                why = e
            }
            val done = changed
            val opened = ready
            val reason = why
            if (done && reason != null) {
                there.close(false)
            }
            device.onMain {
                if (now == round) {
                    changed(there, viewfinder, done, opened, reason)
                } else if (done && reason == null) {
                    Found(there, opened, null, Hands()).close()
                }
            }
        }
    }

    private fun changed(there: Contact, before: Camera?, done: Boolean, opened: Camera?, reason: IOException?) {
        if (reason == null) {
            round++ // the session before has nothing more to say
            camera = null
            transfer?.over()
            transfer = null
            ready(Found(there, opened, null, Hands()))
            go(Step.READY)
        } else if (done || reason !is Contact.Refused) {
            refused(reason)
        } else if (there.left() || before?.gone() == true) {
            connect(false)
        } else {
            notice = if (restarting) noImage()
                else if (before == null) tr("L'appareil photo n'a pas ouvert le viseur. Vérifie son objectif.", "The camera did not open the viewfinder. Check its lens.")
                else tr("L'appareil photo n'a pas ouvert les photos de sa carte.", "The camera did not open the photos on its card.")
            go(Step.READY)
        }
    }

    /** What the next page has to say when it opens, once. */
    fun notice(): String = notice.also { notice = "" }

    private fun refused(e: IOException?) {
        val why = (e as? Contact.Refused)?.reason ?: 0
        if ((why == 0 || why == Contact.Refused.NO_MODE) && retry(3000)) {
            return
        }
        stopped(when (why) {
            Contact.Refused.OTHER_MODE -> tr("L'app ne connaît pas le mode Wi-Fi choisi sur l'appareil photo. Choisis « Remote Viewfinder » ou « MobileLink ».",
                "The app does not know the Wi-Fi mode chosen on the camera. Choose “Remote Viewfinder” or “MobileLink”.")
            Contact.Refused.NO_MODE -> tr("L'appareil photo a quitté son mode Wi-Fi. Relance « Remote Viewfinder » ou « MobileLink » et réessaie.",
                "The camera left its Wi-Fi mode. Start “Remote Viewfinder” or “MobileLink” again and retry.")
            Contact.Refused.NOT_ALLOWED -> tr("L'appareil photo n'a pas autorisé ce téléphone. Réessaie et accepte sur son écran.",
                "The camera did not allow this phone. Try again and accept on its screen.")
            Contact.Refused.OTHER_PHONE -> tr("Un autre téléphone est déjà relié à l'appareil photo.", "Another phone is already connected to the camera.")
            else -> tr("L'appareil photo n'a pas répondu. Relance son mode Wi-Fi et réessaie.", "The camera did not answer. Start its Wi-Fi mode again and retry.")
        }, Help.RETRY)
    }

    // ------------------------------------------------------------- camera, any thread

    @Volatile
    private var telling = false

    override fun changed() {
        camera?.let { size(it) }
        if (!telling) { // one call for many changes
            telling = true
            device.onMain {
                telling = false
                screen?.changed()
            }
        }
    }

    /** A small copy is enough to look at a photo, but not to keep it. */
    private fun size(c: Camera) = c.wantSmall(device.wantsSmall() && !keeps(c))

    override fun reopen() {
        screen?.reopen()
    }

    override fun liveView(allowed: Boolean) {
        screen?.liveView(allowed)
    }

    override fun failed(problem: Camera.Problem, detail: String) {
        Log.d("problem: $problem $detail")
        device.onMain { screen?.failed(problem) }
    }

    override fun gone(detail: String) = left(round, detail)

    private fun left(now: Int, detail: String) = device.onMain {
        if (now == round && step != Step.IDLE && step != Step.CHANGING) {
            Log.d("gone: $detail")
            if (!follow(if (network.asks()) CLOSES_ASKING_MS else CLOSES_MS, true)) {
                stopped(if (detail == Camera.LEFT_AFTER_FOCUS) tr("L'appareil photo coupe la liaison pendant la mise au point. Essaie avec plus de lumière, ou la mise au point manuelle.",
                        "The camera closes the link while it focuses. Try with more light, or focus by hand.")
                    else if (transfer?.running() == true) tr("L'appareil photo a coupé la liaison pendant la copie. Relance « MobileLink » pour copier le reste.",
                        "The camera closed the link during the copy. Start “MobileLink” again to copy the rest.")
                    else tr("L'appareil photo a coupé la liaison.", "The camera closed the link."), Help.RETRY)
            }
        }
    }

    override fun taken(file: String) = whereabouts.taken(file)

    override fun place(): Position? = if (whereabouts.wanted()) whereabouts.position() else null

    override fun coming(photo: Photo) {
        val p = device.picture(photo, true) ?: return
        val r = Viewfinder.Review(p, photo.name, photo.shutter, photo.aperture, photo.iso)
        device.onMain { screen?.coming(r) }
    }

    override fun photo(photo: Photo) {
        whereabouts.dated(photo.name, photo.date)
        val place = if (whereabouts.wanted()) whereabouts.of(photo.name, photo.date) else null
        // both on the main thread: whether there is a copy, and what is on the screen
        var kept: Boolean? = null
        var shown: Viewfinder.Review? = null
        val c = camera
        if (c != null && keeps(c)) {
            val tagged = if (place == null) null else Gps.tag(photo.data, photo.data.size, place, true) // the camera only knows it to 30 m
            disk.execute {
                val done = save(photo.name, tagged ?: photo.data)
                if (done) {
                    Log.d("saved: ${photo.name}" + if (tagged == null) "" else " with its position")
                }
                device.onMain {
                    kept = done
                    shown?.saved = done
                    shown?.notSaved = !done
                    arrived()
                    screen?.changed()
                }
            }
        }
        if (screen == null) {
            return
        }
        val p = device.picture(photo, false)
        device.onMain {
            val r = Viewfinder.Review(p, photo.name, photo.shutter, photo.aperture, photo.iso, !photo.whole, place != null,
                kept == true, kept == false)
            shown = r
            screen?.photo(r)
        }
    }

    private fun save(name: String, jpeg: ByteArray): Boolean {
        var file: Copier.File? = null
        try {
            file = device.create(name, "image/jpeg")
            file.out().write(jpeg, 0, jpeg.size)
            file.done()
            return true
        } catch (e: IOException) {
            Log.d("not saved: $name, $e")
        } catch (e: RuntimeException) {
            Log.d("not saved: $name, $e")
        }
        file?.cancel()
        return false
    }

    companion object {
        private const val PASSWORD = "wifi "

        /** The page of the camera is left when nobody looks at it for that long. */
        private const val AWAY_MS = 120000

        /** The goodbye takes that long. */
        private const val GOODBYE_MS = 700

        /** Between the end of the live view and the change of mode. */
        private const val CLOSED_MS = 200L

        /**
         * An NX3000 that leaves during a focus ends its mode within 2 s, and does not answer any
         * more after 3 s.
         */
        private const val CLOSES_MS = 4000

        /** When the phone has to notice by itself that the network is closed. */
        private const val CLOSES_ASKING_MS = 12000

        /** The phone often goes back to the network by itself: it gets that long. */
        private const val BY_ITSELF_MS = 6000

        /** Unless it was the camera that left. */
        private const val GONE_MS = 500

        /**
         * After that the camera is not expected any more. An NX3000 was not there again after
         * 69 s: its owner needs the time to start its mode again.
         */
        private const val BACK_MS = 180000

        /** It leaves again and again: how many times it is followed, when it stays for less than that. */
        private const val TIMES = 3
        private const val SHORT_MS = 20000

        /** Whether photos are kept on the phone: the camera has a setting for it. */
        fun keeps(c: Camera): Boolean = c.state().values(Setting.STORAGE).isEmpty() || c.value(Setting.STORAGE).uppercase().contains("PHONE")

        fun noImage(): String = tr("Pas d'image. Relance « Remote Viewfinder » sur l'appareil photo.", "No image. Start “Remote Viewfinder” on the camera again.")
    }
}
