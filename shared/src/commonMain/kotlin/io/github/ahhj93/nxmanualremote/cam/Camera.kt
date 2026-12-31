package io.github.ahhj93.nxmanualremote.cam

import kotlin.concurrent.Volatile

/**
 * A session with a camera in Remote Viewfinder mode. See docs/PROTOCOL.md.
 *
 * Commands are sent one at a time from one thread. The listener is called from
 * any thread.
 */
class Camera private constructor(private val contact: Contact) {
    interface Listener {
        /** Something of the state, the phase or the focus changed. */
        fun changed()

        /** The live view must be opened again: its size or its ratio changed. */
        fun reopen()

        /** The live view may not be opened nor closed while the camera takes a photo. */
        fun liveView(allowed: Boolean)

        /** The camera took a photo, "SAM_8842.JPG", that is not always sent. Or a burst: "". */
        fun taken(file: String)

        /** Where the phone is, for the photo that is about to be taken, or null. */
        fun place(): Position?

        /** That photo is on its way: this is the small image it carries. It takes a while when the Wi-Fi is weak. */
        fun coming(photo: Photo)

        fun photo(photo: Photo)

        fun failed(problem: Problem, detail: String)

        /** The camera is no longer there. */
        fun gone(detail: String)
    }

    enum class Phase { READY, FOCUSING, FOCUSED, COUNTDOWN, SHOOTING, BURST, RECORDING }

    enum class Focus { NONE, BUSY, GOOD, BAD }

    enum class Problem { SETTING, FOCUS, SHOT, NO_PHOTO, RAW_NOT_SENT, MOVIE, NO_ANSWER }

    private val lock = Monitor()
    private val state = State()
    /** For the three that follow. */
    private val wishes = Monitor()
    /** What was asked and not answered yet. */
    private val asked = HashMap<Setting, String>()
    /** Which call of set() is the last one for each. */
    private val turns = HashMap<Setting, Any>()
    /** What was chosen in this session. */
    private val choices = HashMap<Setting, String>()
    private val worker = Worker("camera")
    private val stamp = Stamp(Stamp.Way.values().filter {
        if (it == Stamp.Way.STATE) contact.takes("GetInfomation", "GPSINFO") else contact.takes("ShotWithGPS", "GPSINFO")
    })

    @Volatile
    private var listener: Listener? = null
    @Volatile
    private var closed = false
    @Volatile
    private var gone = false
    /** The contact goes on without this session. */
    @Volatile
    private var handedOver = false
    @Volatile
    private var phase = Phase.READY
    @Volatile
    private var flashMoved = false
    @Volatile
    private var focus = Focus.NONE
    /** In percent of the photo. */
    @Volatile
    private var focusX = 50
    @Volatile
    private var focusY = 50
    @Volatile
    private var countdown = 0
    @Volatile
    private var recordingSince = 0L
    @Volatile
    private var pending = 0
    @Volatile
    private var held = false
    @Volatile
    private var cancelled = false
    @Volatile
    private var wantPhoto = true
    @Volatile
    private var small = false
    /** This camera makes none. */
    private var noSmall = false
    /** How much of the last photo is here, in percent, or -1. */
    @Volatile
    private var loading = -1
    @Volatile
    private var skip = false
    private var silent = 0
    @Volatile
    private var taps = 0
    @Volatile
    private var blurredAt = 0L
    @Volatile
    private var zooming = false

    // -------------------------------------------------------------------- connection

    private fun keep(values: Map<String, String>) {
        var some = false
        val flash = state.flashOff()
        // the first event names everything, but says 0 for what it does not know yet
        val first = "SystemUpdateID" in values
        for ((name, value) in values) {
            if (!first || name != "RVF_FOCUS_STATUS") {
                some = state.put(name, value) || some
            }
        }
        if (flash != state.flashOff()) {
            flashMoved = true
            readFlash()
        }
        if (some) {
            changed()
        }
    }

