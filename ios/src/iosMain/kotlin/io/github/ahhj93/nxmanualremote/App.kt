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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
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
/** Over the image. */
private val GLASS = Color(0xA8121214)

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
    Column(Modifier.fillMaxSize().background(PAGE).windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState()).padding(16.dp),
            Arrangement.spacedBy(16.dp)) {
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
    val bars = camera.state().bars()
    val ratio = ((640 - 2 * bars[0]) / (480f - 2 * bars[1])).coerceIn(0.7f, 2f)
    BoxWithConstraints(Modifier.fillMaxSize().background(BLACK).windowInsetsPadding(WindowInsets.safeDrawing)) {
        val land = maxWidth > maxHeight
        // the image is the same one when the phone is turned: only its place changes
        val room = if (land) maxWidth - BUTTONS else maxWidth
        val wide = if (land) min(room, maxHeight * ratio) else room
        val high = wide / ratio
        Picture(link, camera, if (phase == Camera.Phase.RECORDING || phase == Camera.Phase.COUNTDOWN) seconds else -1,
                Modifier.offset((room - wide) / 2, if (land) (maxHeight - high) / 2 else TOP).size(wide, high))
        if (land) {
            Landscape(link, camera, phase)
        } else {
            Portrait(link, camera, phase, high, maxHeight - TOP - high)
        }
    }
}

/** Of the line above the image, in portrait. */
private val TOP = 56.dp
/** Of the column on the right, of the ones over the image and of the line at the bottom, in landscape. */
private val BUTTONS = 104.dp
private val SIDE = 62.dp
private val BOTTOM = 48.dp

