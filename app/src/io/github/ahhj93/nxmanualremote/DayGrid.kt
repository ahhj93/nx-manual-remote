package io.github.ahhj93.nxmanualremote

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import io.github.ahhj93.nxmanualremote.app.Line
import io.github.ahhj93.nxmanualremote.app.Loader
import io.github.ahhj93.nxmanualremote.screen.Cell
import io.github.ahhj93.nxmanualremote.screen.Colors
import io.github.ahhj93.nxmanualremote.screen.Picture

/** Photos in rows of squares, with a title for each day. */
internal abstract class DayGrid<T : Any>(private val a: Activity, load: (T) -> Picture?) : BaseAdapter() {
    private val side = Ui.px(a, Phone.CELL)
    private val kept = HashMap<Any, Picture>()
    /** The small images: about 20 MB of them. */
    @Suppress("UNCHECKED_CAST")
    val thumbs = Loader(App.phone, kept, maxOf(40, 20 * 1024 * 1024 / (side * side * 3))) { load(it as T) }
    private val cells = ArrayList<CellView>()
    private var photos: List<T> = ArrayList()
    private var lines: List<Line<T>> = ArrayList()
    private var cols = 3
    val list = ListView(a).apply {
        divider = null
        setSelector(android.R.color.transparent)
    }

    init {
        thumbs.loaded = { key, _ -> for (c in cells) if (c.key == key) c.invalidate() }
    }

    /** "" when nobody knows. */
    abstract fun day(i: T): String

    abstract fun name(i: T): String

    abstract fun movie(i: T): Boolean

    /** Whether it will be copied. */
    open fun picked(i: T): Boolean = false

    /** Whether it already was. */
    open fun here(i: T): Boolean = false

    abstract fun touched(i: T)

    /** Shown when there is nothing, may be "". */
    open fun empty(): String = ""

    /** They come sorted. */
    fun show(all: List<T>) {
        photos = all
        rebuild()
    }

    /** After the photos changed, or the width of the screen. */
    fun rebuild() {
        cols = Line.columns(a.resources.configuration.screenWidthDp.toFloat())
        val all = ArrayList(Line.all(photos, cols) { day(it) })
        if (all.isEmpty() && empty().isNotEmpty()) {
            all.add(Line(empty()))
        }
        lines = all
        notifyDataSetChanged()
    }

    /** After what is said of the photos changed. */
    fun refresh() {
        for (c in cells) {
            c.invalidate()
        }
    }

    override fun getCount(): Int = lines.size

    override fun getItem(i: Int): Any = lines[i]

    override fun getItemId(i: Int): Long = i.toLong()

    override fun areAllItemsEnabled(): Boolean = false

    override fun isEnabled(i: Int): Boolean = false

    override fun getViewTypeCount(): Int = 2

    override fun getItemViewType(i: Int): Int = if (lines[i].title != null) 0 else 1

    override fun getView(i: Int, old: View?, parent: ViewGroup): View {
        val line = lines[i]
        if (line.title != null) {
            val t = old as? TextView ?: Ui.text(a, "", 14f, Colors.GREY, Ui.MEDIUM)
            t.setPadding(px(16f), px(16f), px(16f), px(8f))
            t.text = line.title
            return t
        }
        val side = (parent.width - px(24f) - (cols - 1) * px(4f)) / cols
        var row = old as LinearLayout?
        if (row == null || row.childCount != cols || row.getChildAt(0).layoutParams.height != side) {
            for (k in 0 until (row?.childCount ?: 0)) {
                (row!!.getChildAt(k) as DayGrid<*>.CellView).forget()
            }
            row = LinearLayout(a)
            row.setPadding(px(12f), 0, px(12f), px(4f))
            for (k in 0 until cols) {
                val lp = LinearLayout.LayoutParams(side, side)
                lp.rightMargin = if (k < cols - 1) px(4f) else 0
                row.addView(CellView().also { cells.add(it) }, lp)
            }
        }
        for (k in 0 until cols) {
            @Suppress("UNCHECKED_CAST")
            (row.getChildAt(k) as DayGrid<T>.CellView).show(if (k < line.photos.size) line.photos[k] else null)
        }
        return row
    }

    private fun px(dp: Float): Int = Ui.px(a, dp)

    /** A photo in this page: see the shared Cell. */
    @SuppressLint("ViewConstructor")
    inner class CellView : View(a) {
        var key: T? = null
            private set
        private val paper = Paper()

        init {
            setOnClickListener { key?.let { touched(it) } }
        }

        /** null: nothing. */
        fun show(i: T?) {
            visibility = if (i != null) VISIBLE else INVISIBLE
            if (i != key) {
                key?.let { thumbs.leave(it) }
                key = i
                contentDescription = i?.let { name(it) }
            }
            if (i != null) {
                thumbs.want(i)
            }
            invalidate()
        }

        fun forget() {
            show(null)
            cells.remove(this)
        }

        override fun onDraw(c: Canvas) {
            val i = key ?: return
            Cell.draw(paper.on(c), width.toFloat(), resources.displayMetrics.density, thumbs[i], movie(i), picked(i), here(i))
            if (isPressed) {
                c.drawColor(0x33FFFFFF)
            }
        }

        override fun drawableStateChanged() {
            super.drawableStateChanged()
            invalidate()
        }
    }
}
