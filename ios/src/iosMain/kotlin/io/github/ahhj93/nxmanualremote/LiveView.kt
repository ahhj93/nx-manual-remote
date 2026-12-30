package io.github.ahhj93.nxmanualremote

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toComposeImageBitmap
import io.github.ahhj93.nxmanualremote.Phone.onMain
import io.github.ahhj93.nxmanualremote.app.Stream
import io.github.ahhj93.nxmanualremote.cam.Camera
import io.github.ahhj93.nxmanualremote.cam.Echo
import io.github.ahhj93.nxmanualremote.cam.IOException
import io.github.ahhj93.nxmanualremote.cam.Log
import io.github.ahhj93.nxmanualremote.page.Scene
import io.github.ahhj93.nxmanualremote.screen.Area
import io.github.ahhj93.nxmanualremote.screen.Pen
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo

/** The live image and the contours in focus over it, under the page that shows the viewfinder. Main thread only. */
internal object LiveView : Scene.View {
    private var scene: Scene? = null
    /** What decodes it, while there is a viewfinder. */
    var live by mutableStateOf<Live?>(null)
        private set
    /** Where it is, in pixels. */
    var photo by mutableStateOf<Area?>(null)
        private set
    private val stream = Area()
    private var degrees = 0
    private var contours: Bitmap? = null
    private var echo: Echo? = null

    override fun begin(scene: Scene, camera: Camera): Stream.Display {
        try {
            echo = Echo(camera.stream()[0]).also { it.start() }
        } catch (e: IOException) {
            Log.d("echo: ${e.message}")
        }
        val now = Live(scene.stream) { mask, w, h -> onMain { contours(mask, w, h) } }
        this.scene = scene
        live = now
        return now
    }

    override fun end() {
        echo?.close()
        echo = null
        scene = null
        live = null
        photo = null
        contours = null
    }

    fun draw(pen: Pen) {
        val mask = contours
        val at = photo
        if (mask != null && at != null && degrees == 0) {
            pen.save()
            pen.clip(at)
            pen.picture(mask, stream)
            pen.restore()
        }
    }

    /** The contours of what is in focus, one byte per pixel. */
    private fun contours(mask: ByteArray, width: Int, height: Int) {
        val s = scene ?: return
        if (live?.peaking == 0 || !s.live()) {
            return
        }
        val pixels = ByteArray(width * height * 4)
        // the black bars of the stream make a sharp line at the edge of the photo
        val bars = s.camera.state().bars()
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
        Home.redraw()
    }

    override fun place(stream: Area, photo: Area, zoom: Float, degrees: Int) {
        this.stream.set(stream)
        this.degrees = degrees
        this.photo = Area(photo.left, photo.top, photo.right, photo.bottom)
        live?.view?.place(stream, photo, degrees)
    }

    override fun peaking(level: Int) {
        live?.peaking = level
        if (level == 0) {
            stopped()
        }
    }

    override fun stopped() {
        contours = null
        Home.redraw()
    }

    override fun look(x: Float, y: Float, then: (Boolean) -> Unit) {
        val at = photo ?: return then(false)
        val from = live ?: return then(false)
        from.look((x - stream.left) / stream.width, (y - stream.top) / stream.height, floatArrayOf((at.left - stream.left) / stream.width,
            (at.top - stream.top) / stream.height, (at.right - stream.left) / stream.width, (at.bottom - stream.top) / stream.height), then)
    }

    private const val EDGE = 4
}
