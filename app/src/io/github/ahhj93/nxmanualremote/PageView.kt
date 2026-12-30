package io.github.ahhj93.nxmanualremote

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import io.github.ahhj93.nxmanualremote.page.Frame
import io.github.ahhj93.nxmanualremote.page.Front
import io.github.ahhj93.nxmanualremote.page.Spot
import io.github.ahhj93.nxmanualremote.screen.Area
import io.github.ahhj93.nxmanualremote.screen.Viewfinder.Touch
import kotlin.math.roundToInt

/** The shared pages on the screen of Android. */
@SuppressLint("ViewConstructor")
internal class PageView(c: Context) : View(c) {
    lateinit var front: Front
    private val paper = Paper()
    private val reader = Reader()
    private val readers = c.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager

    init {
        isHapticFeedbackEnabled = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (w > 0) {
            val m = resources.displayMetrics
            // Android keeps what is under its bars away from this
            front.size(Frame(w.toFloat(), h.toFloat(), m.density, m.scaledDensity / m.density, Area()))
        }
    }

    override fun onDraw(c: Canvas) = front.draw(paper.on(c))

    fun changed() {
        invalidate()
        if (readers.isEnabled) {
            reader.changed()
        }
    }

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
        front.touch(what, at)
        return true
    }

    // --------------------------------------------- for a person who does not see the screen

    override fun getAccessibilityNodeProvider(): AccessibilityNodeProvider = reader

    override fun dispatchHoverEvent(e: MotionEvent): Boolean {
        if (!readers.isTouchExplorationEnabled) {
            return super.dispatchHoverEvent(e)
        }
        reader.hover(if (e.actionMasked == MotionEvent.ACTION_HOVER_EXIT) null else e)
        return true
    }

    /** Tells Android what there is on the page, as if each thing was a view. */
    private inner class Reader : AccessibilityNodeProvider() {
        private var spots: List<Spot> = ArrayList()
        private var focused = NOTHING
        private var hovered = NOTHING
        private var told = false

        override fun createAccessibilityNodeInfo(id: Int): AccessibilityNodeInfo? {
            spots = front.spots()
            if (id == HOST_VIEW_ID) {
                val n = AccessibilityNodeInfo.obtain(this@PageView)
                onInitializeAccessibilityNodeInfo(n)
                for (i in spots.indices) {
                    n.addChild(this@PageView, i)
                }
                n.isScrollable = true
                n.addAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                n.addAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                return n
            }
            val s = spots.getOrNull(id) ?: return null
            val n = AccessibilityNodeInfo.obtain(this@PageView, id)
            n.setParent(this@PageView)
            n.packageName = context.packageName
            n.className = "android.widget." + if (s.on != null) "Switch" else if (s.act != null) "Button" else "TextView"
            n.contentDescription = s.words
            val r = Rect(s.at.left.roundToInt(), s.at.top.roundToInt(), s.at.right.roundToInt(), s.at.bottom.roundToInt())
            n.setBoundsInParent(r)
            val corner = IntArray(2)
            getLocationOnScreen(corner)
            r.offset(corner[0], corner[1])
            n.setBoundsInScreen(r)
            n.isEnabled = true
            n.isVisibleToUser = true
            n.isFocusable = true
            n.isCheckable = s.on != null
            n.isChecked = s.on == true
            if (s.act != null) {
                n.isClickable = true
                n.addAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            n.isAccessibilityFocused = focused == id
            n.addAction(if (focused == id) AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS else AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)
            return n
        }

        override fun performAction(id: Int, action: Int, given: Bundle?): Boolean {
            if (id == HOST_VIEW_ID) {
                return when (action) {
                    AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> front.further(true)
                    AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> front.further(false)
                    else -> performAccessibilityAction(action, given)
                }
            }
            when (action) {
                AccessibilityNodeInfo.ACTION_CLICK -> {
                    val act = spots.getOrNull(id)?.act ?: return false
                    act()
                    send(id, AccessibilityEvent.TYPE_VIEW_CLICKED)
                }
                AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS -> {
                    focused = id
                    send(id, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED)
                }
                AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS -> {
                    focused = NOTHING
                    send(id, AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED)
                }
                else -> return false
            }
            return true
        }

        /** at: null when the finger left. */
        fun hover(at: MotionEvent?) {
            spots = front.spots()
            val now = if (at == null) NOTHING else spots.indexOfLast { it.at.contains(at.x, at.y) }
            if (now != hovered) {
                val before = hovered
                hovered = now
                if (now != NOTHING) {
                    send(now, AccessibilityEvent.TYPE_VIEW_HOVER_ENTER)
                }
                if (before != NOTHING) {
                    send(before, AccessibilityEvent.TYPE_VIEW_HOVER_EXIT)
                }
            }
        }

        /** Not each time: the live view changes all the time. */
        fun changed() {
            if (!told) {
                told = true
                postDelayed({
                    told = false
                    sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
                }, TELL_MS)
            }
        }

        private fun send(id: Int, type: Int) {
            if (!readers.isEnabled) {
                return
            }
            val e = AccessibilityEvent.obtain(type)
            e.packageName = context.packageName
            e.setSource(this@PageView, id)
            e.contentDescription = spots.getOrNull(id)?.words
            parent?.requestSendAccessibilityEvent(this@PageView, e)
        }
    }

    private companion object {
        const val NOTHING = -1
        const val TELL_MS = 400L
    }
}