    /** A flash was put on the camera or taken off it: only the camera knows what it does then. */
    private fun readFlash() {
        if (!flashMoved || phase != Phase.READY) {
            return // later
        }
        queue(Problem.SETTING) {
            if (flashMoved && phase == Phase.READY) {
                flashMoved = false
                evenRefused("flash") { refresh() }
                Log.d("flash: " + flashNow())
            }
        }
    }

    private fun flashNow(): String = if (state.noFlash()) "none" else state.current(Setting.FLASH)

    /** place: where the phone is, which the camera is told at the same time. */
    private fun refresh(place: Position? = listener?.place()) {
        val told = Stamp.text(tryState)
        val answer = try {
            call("GetInfomation", READ_MS, "GPSINFO", told)
        } catch (e: Contact.Fault) {
            if (e.status == GONE || told == Stamp.UNKNOWN) {
                throw e
            }
            Log.d("TEST: the camera refuses the position with its state: ${e.message}")
            call("GetInfomation", READ_MS, "GPSINFO", Stamp.UNKNOWN)
        }
        state.read(answer, contact.name())
        Log.d("state: version ${state.version()}, mode ${state.current(Setting.MODE)}, ${state.streamUrl()}, flash ${flashNow()}, ${zoomed()}")
    }

    /** The widest aperture tells how far a zoom lens with a variable one is zoomed in. */
    private fun zoomed(): String = "widest aperture ${state.values(Setting.APERTURE).firstOrNull() ?: "unknown"} in ${state.current(Setting.MODE)}"

    /** From now on the listener is told what happens. */
    fun start(l: Listener) {
        listener = l
        if (gone) {
            l.gone("")
        }
    }

    /**
     * Asks the camera for the photos on its card, after the commands already given. Takes a
     * while, with the live view closed. The contact then goes on without this session; or
     * with it, when this is refused.
     */
    fun change() {
        val turn = Monitor()
        var done = false
        var failure: Exception? = null
        val accepted = worker.execute {
            var e: Exception? = null
            try {
                contact.change(Contact.Mode.ALBUM)
                handedOver = true
            } catch (x: Exception) {
                e = x
            }
            turn.hold {
                failure = e
                done = true
                turn.wake()
            }
        }
        if (!accepted) {
            throw IOException("closed")
        }
        val e = turn.hold {
            while (!done) {
                turn.pause(60000)
            }
            failure
        }
        if (e != null) {
            throw if (e is IOException) e else IOException(e.toString())
        }
        close(false)
        worker.await(4000)
    }

    /** The camera said that it leaves. */
    fun gone(): Boolean = gone

    /** Ends the session. goodbye: the camera may leave the mode. */
    fun close(goodbye: Boolean) {
        if (closed) {
            return
        }
        closed = true
        held = false
        cancelled = true
        zooming = false
        listener = null
        if (!handedOver) {
            contact.giveUp()
        }
        val recording = phase == Phase.RECORDING
        worker.execute { end(goodbye, recording) }
        worker.shutdown()
    }

    private fun end(goodbye: Boolean, recording: Boolean) {
        try {
            if (!gone && recording) {
                call("StopRecord", READ_MS)
            }
        } catch (e: IOException) {
            Log.d("end: $e")
        } finally {
            if (!handedOver) {
                contact.close(goodbye && !gone)
            }
            Log.d("session closed")
        }
    }

    // ------------------------------------------------------------------------ state

    fun state(): State = state

    fun name(): String = contact.name()

    fun phase(): Phase = phase

    fun focus(): Focus = focus

    fun focusX(): Int = focusX

    fun focusY(): Int = focusY

    /** Seconds left before the photo. */
    fun countdown(): Int = countdown

    /** Seconds of movie recorded so far. */
    fun recorded(): Int = if (phase == Phase.RECORDING) ((nanoTime() - recordingSince) / 1000000000L).toInt() else 0

    /** The camera has not answered the last command yet. */
    fun working(): Boolean = pending > 0

    fun can(action: String): Boolean = contact.can(action)

    /** Whether the user can choose it, sometimes: some values depend on the mode. */
    fun has(s: Setting): Boolean = can(s.action) && (state.values(s).size > 1 || can(Setting.MODE.action)) || s == Setting.DRIVE

