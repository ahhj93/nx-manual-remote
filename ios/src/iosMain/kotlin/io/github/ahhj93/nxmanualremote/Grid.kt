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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.ahhj93.nxmanualremote.app.Line
import io.github.ahhj93.nxmanualremote.app.Loader
import io.github.ahhj93.nxmanualremote.screen.Cell
import io.github.ahhj93.nxmanualremote.screen.Picture

/** Photos in rows of squares, with a title for each day. head and foot go up and down with them. */
@Composable
internal fun <T : Any> Grid(photos: List<T>, day: (T) -> String, head: (@Composable () -> Unit)?, foot: (@Composable () -> Unit)?, modifier: Modifier, cell: @Composable (T, Dp) -> Unit) {
    BoxWithConstraints(modifier) {
        val cols = Line.columns(maxWidth.value)
        val side = (maxWidth - EDGE * 2 - GAP * (cols - 1)) / cols
        val lines = remember(photos, cols) { Line.all(photos, cols, day) }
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

/** A photo in a grid: see the shared Cell. */
@Composable
internal fun Thumb(thumbs: Loader, key: Any, name: String, movie: Boolean, picked: Boolean, here: Boolean, side: Dp, touched: () -> Unit) {
    DisposableEffect(thumbs, key) {
        thumbs.want(key)
        onDispose { thumbs.leave(key) }
    }
    val image = thumbs[key]
    Canvas(Modifier.size(side).semantics { contentDescription = name }.clickable(onClick = touched)) {
        drawIntoCanvas { Cell.draw(Paper(it), size.width, density, image, movie, picked, here) }
    }
}

/** They are kept where the page sees that there is one more. */
internal fun thumbs(load: (Any) -> Picture?): Loader = Loader(Phone, mutableStateMapOf(), MOST, load)

/** More than some screens hold. */
private const val MOST = 200
