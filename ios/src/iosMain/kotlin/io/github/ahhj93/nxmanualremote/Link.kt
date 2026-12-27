@file:OptIn(BetaInteropApi::class)

package io.github.ahhj93.nxmanualremote

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.ahhj93.nxmanualremote.Phone.onMain
import io.github.ahhj93.nxmanualremote.cam.Album
import io.github.ahhj93.nxmanualremote.cam.Camera
import io.github.ahhj93.nxmanualremote.cam.Contact
import io.github.ahhj93.nxmanualremote.cam.Gps
import io.github.ahhj93.nxmanualremote.cam.IOException
import io.github.ahhj93.nxmanualremote.cam.Log
import io.github.ahhj93.nxmanualremote.cam.Photo
import io.github.ahhj93.nxmanualremote.cam.Push
import io.github.ahhj93.nxmanualremote.cam.Setting
import io.github.ahhj93.nxmanualremote.cam.inThread
import io.github.ahhj93.nxmanualremote.cam.nanoTime
import io.github.ahhj93.nxmanualremote.cam.sleep
import io.github.ahhj93.nxmanualremote.screen.Viewfinder
import io.github.ahhj93.nxmanualremote.screen.Words.tr
import kotlin.concurrent.Volatile
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.autoreleasepool
import platform.UIKit.UIApplication
import platform.UIKit.UIBackgroundTaskInvalid
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.dispatch_after
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_time

/**
 * The connection with the camera, from the search to the goodbye. All that is not private
 * belongs to the main thread, except what the camera calls.
 */
internal class Link : Camera.Listener {
    /** DOUBT: a search that takes long. CHANGING: from the viewfinder to the photos, or back. AWAY: the camera left, and is expected to come back. */
    enum class Step { NONE, SEARCH, DOUBT, CONTACT, PERMISSION, CHANGING, READY, AWAY }

    var step by mutableStateOf(Step.NONE)
        private set
    /** Why the last connection ended. */
    var reason by mutableStateOf("")
        private set
    private var contact: Contact? = null
    private var camera: Camera? = null
    var live: Live? = null
        private set
    /** The viewfinder, when there is a camera. */
    var screen by mutableStateOf<Screen?>(null)
        private set
    /** The photos of the camera, when it is in that mode. */
    var transfer by mutableStateOf<Transfer?>(null)
        private set
    /** Which way it is changing. */
    var toCard by mutableStateOf(false)
        private set
    /** Whether images arrive. */
    var images = false
        private set

    @Volatile
    private var round = 0
    @Volatile
    private var opening: Contact? = null
    private var hidden = false
    /** The address of the camera of this session. */
    private var host = ""
    private var readyAt = 0L
    /** What was chosen before it left, to be chosen again. */
    private var before: Map<Setting, String> = emptyMap()
    /** How many times it left soon after it came. */
    private var times = 0

    private fun say(text: String) {
        screen?.finder?.say(text)
        transfer?.say(text)
    }

    // ------------------------------------------------------------------- connection

    fun connect() {
        quit("")
        times = 0
        val now = ++round
        step = Step.SEARCH
        locate()
        inThread("connect", true) { open(now) }
    }

    private fun go(now: Int, to: Step) = onMain {
        if (now == round) {
            step = to
        }
    }

    private fun open(now: Int) {
        var found: Found? = null
        var why = ""
        var host = ""
        try {
            val phone = search(now)
            host = Phone.camera(phone)
            go(now, Step.CONTACT)
            found = greet(now, host, phone)
        } catch (e: Stop) {
            why = e.text
        } catch (e: IOException) {
            Log.d("connect: $e")
            why = explain(e)
        }
        val result = found
        onMain {
            if (now != round) {
                result?.close()
            } else if (result == null) {
                quit(why)
            } else {
                begin(result, host)
            }
        }
    }

