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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.ahhj93.nxmanualremote.Phone.onMain
import io.github.ahhj93.nxmanualremote.cam.Album
import io.github.ahhj93.nxmanualremote.cam.Copier
import io.github.ahhj93.nxmanualremote.cam.IOException
import io.github.ahhj93.nxmanualremote.cam.Log
import io.github.ahhj93.nxmanualremote.cam.Position
import io.github.ahhj93.nxmanualremote.cam.Push
import io.github.ahhj93.nxmanualremote.cam.nanoTime
import io.github.ahhj93.nxmanualremote.screen.Card
import io.github.ahhj93.nxmanualremote.screen.Colors
import io.github.ahhj93.nxmanualremote.screen.Glyph
import io.github.ahhj93.nxmanualremote.screen.Words.tr
import kotlin.concurrent.Volatile
import org.jetbrains.skia.Image

/** The copier of a connection on this phone. It is there before its page is. */
internal class Hands : Copier.Host {
    val copier = Copier(this)

    @Volatile
    var page: Transfer? = null

    override fun create(name: String, type: String): Copier.File = Store.create(name, type)

    override fun place(name: String, date: String): Position? = Locator.of(name, date)

    override fun busy(on: Boolean) {
        // the screen stays on as long as there is a camera
    }

    override fun copying() = onMain { page?.copying() }
}

/** The shared page of the photos on the card, on this phone. Main thread only. */
internal class Transfer(private val link: Link, private val hands: Hands, val album: Album?, private val push: Push?, val name: String) : Card.Host {
    private val copier = hands.copier
    val card = Card(album, copier, this)
    val thumbs = Thumbs { small(it as Album.Item) }

    /** Changes when something has to be shown again. */
    var drawn by mutableIntStateOf(0)
        private set
    /** Something to say for a moment. */
    var notice by mutableStateOf("")
        private set
    private var asked = 0L

    init {
        hands.page = this
        look()
        if (push != null) {
            Store.prepare()
        }
    }

    fun copying() {
        thumbs.pause(copier.running())
        card.copying()
    }

    fun running(): Boolean = copier.running()

    /** Whether to go on with what ends a copy: it has to be asked twice. */
    fun sure(): Boolean {
        val now = nanoTime()
        if (copier.running() && now - asked > TWICE_MS * 1000000L) {
            asked = now
            say(tr("Encore une fois pour arrêter la copie", "Once more to stop copying"))
            return false
        }
        return true
    }

    fun say(s: String) {
        notice = s
        Link.after(TWICE_MS) {
            if (notice == s) {
                notice = ""
            }
        }
    }

    fun end() {
        if (sure()) {
            link.quit("")
        }
    }

    fun finder() {
        if (sure()) {
            link.change()
        }
    }

    fun switches(): Boolean = link.switches()

    fun stop() = copier.stop()

    /** The contact goes on without this page. */
    fun leaveTo() {
        hands.page = null
        thumbs.close()
    }

    fun close(goodbye: Boolean) {
        leaveTo()
        copier.stop()
        album?.close(goodbye)
        push?.close(goodbye)
    }

    override fun redraw() {
        drawn++
    }

    override fun look() = Store.refresh { card.marks(HashSet(Store.items.flatMap { Copier.marks(it.name, it.size) })) }

    override fun leave() = link.quit("")

    override fun where(): String = Store.where()

    private fun small(i: Album.Item): ImageBitmap? {
        try {
            val d = album?.thumbnail(i) ?: return null
            return Image.makeFromEncoded(d).toComposeImageBitmap()
        } catch (e: IOException) {
            Log.d("small image of ${i.name}: ${e.message}")
        } catch (e: RuntimeException) {
            Log.d("small image of ${i.name}: $e")
        }
        return null
    }

    private companion object {
        const val TWICE_MS = 2500
    }
}

@Composable
internal fun TransferPage(page: Transfer) {
    val card = page.card
    page.drawn // everything here is read again when this changes
    Column(Modifier.fillMaxSize().background(PAGE)) {
        Column(Modifier.weight(1f).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))) {
            Row(Modifier.fillMaxWidth().height(56.dp).padding(end = 12.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                Action(tr("Quitter", "Leave")) { page.end() }
                Label(page.name, 19, bold = true, lines = 1, modifier = Modifier.weight(1f))
                if (page.switches()) {
                    FinderButton { page.finder() }
                }
            }
            Row(Modifier.fillMaxWidth().heightIn(58.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Label(card.body(), 15, GREY, modifier = Modifier.weight(1f).padding(vertical = 10.dp))
                if (card.choosing()) {
                    Action(tr("Nouvelles", "New ones")) { card.pick(false) }
                    Action(card.all()) { card.pick(true) }
                }
            }
            Grid(card.items, { i -> Phone.day(i.date) }, null, null, Modifier.fillMaxSize()) { i, side ->
                page.drawn
                Cell(page.thumbs, i, i.name, i.movie(), card.picked(i), card.here(i), side) { card.touch(i) }
            }
        }
        Column(Modifier.fillMaxWidth().background(TILE).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .padding(16.dp, 10.dp), Arrangement.spacedBy(10.dp)) {
            val status = page.notice.ifEmpty { card.status() }
            if (status.isNotEmpty()) {
                Label(status, 15, if (page.notice.isEmpty()) WHITE else ORANGE, lines = 2)
            }
            val progress = card.progress()
            if (progress >= 0) {
                Box(Modifier.fillMaxWidth().height(4.dp).background(LINE)) {
                    Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(ORANGE))
                }
            }
            val button = card.button()
            if (button.isNotEmpty()) {
                Button(button, true) { card.press() }
            }
        }
    }
}

/** A drawing and a word, like the button of the viewfinder that leads here. */
@Composable
private fun FinderButton(touched: () -> Unit) {
    Row(Modifier.height(36.dp).clip(RoundedCornerShape(8.dp)).background(PRESSED).clickable(role = Role.Button, onClick = touched).padding(horizontal = 10.dp),
            Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Canvas(Modifier.size(22.dp)) {
            drawIntoCanvas { Glyph.draw(Paper(it), Glyph.CAMERA, "", size.width / 2, size.height / 2, 19 * density, Colors.ORANGE) }
        }
        Label(tr("Viseur", "Live"), 15, ORANGE, true, TextAlign.Center)
    }
}
