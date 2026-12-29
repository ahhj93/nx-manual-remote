package io.github.ahhj93.nxmanualremote.app

import io.github.ahhj93.nxmanualremote.cam.Bytes
import io.github.ahhj93.nxmanualremote.cam.Camera
import io.github.ahhj93.nxmanualremote.cam.Copier
import io.github.ahhj93.nxmanualremote.cam.Log
import io.github.ahhj93.nxmanualremote.cam.Monitor
import io.github.ahhj93.nxmanualremote.cam.OutputStream
import io.github.ahhj93.nxmanualremote.cam.Photo
import io.github.ahhj93.nxmanualremote.cam.Position
import io.github.ahhj93.nxmanualremote.cam.Setting
import io.github.ahhj93.nxmanualremote.cam.Worker
import io.github.ahhj93.nxmanualremote.cam.inThread
import io.github.ahhj93.nxmanualremote.cam.nanoTime
import io.github.ahhj93.nxmanualremote.cam.sleep
import io.github.ahhj93.nxmanualremote.screen.Area
import io.github.ahhj93.nxmanualremote.screen.Picture
import io.github.ahhj93.nxmanualremote.screen.Viewfinder
import kotlin.concurrent.Volatile

/**
 * The app without its pages, with app/test/fake_camera.py: from the search to the goodbye, on
 * a phone that only exists here. Run on a Mac by LinkTest, and elsewhere by app/test/test.sh.
 */
internal class Rehearsal(private val host: String, private val address: String, verbose: Boolean, private val check: (String, Boolean) -> Unit) {
    private class Image(override val width: Int, override val height: Int) : Picture

    private val lines = ArrayList<String>()
    private val lock = Monitor()

    init {
        Log.to(object : Log.Sink {
            override fun write(line: String) {
                lock.hold { lines.add(line) }
                if (verbose) {
                    println("      $line")
                }
            }
        })
    }

    private fun wrote(what: String): Int = lock.hold { lines.count { it.contains(what) } }

    private val main = Worker("main")
    private val options = HashMap<String, Any>()
    private val files = LinkedHashMap<String, Int>()

    private val device = object : Device {
        override fun onMain(block: () -> Unit) {
            main.execute(block)
        }

        override fun later(ms: Int, block: () -> Unit) = inThread("later", true) {
            sleep(ms.toLong())
            main.execute(block)
        }

        override fun now(): Long = nanoTime() / 1000000

        override fun date(): Long = 1798286400000L + now()

        override fun on(option: String): Boolean = options[option] as Boolean? ?: Option.first(option)

        override fun turn(option: String, on: Boolean) {
            options[option] = on
        }

        override fun number(option: String): Int = options[option] as Int? ?: 0

        override fun number(option: String, value: Int) {
            options[option] = value
        }

        override fun text(option: String): String? = options[option] as String?

        override fun text(option: String, value: String) {
            options[option] = value
        }

        override fun files(then: (List<Kept>) -> Unit) = onMain { then(files.map { Kept(it.key, it.key, it.value.toLong(), 0, it.key.endsWith(".MP4")) }) }

        override fun thumb(photo: Kept, then: (Picture?) -> Unit) = onMain { then(Image(200, 200)) }

        override fun where(): String = "there"

        override fun create(name: String, type: String): Copier.File {
            val out = Bytes()
            return object : Copier.File {
                override fun out(): OutputStream = out

                override fun done() = onMain { files[name] = out.size }

                override fun cancel() {
                }
            }
        }

        override fun busy(on: Boolean) {
        }

        override fun picture(photo: Photo, coming: Boolean): Picture = if (coming) Image(160, 120) else Image(1080, 720)

        override fun picture(jpeg: ByteArray): Picture = Image(160, 120)

        override fun small(p: Picture): Picture = Image(200, 200)

        override fun wantsSmall(): Boolean = true

        override fun advice(): String = ""

        override fun linked(on: Boolean) {
        }
    }

    /** Already on the network of the camera, once start() was called that many times. */
    private inner class Wifi(private val listener: Network.Listener) : Network {
        var starts = 0
        var stops = 0

        override fun howTo(): String = "how to"

        override fun rejoin(): String = ""

        override fun byHand(): String = "by hand"

        override fun asks(): Boolean = false

        override fun start() {
            starts++
            val now = starts
            listener.hint("nothing yet")
            device.later(300) {
                if (now == starts) {
                    listener.joined(host, address)
                }
            }
        }

        override fun stop() {
            stops++
        }

        override fun join(spot: Network.Spot, password: String?) {
        }

        override fun ask(password: String) {
        }

        override fun again(): Boolean = false

        override fun leave(): Boolean = false

        override fun signal() {
        }

        override fun stayAwake() {
        }
    }