    /**
     * Until there is a camera, then the address of the phone on its network. Also as long as the
     * person has not allowed the app to use the local network, or joins the right one.
     */
    private fun search(now: Int): String {
        val start = nanoTime()
        var before = ""
        while (now == round) {
            val phone = Phone.address()
            if (phone != null) {
                val host = Phone.camera(phone)
                if (phone != before) {
                    Log.d("search: $host from $phone")
                    before = phone
                }
                try {
                    Contact.probe(host)
                    return phone
                } catch (e: IOException) {
                    if (nanoTime() - start > SEARCH_MS * 1000000L) {
                        Log.d("search: $e")
                    }
                }
            }
            val ms = (nanoTime() - start) / 1000000
            if (ms > SEARCH_MS) {
                throw Stop(if (phone == null) tr("L'iPhone n'est sur aucun Wi-Fi. Rejoins celui de l'appareil photo dans Réglages > Wi-Fi.",
                        "The iPhone is on no Wi-Fi. Join the one of the camera in Settings > Wi-Fi.")
                    else tr("Aucun appareil trouvé. Vérifie que « Remote Viewfinder » ou « MobileLink » est ouvert sur l'appareil photo, que l'iPhone est sur son Wi-Fi, " +
                        "et que l'app a droit au réseau local dans Réglages > Apps > NX Remote.",
                        "No camera found. Check that “Remote Viewfinder” or “MobileLink” is open on the camera, that the iPhone is on its Wi-Fi, " +
                        "and that the app may use the local network in Settings > Apps > NX Remote."))
            }
            if (ms > DOUBT_MS) {
                go(now, Step.DOUBT)
            }
            sleep(700)
        }
        throw Stop("")
    }

    private fun progress(now: Int) = object : Contact.Progress {
        override fun waitingForPermission() = go(now, Step.PERMISSION)
    }

    /** What the camera is ready for: its viewfinder, or its photos. */
    private class Found(val contact: Contact, val camera: Camera?, val push: Push?, val hands: Hands) {
        /** Nobody wants it any more. */
        fun close() {
            if (camera != null) camera.close(true) else if (push != null) push.close(true) else Album(contact).close(true)
        }
    }

    private fun greet(now: Int, host: String, phone: String): Found {
        var why = IOException("stopped")
        for (time in 0 until 2) {
            if (now != round) {
                break
            }
            val contact = Contact(host, phone, Phone.id())
            opening = contact
            try {
                contact.open(progress(now))
                Log.d("connected: ${contact.name()}, ${contact.mode()}")
                val hands = Hands()
                if (contact.mode() == Contact.Mode.VIEWFINDER) {
                    return Found(contact, Camera.connect(contact), null, hands)
                }
                if (contact.mode() == Contact.Mode.PUSH) {
                    val push = Push(contact)
                    try {
                        push.start(hands.copier)
                    } catch (e: IOException) {
                        push.close(false)
                        throw e
                    }
                    return Found(contact, null, push, hands)
                }
                return Found(contact, null, null, hands)
            } catch (e: IOException) {
                Log.d("connect: $e")
                why = e
                if (e is Contact.Refused) {
                    break
                }
            } finally {
                opening = null
            }
        }
        throw why
    }

    private fun explain(e: IOException): String = when ((e as? Contact.Refused)?.reason) {
        Contact.Refused.OTHER_MODE, Contact.Refused.NO_MODE -> tr("L'appareil photo n'est pas dans le bon mode. Ouvre « Remote Viewfinder » ou « MobileLink » et réessaie.",
                "The camera is not in the right mode. Open “Remote Viewfinder” or “MobileLink” and try again.")
        Contact.Refused.NOT_ALLOWED -> tr("L'appareil photo n'a pas autorisé cet iPhone. Réessaie et accepte sur son écran.",
                "The camera did not allow this iPhone. Try again and accept on its screen.")
        Contact.Refused.OTHER_PHONE -> tr("Un autre téléphone est déjà relié à l'appareil photo.", "Another phone is already connected to the camera.")
        else -> tr("L'appareil photo n'a pas répondu. Relance son mode Wi-Fi et réessaie.", "The camera did not answer. Start its Wi-Fi mode again and retry.")
    }

    private fun begin(f: Found, host: String) {
        this.host = host
        contact = f.contact
        readyAt = nanoTime()
        reason = ""
        UIApplication.sharedApplication.idleTimerDisabled = true
        val c = f.camera
        if (c != null) {
            camera = c
            c.wantPhotos(true)
            size(c)
            show(c)
            c.start(this)
            live?.start()
            listen(c)
        } else {
            photos(f)
        }
        step = Step.READY
        locate()
    }

    /** The position is of use for the photos to come. */
    private fun locate() = Locator.run(step != Step.NONE && transfer == null)

