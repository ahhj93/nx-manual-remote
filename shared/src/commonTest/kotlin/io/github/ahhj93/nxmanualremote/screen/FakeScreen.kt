package io.github.ahhj93.nxmanualremote.screen

import io.github.ahhj93.nxmanualremote.cam.Camera
import io.github.ahhj93.nxmanualremote.cam.Position
import io.github.ahhj93.nxmanualremote.cam.Contact
import io.github.ahhj93.nxmanualremote.cam.IOException
import io.github.ahhj93.nxmanualremote.cam.Monitor
import io.github.ahhj93.nxmanualremote.cam.Photo
import io.github.ahhj93.nxmanualremote.cam.Setting
import io.github.ahhj93.nxmanualremote.cam.nanoTime
import io.github.ahhj93.nxmanualremote.cam.sleep
import kotlin.math.abs

/** A photo that only has a size. */
internal class FakePicture(override val width: Int, override val height: Int) : Picture

/** Remembers the texts it was asked to write, and where. */
internal class FakePen : Pen {
    class Text(val words: String, val at: Area, val color: Int)

    val texts = ArrayList<Text>()
    var pictures = 0
    private var wide = false

    override fun wide(on: Boolean) {
        wide = on
    }

    // where things are now drawn, and what is seen of it

    private var x = 0f
    private var y = 0f
    private var seen = Area(-1e6f, -1e6f, 1e6f, 1e6f)

    override fun text(s: String, x: Float, baseline: Float, size: Float, bold: Boolean, color: Int, fromLeft: Boolean) {
        val width = measure(s, size, bold)
        val left = this.x + if (fromLeft) x else x - width / 2
        val at = Area(left, y + baseline - size * 0.72f, left + width, y + baseline)
        // the values at the ends of the dial are cut, as is the end of a page
        if (at.left >= seen.left - 1 && at.right <= seen.right + 1 && at.top >= seen.top - 1 && at.bottom <= seen.bottom + 1) {
            texts.add(Text(s, at, color))
        }
    }

    /** About as the letters of the app. */
    override fun measure(s: String, size: Float, bold: Boolean): Float = s.length * size * if (wide) (if (bold) 0.55f else 0.53f) else if (bold) 0.46f else 0.44f

    override fun drop(size: Float, bold: Boolean): Float = size * 0.36f

    override fun picture(p: Picture, to: Area) {
        pictures++
    }

    private val saved = ArrayList<Triple<Float, Float, Area>>()

    override fun save() {
        saved.add(Triple(x, y, seen))
    }

    override fun restore() {
        val (x, y, seen) = saved.removeAt(saved.size - 1)
        this.x = x
        this.y = y
        this.seen = seen
    }

    override fun clip(a: Area) {
        seen = Area(maxOf(seen.left, a.left + x), maxOf(seen.top, a.top + y), minOf(seen.right, a.right + x), minOf(seen.bottom, a.bottom + y))
    }

    override fun box(a: Area, color: Int, radius: Float) {
    }

    override fun frame(a: Area, color: Int, width: Float, radius: Float) {
    }

    override fun disc(x: Float, y: Float, radius: Float, color: Int) {
    }

    override fun ring(x: Float, y: Float, radius: Float, color: Int, width: Float) {
    }

    override fun line(x1: Float, y1: Float, x2: Float, y2: Float, color: Int, width: Float) {
    }

    override fun trace(t: Trace, color: Int, width: Float, round: Boolean) {
    }

    override fun move(x: Float, y: Float) {
        this.x += x
        this.y += y
    }

    override fun scale(k: Float) {
    }

    override fun rotate(degrees: Float, x: Float, y: Float) {
    }

    override fun stamp(name: String, side: Int, x: Int, y: Int, paint: (Pen) -> Unit) {
    }
}

/**
 * A phone that only exists here, with the viewfinder of app/test/fake_camera.py on its
 * screen. Its time only goes on with wait(), so nothing has to be waited for but the camera.
 */
internal class FakeScreen(host: String, address: String) : Viewfinder.Host, Camera.Listener {
    private class Later(val at: Long, val block: () -> Unit)

    private var time = 1000000L
    private val later = ArrayList<Later>()
    private val lock = Monitor()
    private val told = ArrayList<() -> Unit>()

    val cam: Camera
    val finder: Viewfinder
    var width = 0
        private set
    var height = 0
        private set
    /** Pixels of a dp. */
    var density = 1f
        private set

    // what the phone would answer
    var live = true
    var poor = false
    var where = Viewfinder.Fix.OFF
    val options = hashMapOf(Viewfinder.REVIEW to true)
    var level = 0
    /** What the viewfinder asked for: "photos", "card", "end". */
    val asked = ArrayList<String>()
    /** How the live view was last placed. */
    var zoom = 0f
        private set
    var degrees = 0
        private set
    val photo = Area()

    init {
        val contact = Contact(host, address, "02:12:34:56:78:9a")
        contact.open(object : Contact.Progress {
            override fun waitingForPermission() {
            }
        })
        cam = Camera.connect(contact)
        cam.start(this)
        finder = Viewfinder(cam, this)
    }

    fun size(width: Int, height: Int, density: Float) {
        this.width = width
        this.height = height
        this.density = density
        finder.size(width, height, density)
    }

    fun close() {
        finder.close()
        cam.close(true)
    }

