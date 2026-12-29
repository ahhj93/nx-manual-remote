package io.github.ahhj93.nxmanualremote

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.toComposeImageBitmap
import io.github.ahhj93.nxmanualremote.Phone.onMain
import io.github.ahhj93.nxmanualremote.app.Kept
import io.github.ahhj93.nxmanualremote.app.Link
import io.github.ahhj93.nxmanualremote.app.Scene
import io.github.ahhj93.nxmanualremote.cam.Camera
import io.github.ahhj93.nxmanualremote.cam.Echo
import io.github.ahhj93.nxmanualremote.cam.IOException
import io.github.ahhj93.nxmanualremote.cam.Log
import io.github.ahhj93.nxmanualremote.screen.Area
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import platform.UIKit.UIImpactFeedbackGenerator
import platform.UIKit.UIImpactFeedbackStyle
import platform.UIKit.UISelectionFeedbackGenerator

/** The shared viewfinder on this phone: where it is drawn, and what only an iPhone can do for it. Main thread only. */
internal class Screen(link: Link, private val camera: Camera) : Scene.View {
    /** Changes when something has to be drawn again. */
    var drawn by mutableIntStateOf(0)
        private set
    /** Where the live view is, in pixels. */
    var photo by mutableStateOf<Area?>(null)
        private set
    private val stream = Area()
    private var degrees = 0
    private var contours: Bitmap? = null
    private val touch = UISelectionFeedbackGenerator()
    private val knock = UIImpactFeedbackGenerator(style = UIImpactFeedbackStyle.UIImpactFeedbackStyleMedium)
    private val scene = Scene(link, camera, Phone, this)
    val finder = scene.finder
    val live = Live(scene.stream) { mask, w, h -> onMain { contours(mask, w, h) } }
    private var closed = false
    private var echo: Echo? = null

    init {
        try {
            echo = Echo(camera.stream()[0]).also { it.start() }
        } catch (e: IOException) {
            Log.d("echo: ${e.message}")
        }
        scene.open(live)
        scene.show()
    }

    fun close() {
        closed = true
        echo?.close()
        scene.close()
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

    /** How much is shown of what is in focus, as with its tile. */
    fun focus(level: Int) = scene.peaking(level)

    /** The contours of what is in focus, one byte per pixel. */
    private fun contours(mask: ByteArray, width: Int, height: Int) {
        if (closed || live.peaking == 0 || !scene.live()) {
            return
        }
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
        val info = ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.PREMUL)
        contours = Bitmap(Image.makeRaster(info, pixels, width * 4).toComposeImageBitmap())
        redraw()
    }

    // -------------------------------------------------------------------- for the scene

    override fun redraw() {
        drawn++
    }

    override fun place(stream: Area, photo: Area, zoom: Float, degrees: Int) {
        this.stream.set(stream)
        this.degrees = degrees
        this.photo = Area(photo.left, photo.top, photo.right, photo.bottom)
        live.view.place(stream, photo, degrees)
    }

    override fun peaking(level: Int) {
        live.peaking = level
        if (level == 0) {
            stopped()
        }
    }

    override fun stopped() {
        contours = null
        redraw()
    }

    override fun look(x: Float, y: Float, then: (Boolean) -> Unit) {
        val at = photo ?: return then(false)
        live.look((x - stream.left) / stream.width, (y - stream.top) / stream.height, floatArrayOf((at.left - stream.left) / stream.width,
            (at.top - stream.top) / stream.height, (at.right - stream.left) / stream.width, (at.bottom - stream.top) / stream.height), then)
    }

    override fun open(photo: Kept) = Viewer.open(photo as Store.Item)

    override fun hasEnd(): Boolean = true

    override fun click() {
    }

    override fun tick(strong: Boolean) = if (strong) knock.impactOccurred() else touch.selectionChanged()

    private companion object {
        const val EDGE = 4
    }
}