    /** Its viewfinder, on the screen. The live view still has to be started. */
    private fun show(c: Camera) {
        val l = Live(c, { on -> onMain { shows(c, on) } }, { mask, w, h -> onMain { if (camera === c) screen?.contours(mask, w, h) } }, { onMain { if (camera === c) say(tr("Pas d'image : relance le Wi-Fi de l'appareil", "No image: start the Wi-Fi of the camera again")) } }, { onMain { if (camera === c) weak() } })
        live = l
        screen = Screen(this, c, l)
    }

    /** The photos on its card, or those it sends. */
    private fun photos(f: Found) {
        val album = if (f.push == null) Album(f.contact) else null
        val t = Transfer(this, f.hands, album, f.push, f.contact.name())
        transfer = t
        album?.start(object : Album.Listener {
            override fun found(more: List<Album.Item>, all: Boolean) = onMain { t.card.found(more, all) }

            override fun failed(detail: String) {
                Log.d("album: $detail")
                found(emptyList(), true) // what was read can still be copied
            }

            override fun gone(detail: String) = onMain {
                if (transfer === t && step == Step.READY) {
                    Log.d("gone: $detail")
                    quit(if (t.running()) tr("L'appareil photo a coupé la liaison pendant la copie. Relance « MobileLink » pour copier le reste.",
                            "The camera closed the link during the copy. Start “MobileLink” again to copy the rest.")
                        else tr("L'appareil photo a coupé la liaison.", "The camera closed the link."))
                }
            }
        })
    }

    // -------------------------------------------------------------- the other mode

    /** Whether the camera can go from its viewfinder to the photos on its card, and back, without being touched. */
    fun switches(): Boolean = contact?.switches() == true

    /** From the one to the other. */
    fun change() {
        val there = contact ?: return
        if (step != Step.READY || !there.switches()) {
            return
        }
        val viewfinder = camera
        val album = transfer?.album
        toCard = viewfinder != null
        step = Step.CHANGING
        hide()
        transfer?.stop()
        val now = round
        inThread("change", true) {
            var changed = false
            var ready: Camera? = null
            var why: IOException? = null
            try {
                if (viewfinder != null) {
                    sleep(CLOSED_MS)
                    viewfinder.change()
                } else {
                    album?.change()
                }
                changed = true
                there.again(progress(now))
                Log.d("changed: ${there.mode()}")
                if (viewfinder == null) {
                    ready = Camera.connect(there)
                }
            } catch (e: IOException) {
                Log.d("change: $e")
                why = e
                if (changed) {
                    there.close(false)
                }
            }
            val opened = ready
            val done = changed
            val failure = why
            onMain {
                if (now != round) {
                    if (failure == null) {
                        Found(there, opened, null, Hands()).close()
                    }
                } else if (failure == null) {
                    round++ // the session before has nothing more to say
                    camera = null
                    leaveTransfer()
                    begin(Found(there, opened, null, Hands()), host)
                } else {
                    stayed(failure, done, there, viewfinder)
                }
            }
        }
    }

    private fun stayed(why: IOException, changed: Boolean, there: Contact, viewfinder: Camera?) {
        if (changed || why !is Contact.Refused) {
            camera = null // its contact is closed already
            leaveTransfer()
            connect()
        } else if (there.left() || viewfinder?.gone() == true) {
            connect()
        } else {
            if (viewfinder != null) {
                show(viewfinder)
                live?.start()
            }
            step = Step.READY
            say(if (viewfinder == null) tr("L'appareil photo n'a pas ouvert le viseur. Vérifie son objectif.", "The camera did not open the viewfinder. Check its lens.")
                else tr("L'appareil photo n'a pas ouvert les photos de sa carte.", "The camera did not open the photos on its card."))
        }
    }

    private fun leaveTransfer() {
        transfer?.leaveTo()
        transfer = null
    }

    /** The live view closes, and the camera stays. */
    private fun hide() {
        live?.close()
        screen?.finder?.close()
        live = null
        screen = null
        images = false
    }

    private var advised = false

    /** Said once, as the person may not want to. The options tell more. */
    private fun weak() {
        if (!advised) {
            advised = true
            screen?.finder?.say(tr("Image saccadée ? Coupe AirDrop et le Bluetooth", "Choppy image? Turn off AirDrop and Bluetooth"), 8000)
        }
    }