    /** One of the models with every exposure setting, that also like to be told goodbye. */
    fun recent(): Boolean = contact.talks()

    /** Not the interchangeable lenses of 2012: these declare a zoom that only a hand can turn. */
    fun zooms(): Boolean = state.powerZoom() && (can("StartZoom") && can("StopZoom") || can("ZoomIN") && can("ZoomOUT"))
        && !BY_HAND.containsMatchIn(contact.name())

    /** {host, port, path} of the live view now. */
    fun stream(): Array<String> {
        val at = Http.split(state.streamUrl(), contact.host, 7679)
        return arrayOf(at.host, at.port.toString(), at.path)
    }

    /** Whether each photo is wanted on the phone, to be shown or kept. */
    fun wantPhotos(on: Boolean) {
        wantPhoto = on
    }

    /** When they are only shown: a small copy is enough, if the camera makes one. */
    fun wantSmall(on: Boolean) {
        small = on
    }

    // --------------------------------------------------------------------- commands

    /** One line of work at a time. */
    private fun queue(problem: Problem, job: () -> Unit) {
        if (closed) {
            return
        }
        lock.hold { pending++ }
        changed()
        val accepted = worker.execute {
            try {
                if (!closed) {
                    job()
                }
            } catch (e: Contact.Fault) {
                Log.d("$problem: ${e.message}")
                if (e.status == GONE) {
                    leave(GONE.toString())
                } else {
                    failed(problem, e.message.toString())
                }
            } catch (e: IOException) {
                Log.d("$problem: $e")
                if (++silent >= 2) {
                    leave(e.toString())
                } else {
                    failed(Problem.NO_ANSWER, e.toString())
                }
            } catch (e: RuntimeException) {
                Log.d("$problem: $e")
                failed(problem, e.toString())
            } finally {
                lock.hold { pending-- }
                changed()
            }
        }
        if (!accepted) {
            Log.d("closed: $problem")
        }
    }

    /** The value of a setting, or the one it will have once the camera has answered. */
    fun value(s: Setting): String = wishes.hold { asked[s] } ?: state.current(s)

    fun set(s: Setting, value: String) {
        val turn = wishes.hold {
            asked[s] = value
            Any().also { turns[s] = it }
        }
        queue(Problem.SETTING) {
            // unless another value was chosen since
            if (wishes.hold { turns[s] === turn }) {
                try {
                    choose(s, value)
                } finally {
                    wishes.hold {
                        if (turns[s] === turn) {
                            turns.remove(s)
                            asked.remove(s)
                        }
                    }
                }
            }
        }
    }

    private fun choose(s: Setting, value: String) {
        if (can(s.action)) {
            val answer = call(s.action, READ_MS, s.argument, value)
            state.set(s, value)
            var reopen = s == Setting.STREAM
            for (e in answer.children) {
                if (e.name == "GETINFORMATIONRESULT") {
                    state.read(answer, contact.name())
                } else if (e.name == "RatioChangeStatus") {
                    reopen = reopen || Xml.text(e) == "1"
                } else {
                    state.put(e.name, Xml.text(e))
                }
            }
            if (reopen) {
                listener?.reopen()
            }
        } else {
            state.set(s, value) // only for this app
        }
        wishes.hold { choices[s] = value }
    }

    /** What was chosen here, for the session that comes after this one. It starts with the mode, on which the others depend. */
    fun choices(): Map<Setting, String> = inOrder(wishes.hold { HashMap(choices) })

    private fun inOrder(all: Map<Setting, String>): Map<Setting, String> = all.entries.sortedBy { it.key.ordinal }.associate { it.key to it.value }

    /**
     * Chooses the same again, as a camera that left starts with other settings. What it does
     * not offer any more is left out.
     */
    fun choose(before: Map<Setting, String>) {
        val all = inOrder(before)
        queue(Problem.SETTING) {
            for ((s, value) in all) {
                if (state.available(s) && value in state.values(s) && value != state.current(s)) {
                    evenRefused("again") { choose(s, value) }
                }
            }
            wishes.hold {
                for ((s, value) in all) {
                    if (s !in choices) {
                        choices[s] = value
                    }
                }
            }
        }
    }

