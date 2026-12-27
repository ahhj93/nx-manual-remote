package io.github.ahhj93.nxmanualremote

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.ahhj93.nxmanualremote.screen.Area
import io.github.ahhj93.nxmanualremote.screen.Colors
import io.github.ahhj93.nxmanualremote.screen.Glyph
import io.github.ahhj93.nxmanualremote.screen.Pen
import io.github.ahhj93.nxmanualremote.screen.Trace
import io.github.ahhj93.nxmanualremote.screen.Words.tr
import kotlin.math.roundToInt

/** A day, or photos beside one another. */
private class Line<T>(val title: String?, val photos: ArrayList<T>)

private fun <T> lines(items: List<T>, cols: Int, day: (T) -> String): List<Line<T>> {
    val all = ArrayList<Line<T>>()
    var before = ""
    var line: Line<T>? = null
    for (i in items) {
        val d = day(i)
        if (d != before) {
            before = d
            all.add(Line(d, ArrayList()))
            line = null
        }
        if (line == null || line.photos.size == cols) {
            line = Line(null, ArrayList())
            all.add(line)
        }
        line.photos.add(i)
    }
    return all
}

/** Photos in rows of squares, with a title for each day. head and foot go up and down with them. */
@Composable
internal fun <T : Any> Grid(photos: List<T>, day: (T) -> String, head: (@Composable () -> Unit)?, foot: (@Composable () -> Unit)?, modifier: Modifier, cell: @Composable (T, Dp) -> Unit) {
    BoxWithConstraints(modifier) {
        val cols = maxOf(3, (maxWidth.value / 120).roundToInt())
        val side = (maxWidth - EDGE * 2 - GAP * (cols - 1)) / cols
        val lines = remember(photos, cols) { lines(photos, cols, day) }
        LazyColumn {
            if (head != null) {
                item { head() }
            }
            items(lines.size, contentType = { lines[it].title == null }) { n ->
                val line = lines[n]
                if (line.title != null) {
                    Label(line.title, 14, GREY, true, modifier = Modifier.padding(16.dp, 16.dp, 16.dp, 8.dp))
                } else {
                    Row(Modifier.padding(EDGE, 0.dp, EDGE, GAP), Arrangement.spacedBy(GAP)) {
                        for (i in line.photos) {
                            cell(i, side)
                        }
                    }
                }
            }
            if (foot != null) {
                item { foot() }
            }
        }
    }
}

private val EDGE = 12.dp
private val GAP = 4.dp

/** A photo in a grid: its small image, and what there is to know about it. picked: it will be copied. here: it already was. */
@Composable
internal fun Cell(thumbs: Thumbs, key: Any, name: String, movie: Boolean, picked: Boolean, here: Boolean, side: Dp, touched: () -> Unit) {
    DisposableEffect(thumbs, key) {
        thumbs.want(key)
        onDispose { thumbs.leave(key) }
    }
    val image = thumbs.images[key]
    Canvas(Modifier.size(side).semantics { contentDescription = name }.clickable(onClick = touched)) {
        drawIntoCanvas { cell(Paper(it), size.width, density, image, movie, picked, here) }
    }
}

private fun cell(pen: Pen, w: Float, d: Float, image: ImageBitmap?, movie: Boolean, picked: Boolean, here: Boolean) {
    val all = Area(0f, 0f, w, w)
    pen.box(all, Colors.TILE, 0f)
    if (image != null) {
        val k = w / minOf(image.width, image.height)
        val across = image.width * k
        val down = image.height * k
        pen.save()
        pen.clip(all)
        pen.picture(Bitmap(image), Area((w - across) / 2, (w - down) / 2, (w + across) / 2, (w + down) / 2))
        pen.restore()
    } else {
        Glyph.draw(pen, Glyph.PHOTO, "", w / 2, w / 2, 26 * d, Colors.LINE)
    }
    if (movie) {
        val r = 13 * d
        val c = w / 2
        pen.disc(c, c, r, 0x99000000.toInt())
        pen.trace(Trace().move(c - r * 0.32f, c - r * 0.48f).line(c + r * 0.52f, c).line(c - r * 0.32f, c + r * 0.48f).close(), Colors.WHITE, 0f, false)
    }
    if (here) {
        pen.box(all, 0x88000000.toInt(), 0f)
        pen.text(tr("copiée", "copied"), 6 * d, w - 7 * d, 12 * d, true, Colors.WHITE, true)
    }
    if (picked) {
        pen.frame(Area(1.5f * d, 1.5f * d, w - 1.5f * d, w - 1.5f * d), Colors.ORANGE, 3 * d, 0f)
        val x = w - 15 * d
        val y = 15 * d
        pen.disc(x, y, 10 * d, Colors.ORANGE)
        pen.trace(Trace().move(x - 4 * d, y + 0.5f * d).line(x - d, y + 3.5f * d).line(x + 4.5f * d, y - 3 * d), Colors.BLACK, 2 * d, true)
    }
}
