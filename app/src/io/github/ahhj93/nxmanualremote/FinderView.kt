package io.github.ahhj93.nxmanualremote

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View
import io.github.ahhj93.nxmanualremote.screen.Viewfinder
import io.github.ahhj93.nxmanualremote.screen.Viewfinder.Touch

/** The shared viewfinder on the screen of Android: everything over and around the live image. */
@SuppressLint("ViewConstructor")
internal class FinderView(c: Context, private val finder: Viewfinder) : View(c) {
    private val paper = Paper()

    init {
        isHapticFeedbackEnabled = true
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (w > 0) {
            finder.size(w, h, resources.displayMetrics.density)
        }
    }

    override fun onDraw(c: Canvas) = finder.draw(paper.on(c))

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val what = when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> Touch.DOWN
            MotionEvent.ACTION_MOVE -> Touch.MOVE
            MotionEvent.ACTION_POINTER_DOWN -> Touch.MORE
            MotionEvent.ACTION_POINTER_UP -> Touch.LESS
            MotionEvent.ACTION_UP -> Touch.UP
            MotionEvent.ACTION_CANCEL -> Touch.CANCEL
            else -> return true
        }
        // the finger that leaves is still counted by Android
        val gone = if (what == Touch.LESS) e.actionIndex else -1
        val at = FloatArray(2 * (e.pointerCount - if (gone < 0) 0 else 1))
        var n = 0
        for (i in 0 until e.pointerCount) {
            if (i != gone) {
                at[n++] = e.getX(i)
                at[n++] = e.getY(i)
            }
        }
        finder.touch(what, at)
        return true
    }
}
