package io.github.ahhj93.nxmanualremote

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.toComposeImageBitmap
import io.github.ahhj93.nxmanualremote.cam.Camera
import io.github.ahhj93.nxmanualremote.screen.Area
import io.github.ahhj93.nxmanualremote.screen.Viewfinder
import io.github.ahhj93.nxmanualremote.screen.Words.tr
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import platform.UIKit.UIImpactFeedbackGenerator
import platform.UIKit.UIImpactFeedbackStyle
import platform.UIKit.UISelectionFeedbackGenerator

/** The shared viewfinder on this phone: what it asks for, and where it is drawn. Main thread only. */
internal class Screen(private val link: Link, private val camera: Camera, private val live: Live) : Viewfinder.Host {
    val finder = Viewfinder(camera, this)

    /** Changes when something has to be drawn again. */
    var drawn by mutableIntStateOf(0)
        private set
    /** Where the live view is, in pixels. */
    var photo by mutableStateOf<Area?>(null)
        private set
    private val stream = Area()
    private var degrees = 0
    private var contours: Bitmap? = null
    private var last: Viewfinder.Review? = null
    private val touch = UISelectionFeedbackGenerator()
    private val knock = UIImpactFeedbackGenerator(style = UIImpactFeedbackStyle.UIImpactFeedbackStyleMedium)

    init {
        live.peaking = peaking()
        Locator.watcher = { redraw() }
        finder.refresh()
        // the last photo of the phone, before there is a new one
        Store.items.firstOrNull { !it.movie }?.let { i -> Store.large(i, 300) { b -> if (b != null && last == null) finder.last(Bitmap(b)) } }
    }

    fun draw(c: Canvas) {
        val pen = Paper(c)
        val mask = contours
        val at = photo
        if (mask != null && at != null && degrees == 0) {
            pen.save()
            pen.clip(at)
            pen.picture(mask, stream)
            pen.restore()
        }
        finder.draw(pen)
    }

    fun photo(r: Viewfinder.Review) {
        last = r
        finder.photo(r)
    }

    /** The contours of what is in focus, one byte per pixel. null: none. */
    fun contours(mask: ByteArray?, width: Int, height: Int) {
        contours = if (mask == null || peaking() == 0) null else {
            val pixels = ByteArray(width * height * 4)
            // the black bars of the stream make a sharp line at the edge of the photo
            val bars = camera.state().bars()
            val across = bars[0] * width / 640 + EDGE
            val down = bars[1] * height / 480 + EDGE
            for (i in mask.indices) {
                if (mask[i] != 0.toByte() && i % width in across until width - across && i / width in down until height - down) {
                    pixels[4 * i] = 0xFF.toByte()
                    pixels[4 * i + 1] = 0x2A
                    pixels[4 * i + 2] = 0x2A
                    pixels[4 * i + 3] = 0xFF.toByte()
                }
            }
            val info = ImageInfo(width, height, org.jetbrains.skia.ColorType.RGBA_8888, ColorAlphaType.PREMUL)
            Bitmap(Image.makeRaster(info, pixels, width * 4).toComposeImageBitmap())
        }
        redraw()
    }

    override fun redraw() {
        drawn++
    }

    override fun later(ms: Int, block: () -> Unit) = Link.after(ms, block)

    override fun place(stream: Area, photo: Area, zoom: Float, degrees: Int) {
        this.stream.set(stream)
        this.degrees = degrees
        this.photo = Area(photo.left, photo.top, photo.right, photo.bottom)
        live.view.place(stream, photo, degrees)
    }

    override fun streamSize(): IntArray = intArrayOf(live.width, live.height)

    override fun live(): Boolean = link.images

    override fun stats(): String = live.stats

    override fun openPhotos() {
        val kept = Store.items.firstOrNull { !it.movie }
        val r = last
        if (kept != null) {
            Viewer.open(kept)
        } else if (r != null) {
            finder.show(r)
        } else {
            finder.say(tr("Aucune photo gardée sur le téléphone (tuile Stockage)", "No photo kept on the phone (Storage tile)"))
        }
    }

    override fun hasCard(): Boolean = link.switches()

    /** The photos on the card: the camera has to leave its viewfinder. */
    override fun openCard() = link.change()

    override fun hasEnd(): Boolean = true

    override fun end() = link.quit("")

    override fun peaks(): Boolean = true

    override fun peaking(): Int = Phone.number(Viewfinder.PEAKING)

    override fun peaking(level: Int) {
        Phone.number(Viewfinder.PEAKING, level)
        live.peaking = level
        if (level == 0) {
            contours(null, 0, 0)
        }
    }

    override fun look(x: Float, y: Float, then: (Boolean) -> Unit) =
        live.look((x - stream.left) / stream.width, (y - stream.top) / stream.height, floatArrayOf((photo!!.left - stream.left) / stream.width,
            (photo!!.top - stream.top) / stream.height, (photo!!.right - stream.left) / stream.width, (photo!!.bottom - stream.top) / stream.height), then)

    override fun fix(): Viewfinder.Fix = Locator.fix()

    override fun on(option: String): Boolean = Phone.on(option, option != Viewfinder.GRID)

    override fun turn(option: String, on: Boolean) = Phone.turn(option, on)

    override fun keeps(): Boolean = Link.keeps(camera)

    override fun click() {
    }

    override fun tick(strong: Boolean) = if (strong) knock.impactOccurred() else touch.selectionChanged()

    private companion object {
        const val EDGE = 4
    }
}
