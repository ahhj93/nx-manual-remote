package io.github.ahhj93.nxmanualremote.cam

import kotlin.concurrent.Volatile
import kotlin.jvm.JvmField
import kotlin.jvm.JvmStatic

/**
 * The first exchange with a camera, the same in all its modes: which mode it is in, whether
 * it allows this phone, and what it can do. Then the commands. See docs/PROTOCOL.md.
 *
 * id: looks like a MAC address, always the same for this phone.
 */
class Contact(internal val host: String, internal val phone: String, internal val id: String) {
    enum class Mode {
        /** Remote Viewfinder. */
        VIEWFINDER,
        /** MobileLink: the phone chooses the photos. */
        ALBUM,
        /** MobileLink too, but they are chosen on the camera. */
        PUSH
    }

    /** While connecting. */
    interface Progress {
        fun waitingForPermission()
    }

    /** What the camera says by itself. Any thread. */
    internal interface Listener {
        /** Values of its state, by their names. */
        fun told(values: Map<String, String>)

        /** It left the mode. */
        fun left(detail: String)
    }

    /** Why the camera could not be reached. */
    class Refused internal constructor(@JvmField val reason: Int, detail: String) : IOException(detail) {
        companion object {
            const val OTHER_MODE = 1
            const val NOT_ALLOWED = 2
            const val OTHER_PHONE = 3
            const val NO_CHANGE = 4
            const val NO_MODE = 5
        }
    }

    /** The camera answered with an error. */
    internal class Fault(val status: Int, val code: Int, detail: String) : IOException(detail)

    private val lock = Monitor()
    /** Arguments of each action the camera declares. */
    @Volatile
    private var actions: Map<String, List<String>> = emptyMap()
    private var control = "/smp_4_"
    private var events = "/smp_5_"
    private var name = ""
    private var device = ""
    @Volatile
    private var mode: Mode? = null
    /** It has a server for its modes, which also wants to hear goodbye. */
    private var talks = false

    private var modeServer: Callback? = null
    private var eventServer: Callback? = null
    private var announcements: Udp? = null
    @Volatile
    private var subscription = ""
    @Volatile
    private var renewAt = Long.MAX_VALUE

    /** For the listener and what was told while there was none. */
    private val mail = Monitor()
    private var listener: Listener? = null
    private val early = LinkedHashMap<String, String>()
    private var leftEarly = ""

    @Volatile
    private var operation = ""
    @Volatile
    private var described = ""
    /** Another mode was asked for. */
    @Volatile
    private var changing = false
    /** The mode it announced since, although its server for the modes does not know it. */
    @Volatile
    private var arrived: Mode? = null
    /** It said goodbye since, or told its mode as after a hello: its server started again. */
    @Volatile
    private var restarted = false
    @Volatile
    private var closed = false
    private var over = false
    /** The request that waits for the owner of the camera. */
    @Volatile
    private var waiting: Socket? = null

    /**
     * Takes a few seconds, or as long as the owner needs to allow the phone. It is closed
     * when this fails.
     */
    @Throws(IOException::class)
    fun open(progress: Progress?) {
        try {
            hello(3)
            if (mode != Mode.PUSH) {
                describe(progress)
                listen()
            }
            stillWanted()
        } catch (e: IOException) {
            // a camera that was greeted and never hears goodbye may give no live view the next time
            close(closed || e is Refused)
            throw e
        } catch (e: RuntimeException) {
            close(false)
            throw IOException(e.toString())
        }
    }

    // ------------------------------------------------------------------------- mode

    private fun knock(alive: Boolean): String {
        val s = Http.open(host, MODE_PORT, if (alive) READ_MS else READ_MS / 5)
        if (alive) {
            waitFor(s)
        }
        return Http.ask(s, "HEAD /mode/control HTTP/1.1\r\nUser-Agent: SEC_MODE_$id" +
            "\r\nConnection: Close\r\nNTS : ${if (alive) "alive" else "byebye"}\r\nContent-Length: 0\r\nHOST-Mac : $id" +
            "\r\nHOST-Address : $phone\r\nHOST-port : $MODE_PORT\r\nHOST-PNumber : none" +
            "\r\nAccess-Method : manual\r\nCALLBACK: <http://$phone:${modeServer?.port() ?: 7789}/eventCallback>\r\n", "").head
    }

