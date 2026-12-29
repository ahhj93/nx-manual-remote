package io.github.ahhj93.nxmanualremote

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.os.Bundle
import android.os.SystemClock
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import io.github.ahhj93.nxmanualremote.app.Kept
import io.github.ahhj93.nxmanualremote.app.Pages
import io.github.ahhj93.nxmanualremote.cam.Worker
import io.github.ahhj93.nxmanualremote.screen.Colors
import io.github.ahhj93.nxmanualremote.screen.Picture
import io.github.ahhj93.nxmanualremote.screen.Words.tr
import kotlin.math.abs

/** The photos received, one at a time: see the shared Pages. */
class Viewer : Activity(), Pages.Host {
    private var pages: Pages? = null
    private lateinit var view: PagesView
    private lateinit var name: TextView
    private val loader = Worker("viewer")

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val id = state?.getString(ID) ?: intent.getStringExtra(ID)
        val all = Store.list(this).filter { !it.movie }
        if (all.isEmpty()) {
            finish()
            return
        }
        val p = Pages(all, all.firstOrNull { it.id == id }, this)
        pages = p
        view = PagesView(this, p)
        val root = FrameLayout(this)
        root.setBackgroundColor(Colors.BLACK)
        root.addView(view)
        val bar = LinearLayout(this)
        bar.setGravity(Gravity.CENTER_VERTICAL)
        bar.setBackgroundColor(0xA0000000.toInt())
        bar.setPadding(Ui.px(this, 16f), 0, Ui.px(this, 4f), 0)
        name = Ui.text(this, "", 15f, Colors.WHITE, Ui.MEDIUM)
        name.setSingleLine()
        bar.addView(name, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        bar.addView(Ui.action(this, tr("Partager", "Share")) { share() })
        bar.addView(Ui.action(this, tr("Supprimer", "Delete")) { delete() })
        root.addView(bar, FrameLayout.LayoutParams(MATCH_PARENT, Ui.px(this, 52f), Gravity.BOTTOM))
        setContentView(root)
        turned()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString(ID, photo()?.id)
    }

    override fun onDestroy() {
        super.onDestroy()
        loader.shutdown()
    }

    private fun photo(): Store.Item? = pages?.photo() as Store.Item?

    private fun share() {
        val i = Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, (photo() ?: return).uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(i, tr("Partager la photo", "Share the photo")))
    }

    private fun delete() {
        val i = photo() ?: return
        AlertDialog.Builder(this).setMessage(Pages.sure()).setPositiveButton(tr("Supprimer", "Delete")) { _, _ ->
            val p = pages
            if (!Store.delete(this, i)) {
                Toast.makeText(this, tr("Android a refusé", "Android refused"), Toast.LENGTH_SHORT).show()
            } else if (p != null) {
                p.remove(i)
            }
        }.setNegativeButton(tr("Annuler", "Cancel"), null).show()
    }

    // -------------------------------------------------------------------- for the pages

    override fun redraw() = view.invalidate()

    override fun turned() {
        val p = pages ?: return
        name.text = p.title()
        if (p.size() == 0) {
            finish()
        }
    }

    override fun next(block: () -> Unit) = view.postOnAnimation(block)

    override fun now(): Long = SystemClock.elapsedRealtime()

    override fun load(photo: Kept, then: (Picture?) -> Unit) {
        // twice the screen: enough to judge the focus
        val side = 2 * minOf(view.width, view.height)
        loader.execute {
            val b = Store.load(this, photo as Store.Item, side, side * 2 / 3)
            App.phone.onMain { then(b?.let { Paper.Image(it) }) }
        }
    }

    @SuppressLint("ViewConstructor")
    private class PagesView(c: Context, private val pages: Pages) : View(c) {
        private val paper = Paper()
        /** Of the last finger that left quickly, in dp per second. */
        private var speed = 0f

        private val touch = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onScroll(a: MotionEvent?, b: MotionEvent, x: Float, y: Float): Boolean {
                if (b.pointerCount == 1 || pages.closer()) {
                    pages.push(-x, -y)
                }
                return true
            }

            override fun onFling(a: MotionEvent?, b: MotionEvent, vx: Float, vy: Float): Boolean {
                speed = if (abs(vx) > abs(vy)) vx / resources.displayMetrics.density else 0f
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                pages.doubleTap(e.x, e.y)
                return true
            }
        })

        private val pinch = ScaleGestureDetector(c, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(g: ScaleGestureDetector): Boolean {
                pages.pinch(g.scaleFactor, g.focusX, g.focusY)
                return true
            }
        })

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            speed = 0f
            pinch.onTouchEvent(e)
            touch.onTouchEvent(e)
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
                pages.letGo(speed)
            }
            return true
        }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) = pages.size(w, h)

        override fun onDraw(c: Canvas) = pages.draw(paper.on(c))
    }

    internal companion object {
        /** Which photo to show. Without it, the last one. */
        const val ID = "id"
    }
}
