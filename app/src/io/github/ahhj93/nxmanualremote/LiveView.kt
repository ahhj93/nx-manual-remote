package io.github.ahhj93.nxmanualremote

import android.graphics.RectF
import android.os.Build
import android.os.SystemClock
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import io.github.ahhj93.nxmanualremote.app.Stream
import io.github.ahhj93.nxmanualremote.cam.Aim
import io.github.ahhj93.nxmanualremote.cam.Camera
import io.github.ahhj93.nxmanualremote.cam.Log
import io.github.ahhj93.nxmanualremote.page.Scene
import io.github.ahhj93.nxmanualremote.screen.Area
import kotlin.math.roundToInt

/** The live image and the contours in focus over it, under the page that shows the viewfinder. Main thread only. */
internal class LiveView(private val root: FrameLayout) : Scene.View, Peaking.Listener, SurfaceHolder.Callback {
    private var scene: Scene? = null
    private var player: LivePlayer? = null
    private val peaking = Peaking(this)
    private lateinit var peaks: PeakingView
    private lateinit var surface: SurfaceView
    /** Left, top, right and bottom of the photo in the live view, from 0 to 1. */
    private val part = floatArrayOf(0f, 0f, 1f, 1f)

    override fun begin(scene: Scene, camera: Camera): Stream.Display {
        this.scene = scene
        val p = LivePlayer(root.context, scene.stream, peaking)
        player = p
        surface = SurfaceView(root.context)
        surface.holder.addCallback(this)
        surface.visibility = View.GONE // until its size is known
        peaks = PeakingView(root.context)
        root.addView(surface, 0, FrameLayout.LayoutParams(1, 1))
        root.addView(peaks, 1, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        return p
    }

    override fun end() {
        scene = null
        player?.show(null)
        player = null
        root.removeView(peaks)
        root.removeView(surface)
    }

    // ------------------------------------------------------------------------- picture

    override fun surfaceCreated(holder: SurfaceHolder) {
        if (holder === surface.holder) {
            player?.show(holder.surface)
        }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {
    }

    override fun surfaceDestroyed(holder: SurfaceHolder?) {
        if (holder === surface.holder) {
            player?.show(null)
            peaks.clear()
        }
    }

    override fun place(stream: Area, photo: Area, zoom: Float, degrees: Int) {
        // the bars are the same on both sides: the photo is in the middle of the stream, however much it is enlarged
        val across = stream.width / zoom
        val down = stream.height / zoom
        part[0] = 0.5f - photo.width / 2 / across
        part[1] = 0.5f - photo.height / 2 / down
        part[2] = 0.5f + photo.width / 2 / across
        part[3] = 0.5f + photo.height / 2 / down
        val w = photo.width / 2 * zoom
        val h = photo.height / 2 * zoom
        peaks.place(stream, RectF(stream.centerX - w, stream.centerY - h, stream.centerX + w, stream.centerY + h), photo, degrees)
        player?.turn(degrees)
        val on = surface
        val before = on.layoutParams as FrameLayout.LayoutParams
        val left = stream.left.roundToInt()
        val top = stream.top.roundToInt()
        val now = FrameLayout.LayoutParams(stream.right.roundToInt() - left, stream.bottom.roundToInt() - top)
        if (before.width == now.width && before.height == now.height && before.leftMargin == left && before.topMargin == top) {
            return
        }
        // before Android 7, a new size only counts together with a new place, where 0 and -1 are the same
        val still = Build.VERSION.SDK_INT < 24 && before.leftMargin == left && before.topMargin == top
        now.leftMargin = if (still) left - 2 else left
        now.topMargin = top
        // this is called while the views are being laid out
        App.phone.onMain {
            // only what is on the screen grows, not the images behind it
            on.holder.setFixedSize(across.roundToInt(), down.roundToInt())
            on.layoutParams = now
            on.visibility = View.VISIBLE
        }
    }

    override fun stopped() = peaks.clear()

    override fun look(x: Float, y: Float, then: (Boolean) -> Unit) {
        val t = SystemClock.elapsedRealtime()
        val p = surface.layoutParams as FrameLayout.LayoutParams
        Glimpse.take(surface) { pixels ->
            if (pixels == null) {
                then(false)
            } else {
                val seen = Aim.look(pixels, Glimpse.WIDTH, Glimpse.HEIGHT, part, (x - p.leftMargin) / p.width, (y - p.topMargin) / p.height)
                Log.d("aim: contrast ${seen[0]}, brightness ${seen[1]}, in ${SystemClock.elapsedRealtime() - t} ms")
                then(seen[0] < Aim.POOR)
            }
        }
    }

    // -------------------------------------------------------------------- the contours

    override fun peaking(level: Int) {
        peaking.level(level)
        if (level == 0) {
            peaks.clear()
        }
    }

    /** From the peaking. */
    override fun peaks(mask: ByteArray, width: Int, height: Int) = App.phone.onMain {
        val s = scene
        if (s != null && s.peaking() != 0 && s.live()) {
            peaks.show(mask, width, height)
        }
        peaking.taken()
    }

    /** From the peaking. All phones with Android 5 have a second decoder, but it can fail. */
    override fun noPeaks() = App.phone.onMain { scene?.noPeaks() }
}