    /** giveUp() closes it. */
    private fun waitFor(s: Socket) {
        waiting = s
        if (closed) {
            s.close()
        }
    }

    /** Asks for the mode. The older cameras have nothing to answer with. */
    private fun hello(turns: Int) {
        if (modeServer == null) {
            modeServer = Callback(7789, "mode") { heard(it) }
        }
        var head: String? = null
        var turn = 0
        while (head == null) {
            try {
                head = knock(true)
            } catch (e: IOException) {
                // its server starts a moment after its network
                Log.d("hello: $e")
                stillWanted()
                if (++turn >= turns) {
                    return
                }
                sleep(700)
            }
        }
        talks = true
        note(head, "hello")
        val patience = nanoTime() + IDLE_MS * 1000000L
        while (idle(operation) && nanoTime() < patience) {
            lock.hold { lock.pause(1500) }
            stillWanted()
            if (idle(operation)) {
                note(knock(true), "hello")
            }
        }
        // the camera calls back when its server is ready
        val end = nanoTime() + 6000000000L
        lock.hold {
            while (described.isEmpty() && nanoTime() < end && modeOf(operation) != Mode.PUSH
                && (operation.isEmpty() || modeOf(operation) != null)) {
                lock.pause(200)
                stillWanted()
            }
        }
        mode = modeOf(operation)
        if (mode == null && operation.isNotEmpty()) {
            throw Refused(if (idle(operation)) Refused.NO_MODE else Refused.OTHER_MODE, operation)
        }
    }

    /** Reads the answer to a hello. */
    private fun note(head: String, why: String) {
        Log.d(why + ": " + head.replace('\n', '|'))
        val now = Http.header(head, "Operation-Mode")
        val url = Http.header(head, "Default-URL")
        if (now.isNotEmpty()) {
            operation = now
        }
        if (url.startsWith("http")) {
            described = url
        }
    }

    private fun stillWanted() {
        if (closed) {
            throw IOException("closed")
        }
    }

    private fun heard(body: String) {
        Log.d("mode: $body")
        val now = tag(body, "CurrentMode")
        lock.hold {
            if (now.isNotEmpty()) {
                operation = now
            }
            val url = tag(body, "DescriptionURL")
            if (url.startsWith("http")) {
                described = url
            }
            restarted = true
            lock.wake()
        }
        if (mode != null && !changing && now.isNotEmpty() && (modeOf(now) == null || arrived == null && modeOf(now) != mode)) {
            left("mode $now")
        }
    }

    /** Whether the phone can ask for the other mode, between the viewfinder and the photos on the card. */
    fun switches(): Boolean = talks && (mode == Mode.VIEWFINDER || mode == Mode.ALBUM) && takes("SetOperationState", "StateEvent")

    /**
     * Asks the camera for the other mode, and waits until it is there. Refused with NO_CHANGE
     * when it stays where it is: the session then goes on, unless the camera left().
     */
    internal fun change(wanted: Mode) {
        Log.d("mode: from $mode to $wanted")
        keepListening()
        arrived = null
        restarted = false
        changing = true
        try {
            try {
                call("SetOperationState", READ_MS, "StateEvent", if (wanted == Mode.ALBUM) "changeToML" else "changeToRVF")
            } catch (e: Fault) {
                throw Refused(Refused.NO_CHANGE, e.message.toString())
            } catch (e: IOException) {
                Log.d("mode: $e") // its server may stop before it answers
            }
            val end = nanoTime() + CHANGE_MS * 1000000L
            var wait = SILENT_MS
            while (!told(wanted, wait)) {
                if (nanoTime() > end) {
                    throw IOException("no answer after the change of mode")
                }
                // nothing was said: see what it does. The answer to a hello would not tell
                try {
                    if (restarted) {
                        note(knock(true), "mode")
                    } else {
                        tryIt(wanted)
                        arrived = wanted
                    }
                } catch (e: Fault) {
                    throw Refused(Refused.NO_CHANGE, e.message.toString())
                } catch (e: IOException) {
                    Log.d("mode: $e")
                }
                wait = ASK_AGAIN_MS
            }
            mode = wanted
        } finally {
            changing = false
        }
    }