    // --------------------------------------------------------------------- the person

    fun touch(x: Float, y: Float) = finder.touch(Viewfinder.Touch.DOWN, floatArrayOf(x, y))

    fun move(x: Float, y: Float) = finder.touch(Viewfinder.Touch.MOVE, floatArrayOf(x, y))

    fun letGo(x: Float, y: Float) = finder.touch(Viewfinder.Touch.UP, floatArrayOf(x, y))

    fun tap(x: Float, y: Float) {
        touch(x, y)
        wait(60)
        letGo(x, y)
        wait(60)
        settle()
    }

    /** On a setting or a button: see Viewfinder.spot(). False when it is not there. */
    fun tap(name: String): Boolean {
        val at = finder.spot(name) ?: return false
        tap(at.centerX, at.centerY)
        return true
    }

    /** On these words. False when they are not there. */
    fun tapWords(words: String): Boolean {
        val at = draw().texts.lastOrNull { it.words == words }?.at ?: return false
        tap(at.centerX, at.centerY)
        return true
    }

    fun draw(): FakePen = FakePen().also { finder.draw(it) }

    fun reads(words: String): Boolean = draw().texts.any { it.words.contains(words) }

    /** Milliseconds. */
    fun wait(ms: Int) {
        val end = time + ms
        while (true) {
            val next = later.filter { it.at <= end }.minByOrNull { it.at } ?: break
            later.remove(next)
            time = maxOf(time, next.at)
            next.block()
        }
        time = end
    }

    /** Until the camera did all that it was asked. */
    fun settle() {
        val end = nanoTime() + 10000000000L
        var calm = 0
        while (calm < 3) {
            calm = if (cam.phase() == Camera.Phase.READY && !cam.working()) calm + 1 else 0
            sleep(10)
            if (nanoTime() > end) {
                throw IOException("the camera is still busy: ${cam.phase()}")
            }
        }
        val all = lock.hold { ArrayList(told).also { told.clear() } }
        for (block in all) {
            block()
        }
        finder.refresh()
    }

    private fun tell(block: () -> Unit) {
        lock.hold { told.add(block) }
    }

    // ---------------------------------------------------------------------- the phone

    override fun now(): Long = time

    override fun redraw() {
    }

    override fun later(ms: Int, block: () -> Unit) {
        later.add(Later(time + ms, block))
    }

    override fun place(stream: Area, photo: Area, zoom: Float, degrees: Int) {
        this.zoom = zoom
        this.degrees = degrees
        this.photo.set(photo)
    }

    override fun streamSize(): IntArray = intArrayOf(640, 480)

    override fun live(): Boolean = live

    override fun stats(): String = "640x480, 30 fps"

    override fun openPhotos() {
        asked.add("photos")
    }

    override fun hasCard(): Boolean = true

    override fun openCard() {
        asked.add("card")
    }

    override fun hasEnd(): Boolean = true

    override fun end() {
        asked.add("end")
    }

    override fun peaks(): Boolean = true

    override fun peaking(): Int = level

    override fun peaking(level: Int) {
        this.level = level
    }

    override fun look(x: Float, y: Float, then: (Boolean) -> Unit) {
        val answer = poor
        later(20) { then(answer) }
    }

    override fun fix(): Viewfinder.Fix = where

    override fun on(option: String): Boolean = options[option] == true

    override fun turn(option: String, on: Boolean) {
        options[option] = on
    }

    override fun keeps(): Boolean = false

    override fun click() {
    }

    override fun tick(strong: Boolean) {
    }

    // ------------------------------------------------------------------ the camera

    override fun changed() {
    }

    override fun reopen() {
    }

    override fun liveView(allowed: Boolean) {
    }

    override fun place(): Position? = null

    override fun taken(file: String) {
    }

    override fun coming(photo: Photo) {
    }

    override fun photo(photo: Photo) =
        tell { finder.photo(Viewfinder.Review(FakePicture(1080, 720), photo.name, photo.shutter, photo.aperture, photo.iso)) }

    override fun failed(problem: Camera.Problem, detail: String) = tell { finder.failed(problem) }

    override fun gone(detail: String) {
    }

    companion object {
        /** Words over other words, or out of the screen. Empty when all can be read. */
        fun faults(pen: FakePen, width: Int, height: Int): List<String> {
            val all = ArrayList<String>()
            for ((i, a) in pen.texts.withIndex()) {
                if (a.at.left < -1 || a.at.top < -1 || a.at.right > width + 1 || a.at.bottom > height + 1) {
                    all.add("\"${a.words}\" is out of the screen")
                }
                for (b in pen.texts.subList(i + 1, pen.texts.size)) {
                    val over = abs(a.at.centerX - b.at.centerX) < (a.at.width + b.at.width) / 2 - 1 && abs(a.at.centerY - b.at.centerY) < (a.at.height + b.at.height) / 2 - 1
                    if (over) {
                        all.add("\"${a.words}\" is over \"${b.words}\"")
                    }
                }
            }
            return all
        }

        /** Every setting that the viewfinder can show. */
        val SPOTS = Setting.values().map { it.name } + listOf(Viewfinder.PEAKING, "magnifier", Viewfinder.REVIEW, "shutter", "record", "thumb", "info", "end", "card", "closer", "wider")
    }
}