    private fun shows(c: Camera, on: Boolean) {
        if (camera !== c) {
            return
        }
        if (on && !settled) {
            settled = true
            c.settle()
            // chosen while the live view was opening, the mode once left an NX3000 without images
            if (before.isNotEmpty()) {
                c.choose(before)
                before = emptyMap()
            }
        }
        images = on
        if (!on) {
            screen?.contours(null, 0, 0)
        }
        screen?.finder?.resized()
        screen?.finder?.refresh()
    }

    private var settled = false

    /** The camera only speaks to the phone for some minutes after it was asked to. */
    private fun listen(c: Camera): Unit = after(TICK_MS) {
        if (camera === c) {
            c.keepListening()
            listen(c)
        }
    }

    /** Ends what there is. why: for the person, "" when it is wanted. */
    fun quit(why: String) {
        end(true)
        before = emptyMap()
        step = Step.NONE
        locate()
        reason = why
        UIApplication.sharedApplication.idleTimerDisabled = false
    }

    private fun end(goodbye: Boolean) {
        round++
        opening?.let { inThread("give up", true) { it.giveUp() } }
        hide()
        camera?.close(goodbye)
        transfer?.close(goodbye)
        camera = null
        contact = null
        transfer = null
        settled = false
    }

    // ----------------------------------------------------------------------- return

    /** An NX3000 sometimes leaves while it focuses. It is often there again some seconds later. */
    private fun lost(detail: String) {
        val left = camera ?: return
        times = if (nanoTime() - readyAt < SHORT_MS * 1000000L) times + 1 else 1
        before = before + left.choices() // it may have left before they were chosen again
        end(false)
        if (times > TIMES) {
            Log.d("back: it left $times times")
            quit(tr("L'appareil photo ferme la liaison à chaque fois. Relance « Remote Viewfinder » et réessaie.",
                    "The camera closes the link each time. Start “Remote Viewfinder” again and retry."))
            return
        }
        Log.d("back: waits for it, $detail")
        step = Step.AWAY
        val now = round
        val at = host
        inThread("back", true) { waitFor(now, at) }
    }

    private fun waitFor(now: Int, host: String) {
        val start = nanoTime()
        val end = start + BACK_MS * 1000000L
        var network = true
        sleep(CLOSES_MS)
        while (now == round && nanoTime() < end) {
            val phone = Phone.address()
            val there = phone != null && Phone.camera(phone) == host // or else it is on another network, and that is not the camera
            if (there != network) {
                Log.d("back: " + if (there) "on its network again" else "no longer on its network")
                network = there
            }
            if (phone != null && there) {
                try {
                    Contact.probe(host)
                    val f = greet(now, host, phone)
                    Log.d("back: after ${(nanoTime() - start) / 1000000000} s")
                    onMain {
                        if (now != round) {
                            f.close()
                        } else {
                            begin(f, host)
                            say(tr("Liaison reprise", "Connected again"))
                        }
                    }
                    return
                } catch (e: IOException) {
                    go(now, Step.AWAY)
                    val refused = (e as? Contact.Refused)?.reason
                    if (refused == Contact.Refused.NOT_ALLOWED || refused == Contact.Refused.OTHER_PHONE) {
                        onMain { if (now == round) quit(explain(e)) }
                        return
                    }
                } catch (e: Stop) {
                    onMain { if (now == round) quit(e.text) }
                    return
                }
            }
            sleep(1000)
        }
        onMain {
            if (now == round) {
                quit(tr("L'appareil photo n'est pas revenu. Relance « Remote Viewfinder », rejoins son Wi-Fi et appuie sur Connecter.",
                        "The camera did not come back. Start “Remote Viewfinder” again, join its Wi-Fi and tap Connect."))
            }
        }
    }

    // ------------------------------------------------------------------- background

    private var task = UIBackgroundTaskInvalid

    /** The system stops the app soon after this: the camera has to hear goodbye before. */
    fun hidden() {
        if (step == Step.NONE || step == Step.AWAY) {
            return // the person may only be choosing the Wi-Fi of the camera again
        }
        hidden = true
        task = UIApplication.sharedApplication.beginBackgroundTaskWithExpirationHandler { leave() }
        after(AWAY_MS) { leave() }
    }