    /** Something that the camera only does in this mode. */
    private fun tryIt(wanted: Mode) {
        if (wanted == Mode.ALBUM) {
            call("Browse", READ_MS, "ObjectID", "0", "BrowseFlag", "BrowseDirectChildren", "Filter", "*", "StartingIndex", "0",
                "RequestedCount", "1", "SortCriteria", "")
        } else {
            call("GetInfomation", READ_MS, "GPSINFO", "UNKNOWN")
        }
    }

    /** Waits until the camera says that it is in this mode. */
    private fun told(wanted: Mode, ms: Int): Boolean = lock.hold {
        val end = nanoTime() + ms * 1000000L
        while (arrived != wanted && !(restarted && modeOf(operation) == wanted) && nanoTime() < end) {
            stillWanted()
            lock.pause(200)
        }
        arrived == wanted || restarted && modeOf(operation) == wanted
    }

    /** Whether it left its mode, although it refused the other one. */
    fun left(): Boolean = restarted

    /** Nobody waits for the camera any more. */
    fun giveUp() {
        lock.hold {
            closed = true
            lock.wake()
            try {
                waiting?.close()
            } catch (e: IOException) {
                Log.d("given up: $e")
            }
        }
    }

    /** After a change of mode, before anything else. */
    @Throws(IOException::class)
    fun again(progress: Progress?) {
        if (restarted) {
            arrived = null
            describe(progress)
            subscribe()
        } else if (mode == Mode.ALBUM && can("GetDeviceConfiguration")) {
            // the existing app asks for this first. The answer is of no use here
            try {
                call("GetDeviceConfiguration", READ_MS)
            } catch (e: Fault) {
                Log.d("configuration: ${e.message}")
            }
        }
    }

    // --------------------------------------------------------------- what it says by itself

    /** None of it is vital: the session goes on without. */
    private fun listen() {
        // all cameras also announce to everybody how they are held, and that they leave
        announcements = Search.listen(host, phone, device) { what ->
            val s = what.uppercase()
            if (s.startsWith("SSDP:ROTATION") && s.length > 13) {
                Log.d("announced: $what")
                tell(mapOf("RVF_ROTATION_STATUS" to s.substring(13)))
            } else if (s == "SSDP:BYEBYE") {
                if (changing) {
                    Log.d("announced: $what")
                    restarted = true
                } else {
                    left("byebye")
                }
            }
        }
        if (!talks) {
            return
        }
        try {
            eventServer = Callback(8059, "events") { event(it) }
            subscribe()
        } catch (e: IOException) {
            Log.d("no events: $e")
        }
    }

    private fun subscribe() {
        val s = eventServer ?: return
        subscribe("CALLBACK: <http://$phone:${s.port()}/events>\r\nNT: upnp:event")
    }

    private fun subscribe(who: String) {
        try {
            val at = Http.split(events, host, port())
            val r = Http.ask(host, at.port, "SUBSCRIBE ${at.path} HTTP/1.0\r\nContent-Length: 0\r\nHOST: $host" +
                "\r\n$who\r\nTIMEOUT: infinite\r\nConnection: close\r\n", "", 5000)
            Log.d("events: " + r.head.replace('\n', '|'))
            if (r.ok()) {
                subscription = r.header("SID")
                val seconds = r.header("TIMEOUT").filter { it in '0'..'9' }
                renewAt = if (seconds.length in 1..6) nanoTime() + maxOf(60, seconds.toLong() * 2 / 3) * 1000000000L else Long.MAX_VALUE
            }
        } catch (e: IOException) {
            Log.d("no events: $e")
        }
    }

    private fun unsubscribe() {
        if (subscription.isEmpty()) {
            return
        }
        try {
            val at = Http.split(events, host, port())
            Http.ask(host, at.port, "UNSUBSCRIBE ${at.path} HTTP/1.0\r\nHOST: $host:${at.port}\r\nSID: $subscription" +
                "\r\nContent-Length: 0\r\nConnection: close\r\n", "", 2000)
        } catch (e: IOException) {
            Log.d("events: $e")
        }
    }

    /** Whether the camera would soon stop to send its events. */
    internal fun listensNoLonger(): Boolean = nanoTime() > renewAt

    /** From time to time: the events stop when nobody asks for them again. */
    internal fun keepListening() {
        if (listensNoLonger()) {
            renewAt = Long.MAX_VALUE
            subscribe("SID: $subscription")
        }
    }

