package io.github.ahhj93.nxmanualremote

import android.content.Context
import android.content.pm.PackageInfo
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.StateSet
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import io.github.ahhj93.nxmanualremote.screen.Colors
import kotlin.math.roundToInt

/** Small views shared by the pages. */
internal object Ui {
    val BOLD: Typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    val REGULAR: Typeface = Typeface.create("sans-serif-condensed", Typeface.NORMAL)
    val MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    fun px(c: Context, dp: Float): Int = (dp * c.resources.displayMetrics.density).roundToInt()

    private fun about(c: Context): PackageInfo = c.packageManager.getPackageInfo(c.packageName, 0)

    fun version(c: Context): String = about(c).versionName

    /** Tells apart two versions of the same name, made for a test. */
    fun build(c: Context): Int = about(c).versionCode

    fun text(c: Context, s: String, sp: Float, color: Int, face: Typeface): TextView = TextView(c).apply {
        text = s
        textSize = sp
        setTextColor(color)
        typeface = face
    }

    /** main: the one that is expected to be used. */
    fun button(c: Context, s: String, main: Boolean): TextView = text(c, s, 16f, if (main) Colors.BLACK else Colors.WHITE, MEDIUM).apply {
        gravity = Gravity.CENTER
        setPadding(px(c, 18f), 0, px(c, 18f), 0)
        minHeight = px(c, 48f)
        background = Tile(c.resources.displayMetrics.density, if (main) Colors.ORANGE else Colors.TILE, if (main) 0 else Colors.LINE, if (main) BRIGHT else Colors.PRESSED)
        isClickable = true
        isFocusable = true
    }

    /** A word to touch, in a bar. */
    fun action(c: Context, s: String, touched: () -> Unit): TextView = text(c, s, 15f, Colors.ORANGE, MEDIUM).apply {
        gravity = Gravity.CENTER
        setPadding(px(c, 12f), 0, px(c, 12f), 0)
        layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, MATCH_PARENT)
        setOnClickListener { touched() }
    }

    fun show(v: View, on: Boolean) {
        val now = if (on) View.VISIBLE else View.GONE
        if (v.visibility != now) {
            v.visibility = now
        }
    }

    private const val BRIGHT = 0xFFFFB05C.toInt()

    /** Rounded rectangle, with a frame unless line is 0. */
    class Tile(private val d: Float, private val fill: Int, private val line: Int, private val pressed: Int) : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val r = RectF()

        override fun draw(c: Canvas) {
            val down = StateSet.stateSetMatches(intArrayOf(android.R.attr.state_pressed), state)
            val focused = StateSet.stateSetMatches(intArrayOf(android.R.attr.state_focused), state)
            r.set(bounds)
            r.inset(d * 0.5f, d * 0.5f)
            p.style = Paint.Style.FILL
            p.color = if (down) pressed else fill
            c.drawRoundRect(r, 6 * d, 6 * d, p)
            if (line != 0 || focused) {
                p.style = Paint.Style.STROKE
                p.strokeWidth = (if (focused) 2 else 1) * d
                p.color = if (down || focused) (if (line == 0) Colors.WHITE else Colors.ORANGE) else line
                c.drawRoundRect(r, 6 * d, 6 * d, p)
            }
        }

        override fun isStateful(): Boolean = true

        override fun onStateChange(state: IntArray): Boolean {
            invalidateSelf()
            return true
        }

        override fun getPadding(padding: Rect): Boolean = false

        override fun setAlpha(alpha: Int) {
        }

        override fun setColorFilter(f: ColorFilter?) {
        }

        @Deprecated("Android still asks for it")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
