package io.github.ahhj93.nxmanualremote

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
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
import io.github.ahhj93.nxmanualremote.screen.Colors
import io.github.ahhj93.nxmanualremote.screen.Viewfinder
import io.github.ahhj93.nxmanualremote.screen.Words.tr
import kotlin.math.roundToInt

private val PAGE = Color(0xFF0E0E10)
private val TILE = Color(Colors.TILE)
private val WHITE = Color(Colors.WHITE)
private val GREY = Color(Colors.GREY)
private val DIM = Color(Colors.DIM)
private val ORANGE = Color(Colors.ORANGE)
private val PRESSED = Color(Colors.PRESSED)

@Composable
internal fun App(link: Link) {
    val screen = link.screen
    val live = link.live
    if (screen == null || live == null) {
        Home(link)
    } else {
        Finder(screen, live)
    }
}

// --------------------------------------------------------------------------- viewfinder

/** The live view, and the shared screen over and around it. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Finder(screen: Screen, live: Live) {
    val density = LocalDensity.current.density
    Box(Modifier.fillMaxSize().background(Color.Black).windowInsetsPadding(WindowInsets.safeDrawing).onSizeChanged { screen.finder.size(it.width, it.height, density) }) {
        screen.photo?.let { at ->
            UIKitView(factory = { live.view }, modifier = Modifier.offset { IntOffset(at.left.roundToInt(), at.top.roundToInt()) }.size((at.width / density).dp, (at.height / density).dp),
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
private fun Label(s: String, size: Int, color: Color = WHITE, bold: Boolean = false, align: TextAlign = TextAlign.Start, lines: Int = Int.MAX_VALUE, modifier: Modifier = Modifier) {
    BasicText(s, modifier, TextStyle(color = color, fontSize = size.sp, lineHeight = (size * 1.25f).sp, textAlign = align,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal), maxLines = lines, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Home(link: Link) {
    Column(Modifier.fillMaxSize().background(PAGE).windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState()).padding(16.dp),
            Arrangement.spacedBy(16.dp)) {
        Label("NX Manual Remote", 24, bold = true)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(TILE).padding(16.dp), Arrangement.spacedBy(12.dp)) {
            Label(tr("Relier l'appareil photo", "Connect the camera"), 19, bold = true)
            Label(tr("1. Sur l'appareil photo, ouvre le Wi-Fi puis « Remote Viewfinder ».\n" +
                    "2. Sur l'iPhone, dans Réglages > Wi-Fi, rejoins le réseau de l'appareil photo.\n" +
                    "3. Reviens ici et appuie sur Connecter.",
                    "1. On the camera, open Wi-Fi, then “Remote Viewfinder”.\n" +
                    "2. On the iPhone, in Settings > Wi-Fi, join the network of the camera.\n" +
                    "3. Come back here and tap Connect."), 15, GREY)
            val busy = link.step != Link.Step.NONE
            Box(Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(8.dp)).background(if (busy) PRESSED else ORANGE)
                    .clickable(role = Role.Button) { if (busy) link.quit("") else link.connect() }, Alignment.Center) {
                Label(if (busy) tr("Annuler", "Cancel") else tr("Connecter", "Connect"), 17, if (busy) ORANGE else Color.Black, true)
            }
            val status = when (link.step) {
                Link.Step.SEARCH -> tr("Recherche de l'appareil… Si l'iPhone demande l'accès au réseau local, accepte.",
                        "Looking for the camera… If the iPhone asks for the local network, allow it.")
                Link.Step.DOUBT -> tr("Rien trouvé pour l'instant. L'iPhone est-il bien sur le Wi-Fi de l'appareil photo ? Tu peux le changer maintenant, je continue de chercher.",
                        "Nothing found yet. Is the iPhone on the Wi-Fi of the camera? You can change it now, the search goes on.")
                Link.Step.CONTACT -> tr("Appareil trouvé, connexion…", "Camera found, connecting…")
                Link.Step.PERMISSION -> tr("Accepte la connexion sur l'écran de l'appareil photo.", "Accept the connection on the screen of the camera.")
                Link.Step.AWAY -> tr("L'appareil photo a fermé la liaison. Relance « Remote Viewfinder » dessus : je me reconnecte dès qu'il est prêt, avec tes réglages.\n" +
                        "Si l'iPhone a changé de Wi-Fi, rejoins celui de l'appareil photo.",
                        "The camera closed the link. Start “Remote Viewfinder” on it again: the app connects as soon as it is ready, with your settings.\n" +
                        "If the iPhone changed its Wi-Fi, join the one of the camera.")
                else -> link.reason
            }
            if (status.isNotEmpty()) {
                Label(status, 15, if (busy) WHITE else ORANGE)
            }
        }
        Label(tr("Version d'essai $VERSION pour iPhone. Le journal est dans l'app Fichiers : Sur mon iPhone > NX Remote.",
                "Trial version $VERSION for iPhone. The journal is in the Files app: On My iPhone > NX Remote."), 13, DIM)
    }
}