    private fun event(body: String) {
        val values = LinkedHashMap<String, String>()
        try {
            val news = StringBuilder()
            for (p in Xml.all(Xml.parse(body), "property")) {
                for (v in p.children) {
                    val value = Xml.text(v)
                    if (value.isNotEmpty() && value != "NULL") {
                        values[v.name] = value
                        news.append(' ').append(v.name).append('=').append(value)
                    }
                }
            }
            if (news.isNotEmpty()) {
                Log.d("event:$news")
            }
        } catch (e: IOException) {
            Log.d("event: $e")
        }
        val state = values["OperationState"]
        if (state != null && changing) {
            // "TransitionToML"
            val s = state.uppercase()
            lock.hold {
                arrived = if (s.endsWith("ML")) Mode.ALBUM else if (s.endsWith("RVF")) Mode.VIEWFINDER else arrived
                lock.wake()
            }
        }
        if (values.isNotEmpty()) {
            tell(values)
        }
    }

    private fun tell(values: Map<String, String>) {
        val l = mail.hold {
            if (listener == null) {
                early.putAll(values)
            }
            listener
        }
        l?.told(values)
    }

    private fun left(detail: String) {
        val l = mail.hold {
            if (listener == null) {
                leftEarly = detail
            }
            listener
        }
        l?.left(detail)
    }

    /** From now on l is told, first of what nobody heard. */
    internal fun watch(l: Listener) {
        val values = LinkedHashMap<String, String>()
        var detail = ""
        mail.hold {
            listener = l
            values.putAll(early)
            early.clear()
            detail = leftEarly
            leftEarly = ""
        }
        if (values.isNotEmpty()) {
            l.told(values)
        }
        if (detail.isNotEmpty()) {
            l.left(detail)
        }
    }

    // ------------------------------------------------------------------ description

    private fun describe(progress: Progress?) {
        val start = nanoTime()
        var album = mode == Mode.ALBUM
        var greetings = if (talks) arrayOf(RECENT, VIEWFINDER, ALBUM) else arrayOf(VIEWFINDER, RECENT, ALBUM)
        var greeting = 0
        var refusals = 0
        while (true) {
            val late = nanoTime() - start > START_MS * 1000000L
            val at = Http.split(described.ifEmpty { "http://$host:$UPNP_PORT/smp_2_" }, host, UPNP_PORT)
            val asked = nanoTime()
            val r = try {
                greet(at, greetings[greeting], progress)
            } catch (e: IOException) {
                Log.d("description: $e")
                stillWanted()
                if (late) {
                    throw e
                }
                // not ready, or somewhere else: a camera also answers to a search
                val found = Search.camera(host, phone, 1000)
                if (found != null) {
                    described = found.url
                    if (found.old && !talks) {
                        album = true
                        greeting = 2
                    }
                } else if (!talks) {
                    hello(1)
                    if (mode == Mode.PUSH) {
                        return
                    } else if (talks) {
                        greetings = arrayOf(RECENT, VIEWFINDER, ALBUM)
                        greeting = 0
                        album = mode == Mode.ALBUM
                    }
                }
                null
            } ?: continue
            Log.d("description: " + r.head.replace('\n', '|'))
            if (r.ok()) {
                read(r.text(), album)
                return
            }
            val took = (nanoTime() - asked) / 1000000
            if (r.status == 401) {
                if (took > QUICK_MS || late) {
                    throw Refused(Refused.NOT_ALLOWED, "401 after $took ms")
                }
                refusals++
                if (!talks || refusals % 3 == 0) {
                    greeting = (greeting + 1) % greetings.size
                }
                if (refusals >= greetings.size) {
                    progress?.waitingForPermission()
                }
            } else if (r.status == 503 && nanoTime() - start > 8000000000L) {
                throw Refused(Refused.OTHER_PHONE, "503")
            } else if (late) {
                throw IOException("description: " + r.status)
            }
            stillWanted()
            sleep(if (talks || refusals >= greetings.size) 1500 else 500)
        }
    }

    private fun greet(at: Http.Address, greeting: String, progress: Progress?): Http.Reply {
        val s = Http.open(host, at.port, PAIRING_MS)
        waitFor(s)
        val turn = Monitor()
        var asking = true
        if (progress != null) {
            // no answer after a moment: the camera is asking its owner
            inThread("notice", true) {
                sleep(QUICK_MS)
                turn.hold {
                    if (asking) {
                        progress.waitingForPermission()
                    }
                }
            }
        }
        try {
            return Http.ask(s, "GET ${at.path} HTTP/1.0\r\nUser-Agent: $greeting$id" +
                "\r\nAccess-Method: manual\r\nHOST: $host\r\nConnection: close\r\n", "")
        } finally {
            turn.hold { asking = false }
        }
    }

