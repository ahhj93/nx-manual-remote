package io.github.ahhj93.nxmanualremote

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.ahhj93.nxmanualremote.screen.Area
import io.github.ahhj93.nxmanualremote.screen.Words.tr
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIAlertAction
import platform.UIKit.UIAlertActionStyleCancel
import platform.UIKit.UIAlertActionStyleDestructive
import platform.UIKit.UIAlertController
import platform.UIKit.UIAlertControllerStyleAlert

/** The photos received, one at a time. Two fingers or a double tap to look closer. */
internal object Viewer {
    /** The one it was opened with. null: it is closed. */
    var first by mutableStateOf<Store.Item?>(null)
        private set

    fun open(i: Store.Item) {
        if (i.movie) Store.play(i) else first = i
    }

    fun close() {
        first = null
    }

    fun share(i: Store.Item) = Store.original(i) { url ->
        if (url != null) {
            Phone.present(UIActivityViewController(listOf(url), null))
        }
    }

    /** Photos asks by itself. For a file of the app, that is done here. */
    fun delete(i: Store.Item) {
        if (!i.file) {
            Store.delete(i) {}
            return
        }
        val ask = UIAlertController.alertControllerWithTitle(null, tr("Supprimer cette photo de l'iPhone ? Celle de la carte de l'appareil photo reste.",
            "Delete this photo from the iPhone? The one on the card of the camera stays."), UIAlertControllerStyleAlert)
        ask.addAction(UIAlertAction.actionWithTitle(tr("Annuler", "Cancel"), UIAlertActionStyleCancel, null))
        ask.addAction(UIAlertAction.actionWithTitle(tr("Supprimer", "Delete"), UIAlertActionStyleDestructive) { _ -> Store.delete(i) {} })
        Phone.present(ask)
    }
}

@Composable
internal fun ViewerPage(first: Store.Item) {
    val photos = Store.items.filter { !it.movie }
    if (photos.isEmpty()) {
        LaunchedEffect(first) { Viewer.close() }
        return
    }
    val pager = rememberPagerState(maxOf(0, photos.indexOf(first))) { photos.size }
    var larger by remember { mutableStateOf(false) }
    // what is behind does not hear the fingers
    Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { } }) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { photos.getOrNull(it)?.id ?: "" }, beyondViewportPageCount = 1, userScrollEnabled = !larger) { n ->
            photos.getOrNull(n)?.let { Photo(it, n == pager.currentPage) { on -> larger = on } }
        }
        val n = pager.currentPage.coerceIn(0, photos.size - 1)
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xA0000000)).windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
                Action(tr("Fermer", "Close")) { Viewer.close() }
                Label("${n + 1}/${photos.size}   ${photos[n].name}", 14, WHITE, false, TextAlign.Center, 1, Modifier.weight(1f))
                Action(tr("Partager", "Share")) { Viewer.share(photos[n]) }
                Action(tr("Supprimer", "Delete")) { Viewer.delete(photos[n]) }
            }
        }
    }
}

/** larger: told when it is enlarged, so that a finger then moves it instead of going to the next one. */
@Composable
private fun Photo(i: Store.Item, current: Boolean, larger: (Boolean) -> Unit) {
    var image by remember(i) { mutableStateOf<ImageBitmap?>(null) }
    var zoom by remember(i) { mutableFloatStateOf(1f) }
    var x by remember(i) { mutableFloatStateOf(0f) }
    var y by remember(i) { mutableFloatStateOf(0f) }
    LaunchedEffect(i) { Store.large(i, SIDE) { image = it } }
    LaunchedEffect(current) {
        if (!current) {
            zoom = 1f
            x = 0f
            y = 0f
        }
    }

    /** Around this place, and the photo does not leave the screen. */
    fun enlarge(by: Float, at: Offset, pan: Offset, w: Int, h: Int) {
        val b = image ?: return
        val now = (zoom * by).coerceIn(1f, MOST)
        val k = now / zoom
        zoom = now
        val fit = minOf(w / b.width.toFloat(), h / b.height.toFloat()) * now
        val mx = maxOf(0f, (b.width * fit - w) / 2)
        val my = maxOf(0f, (b.height * fit - h) / 2)
        x = ((x - (at.x - w / 2f)) * k + at.x - w / 2f + pan.x).coerceIn(-mx, mx)
        y = ((y - (at.y - h / 2f)) * k + at.y - h / 2f + pan.y).coerceIn(-my, my)
        larger(now > 1.01f)
    }

    Canvas(Modifier.fillMaxSize().pointerInput(i) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            do {
                val e = awaitPointerEvent()
                if (zoom > 1.01f || e.changes.count { it.pressed } > 1) {
                    val at = e.calculateCentroid()
                    if (at != Offset.Unspecified) {
                        enlarge(e.calculateZoom(), at, e.calculatePan(), size.width, size.height)
                    }
                    for (c in e.changes) {
                        if (c.positionChanged()) {
                            c.consume()
                        }
                    }
                }
            } while (e.changes.any { it.pressed })
        }
    }.pointerInput(i) {
        detectTapGestures(onDoubleTap = { enlarge(if (zoom > 1.01f) 1 / zoom else 3f, it, Offset.Zero, size.width, size.height) })
    }) {
        val b = image ?: return@Canvas
        val fit = minOf(size.width / b.width, size.height / b.height) * zoom
        val left = size.width / 2 + x - b.width * fit / 2
        val top = size.height / 2 + y - b.height * fit / 2
        drawIntoCanvas { Paper(it).picture(Bitmap(b), Area(left, top, left + b.width * fit, top + b.height * fit)) }
    }
}

/** Enough to judge the focus. */
private const val SIDE = 3000
private const val MOST = 6f