    /** Asks the camera whether it is still there, and for its state. */
    fun check() {
        if (phase == Phase.READY && pending == 0) {
            queue(Problem.SETTING) { refresh() }
        }
    }

    /** The phone is somewhere else, or does not know any more. */
    fun moved() {
        if (false && phase == Phase.READY) {
            queue(Problem.SETTING) { tell(listener?.place()) }
        }
    }

    /** Tells the camera where the photos are taken, when it does not know it yet. */
    private fun tell(p: Position?) {
        if (stamp.old(p)) {
            evenRefused("place") { refresh(p) }
        }
    }

    /** From time to time: the events stop when nobody asks for them again. */
    fun keepListening() {
        if (contact.listensNoLonger() && phase == Phase.READY && pending == 0) {
            queue(Problem.SETTING) { contact.keepListening() }
        }
    }

    /** Once the live view runs. */
    fun settle() {
        if (can("ReleaseSelfTimer")) {
            queue(Problem.SETTING) { letGo() }
        }
    }

    /** Where the next photo will be focused, in percent of the photo. */
    fun focusPoint(x: Int, y: Int) {
        focusX = x
        focusY = y
    }

    /** Focuses there now, in percent of the photo. */
    fun focusAt(x: Int, y: Int) {
        if (phase != Phase.READY || state.manualFocus()) {
            return
        }
        focusPoint(x, y)
        val option = state.current(Setting.TOUCH).uppercase().replace(" ", "")
        val only = option == "AFPOINT"
        val action = if (only && can("touchAFPoint")) "touchAFPoint" else "touchAF"
        if (option == "OFF" || !can(action)) {
            return
        }
        focus = if (only) Focus.NONE else Focus.BUSY
        val tap = lock.hold { ++taps }
        queue(Problem.FOCUS) {
            if (tap == taps) { // or else another place was touched since
                focus = if (only) Focus.NONE else Focus.BUSY // the one before may have ended since the touch
                Log.d("focus: " + zoomed())
                try {
                    val answer = call(action, READ_MS, "AFPOSITION", "${x}x$y")
                    if (!only) {
                        focus = if (byHand(answer)) Focus.NONE else if (failed(answer)) Focus.BAD else Focus.GOOD
                        letGo()
                    }
                } catch (e: Contact.Fault) {
                    focus = Focus.BAD
                    throw e
                }
            }
        }
    }

    /** The lens was switched to manual focus: the camera takes the photo as it is. */
    private fun byHand(answer: Element): Boolean {
        if (!Xml.text(answer, "TOUCHAF_RESULT").equals("AF_MF", ignoreCase = true)) {
            return false
        }
        state.put("RVF_FOCUS_STATUS", "1")
        return true
    }

    private fun failed(answer: Element): Boolean {
        val s = (Xml.text(answer, "TOUCHAF_RESULT") + Xml.text(answer, "AFSTATUS")).uppercase()
        return s.contains("FAIL") || s == "0"
    }

    /** The camera refuses when there is nothing to let go of. */
    private fun letGo() {
        if (can("ReleaseSelfTimer")) {
            evenRefused(null) { call("ReleaseSelfTimer", READ_MS, "RELEASETIMER", "0") }
        }
    }

    /** The live view is open but nothing comes: chooses the same stream again, which starts it again. */
    fun wake() {
        val stream = state.current(Setting.STREAM)
        if (!recent() || !can(Setting.STREAM.action) || stream.isEmpty() || phase != Phase.READY || pending > 0) {
            return
        }
        queue(Problem.SETTING) {
            try {
                keep(call(Setting.STREAM.action, READ_MS, Setting.STREAM.argument, stream))
            } catch (e: Contact.Fault) {
                Log.d("wake: ${e.message}")
            }
        }
    }

