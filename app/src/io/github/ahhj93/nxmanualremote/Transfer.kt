package io.github.ahhj93.nxmanualremote

import android.annotation.SuppressLint
import android.app.Activity
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import io.github.ahhj93.nxmanualremote.app.Link
import io.github.ahhj93.nxmanualremote.cam.Album
import io.github.ahhj93.nxmanualremote.screen.Colors
import io.github.ahhj93.nxmanualremote.screen.Glyph
import io.github.ahhj93.nxmanualremote.screen.Words.tr
import kotlin.math.roundToInt

private typealias Copies = io.github.ahhj93.nxmanualremote.app.Transfer

/** The page of the photos on the card, to be copied, or of those that the camera sends by itself. */
class Transfer : Activity(), Link.Watcher, io.github.ahhj93.nxmanualremote.app.Transfer.Page {
    private val link = App.link
    /** null when there was no camera any more. */
    private var copies: Copies? = null
    private lateinit var grid: Grid
    private lateinit var title: TextView
    private lateinit var all: TextView
    private lateinit var status: TextView
    private lateinit var body: TextView
    private lateinit var button: TextView
    private lateinit var fresh: View
    private lateinit var bar: ProgressBar
    /** What the grid shows. */
    private var shown: List<Album.Item>? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val c = link.transfer
        if (link.step != Link.Step.READY || c == null) {
            finish()
            return
        }
        copies = c
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.addView(top(c), LinearLayout.LayoutParams(MATCH_PARENT, px(56)))
        body = Ui.text(this, "", 15f, Colors.GREY, Typeface.DEFAULT)
        body.setPadding(px(16), 0, px(16), px(4))
        root.addView(body)
        grid = Grid(c)
        grid.list.adapter = grid
        root.addView(grid.list, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        root.addView(bottom(c))
        setContentView(root)
        link.watch(this, true)
        c.page = this
        redraw()
    }

    private fun top(c: Copies): LinearLayout {
        val top = LinearLayout(this)
        top.setGravity(Gravity.CENTER_VERTICAL)
        top.setPadding(px(16), 0, px(4), 0)
        title = Ui.text(this, link.name(), 21f, Colors.WHITE, Ui.BOLD)
        title.setSingleLine()
        title.ellipsize = TextUtils.TruncateAt.END
        top.addView(title, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        fresh = Ui.action(this, tr("Nouvelles", "New ones")) { c.card.pick(false) }
        all = Ui.action(this, "") { c.card.pick(true) }
        top.addView(fresh)
        top.addView(all)
        if (c.switches()) {
            val finder = FinderButton()
            finder.setOnClickListener { c.finder() }
            val lp = LinearLayout.LayoutParams(px(if (small()) 44 else 84), px(34))
            lp.leftMargin = px(4)
            lp.rightMargin = px(8)
            top.addView(finder, lp)
        }
        return top
    }

    private fun bottom(c: Copies): LinearLayout {
        val bottom = LinearLayout(this)
        bottom.orientation = LinearLayout.VERTICAL
        bottom.setPadding(px(16), px(10), px(16), px(12))
        bottom.setBackgroundColor(Colors.TILE)
        status = Ui.text(this, "", 15f, Colors.WHITE, Typeface.DEFAULT)
        bottom.addView(status)
        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        bar.max = 1000
        val d = LayerDrawable(arrayOf(ColorDrawable(Colors.LINE), ClipDrawable(ColorDrawable(Colors.ORANGE), Gravity.START, ClipDrawable.HORIZONTAL)))
        d.setId(0, android.R.id.background)
        d.setId(1, android.R.id.progress)
        bar.progressDrawable = d
        val thin = LinearLayout.LayoutParams(MATCH_PARENT, px(4))
        thin.topMargin = px(8)
        bottom.addView(bar, thin)
        button = Ui.button(this, "", true)
        button.setOnClickListener { c.card.press() }
        val lp = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        lp.topMargin = px(10)
        bottom.addView(button, lp)
        return bottom
    }

    private fun px(dp: Int): Int = Ui.px(this, dp.toFloat())

    private fun small(): Boolean = resources.configuration.smallestScreenWidthDp < 350

    override fun onStart() {
        super.onStart()
        if (copies != null) {
            link.here(this, true)
        }
    }

    override fun onStop() {
        super.onStop()
        link.here(this, false)
    }

    override fun onDestroy() {
        super.onDestroy()
        val c = copies ?: return
        link.watch(this, false)
        grid.thumbs.close()
        if (c.page === this) {
            c.page = null
        }
        // unless the camera goes to its viewfinder
        if (isFinishing && link.transfer === c && link.step == Link.Step.READY) {
            link.quit()
        }
    }

    override fun onBackPressed() {
        if (copies?.end() != false) {
            super.onBackPressed()
        }
    }

    override fun link() {
        if (link.step != Link.Step.READY || link.transfer !== copies) {
            finish()
        }
    }

    override fun say(words: String) = Toast.makeText(this, words, Toast.LENGTH_LONG).show()

    /** Everything that is written on this page. */
    override fun redraw() {
        val card = copies?.card ?: return
        if (shown !== card.items) {
            shown = card.items
            grid.show(card.items)
        }
        grid.refresh()
        val progress = card.progress()
        grid.thumbs.pause(progress >= 0)
        Ui.show(fresh, card.choosing())
        Ui.show(all, card.choosing())
        all.text = card.all()
        Ui.show(bar, progress >= 0)
        bar.progress = (progress * 1000).roundToInt()
        body.text = card.body()
        status.text = card.status()
        Ui.show(status, status.text.isNotEmpty())
        button.text = card.button()
        Ui.show(button, button.text.isNotEmpty())
    }

    private inner class Grid(private val c: Copies) : DayGrid<Album.Item>(this, { c.small(it) }) {
        override fun day(i: Album.Item): String = App.phone.day(i.date)

        override fun name(i: Album.Item): String = i.name

        override fun movie(i: Album.Item): Boolean = i.movie()

        override fun picked(i: Album.Item): Boolean = c.card.picked(i)

        override fun here(i: Album.Item): Boolean = c.card.here(i)

        override fun touched(i: Album.Item) = c.card.touch(i)
    }

    /** A drawing and a word, like the button that leads here. */
    @SuppressLint("ViewConstructor")
    private inner class FinderButton : View(this) {
        private val paper = Paper()
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)

        init {
            background = Ui.Tile(resources.displayMetrics.density, Colors.TILE, Colors.LINE, Colors.PRESSED)
            contentDescription = tr("Viseur", "Viewfinder")
            isClickable = true
            isFocusable = true
            p.typeface = Ui.REGULAR
            p.color = Colors.WHITE
        }

        override fun onDraw(c: Canvas) {
            val d = resources.displayMetrics.density
            val cy = height / 2f
            Glyph.draw(paper.on(c), Glyph.CAMERA, "", if (small()) width / 2f else 19 * d, cy, 19 * d, Colors.WHITE)
            if (!small()) {
                p.textSize = 15 * d
                c.drawText(tr("Viseur", "Live"), 34 * d, cy - (p.ascent() + p.descent()) / 2, p)
            }
        }
    }

    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        grid.rebuild()
    }
}
