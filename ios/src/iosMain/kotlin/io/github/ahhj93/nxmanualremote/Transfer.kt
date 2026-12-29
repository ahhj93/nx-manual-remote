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
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.ahhj93.nxmanualremote.app.Transfer
import io.github.ahhj93.nxmanualremote.cam.Album
import io.github.ahhj93.nxmanualremote.screen.Colors
import io.github.ahhj93.nxmanualremote.screen.Glyph
import io.github.ahhj93.nxmanualremote.screen.Words.tr

/** The page of the photos on the card, or of those that the camera sends. Main thread only. */
internal class CardPage(private val transfer: Transfer) : Transfer.Page {
    /** Changes when something has to be shown again. */
    var drawn by mutableIntStateOf(0)
        private set
    /** Something to say for a moment. */
    var notice by mutableStateOf("")
        private set
    val card = transfer.card
    val name = transfer.name
    val thumbs = thumbs { transfer.small(it as Album.Item) }

    init {
        transfer.page = this
    }

    override fun redraw() {
        thumbs.pause(transfer.running())
        drawn++
    }

    override fun say(words: String) {
        notice = words
        Phone.later(SAID_MS) {
            if (notice == words) {
                notice = ""
            }
        }
    }

    fun end() {
        transfer.end()
    }

    fun finder() = transfer.finder()

    fun switches(): Boolean = transfer.switches()

    fun close() {
        if (transfer.page === this) {
            transfer.page = null
        }
        thumbs.close()
    }

    private companion object {
        const val SAID_MS = 2500
    }
}

@Composable
internal fun TransferPage(page: CardPage) {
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
                Thumb(page.thumbs, i, i.name, i.movie(), card.picked(i), card.here(i), side) { card.touch(i) }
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
