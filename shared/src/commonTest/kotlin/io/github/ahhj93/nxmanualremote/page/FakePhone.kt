package io.github.ahhj93.nxmanualremote.page

import io.github.ahhj93.nxmanualremote.app.Device
import io.github.ahhj93.nxmanualremote.app.Kept
import io.github.ahhj93.nxmanualremote.app.Link
import io.github.ahhj93.nxmanualremote.app.Network
import io.github.ahhj93.nxmanualremote.app.Option
import io.github.ahhj93.nxmanualremote.app.Stream
import io.github.ahhj93.nxmanualremote.app.Whereabouts
import io.github.ahhj93.nxmanualremote.cam.Bytes
import io.github.ahhj93.nxmanualremote.cam.Camera
import io.github.ahhj93.nxmanualremote.cam.Copier
import io.github.ahhj93.nxmanualremote.cam.Monitor
import io.github.ahhj93.nxmanualremote.cam.OutputStream
import io.github.ahhj93.nxmanualremote.cam.Photo
import io.github.ahhj93.nxmanualremote.cam.Worker
import io.github.ahhj93.nxmanualremote.cam.inThread
import io.github.ahhj93.nxmanualremote.cam.nanoTime
import io.github.ahhj93.nxmanualremote.cam.sleep
import io.github.ahhj93.nxmanualremote.screen.Area
import io.github.ahhj93.nxmanualremote.screen.FakePen
import io.github.ahhj93.nxmanualremote.screen.FakePicture
import io.github.ahhj93.nxmanualremote.screen.Picture
import io.github.ahhj93.nxmanualremote.screen.Viewfinder.Touch
import kotlin.concurrent.Volatile

/** A phone that only exists here, with the whole app on it. It is already on the network of the camera. */
internal class FakePhone(private val host: String, private val address: String) : Device, Front.Host, Scene.View {
    private val main = Worker("main")
    private val options = HashMap<String, Any>()
    /** Their names and sizes, and the day of each. */
    val files = LinkedHashMap<String, Int>()
    val days = HashMap<String, Long>()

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

    override fun files(then: (List<Kept>) -> Unit) = onMain {
        then(files.map { Kept(it.key, it.key, it.value.toLong(), days[it.key] ?: 0, it.key.endsWith(".MP4")) })
    }

    override fun thumb(photo: Kept, then: (Picture?) -> Unit) = onMain { then(FakePicture(200, 200)) }

    /** How many small images were made. */
    @Volatile
    var squares = 0

    override fun square(photo: Kept, side: Int): Picture {
        squares++
        return FakePicture(side, side)
    }

    override fun large(photo: Kept, then: (Picture?) -> Unit) = onMain { then(FakePicture(3000, 2000)) }

    override fun where(): String = "there"

    override fun expects() {
    }

    override fun day(ms: Long): String = if (ms == 0L) "" else "Day $ms"

    override fun day(date: String): String = date.take(10)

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

    override fun picture(photo: Photo, coming: Boolean): Picture = if (coming) FakePicture(160, 120) else FakePicture(1080, 720)

    override fun picture(jpeg: ByteArray): Picture = FakePicture(160, 120)

    override fun small(p: Picture): Picture = FakePicture(200, 200)

    override fun wantsSmall(): Boolean = true

    override fun advice(): String = "Without much Wi-Fi around it is better. ".repeat(4).trim()

    override fun linked(on: Boolean) {
    }

    // -------------------------------------------------------------------------- the Wi-Fi