    private fun read(description: String, album: Boolean) {
        var scpd = "/smp_3_"
        val root = Xml.parse(description)
        for (s in Xml.all(root, "service")) {
            if (Xml.text(s, "serviceType").contains("ContentDirectory")) {
                control = Xml.text(s, "controlURL").ifEmpty { control }
                events = Xml.text(s, "eventSubURL").ifEmpty { events }
                scpd = Xml.text(s, "SCPDURL").ifEmpty { scpd }
            }
        }
        for (e in Xml.all(root, "friendlyName")) {
            name = Xml.text(e).replace("[Camera]", "").trimmed()
        }
        for (e in Xml.all(root, "UDN")) {
            device = Xml.text(e)
        }
        val at = Http.split(scpd, host, port())
        val r = Http.ask(host, at.port, "GET ${at.path} HTTP/1.0\r\nHOST: $host\r\nConnection: close\r\n", "", READ_MS)
        val service = Xml.parse(r.text())
        val found = LinkedHashMap<String, List<String>>()
        for (action in Xml.all(service, "action")) {
            found[Xml.text(action, "name")] = Xml.all(action, "argument")
                .filter { Xml.text(it, "direction").equals("in", ignoreCase = true) }.map { Xml.text(it, "name") }
        }
        actions = found
        Log.d("$name: $actions")
        unknown(service)
        if (mode == null) {
            mode = if (!album && can("GetInfomation")) Mode.VIEWFINDER else Mode.ALBUM
        }
        if (!can(if (mode == Mode.VIEWFINDER) "GetInfomation" else "Browse")) {
            throw Refused(Refused.OTHER_MODE, "nothing for $mode")
        }
    }

    // ------------------------------------------------------------------- once there

    fun mode(): Mode? = mode

    /** "NX3000", or "" when the camera did not say. */
    fun name(): String = name

    internal fun talks(): Boolean = talks

    /** Port of the commands. */
    internal fun port(): Int = Http.split(described, host, UPNP_PORT).port

    internal fun can(action: String): Boolean = action in actions

    internal fun takes(action: String, argument: String): Boolean = actions[action]?.contains(argument) ?: false

    fun close(goodbye: Boolean) {
        val first = lock.hold {
            val was = over
            over = true
            !was
        }
        if (!first) {
            return
        }
        giveUp()
        mail.hold { listener = null }
        if (goodbye && talks) {
            unsubscribe()
            try {
                knock(false)
            } catch (e: IOException) {
                Log.d("goodbye: $e")
            }
        }
        announcements?.close()
        eventServer?.close()
        modeServer?.close()
        Log.d("contact closed")
    }

    /**
     * Runs an action. given: names and values. Every argument the camera declares is sent,
     * empty when it is not given, and no other one: some cameras stop for less.
     */
    internal fun call(action: String, readMs: Int, vararg given: String): Element {
        val declared = actions[action] ?: throw Fault(0, 0, "$action is not known by this camera")
        val args = StringBuilder()
        for (a in declared) {
            var value = ""
            for (i in given.indices step 2) {
                if (given[i] == a) {
                    value = given[i + 1]
                }
            }
            args.append('<').append(a).append('>').append(Xml.escape(value)).append("</").append(a).append('>')
        }
        val body = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\"" +
            " s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body><u:$action xmlns:u=\"$SERVICE\">$args</u:$action></s:Body></s:Envelope>"
        val at = Http.split(control, host, port())
        val t = nanoTime()
        val r = Http.ask(host, at.port, "POST ${at.path} HTTP/1.0\r\nContent-Type: text/xml; charset=\"utf-8\"\r\nHOST: $host:${at.port}" +
            "\r\nContent-Length: ${Http.bytes(body).size}\r\nSOAPACTION: \"$SERVICE#$action\"\r\n", body, readMs)
        val text = r.text()
        Log.d("$action ${args.toString().replace(ENDS, "")} -> ${r.status} in ${(nanoTime() - t) / 1000000} ms" +
            (if (text.length < 900) " " + brief(text) else ""))
        if (!r.ok()) {
            val code = between(text, "<errorCode>", "<")
            throw Fault(r.status, if (code.length in 1..5) code.toIntOrNull() ?: 0 else 0,
                "$action: " + (if (code.isNotEmpty()) code + " " + between(text, "<errorDescription>", "<") else "HTTP " + r.status))
        }
        val root = Xml.parse(text)
        return Xml.all(root, action + "Response").firstOrNull() ?: root
    }

