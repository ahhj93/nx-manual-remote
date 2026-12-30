package io.github.ahhj93.nxmanualremote

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import io.github.ahhj93.nxmanualremote.page.Frame
import io.github.ahhj93.nxmanualremote.page.Spot
import io.github.ahhj93.nxmanualremote.screen.Area
import io.github.ahhj93.nxmanualremote.screen.Viewfinder.Touch
import kotlin.math.roundToInt

/** The shared pages on the screen of the iPhone, over the live view. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun App() {
    val density = LocalDensity.current
    val d = density.density
    var size by remember { mutableStateOf(IntSize.Zero) }
    val hidden = WindowInsets.safeDrawing
    val left = hidden.getLeft(density, LayoutDirection.Ltr)
    val top = hidden.getTop(density)
    val right = hidden.getRight(density, LayoutDirection.Ltr)
    val bottom = hidden.getBottom(density)
    LaunchedEffect(size, left, top, right, bottom, d, density.fontScale) {
        if (size.width > 0) {
            val edges = Area(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())
            Home.front.size(Frame(size.width.toFloat(), size.height.toFloat(), d, density.fontScale, edges))
        }
    }
    if (Home.moving) {
        LaunchedEffect(Unit) {
            while (true) {
                withFrameNanos { Home.frame() }
            }
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black).onSizeChanged { size = it }) {
        val live = LiveView.live
        val at = LiveView.photo
        if (live != null && at != null) {
            key(live) {
                UIKitView(factory = { live.view }, modifier = Modifier.at(at, d),
                    properties = UIKitInteropProperties(interactionMode = null, isNativeAccessibilityEnabled = false))
            }
        }
        Canvas(Modifier.fillMaxSize().pointerInput(Unit) { fingers() }) {
            if (Home.drawn >= 0) { // read here: it is drawn again when this changes
                drawIntoCanvas {
                    val pen = Paper(it)
                    LiveView.draw(pen)
                    Home.front.draw(pen)
                }
            }
        }
        if (Home.read > 0) {
            for (s in Home.front.spots()) {
                Spoken(s, d)
            }
        }
    }
}

private fun Modifier.at(a: Area, d: Float): Modifier =
    offset { IntOffset(a.left.roundToInt(), a.top.roundToInt()) }.size((a.width / d).dp, (a.height / d).dp)

/** Something on the page, for a person who does not see it. */
@Composable
private fun Spoken(s: Spot, d: Float) {
    Box(Modifier.at(s.at, d).semantics {
        contentDescription = s.words
        s.on?.let { toggleableState = if (it) ToggleableState.On else ToggleableState.Off }
        s.act?.let { act ->
            role = if (s.on == null) Role.Button else Role.Switch
            onClick {
                act()
                true
            }
        }
    })
}

/** Tells the shared pages what the fingers do, as Android does. */
private suspend fun PointerInputScope.fingers() = awaitPointerEventScope {
    val front = Home.front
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
                    front.touch(Touch.UP, floatArrayOf(p.x, p.y))
                }
            } else {
                last = at
                if (before == 0) {
                    front.touch(Touch.DOWN, at.copyOf(2))
                    if (ids.size > 1) {
                        front.touch(Touch.MORE, at)
                    }
                } else {
                    front.touch(if (ids.size > before) Touch.MORE else if (ids.size < before) Touch.LESS else Touch.MOVE, at)
                }
            }
            for (c in changes) {
                c.consume()
            }
        }
    } finally {
        if (down.isNotEmpty()) {
            front.touch(Touch.CANCEL, last)
        }
    }
}
