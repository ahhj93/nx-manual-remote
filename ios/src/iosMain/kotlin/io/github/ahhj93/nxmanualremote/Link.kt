package io.github.ahhj93.nxmanualremote

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import io.github.ahhj93.nxmanualremote.Phone.onMain
import io.github.ahhj93.nxmanualremote.Phone.tr
import io.github.ahhj93.nxmanualremote.cam.Camera
import io.github.ahhj93.nxmanualremote.cam.Contact
import io.github.ahhj93.nxmanualremote.cam.IOException
import io.github.ahhj93.nxmanualremote.cam.Log
import io.github.ahhj93.nxmanualremote.cam.Photo
import io.github.ahhj93.nxmanualremote.cam.Setting
import io.github.ahhj93.nxmanualremote.cam.inThread
import io.github.ahhj93.nxmanualremote.cam.nanoTime
import io.github.ahhj93.nxmanualremote.cam.sleep
import kotlin.concurrent.Volatile
import org.jetbrains.skia.Image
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
    /** AWAY: the camera left, and is expected to come back. */
    enum class Step { NONE, SEARCH, CONTACT, PERMISSION, READY, AWAY }

    /** A photo just taken, on its way to the screen. */
    class Review(val photo: Photo, val image: ImageBitmap)

    var step by mutableStateOf(Step.NONE)
        private set
    /** Why the last connection ended. */
    var reason by mutableStateOf("")
        private set
    /** Changes with everything the camera says. */
    private var turn by mutableIntStateOf(0)
    var camera by mutableStateOf<Camera?>(null)
        private set
    var live by mutableStateOf<Live?>(null)
        private set
    /** Whether images arrive. */
    var images by mutableStateOf(false)
        private set
    var message by mutableStateOf("")
        private set
    var review by mutableStateOf<Review?>(null)
    var last by mutableStateOf<Review?>(null)
        private set

    @Volatile
    private var round = 0
    @Volatile
    private var opening: Contact? = null
    private var said = 0
    private var hidden = false
    /** The address of the camera of this session. */
    private var host = ""
    private var readyAt = 0L
    /** What was chosen before it left, to be chosen again. */
    private var before: Map<Setting, String> = emptyMap()
    /** How many times it left soon after it came. */
    private var times = 0

    /** Each part of the screen that shows something of the camera calls this, to be drawn again when it changes. */
    fun watch(): Int = turn

    fun say(text: String) {
        message = text
        val mine = ++said
        after(MESSAGE_MS) {
            if (mine == said) {
                message = ""
            }
        }
    }

    // ------------------------------------------------------------------- connection

    fun connect() {
        quit("")
        times = 0
        val now = ++round
        step = Step.SEARCH
        inThread("connect", true) { open(now) }
    }

    private fun go(now: Int, to: Step) = onMain {
        if (now == round) {
            step = to
        }
    }

    private fun open(now: Int) {
        var ready: Camera? = null
        var why = ""
        var host = ""
        try {
            val phone = Phone.address() ?: throw Stop(tr("L'iPhone n'est sur aucun Wi-Fi. Rejoins celui de l'appareil photo dans Réglages > Wi-Fi.",
                    "The iPhone is on no Wi-Fi. Join the one of the camera in Settings > Wi-Fi."))
            host = Phone.camera(phone)
            Log.d("search: $host from $phone")
            search(now, host)
            go(now, Step.CONTACT)
            ready = greet(now, host, phone)
        } catch (e: Stop) {
            why = e.text
        } catch (e: IOException) {
            Log.d("connect: $e")
            why = explain(e)
        }
        val camera = ready
        onMain {
            if (now != round) {
                camera?.close(true)
            } else if (camera == null) {
                quit(why)
            } else {
                start(camera, host)
            }
        }
    }

    /** Also as long as the person has not allowed the app to use the local network. */
    private fun search(now: Int, host: String) {
        val end = nanoTime() + SEARCH_MS * 1000000L
        while (now == round) {
            try {
                Contact.probe(host)
                return
            } catch (e: IOException) {
                if (nanoTime() > end) {
                    Log.d("search: $e")
                    throw Stop(tr("Aucun appareil trouvé. Vérifie que « Remote Viewfinder » est ouvert sur l'appareil photo, que l'iPhone est sur son Wi-Fi, " +
                            "et que l'app a droit au réseau local dans Réglages > Apps > NX Remote.",
                            "No camera found. Check that “Remote Viewfinder” is open on the camera, that the iPhone is on its Wi-Fi, " +
                            "and that the app may use the local network in Settings > Apps > NX Remote."))
                }
                sleep(700)
            }
        }
        throw Stop("")
    }

    private fun greet(now: Int, host: String, phone: String): Camera {
        var why = IOException("stopped")
        for (time in 0 until 2) {
            if (now != round) {
                break
            }
            val contact = Contact(host, phone, Phone.id())
            opening = contact
            try {
                contact.open(object : Contact.Progress {
                    override fun waitingForPermission() = go(now, Step.PERMISSION)
                })
                Log.d("connected: ${contact.name()}, ${contact.mode()}")
                if (contact.mode() != Contact.Mode.VIEWFINDER) {
                    contact.close(true)
                    throw Stop(tr("Sur l'iPhone, l'app ne copie pas encore les photos. Choisis « Remote Viewfinder » sur l'appareil photo.",
                            "On the iPhone, the app does not copy photos yet. Choose “Remote Viewfinder” on the camera."))
                }
                return Camera.connect(contact)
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
        Contact.Refused.OTHER_MODE, Contact.Refused.NO_MODE -> tr("L'appareil photo n'est pas dans le bon mode. Ouvre « Remote Viewfinder » et réessaie.",
                "The camera is not in the right mode. Open “Remote Viewfinder” and try again.")
        Contact.Refused.NOT_ALLOWED -> tr("L'appareil photo n'a pas autorisé cet iPhone. Réessaie et accepte sur son écran.",
                "The camera did not allow this iPhone. Try again and accept on its screen.")
        Contact.Refused.OTHER_PHONE -> tr("Un autre téléphone est déjà relié à l'appareil photo.", "Another phone is already connected to the camera.")
        else -> tr("L'appareil photo n'a pas répondu. Relance son mode Wi-Fi et réessaie.", "The camera did not answer. Start its Wi-Fi mode again and retry.")
    }

    private fun start(c: Camera, host: String) {
        camera = c
        this.host = host
        readyAt = nanoTime()
        c.wantPhotos(true)
        val l = Live(c, { on -> onMain { shows(c, on) } }, { onMain { if (camera === c) say(tr("Pas d'image : relance le Wi-Fi de l'appareil", "No image: start the Wi-Fi of the camera again")) } })
        live = l
        step = Step.READY
        reason = ""
        UIApplication.sharedApplication.idleTimerDisabled = true
        c.start(this)
        l.start()
        listen(c)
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
        reason = why
        UIApplication.sharedApplication.idleTimerDisabled = false
    }

    private fun end(goodbye: Boolean) {
        round++
        opening?.let { inThread("give up", true) { it.giveUp() } }
        live?.close()
        camera?.close(goodbye)
        live = null
        camera = null
        images = false
        settled = false
        review = null
        opened = null
        message = ""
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
                    go(now, Step.CONTACT)
                    val c = greet(now, host, phone)
                    Log.d("back: after ${(nanoTime() - start) / 1000000000} s")
                    onMain {
                        if (now != round) {
                            c.close(true)
                        } else {
                            start(c, host)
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
    }

    private fun leave() {
        if (!hidden) {
            return
        }
        hidden = false
        Log.d("in the background: ends")
        quit(tr("La liaison s'est arrêtée parce que l'app n'était plus à l'écran.", "The link ended because the app was no longer on the screen."))
        after(1500) { rest() }
    }

    private fun rest() {
        if (task != UIBackgroundTaskInvalid) {
            UIApplication.sharedApplication.endBackgroundTask(task)
            task = UIBackgroundTaskInvalid
        }
    }

    // ----------------------------------------------------------- camera, any thread

    override fun changed() = onMain { turn++ }

    override fun reopen() {
        live?.reopen()
    }

    override fun liveView(allowed: Boolean) {
        live?.allow(allowed)
    }

    override fun taken(file: String) {
    }

    override fun photo(photo: Photo) {
        val image = try {
            Image.makeFromEncoded(photo.data).toComposeImageBitmap()
        } catch (e: Exception) {
            Log.d("photo: $e")
            return
        }
        onMain {
            if (camera != null) {
                val r = Review(photo, image)
                last = r
                review = r
                after(REVIEW_MS) {
                    if (review === r) {
                        review = null
                    }
                }
            }
        }
    }

    override fun failed(problem: Camera.Problem, detail: String) {
        Log.d("failed: $problem $detail")
        onMain {
            say(when (problem) {
                Camera.Problem.FOCUS -> tr("Mise au point impossible", "Could not focus")
                Camera.Problem.SHOT -> tr("L'appareil n'a pas pris la photo", "The camera did not take the photo")
                Camera.Problem.MOVIE -> tr("L'appareil a refusé la vidéo", "The camera refused the movie")
                Camera.Problem.RAW_NOT_SENT -> tr("Photo prise. L'appareil n'envoie pas les fichiers RAW.", "Photo taken. The camera does not send RAW files.")
                Camera.Problem.NO_PHOTO -> tr("Photo prise, mais elle n'est pas arrivée ici", "Photo taken, but it did not arrive here")
                Camera.Problem.NO_ANSWER -> tr("L'appareil ne répond pas", "The camera does not answer")
                Camera.Problem.SETTING -> tr("L'appareil a refusé ce réglage", "The camera refused this setting")
            })
        }
    }

    override fun gone(detail: String) {
        Log.d("gone: $detail")
        val now = round
        onMain {
            if (now == round) {
                lost(detail)
            }
        }
    }

    /** Why it stops, for the person. */
    private class Stop(val text: String) : Exception(text)

    companion object {
        private const val SEARCH_MS = 25000
        private const val TICK_MS = 10000
        private const val MESSAGE_MS = 3500
        private const val REVIEW_MS = 4000
        /** The camera closes its network after its goodbye: it takes that long. */
        private const val CLOSES_MS = 4000L
        /** Its owner may have to start its mode again. */
        private const val BACK_MS = 180000
        /** It leaves again and again: how many times it is followed, when it stays for less than that. */
        private const val TIMES = 3
        private const val SHORT_MS = 20000
        /** The system gives about thirty seconds. */
        private const val AWAY_MS = 20000

        fun after(ms: Int, block: () -> Unit) = dispatch_after(dispatch_time(DISPATCH_TIME_NOW, ms * 1000000L), dispatch_get_main_queue(), block)
    }
}
