package io.github.ahhj93.nxmanualremote

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.ahhj93.nxmanualremote.screen.Viewfinder
import io.github.ahhj93.nxmanualremote.screen.Words.tr
import platform.UIKit.UIActivityViewController

/** What the person chose once and for all. The rest is in the viewfinder. */
internal object Options {
    var open by mutableStateOf(false)
    private var turn by mutableIntStateOf(0)
    /** Why the position cannot be in the photos, or "". */
    var problem by mutableStateOf("")
        private set

    fun on(option: String): Boolean = turn >= 0 && Phone.on(option, option == Viewfinder.REVIEW)

    fun turn(option: String, on: Boolean) {
        Phone.turn(option, on)
        turn++
        if (option == Locator.PLACE) {
            problem = ""
            if (on) {
                Locator.ask { place(it) }
            }
        }
    }

    private fun place(access: Locator.Access) {
        if (access == Locator.Access.GIVEN) {
            return
        }
        Phone.turn(Locator.PLACE, false)
        turn++
        problem = if (access == Locator.Access.ROUGH) tr("L'app n'a droit qu'à une position approximative : elle ne peut pas aller dans les photos. Active « Position exacte » dans Réglages.",
            "The app may only use an approximate location, which cannot be in the photos. Turn on “Precise Location” in Settings.")
        else tr("Sans l'accès à la position, elle ne peut pas aller dans les photos. Autorise-le dans Réglages, ou active le service de localisation de l'iPhone.",
            "Without the location, it cannot be in the photos. Allow it in Settings, or turn on Location Services on the iPhone.")
    }

    /** This one, and that of the time before. */
    fun journal() = Phone.present(UIActivityViewController(Phone.journals(), null))
}

@Composable
internal fun OptionsPage() {
    Column(Modifier.fillMaxSize().background(PAGE).pointerInput(Unit) { detectTapGestures { } }.windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(Modifier.fillMaxWidth().height(56.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Label("Options", 21, bold = true, lines = 1, modifier = Modifier.weight(1f))
            Action(tr("Fermer", "Close")) { Options.open = false }
        }
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp, 4.dp), Arrangement.spacedBy(12.dp)) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(TILE)) {
                Choice(Viewfinder.REVIEW, tr("Montrer la photo après la prise", "Show the photo after it is taken"), "")
                Choice(Viewfinder.GRID, tr("Grille des tiers", "Rule of thirds grid"), "")
                Choice(Locator.PLACE, tr("Position GPS dans les photos", "GPS position in the photos"),
                    tr("Celle de l'iPhone, pour les photos prises avec l'app. Elle reste dans l'iPhone et dans tes photos.",
                        "That of the iPhone, for the photos taken with the app. It stays on the iPhone and in your photos."))
            }
            if (Options.problem.isNotEmpty()) {
                Label(Options.problem, 15, ORANGE)
                Button(tr("Ouvrir Réglages", "Open Settings"), false) { Phone.settings() }
            }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(TILE).padding(16.dp), Arrangement.spacedBy(4.dp)) {
                Label(tr("Si l'image est saccadée", "When the image is choppy"), 17)
                Label(tr("L'iPhone partage son Wi-Fi avec AirDrop et AirPlay, et peut perdre des morceaux d'image. Dans Réglages, choisis Général > AirDrop > " +
                        "« Réception désactivée » et coupe le Bluetooth. Le Centre de contrôle ne le coupe pas vraiment. Reste aussi près de l'appareil photo.",
                    "The iPhone shares its Wi-Fi with AirDrop and AirPlay, and can lose pieces of the image. In Settings, choose General > AirDrop > " +
                        "“Receiving Off” and turn off Bluetooth. Control Center does not really turn it off. Also stay near the camera."), 13, GREY)
            }
            Button(tr("Partager le journal", "Share the journal"), false) { Options.journal() }
        }
    }
}

@Composable
private fun Choice(option: String, name: String, more: String) {
    val on = Options.on(option)
    Row(Modifier.fillMaxWidth().heightIn(56.dp).clickable(role = Role.Switch) { Options.turn(option, !on) }.padding(16.dp, 10.dp),
            Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
            Label(name, 17)
            if (more.isNotEmpty()) {
                Label(more, 13, GREY)
            }
        }
        Box {
            Canvas(Modifier.size(50.dp, 30.dp)) {
                val r = size.height / 2
                drawRoundRect(if (on) ORANGE else LINE, cornerRadius = CornerRadius(r, r))
                drawCircle(if (on) Color.Black else WHITE, r - 3 * density, Offset(if (on) size.width - r else r, r))
            }
        }
    }
}
