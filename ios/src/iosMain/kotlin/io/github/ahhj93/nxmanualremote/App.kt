package io.github.ahhj93.nxmanualremote

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import io.github.ahhj93.nxmanualremote.Phone.tr
import io.github.ahhj93.nxmanualremote.cam.Camera
import io.github.ahhj93.nxmanualremote.cam.Setting
import kotlinx.coroutines.delay

private val BLACK = Color(0xFF000000)
private val PAGE = Color(0xFF0E0E10)
private val TILE = Color(0xFF1B1B1E)
private val LINE = Color(0xFF4C4C52)
private val WHITE = Color(0xFFF4F4F4)
private val GREY = Color(0xFF9C9CA3)
private val DIM = Color(0xFF62626A)
private val ORANGE = Color(0xFFF08A1D)
private val RED = Color(0xFFE5322D)
private val GREEN = Color(0xFF43C463)
private val PRESSED = Color(0xFF3A2610)

/** Which list of values is open. Here so that the tests in the simulator can open one too. */
internal var opened by mutableStateOf<Setting?>(null)

@Composable
internal fun App(link: Link) {
    val camera = link.camera
    if (camera == null) {
        Home(link)
    } else {
        Finder(link, camera)
    }
}

@Composable
private fun Words(s: String, size: Int, color: Color = WHITE, bold: Boolean = false, align: TextAlign = TextAlign.Start, lines: Int = Int.MAX_VALUE, modifier: Modifier = Modifier) {
    BasicText(s, modifier, TextStyle(color = color, fontSize = size.sp, lineHeight = (size * 1.25f).sp, textAlign = align,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal), maxLines = lines, overflow = TextOverflow.Ellipsis)
}

// ---------------------------------------------------------------------------- first page

@Composable
private fun Home(link: Link) {
    Column(Modifier.fillMaxSize().background(PAGE).windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp), Arrangement.spacedBy(16.dp)) {
        Words("NX Manual Remote", 24, bold = true)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(TILE).padding(16.dp), Arrangement.spacedBy(12.dp)) {
            Words(tr("Relier l'appareil photo", "Connect the camera"), 19, bold = true)
            Words(tr("1. Sur l'appareil photo, ouvre le Wi-Fi puis « Remote Viewfinder ».\n" +
                    "2. Sur l'iPhone, dans Réglages > Wi-Fi, rejoins le réseau de l'appareil photo.\n" +
                    "3. Reviens ici et appuie sur Connecter.",
                    "1. On the camera, open Wi-Fi, then “Remote Viewfinder”.\n" +
                    "2. On the iPhone, in Settings > Wi-Fi, join the network of the camera.\n" +
                    "3. Come back here and tap Connect."), 15, GREY)
            val busy = link.step != Link.Step.NONE
            Box(Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(8.dp)).background(if (busy) PRESSED else ORANGE)
                    .clickable(role = Role.Button) { if (busy) link.quit("") else link.connect() }, Alignment.Center) {
                Words(if (busy) tr("Annuler", "Cancel") else tr("Connecter", "Connect"), 17, if (busy) ORANGE else BLACK, true)
            }
            val status = when (link.step) {
                Link.Step.SEARCH -> tr("Recherche de l'appareil… Si l'iPhone demande l'accès au réseau local, accepte.",
                        "Looking for the camera… If the iPhone asks for the local network, allow it.")
                Link.Step.CONTACT -> tr("Appareil trouvé, connexion…", "Camera found, connecting…")
                Link.Step.PERMISSION -> tr("Accepte la connexion sur l'écran de l'appareil photo.", "Accept the connection on the screen of the camera.")
                Link.Step.AWAY -> tr("L'appareil photo a fermé la liaison. J'attends son retour…\n" +
                        "S'il est revenu à son menu, relance « Remote Viewfinder ». Si l'iPhone a changé de Wi-Fi, rejoins celui de l'appareil photo.",
                        "The camera closed the link. Waiting for it to come back…\n" +
                        "If it is back at its menu, start “Remote Viewfinder” again. If the iPhone changed its Wi-Fi, join the one of the camera.")
                else -> link.reason
            }
            if (status.isNotEmpty()) {
                Words(status, 15, if (busy) WHITE else ORANGE)
            }
        }
        Spacer(Modifier.weight(1f))
        Words(tr("Version d'essai $VERSION pour iPhone. Le journal est dans l'app Fichiers : Sur mon iPhone > NX Remote.",
                "Trial version $VERSION for iPhone. The journal is in the Files app: On My iPhone > NX Remote."), 13, DIM)
    }
}

