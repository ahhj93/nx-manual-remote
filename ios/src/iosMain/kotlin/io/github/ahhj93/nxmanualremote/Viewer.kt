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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.ahhj93.nxmanualremote.app.Kept
import io.github.ahhj93.nxmanualremote.app.Pages
import io.github.ahhj93.nxmanualremote.cam.nanoTime
import io.github.ahhj93.nxmanualremote.screen.Picture
import io.github.ahhj93.nxmanualremote.screen.Words.tr
import kotlin.math.abs
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIAlertAction
import platform.UIKit.UIAlertActionStyleCancel
import platform.UIKit.UIAlertActionStyleDestructive
import platform.UIKit.UIAlertController
import platform.UIKit.UIAlertControllerStyleAlert

/** The photos received, one at a time: see the shared Pages. Main thread only. */
internal class Viewer private constructor(first: Store.Item) : Pages.Host {
    val pages = Pages(Store.items.filter { !it.movie }, first, this)
    /** Changes when something has to be drawn again. */
    var drawn by mutableIntStateOf(0)
        private set
    var title by mutableStateOf(pages.title())
        private set

    override fun redraw() {
        drawn++
    }

    override fun turned() {
        title = pages.title()
        if (pages.size() == 0) {
            close()
        }
    }

    override fun next(block: () -> Unit) = Phone.later(FRAME_MS, block)

    override fun now(): Long = nanoTime() / 1000000

    override fun load(photo: Kept, then: (Picture?) -> Unit) = Store.large(photo as Store.Item, SIDE) { b -> then(b?.let { Bitmap(it) }) }

    fun share() {
        Store.original(pages.photo() as Store.Item? ?: return) { url ->
            if (url != null) {
                Phone.present(UIActivityViewController(listOf(url), null))
            }
        }
    }

    private fun remove(i: Store.Item) = Store.delete(i) { gone ->
        if (gone) {
            pages.remove(i)
        }
    }

    /** Photos asks by itself. For a file of the app, that is done here. */
    fun delete() {
        val i = pages.photo() as Store.Item? ?: return
        if (!i.file) {
            remove(i)
            return
        }
        val ask = UIAlertController.alertControllerWithTitle(null, Pages.sure(), UIAlertControllerStyleAlert)
        ask.addAction(UIAlertAction.actionWithTitle(tr("Annuler", "Cancel"), UIAlertActionStyleCancel, null))
        ask.addAction(UIAlertAction.actionWithTitle(tr("Supprimer", "Delete"), UIAlertActionStyleDestructive) { _ -> remove(i) })
        Phone.present(ask)
    }

    companion object {
        /** null: it is closed. */
        var page by mutableStateOf<Viewer?>(null)
            private set

        fun open(i: Store.Item) {
            if (i.movie) Store.play(i) else page = Viewer(i)
        }

        fun close() {
            page = null
        }

        /** Enough to judge the focus. */
        private const val SIDE = 3000
        private const val FRAME_MS = 15
    }
}

@Composable
internal fun ViewerPage(viewer: Viewer) {
    // what is behind does not hear the fingers
    Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { } }) {
        Canvas(Modifier.fillMaxSize().onSizeChanged { viewer.pages.size(it.width, it.height) }.pointerInput(viewer) { fingers(viewer.pages) }
                .pointerInput(viewer) { detectTapGestures(onDoubleTap = { viewer.pages.doubleTap(it.x, it.y) }) }) {
            if (viewer.drawn >= 0) { // read here: it is drawn again when this changes
                drawIntoCanvas { viewer.pages.draw(Paper(it)) }
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xA0000000)).windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
                Action(tr("Fermer", "Close")) { Viewer.close() }
                Label(viewer.title, 14, WHITE, false, TextAlign.Center, 1, Modifier.weight(1f))
                Action(tr("Partager", "Share")) { viewer.share() }
                Action(tr("Supprimer", "Delete")) { viewer.delete() }
            }
        }
    }
}

/** One finger pushes the photo, or goes to the next one. Two look closer. */
private suspend fun PointerInputScope.fingers(pages: Pages) = awaitEachGesture {
    val first = awaitFirstDown(requireUnconsumed = false)
    val speed = VelocityTracker()
    speed.addPosition(first.uptimeMillis, first.position)
    var way = Offset.Zero
    var moves = false
    var many = false
    do {
        val e = awaitPointerEvent()
        val there = e.changes.filter { it.pressed }
        if (there.size > 1) {
            many = true
            val at = e.calculateCentroid()
            if (at != Offset.Unspecified) {
                pages.pinch(e.calculateZoom(), at.x, at.y)
                if (pages.closer()) {
                    val by = e.calculatePan()
                    pages.push(by.x, by.y)
                }
            }
        } else if (there.size == 1) {
            val c = there[0]
            speed.addPosition(c.uptimeMillis, c.position)
            way += c.positionChange()
            if (moves || way.getDistance() > viewConfiguration.touchSlop) {
                moves = true
                pages.push(way.x, way.y)
                way = Offset.Zero
            }
        }
        if (moves || many) {
            // it is not a tap any more
            for (c in e.changes) {
                c.consume()
            }
        }
    } while (e.changes.any { it.pressed })
    val v = speed.calculateVelocity()
    pages.letGo(if (moves && !many && abs(v.x) > abs(v.y)) v.x / density else 0f)
}
