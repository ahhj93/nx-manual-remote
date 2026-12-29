package io.github.ahhj93.nxmanualremote

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import io.github.ahhj93.nxmanualremote.app.Panel
import io.github.ahhj93.nxmanualremote.screen.Colors
import io.github.ahhj93.nxmanualremote.screen.Viewfinder
import io.github.ahhj93.nxmanualremote.screen.Words.tr
import kotlin.math.roundToInt

internal val PAGE = Color(0xFF0E0E10)
internal val TILE = Color(Colors.TILE)
internal val LINE = Color(Colors.LINE)
internal val WHITE = Color(Colors.WHITE)
internal val GREY = Color(Colors.GREY)
internal val DIM = Color(Colors.DIM)
internal val ORANGE = Color(Colors.ORANGE)
internal val PRESSED = Color(Colors.PRESSED)

@Composable
internal fun App() {
    val screen = Front.screen
    val card = Front.card
    if (screen != null) {
        Finder(screen)
    } else if (card != null) {
        TransferPage(card)
    } else {
        Home()
    }
    Viewer.page?.let { ViewerPage(it) }
    if (Options.open) {
        OptionsPage()
    }
}

// --------------------------------------------------------------------------- viewfinder

/** The live view, and the shared screen over and around it. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Finder(screen: Screen) {
    val density = LocalDensity.current.density
    Box(Modifier.fillMaxSize().background(Color.Black).windowInsetsPadding(WindowInsets.safeDrawing).onSizeChanged { screen.finder.size(it.width, it.height, density) }) {
        screen.photo?.let { at ->
            UIKitView(factory = { screen.live.view }, modifier = Modifier.offset { IntOffset(at.left.roundToInt(), at.top.roundToInt()) }.size((at.width / density).dp, (at.height / density).dp),
                properties = UIKitInteropProperties(interactionMode = null, isNativeAccessibilityEnabled = false))
        }
        Canvas(Modifier.fillMaxSize().pointerInput(screen) { fingers(screen.finder) }) {
            if (screen.drawn >= 0) { // read here: it is drawn again when this changes
                drawIntoCanvas { screen.draw(it) }
            }
        }
    }
}

/** Tells the shared screen what the fingers do, as Android does. */
private suspend fun PointerInputScope.fingers(f: Viewfinder) = awaitPointerEventScope {
    var down = emptyList<PointerId>()
    var last = floatArrayOf(0f, 0f)
    try {
        while (true) {
            val changes = awaitPointerEvent().changes
            val there = changes.filter { it.pressed }
            // the first finger stays the first one
            val ids = down.filter { id -> there.any { it.id == id } } + there.map { it.id }.filter { it !in down }
            val at = FloatArray(ids.size * 2)
            for (i in ids.indices) {
                val p = there.first { it.id == ids[i] }.position
                at[2 * i] = p.x
                at[2 * i + 1] = p.y
            }
            val before = down.size
            down = ids
            if (ids.isEmpty()) {
                if (before > 0) {
                    val p = changes.first().position
                    f.touch(Viewfinder.Touch.UP, floatArrayOf(p.x, p.y))
                }
            } else {
                last = at
                if (before == 0) {
                    f.touch(Viewfinder.Touch.DOWN, at)
                    if (ids.size > 1) {
                        f.touch(Viewfinder.Touch.MORE, at)
                    }
                } else {
                    f.touch(if (ids.size > before) Viewfinder.Touch.MORE else if (ids.size < before) Viewfinder.Touch.LESS else Viewfinder.Touch.MOVE, at)
                }
            }
            for (c in changes) {
                c.consume()
            }
        }
    } finally {
        if (down.isNotEmpty()) {
            f.touch(Viewfinder.Touch.CANCEL, last)
        }
    }
}

// ---------------------------------------------------------------------------- first page

@Composable
internal fun Label(s: String, size: Int, color: Color = WHITE, bold: Boolean = false, align: TextAlign = TextAlign.Start, lines: Int = Int.MAX_VALUE, modifier: Modifier = Modifier) {
    BasicText(s, modifier, TextStyle(color = color, fontSize = size.sp, lineHeight = (size * 1.25f).sp, textAlign = align,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal), maxLines = lines, overflow = TextOverflow.Ellipsis)
}

/** A word to touch. */
@Composable
internal fun Action(s: String, touched: () -> Unit) {
    Box(Modifier.heightIn(44.dp).clickable(role = Role.Button, onClick = touched).padding(horizontal = 12.dp), Alignment.Center) {
        Label(s, 15, ORANGE, true, lines = 1)
    }
}

/** main: the one that is expected to be used. */
@Composable
internal fun Button(s: String, main: Boolean, touched: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(8.dp)).background(if (main) ORANGE else PRESSED).clickable(role = Role.Button, onClick = touched), Alignment.Center) {
        Label(s, 17, if (main) Color.Black else ORANGE, true, TextAlign.Center, 1)
    }
}

/** The camera, then the photos received. */
@Composable
private fun Home() {
    Column(Modifier.fillMaxSize().background(PAGE).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(Panel.APP, 21, bold = true, lines = 1, modifier = Modifier.weight(1f))
            Action("Options") { Options.open = true }
        }
        Grid(Store.items, { i -> Phone.day(i.time) }, { Camera() }, { Foot() }, Modifier.fillMaxSize()) { i, side ->
            Thumb(photos, i, i.name, i.movie, false, false, side) { Viewer.open(i) }
        }
    }
}

/** The small images of the first page. They stay while the camera is used. */
private val photos by lazy { thumbs { i -> Store.small(i as Store.Item, 240)?.let { Bitmap(it) } } }

/** What there is to say of the camera, and to do with it. */
@Composable
private fun Camera() {
    Front.turn // everything here is read again when this changes
    val panel = Panel.of(Front.link, Front)
    Column(Modifier.fillMaxWidth().padding(12.dp, 4.dp, 12.dp, 8.dp).clip(RoundedCornerShape(10.dp)).background(TILE).padding(16.dp), Arrangement.spacedBy(12.dp)) {
        Label(panel.title, 19, bold = true)
        if (panel.body.isNotEmpty()) {
            Label(panel.body, 15, if (panel.problem) ORANGE else GREY)
        }
        for (b in panel.buttons) {
            Button(b.text, b.main, b.act)
        }
    }
}

@Composable
private fun Foot() {
    Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)).padding(16.dp, 20.dp), Arrangement.spacedBy(12.dp)) {
        if (Store.refused) {
            Label(tr("L'app n'a pas accès à Photos : les photos reçues vont dans l'app Fichiers, Sur mon iPhone > NX Remote.",
                    "The app may not use Photos: the photos it receives go to the Files app, On My iPhone > NX Remote."), 15, GREY)
            Button(tr("Autoriser l'accès à Photos", "Allow it to use Photos"), false) { Phone.settings() }
        } else if (Store.items.isEmpty()) {
            Label(Panel.empty(tr(" et dans l'app Photos", " and in the Photos app")), 15, GREY)
        }
        Label(Panel.foot(VERSION), 12, DIM, align = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }
}