// --------------------------------------------------------------------------- viewfinder

private val PARAMS = listOf(Setting.SHUTTER, Setting.APERTURE, Setting.EV, Setting.ISO)
private val TILES = listOf(Setting.AREA, Setting.TOUCH, Setting.DRIVE, Setting.METERING, Setting.QUALITY, Setting.SIZE, Setting.WB, Setting.FLASH,
        Setting.MOVIE, Setting.STREAM, Setting.STORAGE)

@Composable
private fun Finder(link: Link, camera: Camera) {
    link.watch()
    var seconds by remember { mutableStateOf(0) }
    val phase = camera.phase()
    LaunchedEffect(phase) {
        while (phase == Camera.Phase.RECORDING || phase == Camera.Phase.COUNTDOWN) {
            seconds = if (phase == Camera.Phase.RECORDING) camera.recorded() else camera.countdown()
            delay(200)
        }
    }
    Column(Modifier.fillMaxSize().background(BLACK).windowInsetsPadding(WindowInsets.safeDrawing), horizontalAlignment = Alignment.CenterHorizontally) {
        Top(link, camera)
        Picture(link, camera, if (phase == Camera.Phase.RECORDING || phase == Camera.Phase.COUNTDOWN) seconds else -1)
        Row(Modifier.fillMaxWidth().padding(4.dp), Arrangement.spacedBy(4.dp)) {
            for (s in PARAMS) {
                Param(link, camera, s)
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.spacedBy(4.dp)) {
            for (row in TILES.filter { camera.has(it) }.chunked(5)) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
                    for (s in row) {
                        Tile(link, camera, s)
                    }
                    repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Buttons(link, camera, phase)
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun Top(link: Link, camera: Camera) {
    link.watch()
    Row(Modifier.fillMaxWidth().padding(8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        val open = opened == Setting.MODE
        Box(Modifier.border(1.5.dp, if (open) ORANGE else WHITE, RoundedCornerShape(4.dp)).clickable(role = Role.Button) { choose(link, camera, Setting.MODE) }
                .padding(horizontal = 14.dp, vertical = 6.dp)) {
            Words(shown(Setting.MODE, camera.value(Setting.MODE)).text, 19, if (open) ORANGE else WHITE, true)
        }
        val left = camera.state().shots()
        if (left >= 0) {
            Words("[$left]", 16)
        }
        Spacer(Modifier.weight(1f))
        Words(if (camera.state().manualFocus()) "MF" else "AF", 16, bold = true)
        Box(Modifier.size(40.dp).clip(CircleShape).background(TILE).clickable(role = Role.Button) {
            opened = null
            link.quit("")
        }.semantics { contentDescription = tr("Terminer", "End") }, Alignment.Center) {
            Words("✕", 17)
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Picture(link: Link, camera: Camera, seconds: Int) {
    link.watch()
    val live = link.live ?: return
    val bars = camera.state().bars()
    val across = bars[0] / 640.0
    val down = bars[1] / 480.0
    val ratio = ((640 - 2 * bars[0]) / (480f - 2 * bars[1])).coerceIn(0.7f, 2f)
    Box(Modifier.fillMaxWidth().aspectRatio(ratio)) {
        UIKitView(factory = { live.view }, modifier = Modifier.fillMaxSize(), update = { it.bars(across, down) },
                properties = UIKitInteropProperties(interactionMode = null, isNativeAccessibilityEnabled = false))
        // read before the drawing, which is only done again when one of these is new
        val focus = camera.focus()
        val focusX = camera.focusX()
        val focusY = camera.focusY()
        val byHand = camera.state().manualFocus()
        Canvas(Modifier.fillMaxSize().pointerInput(camera) {
            detectTapGestures { p -> touch(link, camera, p.x / size.width, p.y / size.height) }
        }.semantics { contentDescription = tr("Image en direct", "Live view") }) {
            if (!byHand) {
                val color = when (focus) {
                    Camera.Focus.GOOD -> GREEN
                    Camera.Focus.BAD -> RED
                    Camera.Focus.BUSY -> WHITE
                    Camera.Focus.NONE -> WHITE.copy(alpha = 0.7f)
                }
                val x = focusX / 100f * size.width
                val y = focusY / 100f * size.height
                val half = size.width * 0.07f
                val arm = half * 0.4f
                for (h in listOf(-1, 1)) {
                    for (v in listOf(-1, 1)) {
                        val corner = Offset(x + h * half, y + v * half * 0.8f)
                        drawLine(color, corner, corner.copy(x = corner.x - h * arm), 2.dp.toPx())
                        drawLine(color, corner, corner.copy(y = corner.y - v * arm), 2.dp.toPx())
                    }
                }
            }
        }
        val note = when {
            link.message.isNotEmpty() -> link.message
            !link.images -> tr("En attente de l'image…", "Waiting for the image…")
            else -> ""
        }
        if (note.isNotEmpty()) {
            Words(note, 15, align = TextAlign.Center, modifier = Modifier.align(Alignment.TopCenter).padding(12.dp)
                    .background(Color(0xB0000000), RoundedCornerShape(6.dp)).padding(horizontal = 12.dp, vertical = 6.dp))
        }
        if (seconds >= 0) {
            val recording = camera.phase() == Camera.Phase.RECORDING
            Words(if (recording) "● ${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}" else "$seconds", if (recording) 17 else 64,
                    if (recording) RED else WHITE, true, modifier = Modifier.align(if (recording) Alignment.TopEnd else Alignment.Center).padding(12.dp))
        }
        link.review?.let { r ->
            Box(Modifier.fillMaxSize().background(BLACK).clickable { link.review = null }, Alignment.Center) {
                Image(r.image, r.photo.name, Modifier.fillMaxSize().rotate(r.photo.rotation.toFloat()), contentScale = ContentScale.Fit)
                Words(listOf(r.photo.name, r.photo.shutter, r.photo.aperture, if (r.photo.iso.isEmpty()) "" else "ISO ${r.photo.iso}").filter { it.isNotEmpty() }.joinToString("   "),
                        13, modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xB0000000)).padding(6.dp), align = TextAlign.Center)
            }
        }
        opened?.let { Values(link, camera, it, Modifier.align(Alignment.BottomCenter)) }
    }
}

/** The values of a setting, over the bottom of the image. */
@Composable
private fun Values(link: Link, camera: Camera, s: Setting, modifier: Modifier) {
    link.watch()
    val values = camera.state().values(s)
    val now = camera.value(s)
    val list = rememberLazyListState()
    LaunchedEffect(s) {
        list.scrollToItem(maxOf(0, values.indexOf(now) - 2))
    }
    Column(modifier.fillMaxWidth().background(Color(0xE0121214)).padding(vertical = 8.dp), Arrangement.spacedBy(6.dp)) {
        Words(label(s) + " : " + shown(s, now).name, 14, GREY, align = TextAlign.Center, lines = 1, modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp))
        LazyRow(Modifier.fillMaxWidth(), list, PaddingValues(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
            items(values) { v ->
                val on = v == now
                Box(Modifier.height(48.dp).clip(RoundedCornerShape(6.dp)).background(if (on) PRESSED else TILE)
                        .border(1.dp, if (on) ORANGE else LINE, RoundedCornerShape(6.dp)).clickable(role = Role.Button) { camera.set(s, v) }
                        .padding(horizontal = 14.dp), Alignment.Center) {
                    Words(shown(s, v).text, 15, if (on) ORANGE else WHITE, true, TextAlign.Center, 2)
                }
            }
        }
    }
}

@Composable
private fun RowScope.Param(link: Link, camera: Camera, s: Setting) {
    link.watch()
    val open = opened == s
    val can = camera.state().available(s)
    // in Auto the camera chooses these, and does not say what
    val auto = camera.value(Setting.MODE).equals("Auto", ignoreCase = true)
    Column(Modifier.weight(1f).clip(RoundedCornerShape(4.dp)).background(if (open) PRESSED else TILE).border(1.dp, if (open) ORANGE else LINE, RoundedCornerShape(4.dp))
            .clickable(role = Role.Button) { choose(link, camera, s) }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Words(label(s), 12, GREY, lines = 1)
        Words(if (auto) "AUTO" else shown(s, camera.value(s)).text, 20, if (open) ORANGE else if (can) WHITE else GREY, true, lines = 1)
    }
}

@Composable
private fun RowScope.Tile(link: Link, camera: Camera, s: Setting) {
    link.watch()
    val open = opened == s
    val can = camera.state().available(s)
    Column(Modifier.weight(1f).height(72.dp).clip(RoundedCornerShape(5.dp)).background(if (open) PRESSED else TILE).clickable(role = Role.Button) { choose(link, camera, s) }
            .padding(4.dp), Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f), Alignment.Center) {
            Words(shown(s, camera.value(s)).text, 15, if (open) ORANGE else if (can) WHITE else DIM, true, TextAlign.Center, 2)
        }
        Words(label(s), 11, if (can) GREY else DIM, lines = 1)
    }
}

@Composable
private fun Buttons(link: Link, camera: Camera, phase: Camera.Phase) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 32.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Box(Modifier.size(60.dp).background(TILE).border(1.dp, LINE).clickable { link.review = link.last }) {
            link.last?.let { Image(it.image, tr("Dernière photo", "Last photo"), Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        var down by remember { mutableStateOf(false) }
        Box(Modifier.size(84.dp).border(3.dp, WHITE, CircleShape).padding(7.dp).background(if (down) ORANGE else WHITE, CircleShape)
                .semantics {
                    role = Role.Button
                    contentDescription = tr("Déclencheur", "Release button")
                }.pointerInput(camera) {
                    awaitEachGesture {
                        awaitFirstDown()
                        down = true
                        opened = null
                        link.review = null
                        val recording = camera.phase() == Camera.Phase.RECORDING
                        if (recording) {
                            camera.movie()
                        } else {
                            camera.press()
                        }
                        val up = waitForUpOrCancellation()
                        down = false
                        if (!recording) {
                            camera.release(up != null) // not when the finger moved away
                        }
                    }
                })
        Box(Modifier.size(60.dp).border(2.5.dp, WHITE, CircleShape).clip(CircleShape).clickable(role = Role.Button) {
            opened = null
            camera.movie()
        }.semantics { contentDescription = tr("Vidéo", "Movie") }, Alignment.Center) {
            Box(Modifier.size(if (phase == Camera.Phase.RECORDING) 24.dp else 38.dp).background(RED, if (phase == Camera.Phase.RECORDING) RoundedCornerShape(4.dp) else CircleShape))
        }
    }
}

/** Opens the values of a setting, or closes them. */
internal fun choose(link: Link, camera: Camera, s: Setting) {
    val state = camera.state()
    if (opened == s) {
        opened = null
    } else if (state.available(s) && state.values(s).size > 1) {
        opened = s
    } else {
        opened = null
        link.say(if (s == Setting.FLASH && state.noFlash()) tr("Pas de flash sur l'appareil photo", "No flash on the camera")
                else label(s) + " : " + tr("pas disponible maintenant", "not available now"))
    }
}

/** A finger on the image, at this place of the photo, from 0 to 1. */
internal fun touch(link: Link, camera: Camera, x: Float, y: Float) {
    if (opened != null) {
        opened = null
        return
    }
    if (camera.phase() != Camera.Phase.READY) {
        return
    }
    val px = (x * 100).toInt().coerceIn(0, 99)
    val py = (y * 100).toInt().coerceIn(0, 99)
    val option = camera.value(Setting.TOUCH).uppercase()
    if (camera.state().manualFocus()) {
        link.say(tr("L'objectif est en mise au point manuelle", "The lens is in manual focus"))
    } else if (option == "OFF") {
        link.say(tr("L'AF tactile est désactivé", "Touch AF is off"))
    } else if (option.contains("SHOT")) {
        camera.focusPoint(px, py)
        camera.press()
        camera.release(true)
    } else {
        camera.focusAt(px, py)
    }
}