    fun shown() {
        hidden = false
        rest()
        Store.refresh() // the person may have deleted some
    }

    private fun leave() {
        if (!hidden) {
            return
        }
        hidden = false
        Log.d("in the background: ends")
        quit(if (transfer?.running() == true) tr("La copie s'est arrêtée parce que l'app n'était plus à l'écran. Reconnecte-toi pour copier le reste.",
                "The copy stopped because the app was no longer on the screen. Connect again to copy the rest.")
            else tr("La liaison s'est arrêtée parce que l'app n'était plus à l'écran.", "The link ended because the app was no longer on the screen."))
        after(1500) { rest() }
    }

    private fun rest() {
        if (task != UIBackgroundTaskInvalid) {
            UIApplication.sharedApplication.endBackgroundTask(task)
            task = UIBackgroundTaskInvalid
        }
    }

    // ----------------------------------------------------------- camera, any thread

    override fun changed() {
        camera?.let { size(it) }
        onMain { screen?.finder?.refresh() }
    }

    /** A small copy is enough to look at a photo, but not to keep it. */
    private fun size(c: Camera) = c.wantSmall(!keeps(c))

    override fun reopen() {
        live?.reopen()
    }

    override fun liveView(allowed: Boolean) {
        live?.allow(allowed)
    }

    override fun taken(file: String) = Locator.taken(file)

    override fun coming(photo: Photo) {
        val b = autoreleasepool { image(photo.data)?.turned(photo.rotation)?.bitmap(REVIEW_SIDE, false) } ?: return
        val r = Viewfinder.Review(Bitmap(b), photo.name, photo.shutter, photo.aperture, photo.iso)
        onMain { screen?.finder?.coming(r) }
    }

    override fun photo(photo: Photo) {
        val c = camera ?: return
        val b = autoreleasepool { image(photo.data)?.bitmap(REVIEW_SIDE, false) }
        if (Locator.wanted()) {
            Locator.places.dated(photo.name, photo.date)
        }
        val place = Locator.of(photo.name, photo.date)
        val tagged = place?.let { Gps.tag(photo.data, photo.data.size, it) }
        val r = Viewfinder.Review(b?.let { Bitmap(it) }, photo.name, photo.shutter, photo.aperture, photo.iso, photo.name.uppercase().contains("SMALL"), place != null)
        if (keeps(c)) {
            if (tagged != null) {
                Log.d("photo: ${photo.name} with its position")
            }
            Store.save(photo.name, tagged ?: photo.data) { kept ->
                r.saved = kept
                r.notSaved = !kept
                screen?.redraw()
            }
        }
        if (b != null) {
            onMain { screen?.photo(r) }
        }
    }

    override fun failed(problem: Camera.Problem, detail: String) {
        Log.d("failed: $problem $detail")
        onMain { screen?.finder?.failed(problem) }
    }

    override fun gone(detail: String) {
        Log.d("gone: $detail")
        val now = round
        onMain {
            if (now == round && step != Step.CHANGING) {
                lost(detail)
            }
        }
    }

    /** Why it stops, for the person. */
    private class Stop(val text: String) : Exception(text)

    companion object {
        private const val SEARCH_MS = 40000
        private const val DOUBT_MS = 5000
        private const val TICK_MS = 10000
        /** The camera closes its network after its goodbye: it takes that long. */
        private const val CLOSES_MS = 4000L
        /** Its owner may have to start its mode again. */
        private const val BACK_MS = 180000
        /** It leaves again and again: how many times it is followed, when it stays for less than that. */
        private const val TIMES = 3
        private const val SHORT_MS = 20000
        /** Between the end of the live view and the change of mode. */
        private const val CLOSED_MS = 200L
        /** Enough for a photo as wide as the screen, and to look closer. */
        private const val REVIEW_SIDE = 2400
        /** The system gives about thirty seconds. */
        private const val AWAY_MS = 20000

        /** Whether photos are kept on the phone: the camera has a setting for it. */
        fun keeps(c: Camera): Boolean = c.state().values(Setting.STORAGE).isEmpty() || c.value(Setting.STORAGE).uppercase().contains("PHONE")

        fun after(ms: Int, block: () -> Unit) = dispatch_after(dispatch_time(DISPATCH_TIME_NOW, ms * 1000000L), dispatch_get_main_queue(), block)
    }
}