    /** The finger is on the release button. */
    fun press() {
        if (phase == Phase.COUNTDOWN) {
            cancelled = true // a second press stops the self-timer
            return
        }
        if (phase != Phase.READY && !skip) {
            return
        }
        skip = skip && loading >= 0
        held = true
        cancelled = false
        phase(Phase.FOCUSING)
        queue(Problem.SHOT) {
            phase(Phase.FOCUSING) // the photo before may just have ended
            try {
                shoot()
            } finally {
                countdown = 0
                if (focus == Focus.BAD) {
                    blurredAt = nanoTime()
                }
                focus = Focus.NONE
                phase(Phase.READY)
            }
        }
    }

    /** The finger left the release button. shoot: it was still on it. */
    fun release(shoot: Boolean) {
        if (!shoot) {
            cancelled = true
        }
        held = false
    }

    private fun shoot() {
        if (!state.manualFocus() && (can("touchAF") || can("MULTIAF") || can("AF"))) {
            focus = Focus.BUSY
            changed()
            var sharp: Boolean
            var byHand = false
            try {
                val answer = focusForPhoto()
                byHand = byHand(answer)
                sharp = !failed(answer)
            } catch (e: Contact.Fault) {
                sharp = false
                Log.d("focus: ${e.message}")
            }
            focus = if (byHand) Focus.NONE else if (sharp) Focus.GOOD else Focus.BAD
            // a compact takes the photo anyway, as with its own button
            if (!sharp && COMPACTS.none { contact.name().startsWith(it, ignoreCase = true) }) {
                letGo()
                failed(Problem.FOCUS, "")
                waitWhileHeld()
                return
            }
        }
        phase(Phase.FOCUSED)
        val drive = state.current(Setting.DRIVE).uppercase()
        if (drive.contains("CONTINUOUS") && can("StartShot")) {
            burst()
            return
        }
        waitWhileHeld()
        val seconds = seconds(drive)
        if (!cancelled && seconds > 0) {
            phase(Phase.COUNTDOWN)
            val end = nanoTime() + seconds * 1000000000L
            while (!cancelled && nanoTime() < end) {
                val left = ((end - nanoTime() + 999999999L) / 1000000000L).toInt()
                if (left != countdown) {
                    countdown = left
                    changed()
                }
                sleep(40)
            }
        }
        if (cancelled || closed) {
            letGo()
            return
        }
        phase(Phase.SHOOTING)
        takeOne()
    }

    private fun focusForPhoto(): Element {
        val area = state.current(Setting.AREA)
        if (can("touchAF") && !area.startsWith("MULTI", ignoreCase = true)) {
            return call("touchAF", READ_MS, "AFPOSITION", "${focusX}x$focusY")
        }
        return call(if (can("MULTIAF")) "MULTIAF" else "AF", READ_MS)
    }

    private fun waitWhileHeld() {
        val end = nanoTime() + HOLD_MS * 1000000L
        while (held && !cancelled && !closed && nanoTime() < end) {
            sleep(10)
        }
    }

    private fun takeOne() {
        val l = listener
        l?.liveView(false)
        try {
            tries++
            val both = tries % 2 == 0
            Log.d("TEST: photo $tries, " + if (both) "New York with the state, then Paris with ShotWithGPS" else "nothing with the state, then Paris with ShotWithGPS")
            tryState = if (both) NEW_YORK else null
            evenRefused("place") { refresh() }
            val place = PARIS
            val answer = shot(place)
            keep(answer)
            val url = Xml.text(answer, "AFSHOTRESULT")
            val quality = state.current(Setting.QUALITY).trimmed()
            Log.d("photo: $url, $quality, ${state.current(Setting.STORAGE)}")
            changed()
            if (l != null && url.isNotEmpty()) {
                l.taken(url.substring(url.lastIndexOf('/') + 1))
            }
            if (l == null || !wantPhoto) {
                return
            }
            if (quality.equals("RAW", ignoreCase = true)) {
                failed(Problem.RAW_NOT_SENT, "")
            } else if (!url.startsWith("http")) {
                failed(Problem.NO_PHOTO, "no address")
            } else {
                receive(l, url, place)
            }
        } finally {
            l?.liveView(true)
        }
    }