    private val whereabouts = Whereabouts(device, "/tmp/nx-manual-remote-places")
    private lateinit var wifi: Wifi
    private val link = Link(device, whereabouts) { l -> Wifi(l).also { wifi = it } }

    // ----------------------------------------------------------------------- the pages

    private class Shown : Stream.Display {
        lateinit var stream: Stream
        @Volatile
        var images = 0
        @Volatile
        var closed = false

        override fun image(d: ByteArray, len: Int, n: Int) {
            images++
            stream.shown()
        }

        override fun lost() {
        }

        override fun over() {
        }

        override fun close() {
            closed = true
        }

        override fun delay(): Int = 5
    }

    private inner class Viewfinders : Link.Watcher, Panel.Host, Scene.View {
        var scene: Scene? = null
        var shown: Shown? = null
        var pages = 0

        /** As both phones do. */
        override fun link() {
            val c = link.camera
            if (link.step == Link.Step.READY && c != null) {
                if (scene == null) {
                    val s = Scene(link, c, device, this)
                    val d = Shown()
                    d.stream = s.stream
                    scene = s
                    shown = d
                    pages++
                    s.finder.size(1080, 2160, 3f)
                    s.open(d)
                    s.show()
                }
            } else {
                scene?.close()
                scene = null
            }
        }

        override fun connect() = link.connect()

        override fun open() {
        }

        override fun password(spot: Network.Spot?) {
        }

        override fun wifi() {
        }

        override fun location() {
        }

        override fun allow() {
        }

        override fun redraw() {
        }

        override fun place(stream: Area, photo: Area, zoom: Float, degrees: Int) {
        }

        override fun peaking(level: Int) {
        }

        override fun stopped() {
        }

        override fun look(x: Float, y: Float, then: (Boolean) -> Unit) = device.later(20) { then(false) }

        override fun open(photo: Kept) {
        }

        override fun hasEnd(): Boolean = true

        override fun click() {
        }

        override fun tick(strong: Boolean) {
        }
    }

    private val pages = Viewfinders()

    /** On the main thread, as what it asks for belongs there. */
    private fun <T> ask(what: () -> T): T {
        var got: T? = null
        var done = false
        val turn = Monitor()
        main.execute {
            val v = what()
            turn.hold {
                got = v
                done = true
                turn.wake()
            }
        }
        turn.hold {
            while (!done) {
                turn.pause(1000)
            }
        }
        @Suppress("UNCHECKED_CAST")
        return got as T
    }

    private fun until(what: String, ms: Int, done: () -> Boolean) {
        val end = nanoTime() + ms * 1000000L
        var ok = ask(done)
        while (!ok && nanoTime() < end) {
            sleep(20)
            ok = ask(done)
        }
        check(what, ok)
    }

    private fun panel(): Panel = ask { Panel.of(link, pages) }

    private fun press(text: String) = ask { Panel.of(link, pages).buttons.first { it.text == text }.act() }

    // ------------------------------------------------------------------------ what happens

    private fun connects() {
        ask { link.watch(pages, true) }
        check("the first page: ${panel().title}", panel().title == "Connect the camera" && panel().body == "how to" && !panel().busy)
        press("Connect")
        check("then: ${panel().title}, ${panel().body}", panel().busy && panel().body == "nothing yet")
        until("the viewfinder", 15000) { pages.scene != null }
        until("live view", 8000) { (pages.shown?.images ?: 0) > 70 && pages.scene!!.live() }
        until("what it says of it: ${ask { pages.scene!!.stats() }}", 3000) { pages.scene!!.stats().startsWith("640x480, ") && pages.scene!!.stats().endsWith(" ms in the phone") }
    }

    private fun quits() {
        ask { pages.scene!!.end() }
        until("goodbye", 3000) { link.step == Link.Step.IDLE && pages.scene == null && pages.shown!!.closed && wifi.stops > 1 }
        check("back to the first page", !panel().busy && panel().title == "Connect the camera")
        sleep(500)
    }