@Composable
private fun Portrait(link: Link, camera: Camera, phase: Camera.Phase, image: Dp, below: Dp) {
    val rows = TILES.filter { camera.has(it) }.chunked(5)
    // a small iPhone has less room under the image
    val tile = ((below - 170.dp) / maxOf(1, rows.size) - 4.dp).coerceIn(40.dp, 72.dp)
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(TOP).padding(horizontal = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Mode(link, camera)
            Left(link, camera)
            Spacer(Modifier.weight(1f))
            Focusing(link, camera)
            End(link)
        }
        Box(Modifier.fillMaxWidth().height(image)) {
            opened?.let { Values(link, camera, it, Modifier.align(Alignment.BottomCenter)) }
        }
        Row(Modifier.fillMaxWidth().padding(4.dp), Arrangement.spacedBy(4.dp)) {
            for (s in PARAMS) {
                Param(link, camera, s, TILE, Modifier.weight(1f).height(56.dp))
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), Arrangement.spacedBy(4.dp)) {
            for (row in rows) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) {
                    for (s in row) {
                        Tile(link, camera, s, tile > 60.dp, TILE, Modifier.weight(1f).height(tile))
                    }
                    repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth().padding(horizontal = 32.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Last(link, 60.dp)
            Release(link, camera, 84.dp)
            Record(camera, phase, 60.dp)
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** The settings lie over the image, as on Android. */
@Composable
private fun Landscape(link: Link, camera: Camera, phase: Camera.Phase) {
    val tiles = TILES.filter { camera.has(it) }
    val half = tiles.size / 2
    Row(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxHeight()) {
            if (link.review == null) {
                Side(link, camera, tiles.take(half), Modifier.align(Alignment.TopStart)) { Mode(link, camera) }
                Side(link, camera, tiles.drop(half), Modifier.align(Alignment.TopEnd)) { Focusing(link, camera) }
                Box(Modifier.padding(start = SIDE + 10.dp, top = 6.dp).background(GLASS, RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 5.dp)) {
                    Left(link, camera)
                }
                Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(BOTTOM).padding(vertical = 2.dp), Arrangement.spacedBy(4.dp)) {
                    for (s in PARAMS) {
                        Param(link, camera, s, GLASS, Modifier.weight(1f).fillMaxHeight())
                    }
                }
                opened?.let { Values(link, camera, it, Modifier.align(Alignment.BottomCenter).padding(start = SIDE + 4.dp, end = SIDE + 4.dp, bottom = BOTTOM + 2.dp)) }
            }
        }
        Column(Modifier.width(BUTTONS).fillMaxHeight().padding(vertical = 6.dp), Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
            End(link)
            Last(link, 52.dp)
            Release(link, camera, 80.dp)
            Record(camera, phase, 54.dp)
        }
    }
}

@Composable
private fun Side(link: Link, camera: Camera, tiles: List<Setting>, modifier: Modifier, first: @Composable () -> Unit) {
    Column(modifier.width(SIDE).fillMaxHeight().padding(bottom = BOTTOM), Arrangement.spacedBy(3.dp)) {
        Box(Modifier.fillMaxWidth().height(42.dp), Alignment.Center) { first() }
        for (s in tiles) {
            Tile(link, camera, s, false, GLASS, Modifier.fillMaxWidth().weight(1f))
        }
    }
}

@Composable
private fun Mode(link: Link, camera: Camera) {
    link.watch()
    val open = opened == Setting.MODE
    Box(Modifier.background(GLASS, RoundedCornerShape(4.dp)).border(1.5.dp, if (open) ORANGE else WHITE, RoundedCornerShape(4.dp))
            .clickable(role = Role.Button) { choose(link, camera, Setting.MODE) }.padding(horizontal = 10.dp, vertical = 5.dp)) {
        Words(shown(Setting.MODE, camera.value(Setting.MODE)).text, 18, if (open) ORANGE else WHITE, true, lines = 1)
    }
}

/** How many photos the card still takes. */
@Composable
private fun Left(link: Link, camera: Camera) {
    link.watch()
    val left = camera.state().shots()
    if (left >= 0) {
        Words("[$left]", 16)
    }
}

@Composable
private fun Focusing(link: Link, camera: Camera) {
    link.watch()
    Words(if (camera.state().manualFocus()) "MF" else "AF", 16, bold = true, modifier = Modifier.background(GLASS, RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 5.dp))
}

@Composable
private fun End(link: Link) {
    Box(Modifier.size(40.dp).clip(CircleShape).background(TILE).clickable(role = Role.Button) { link.quit("") }
            .semantics { contentDescription = tr("Terminer", "End") }, Alignment.Center) {
        Words("✕", 17)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Picture(link: Link, camera: Camera, seconds: Int, modifier: Modifier) {
    link.watch()
    val live = link.live ?: return
    val bars = camera.state().bars()
    val across = bars[0] / 640.0
    val down = bars[1] / 480.0
    Box(modifier) {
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
private fun Param(link: Link, camera: Camera, s: Setting, back: Color, modifier: Modifier) {
    link.watch()
    val open = opened == s
    val can = camera.state().available(s)
    // in Auto the camera chooses these, and does not say what
    val auto = camera.value(Setting.MODE).equals("Auto", ignoreCase = true)
    Column(modifier.clip(RoundedCornerShape(4.dp)).background(if (open) PRESSED else back).border(1.dp, if (open) ORANGE else LINE, RoundedCornerShape(4.dp))
            .clickable(role = Role.Button) { choose(link, camera, s) }, Arrangement.Center, Alignment.CenterHorizontally) {
        Words(label(s), 11, GREY, lines = 1)
        Words(if (auto) "AUTO" else shown(s, camera.value(s)).text, 19, if (open) ORANGE else if (can) WHITE else GREY, true, lines = 1)
    }
}

/** named: with its name below, where there is room for it. */
@Composable
private fun Tile(link: Link, camera: Camera, s: Setting, named: Boolean, back: Color, modifier: Modifier) {
    link.watch()
    val open = opened == s
    val can = camera.state().available(s)
    Column(modifier.clip(RoundedCornerShape(5.dp)).background(if (open) PRESSED else back).clickable(role = Role.Button) { choose(link, camera, s) }
            .semantics { contentDescription = label(s) }.padding(if (named) 4.dp else 2.dp), Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f), Alignment.Center) {
            Words(shown(s, camera.value(s)).text, if (named) 15 else 13, if (open) ORANGE else if (can) WHITE else DIM, true, TextAlign.Center, 2)
        }
        if (named) {
            Words(label(s), 11, if (can) GREY else DIM, lines = 1)
        }
    }
}

@Composable
private fun Last(link: Link, size: Dp) {
    Box(Modifier.size(size).background(TILE).border(1.dp, LINE).clickable { link.review = link.last }) {
        link.last?.let { Image(it.image, tr("Dernière photo", "Last photo"), Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

@Composable
private fun Release(link: Link, camera: Camera, size: Dp) {
    var down by remember { mutableStateOf(false) }
    Box(Modifier.size(size).border(3.dp, WHITE, CircleShape).padding(7.dp).background(if (down) ORANGE else WHITE, CircleShape)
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
                    var up = false
                    try {
                        up = waitForUpOrCancellation() != null
                    } finally { // also when the phone is turned meanwhile
                        down = false
                        if (!recording) {
                            camera.release(up) // not when the finger moved away
                        }
                    }
                }
            })
}

@Composable
private fun Record(camera: Camera, phase: Camera.Phase, size: Dp) {
    val recording = phase == Camera.Phase.RECORDING
    Box(Modifier.size(size).border(2.5.dp, WHITE, CircleShape).clip(CircleShape).clickable(role = Role.Button) {
        opened = null
        camera.movie()
    }.semantics { contentDescription = tr("Vidéo", "Movie") }, Alignment.Center) {
        Box(Modifier.size(size * if (recording) 0.4f else 0.63f).background(RED, if (recording) RoundedCornerShape(4.dp) else CircleShape))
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