    private var tries = 0
    private var tryState: Position? = null
    private val PARIS = Position(48.8584, 2.2945, Double.NaN, Double.NaN, 0)
    private val NEW_YORK = Position(40.6892, -74.0445, Double.NaN, Double.NaN, 0)

    private fun shot(place: Position?): Element {
        if (place != null && contact.takes("ShotWithGPS", "GPSINFO")) {
            try {
                return call("ShotWithGPS", SHOT_MS, "GPSINFO", Stamp.text(place)).also {
                    if (!Xml.text(it, "AFSHOTRESULT").startsWith("http")) {
                        Log.d("TEST: ShotWithGPS does not say where the photo is")
                    }
                }
            } catch (e: Contact.Fault) {
                if (e.status == GONE) {
                    throw e
                }
                Log.d("TEST: ShotWithGPS refused: ${e.message}")
            }
        }
        Log.d("TEST: Shot instead")
        return call("Shot", SHOT_MS, "REQUESTIMAGE", "1", "GPSINFO", Stamp.UNKNOWN)
    }

    /** place: where it was taken, or null. */
    private fun receive(l: Listener, url: String, place: Position?) {
        val less = small && !noSmall || state.onlySmallPhotos()
        skip = false
        loading = 0
        changed()
        try {
            val p = Photo.download(url, less, object : Photo.Coming {
                override fun coming(got: Int, of: Int): Boolean {
                    val now = if (of > 0) (got * 100L / of).toInt() else 0
                    if (now / 2 != loading / 2) {
                        loading = now
                        changed()
                    }
                    return !skip && !closed
                }

                override fun small(photo: Photo) = l.coming(photo)

                override fun noSmall() {
                    noSmall = true
                }
            })
            loading = -1
            if (place != null) {
                val at = Gps.of(p.data)
                Log.d("TEST: in the JPEG ${p.name}: " + when {
                    at == null -> "no position"
                    Stamp.metres(at, PARIS) < 1000 -> "Paris"
                    Stamp.metres(at, NEW_YORK) < 1000 -> "New York"
                    else -> "another place"
                })
            }
            l.photo(p)
        } catch (e: Photo.Skipped) {
            Log.d("photo: ${e.message}")
        } catch (e: IOException) {
            failed(Problem.NO_PHOTO, e.message.toString())
        } finally {
            loading = -1
        }
    }

    /** How much of the photo that was just taken is here, in percent. -1: none is on its way. */
    fun loading(): Int = loading

    /** The one that is on its way is not wanted any more: it stays on the card, and press() takes another one. */
    fun skipPhoto() {
        if (loading >= 0) {
            skip = true
        }
    }

    private fun burst() {
        phase(Phase.BURST)
        val l = listener
        l?.liveView(false)
        try {
            call("StartShot", READ_MS)
            try {
                waitWhileHeld()
            } finally {
                keep(call("StopShot", SHOT_MS))
            }
            l?.taken("")
        } finally {
            l?.liveView(true)
        }
    }

    private fun keep(answer: Element) {
        for (e in answer.children) {
            state.put(e.name, Xml.text(e))
        }
    }

    /** Starts or ends a movie. */
    fun movie() {
        if (pending > 0) {
            return
        }
        if (phase == Phase.READY) {
            queue(Problem.MOVIE) {
                // the existing app chooses the stream again and opens it before each movie
                letGo()
                if (can(Setting.STREAM.action) && state.current(Setting.STREAM).isNotEmpty()) {
                    keep(call(Setting.STREAM.action, READ_MS, Setting.STREAM.argument, state.current(Setting.STREAM)))
                    val l = listener
                    if (l != null) {
                        l.reopen()
                        sleep(400)
                    }
                }
                keep(call("StartRecord", READ_MS))
                recordingSince = nanoTime()
                phase(Phase.RECORDING)
            }
        } else if (phase == Phase.RECORDING) {
            queue(Problem.MOVIE) {
                try {
                    keep(call("StopRecord", SHOT_MS))
                } finally {
                    phase(Phase.READY)
                }
            }
        }
    }