    private fun shoot() = ask {
        pages.scene!!.finder.press()
        pages.scene!!.finder.letGo(true)
    }

    /** With a camera that stays: a photo, then its card and back. */
    fun session() {
        connects()
        val shown = ask { pages.shown!! }
        ask {
            whereabouts.source = object : Whereabouts.Source {
                override fun allowed(): Boolean = true

                override fun run(on: Boolean) = whereabouts.take(Position(48.0, 2.0, Double.NaN, 10.0, device.date()), "nobody")
            }
            device.turn(Option.PLACE, true)
            link.locate()
        }
        check("the position is known", ask { whereabouts.fix() } == Viewfinder.Fix.KNOWN)
        for (i in 3..4) {
            shoot()
            until("photo $i, which is only looked at", 12000) { wrote("photo: SAM_884$i.JPG, ") > 0 && link.camera!!.phase() == Camera.Phase.READY }
        }
        check("this camera makes no small copy: it was asked ${wrote("_SM: HTTP 400")} time", wrote("_SM: HTTP 400") == 1 && ask { files.isEmpty() })
        ask { link.camera!!.set(Setting.STORAGE, "Smartphone+Camera") }
        until("the storage", 3000) { Link.keeps(link.camera!!) && !link.camera!!.working() }
        val before = link.photos
        shoot()
        until("a photo is kept", 12000) { link.photos > before && files.containsKey("SAM_8845.JPG") }
        check("with its position", wrote("saved: SAM_8845.JPG with its position") == 1)
        until("ready again", 5000) { link.camera!!.phase() == Camera.Phase.READY }
        val n = shown.images
        until("and the live view goes on", 5000) { shown.images > n + 30 }

        ask { pages.scene!!.openCard() }
        until("to its card", 15000) { link.transfer?.card?.items?.size == 230 && link.step == Link.Step.READY }
        check("one viewfinder, closed", ask { pages.scene } == null && shown.closed)
        ask { link.transfer!!.card.touch(link.transfer!!.card.items[0]) }
        ask { link.transfer!!.card.press() }
        until("a copy", 15000) { files.containsKey("SAM_0230.JPG") && !link.transfer!!.running() && link.transfer!!.card.here(link.transfer!!.card.items[0]) }
        check("what it says: ${ask { link.transfer!!.card.status() }}", ask { link.transfer!!.card.status() } == "1 file there")
        ask { link.transfer!!.finder() }
        until("and back", 15000) { pages.pages == 2 && (pages.shown?.images ?: 0) > 30 }
        quits()
    }

    /**
     * With --live keep --bursts: the live view has gaps after a photo, which are waited for. To
     * open it again leaves the camera silent, until its viewfinder is started again.
     */
    fun gaps() {
        connects()
        shoot()
        until("a photo", 12000) { wrote("photo: SAM_8843.JPG, ") > 0 && link.camera!!.phase() == Camera.Phase.READY }
        val shown = ask { pages.shown!! }
        val before = shown.images
        until("four gaps", 25000) { wrote("live: nothing for 1") + wrote("live: nothing for 2") >= 4 }
        check("the live view goes on in the same connection: ${wrote("first image after")}", wrote("first image after") == 1 && shown.images > before + 100)
        ask { pages.scene!!.stream.reopen() }
        until("silent, so its viewfinder is started again", 25000) { pages.pages == 2 && wrote("link: no image") == 1 }
        until("the live view is back", 15000) { (pages.shown?.images ?: 0) > 30 && pages.scene!!.live() }
        quits()
    }

    /** With --dark --back 6: the camera leaves during a focus, and the app follows it. */
    fun leaves() {
        connects()
        ask { link.camera!!.set(Setting.ISO, "1600") }
        until("a choice", 3000) { link.camera!!.state().current(Setting.ISO) == "1600" && !link.camera!!.working() }
        ask { link.camera!!.focusAt(20, 60) }
        until("it left: ${panel().title}", 8000) { link.expected == "NX3000" && pages.scene == null }
        check("what it says: ${panel().title}", panel().busy && panel().title == "Reconnecting to NX3000…")
        until("it is back", 40000) { pages.pages == 2 && (pages.shown?.images ?: 0) > 30 }
        until("with the same choice", 5000) { link.camera!!.state().current(Setting.ISO) == "1600" }
        quits()
    }
}
