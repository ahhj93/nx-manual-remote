package io.github.ahhj93.nxmanualremote

import android.app.Activity
import android.content.Intent
import android.graphics.RectF
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.SoundEffectConstants
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.widget.FrameLayout
import io.github.ahhj93.nxmanualremote.app.Kept
import io.github.ahhj93.nxmanualremote.app.Link
import io.github.ahhj93.nxmanualremote.app.Option
import io.github.ahhj93.nxmanualremote.app.Scene
import io.github.ahhj93.nxmanualremote.cam.Aim
import io.github.ahhj93.nxmanualremote.cam.Camera
import io.github.ahhj93.nxmanualremote.cam.Log
import io.github.ahhj93.nxmanualremote.screen.Area
import io.github.ahhj93.nxmanualremote.screen.Colors
import kotlin.math.roundToInt

/** The viewfinder: the live image, the contours in focus over it, then the shared screen in FinderView. */
class Finder : Activity(), Link.Watcher, Scene.View, Peaking.Listener, SurfaceHolder.Callback {
    private val link = App.link
    private var camera: Camera? = null
    /** null when there was no camera any more. */
    private var scene: Scene? = null
    private lateinit var player: LivePlayer
    private val peaking = Peaking(this)
    private lateinit var peaks: PeakingView
    private lateinit var surface: SurfaceView
    private lateinit var view: FinderView
    /** Left, top, right and bottom of the photo in the live view, from 0 to 1. */
    private val part = floatArrayOf(0f, 0f, 1f, 1f)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val cam = link.camera
        if (cam == null) {
            finish()
            return
        }
        camera = cam
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_FULLSCREEN)
        val s = Scene(link, cam, App.phone, this)
        scene = s
        player = LivePlayer(this, s.stream, peaking)
        surface = SurfaceView(this)
        surface.holder.addCallback(this)
        surface.visibility = View.GONE // until its size is known
        peaks = PeakingView(this)
        view = FinderView(this, s.finder)
        val root = FrameLayout(this)
        root.setBackgroundColor(Colors.BLACK)
        root.addView(surface, FrameLayout.LayoutParams(1, 1))
        root.addView(peaks, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        root.addView(view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        setContentView(root)
        link.watch(this, true)
        s.open(player)
    }

    override fun onStart() {
        super.onStart()
        scene?.show()
    }

    override fun onStop() {
        super.onStop()
        scene?.hide()
    }

    override fun onDestroy() {
        super.onDestroy()
        val s = scene ?: return
        s.close()
        player.show(null)
        link.watch(this, false)
    }

    override fun onWindowFocusChanged(focus: Boolean) {
        super.onWindowFocusChanged(focus)
        if (focus) {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }

    override fun link() {
        if (link.step != Link.Step.READY || link.camera !== camera) {
            finish()
        }
    }

    // ---------------------------------------------------------------------------- keys

    override fun onBackPressed() {
        if (scene?.back() != false) {
            finish()
        }
    }

    private fun isRelease(key: Int): Boolean = scene != null && (key == KeyEvent.KEYCODE_CAMERA ||
        (key == KeyEvent.KEYCODE_VOLUME_UP || key == KeyEvent.KEYCODE_VOLUME_DOWN) && App.phone.on(Option.VOLUME))

    override fun onKeyDown(key: Int, e: KeyEvent): Boolean {
        if (!isRelease(key)) {
            return super.onKeyDown(key, e)
        }
        if (e.repeatCount == 0) {
            scene?.finder?.press()
        }
        return true
    }

    override fun onKeyUp(key: Int, e: KeyEvent): Boolean {
        if (!isRelease(key)) {
            return super.onKeyUp(key, e)
        }
        scene?.finder?.letGo(!e.isCanceled)
        return true
    }

    // ------------------------------------------------------------------------- picture

    override fun surfaceCreated(holder: SurfaceHolder) = player.show(holder.surface)

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) {
    }

    override fun surfaceDestroyed(holder: SurfaceHolder?) {
        player.show(null)
        peaks.clear()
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
        player.turn(degrees)
        val before = surface.layoutParams as FrameLayout.LayoutParams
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
            surface.holder.setFixedSize(across.roundToInt(), down.roundToInt())
            surface.layoutParams = now
            surface.visibility = View.VISIBLE
        }
    }

    override fun stopped() = peaks.clear()

    override fun redraw() = view.invalidate()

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
        if (scene?.peaking() != 0 && scene?.live() == true) {
            peaks.show(mask, width, height)
        }
        peaking.taken()
    }

    /** From the peaking. All phones with Android 5 have a second decoder, but it can fail. */
    override fun noPeaks() = App.phone.onMain { scene?.noPeaks() }

    // ---------------------------------------------------------------------- the person

    override fun open(photo: Kept) = startActivity(Intent(this, Viewer::class.java))

    override fun hasEnd(): Boolean = false

    override fun click() = view.playSoundEffect(SoundEffectConstants.CLICK)

    override fun tick(strong: Boolean) {
        view.performHapticFeedback(if (strong) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.VIRTUAL_KEY)
    }
}