    companion object {
        private const val SERVICE = "urn:schemas-upnp-org:service:ContentDirectory:1"
        private const val MODE_PORT = 7788
        internal const val UPNP_PORT = 7676
        internal const val READ_MS = 15000
        /** A camera takes a while to start its server, and its owner to press a button. */
        private const val START_MS = 45000
        private const val PAIRING_MS = 60000
        /** Nobody refuses that fast: the camera wants another greeting, or is still asking. */
        private const val QUICK_MS = 1500L
        /** To go from a mode to the other. The camera tells when it is there, or else it is asked. */
        private const val CHANGE_MS = 25000
        private const val SILENT_MS = 5000
        private const val ASK_AGAIN_MS = 2000
        /** It is between two modes, or its owner is still in its menu. */
        private const val IDLE_MS = 12000

        /** The names a phone can take, by family of cameras. */
        private const val RECENT = "SEC_RVF_ML_"
        private const val VIEWFINDER = "SEC_RVF_"
        private const val ALBUM = "SEC_DSC_"

        private val ENDS = Regex("</[^>]*>")
        private val BLANKS = Regex("\\s+")

        /** Quick, to know whether a camera is there. Throws when it is not. */
        @JvmStatic
        @Throws(IOException::class)
        fun probe(host: String) {
            try {
                Http.open(host, MODE_PORT, 1000).close()
            } catch (e: IOException) {
                Http.open(host, UPNP_PORT, 1000).close() // the older ones only have this one
            }
        }

        private fun idle(operation: String): Boolean = operation.equals("IDLE", ignoreCase = true)

        private fun modeOf(operation: String): Mode? {
            val s = operation.uppercase()
            return if (s.contains("RVF")) Mode.VIEWFINDER else if (s.contains("MOBILELINK")) Mode.ALBUM else if (s.contains("SELECTIVEPUSH")) Mode.PUSH else null
        }

        /** The value of a tag, whatever the case of its name. */
        private fun tag(xml: String, name: String): String {
            val i = xml.indexOf("<$name>", ignoreCase = true)
            return if (i < 0) "" else between(xml.substring(i), ">", "<")
        }

        /** For the journal: what the camera says of the arguments that this app does not know how to write. */
        private fun unknown(service: Element) {
            val s = StringBuilder()
            for (action in Xml.all(service, "action")) {
                val name = Xml.text(action, "name")
                if (name != "ShotWithGPS" && name != "HeartBeat" && name != "SetLED" && name != "FillLight") {
                    continue
                }
                for (arg in Xml.all(action, "argument")) {
                    val type = Xml.text(arg, "relatedStateVariable")
                    s.append(if (s.isEmpty()) "" else ", ").append(name).append(' ').append(Xml.text(arg, "direction")).append(' ').append(Xml.text(arg, "name"))
                    for (v in Xml.all(service, "stateVariable")) {
                        if (Xml.text(v, "name") == type) {
                            describe(v, s)
                        }
                    }
                }
            }
            if (s.isNotEmpty()) {
                Log.d("arguments: $s")
            }
        }

        private fun describe(e: Element, s: StringBuilder) {
            for (c in e.children) {
                if (c.children.isEmpty()) {
                    s.append(' ').append(c.name).append('=').append(Xml.text(c))
                } else {
                    describe(c, s)
                }
            }
        }

        /** The answer without its envelope. */
        private fun brief(text: String): String {
            val s = between(text, "Response", "</u:")
            val inside = if (s.isNotEmpty()) s.substring(s.indexOf('>') + 1) else between(text, "<errorCode>", "</UPnPError>")
            return inside.replace(ENDS, "").replace(BLANKS, " ").trimmed()
        }

        internal fun between(s: String, start: String, end: String): String {
            val i = s.indexOf(start)
            val j = if (i < 0) -1 else s.indexOf(end, i + start.length)
            return if (j < 0) "" else s.substring(i + start.length, j).trimmed()
        }
    }
}