    /** It finds the camera once start() was called. */
    inner class Wifi(private val listener: Network.Listener) : Network {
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
            later(300) {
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

    lateinit var wifi: Wifi
        private set
    val whereabouts = Whereabouts(this, "/tmp/nx-manual-remote-places")
    val link = Link(this, whereabouts) { l -> Wifi(l).also { wifi = it } }

    // --------------------------------------------------------------------- the live view

    class Shown : Stream.Display {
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

    /** null when there is no viewfinder. */
    var scene: Scene? = null
        private set
    /** The last one. */
    var shown: Shown? = null
        private set
    /** How many there were. */
    var viewfinders = 0
        private set
    /** Where the photo is in the live view. */
    val photo = Area()

    override fun begin(scene: Scene, camera: Camera): Stream.Display {
        check(this.scene == null) { "two live views" }
        this.scene = scene
        viewfinders++
        return Shown().also {
            it.stream = scene.stream
            shown = it
        }
    }

    override fun end() {
        scene = null
    }

    override fun place(stream: Area, photo: Area, zoom: Float, degrees: Int) = this.photo.set(photo)

    override fun peaking(level: Int) {
    }

    override fun stopped() {
    }

    override fun look(x: Float, y: Float, then: (Boolean) -> Unit) = later(20) { then(false) }

    // ------------------------------------------------------------------------- the pages

    /** What the pages asked for: "share SAM_0001.JPG"... */
    val asked = ArrayList<String>()
    /** What the phone answers when the position is asked for. */
    var place = Front.Place(true, null)
    var trouble: Front.Note? = null
    /** Whether it has no back key. */
    var end = true
    private var viewfinder = false

    override fun connect() = link.connect()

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

    override fun next(block: () -> Unit) = later(16, block)

    override fun turned(viewfinder: Boolean, black: Boolean) {
        this.viewfinder = viewfinder
    }

    override fun hasEnd(): Boolean = end

    override fun click() {
    }

    override fun tick(strong: Boolean) {
    }

    override fun version(): String = "1.0"

    override fun options(): List<String> = listOf(Option.REVIEW, Option.GRID, Option.VOLUME, Option.PLACE)

    override fun note(): Front.Note? = trouble

    override fun also(): String = " and elsewhere"

    override fun place(then: (Front.Place) -> Unit) = onMain { then(place) }

    override fun shareJournal() {
        asked.add("journal")
    }

    override fun share(photo: Kept) {
        asked.add("share ${photo.name}")
    }

    override fun delete(photo: Kept, then: (Boolean) -> Unit) = onMain {
        files.remove(photo.name)
        then(true)
    }

    override fun play(movie: Kept) {
        asked.add("play ${movie.name}")
    }

    // ------------------------------------------------------------------------ the person

    lateinit var front: Front
        private set
    var frame = Frame(1080f, 2160f, 3f, 1f, Area())
        private set

    /** The person starts the app. */
    fun open() = ask {
        front = Front(link, this, this, this)
        front.size(frame)
        front.show()
    }

    /** The system took the app off the screen, and the person comes back to it. */
    fun again() {
        ask { front.close() }
        open()
    }

    /** On the main thread, as all that has to do with the pages. */
    fun <T> ask(what: () -> T): T {
        var got: Result<T>? = null
        val turn = Monitor()
        main.execute {
            val v = runCatching(what)
            turn.hold {
                got = v
                turn.wake()
            }
        }
        turn.hold {
            while (got == null) {
                turn.pause(1000)
            }
        }
        return got!!.getOrThrow()
    }

    fun size(f: Frame) = ask {
        frame = f
        front.size(f)
    }

    fun draw(): FakePen = ask { FakePen().also { front.draw(it) } }

    /** What is on the screen. */
    fun spots(): List<Spot> {
        draw() // that is when things are put in their places
        return ask { front.spots() }
    }

    fun says(words: String): Boolean = spots().any { it.words.contains(words) }

    fun find(words: String): Spot? = spots().lastOrNull { it.act != null && it.words == words }

    fun tap(x: Float, y: Float) {
        ask { front.touch(Touch.DOWN, floatArrayOf(x, y)) }
        ask { front.touch(Touch.UP, floatArrayOf(x, y)) }
    }

    /** On what says exactly this. False when it is not there. */
    fun tap(words: String): Boolean {
        val s = find(words) ?: return false
        tap(s.at.centerX, s.at.centerY)
        return true
    }

    /** One finger, that far in a tenth of a second. */
    fun swipe(x: Float, y: Float, byX: Float, byY: Float) {
        draw()
        ask { front.touch(Touch.DOWN, floatArrayOf(x, y)) }
        for (i in 1..6) {
            sleep(16)
            ask { front.touch(Touch.MOVE, floatArrayOf(x + byX * i / 6, y + byY * i / 6)) }
            draw()
        }
        ask { front.touch(Touch.UP, floatArrayOf(x + byX, y + byY)) }
    }

    fun back(): Boolean = ask { front.back() }
}