    /** closer: or else wider. on: from the moment a finger is on the button. */
    fun zoom(closer: Boolean, on: Boolean) {
        if (can("StartZoom")) {
            queue(Problem.SETTING) {
                keep(call(if (on) "StartZoom" else "StopZoom", READ_MS, "ZoomDirection", if (closer) "Tele" else "Wide"))
            }
            return
        }
        // the others move by one step at a time
        zooming = on
        if (on) {
            queue(Problem.SETTING) {
                val end = nanoTime() + 20000000000L
                do {
                    keep(call(if (closer) "ZoomIN" else "ZoomOUT", READ_MS))
                } while (zooming && !closed && nanoTime() < end)
            }
        }
    }

    // ------------------------------------------------------------------------- SOAP

    private fun call(action: String, readMs: Int, vararg given: String): Element {
        try {
            val answer = contact.call(action, readMs, *given)
            silent = 0
            return answer
        } catch (e: Contact.Fault) {
            silent = 0 // it is there, but does not want to
            throw e
        }
    }

    /** Goes on when the camera does not want to, unless it is no longer there. what: for the journal. */
    private inline fun evenRefused(what: String?, job: () -> Unit) {
        try {
            job()
        } catch (e: Contact.Fault) {
            if (e.status == GONE) {
                throw e
            }
            if (what != null) {
                Log.d("$what: ${e.message}")
            }
        }
    }

    // ----------------------------------------------------------------------- helpers

    private fun phase(p: Phase) {
        phase = p
        changed()
        readFlash()
    }

    private fun changed() {
        listener?.changed()
    }

    private fun failed(p: Problem, detail: String) {
        listener?.failed(p, detail)
    }

    private fun leave(detail: String) {
        val first = lock.hold {
            val was = gone
            gone = true
            !was
        }
        if (!first) {
            return
        }
        Log.d("gone: $detail")
        val afterFocus = focus == Focus.BAD || focus == Focus.BUSY || blurredAt != 0L && nanoTime() - blurredAt < 5000000000L
        held = false
        cancelled = true
        listener?.gone(if (afterFocus) LEFT_AFTER_FOCUS else detail)
    }

    companion object {
        private const val READ_MS = Contact.READ_MS
        /** An exposure of 30 s, then as much to reduce the noise. */
        private const val SHOT_MS = 90000
        private const val HOLD_MS = 60000
        /** What a camera that left its mode answers. */
        private const val GONE = 404
        /** Given to gone(): the camera does this in the dark. */
        const val LEFT_AFTER_FOCUS = "focus"

        private val BY_HAND = Regex("^NX(20|210|1000|1100)\\b", RegexOption.IGNORE_CASE)
        private val COMPACTS = arrayOf("WB", "ST", "DV", "EX", "MV")

        /** The contact is closed when this fails. place: where the phone is, when it is known already. */
        fun connect(contact: Contact, place: Position? = null): Camera {
            val c = Camera(contact)
            try {
                contact.watch(object : Contact.Listener {
                    override fun told(values: Map<String, String>) = c.keep(values)

                    override fun left(detail: String) = c.leave(detail)
                })
                c.refresh(place)
                if (!c.can(Setting.DRIVE.action)) {
                    // the phone counts anyway, so it can offer the self-timer when the camera does not
                    c.state.offer(Setting.DRIVE, listOf("Single", "Timer (2sec)", "Timer (10sec)"))
                }
                return c
            } catch (e: IOException) {
                c.close(false)
                throw e
            } catch (e: RuntimeException) {
                c.close(false)
                throw IOException(e.toString())
            }
        }

        /** "TIMER (2SEC)" */
        internal fun seconds(drive: String): Int {
            if (!drive.contains("TIMER")) {
                return 0
            }
            val digits = drive.filter { it in '0'..'9' }
            return if (digits.isEmpty() || digits.length > 2) 10 else digits.toInt()
        }
    }
}
