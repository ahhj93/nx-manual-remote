package io.github.ahhj93.nxmanualremote

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.ahhj93.nxmanualremote.app.Kept
import io.github.ahhj93.nxmanualremote.app.Link
import io.github.ahhj93.nxmanualremote.app.Network
import io.github.ahhj93.nxmanualremote.app.Option
import io.github.ahhj93.nxmanualremote.app.Pages
import io.github.ahhj93.nxmanualremote.cam.nanoTime
import io.github.ahhj93.nxmanualremote.page.Front
import io.github.ahhj93.nxmanualremote.screen.Words.tr
import platform.UIKit.UIAccessibilityIsVoiceOverRunning
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIAlertAction
import platform.UIKit.UIAlertActionStyleCancel
import platform.UIKit.UIAlertActionStyleDestructive
import platform.UIKit.UIAlertController
import platform.UIKit.UIAlertControllerStyleAlert
import platform.UIKit.UIApplication
import platform.UIKit.UIBackgroundTaskInvalid
import platform.UIKit.UIImpactFeedbackGenerator
import platform.UIKit.UIImpactFeedbackStyle
import platform.UIKit.UISelectionFeedbackGenerator

/** Shows the shared pages, and does for them what only an iPhone can do. Main thread only. */
internal object Home : Front.Host {
    private lateinit var wifi: Wifi
    val link = Link(Phone, Locator.whereabouts) { l -> Wifi(l).also { wifi = it } }
    lateinit var front: Front
        private set
    private val touch = UISelectionFeedbackGenerator()
    private val knock = UIImpactFeedbackGenerator(style = UIImpactFeedbackStyle.UIImpactFeedbackStyleMedium)

    fun start() {
        front = Front(link, Phone, this, LiveView)
        front.show()
    }

    // ---------------------------------------------------------------------- the screen

    /** Changes when something has to be drawn again. */
    var drawn by mutableIntStateOf(0)
        private set
    /** Changes when a person who does not see the screen has something else to hear. 0: nobody listens. */
    var read by mutableIntStateOf(0)
        private set
    private var telling = false
    /** For the tests: see ios/simulator.sh. */
    private val listened = Phone.given("NXMR_READ") != null

    override fun redraw() {
        drawn++
        if (!telling && (listened || UIAccessibilityIsVoiceOverRunning())) {
            telling = true
            later(TELL_MS) { // the live view changes all the time
                telling = false
                read++
            }
        }
    }

    /** Something asked for the next image. */
    var moving by mutableStateOf(false)
        private set
    private var waiting = ArrayList<() -> Unit>()

    override fun next(block: () -> Unit) {
        waiting.add(block)
        moving = true
    }

    /** Before an image. */
    fun frame() {
        val now = waiting
        waiting = ArrayList()
        for (block in now) {
            block()
        }
        moving = waiting.isNotEmpty()
    }

    override fun now(): Long = nanoTime() / 1000000

    override fun later(ms: Int, block: () -> Unit) = Phone.later(ms, block)

    override fun turned(viewfinder: Boolean, black: Boolean) {
    }

    override fun hasEnd(): Boolean = true

    override fun click() {
    }

    override fun tick(strong: Boolean) = if (strong) knock.impactOccurred() else touch.selectionChanged()

    // ---------------------------------------------------------------------- the camera

    override fun connect() = link.connect()

    override fun password(spot: Network.Spot?) {
    }

    /** The page of the app: the Wi-Fi is not far from it. The search goes on when the person comes back. */
    override fun wifi() {
        link.connect()
        Phone.settings()
    }

    override fun location() = Phone.settings()

    override fun allow() = Phone.settings()

    // ------------------------------------------------------------------------- options

    override fun version(): String = VERSION

    override fun options(): List<String> = listOf(Option.REVIEW, Option.GRID, Option.PLACE)

    override fun advice(): String =
        tr("L'iPhone partage son Wi-Fi avec AirDrop et AirPlay, et peut perdre des morceaux d'image. Dans Réglages, choisis Général > AirDrop > " +
                "« Réception désactivée » et coupe le Bluetooth. Le Centre de contrôle ne le coupe pas vraiment. Reste aussi près de l'appareil photo.",
            "The iPhone shares its Wi-Fi with AirDrop and AirPlay, and can lose pieces of the image. In Settings, choose General > AirDrop > " +
                "“Receiving Off” and turn off Bluetooth. Control Center does not really turn it off. Also stay near the camera.")

    override fun note(): Front.Note? = if (!Store.refused) null else
        Front.Note(tr("L'app n'a pas accès à Photos : les photos reçues vont dans l'app Fichiers, Sur mon iPhone > NX Remote.",
            "The app may not use Photos: the photos it receives go to the Files app, On My iPhone > NX Remote."),
            tr("Autoriser l'accès à Photos", "Allow it to use Photos")) { Phone.settings() }

    override fun also(): String = tr(" et dans l'app Photos", " and in the Photos app")

    override fun place(then: (Front.Place) -> Unit) = Locator.ask { access ->
        val trouble = when (access) {
            Locator.Access.GIVEN -> null
            Locator.Access.ROUGH -> tr("L'app n'a droit qu'à une position approximative : elle ne peut pas aller dans les photos. Active « Position exacte » dans Réglages.",
                "The app may only use an approximate location, which cannot be in the photos. Turn on “Precise Location” in Settings.")
            else -> tr("Sans l'accès à la position, elle ne peut pas aller dans les photos. Autorise-le dans Réglages, ou active le service de localisation de l'iPhone.",
                "Without the location, it cannot be in the photos. Allow it in Settings, or turn on Location Services on the iPhone.")
        }
        then(Front.Place(trouble == null, trouble?.let { Front.Note(it, tr("Ouvrir Réglages", "Open Settings")) { Phone.settings() } }))
    }

    /** This one, and that of the time before. */
    override fun shareJournal() = Phone.present(UIActivityViewController(Phone.journals(), null))

    // -------------------------------------------------------------------------- photos

    override fun share(photo: Kept) = Store.original(photo as Store.Item) { url ->
        if (url != null) {
            Phone.present(UIActivityViewController(listOf(url), null))
        }
    }

    /** Photos asks by itself. For a file of the app, that is done here. */
    override fun delete(photo: Kept, then: (Boolean) -> Unit) {
        val i = photo as Store.Item
        if (!i.file) {
            Store.delete(i, then)
            return
        }
        val ask = UIAlertController.alertControllerWithTitle(null, Pages.sure(), UIAlertControllerStyleAlert)
        ask.addAction(UIAlertAction.actionWithTitle(tr("Annuler", "Cancel"), UIAlertActionStyleCancel, null))
        ask.addAction(UIAlertAction.actionWithTitle(tr("Supprimer", "Delete"), UIAlertActionStyleDestructive) { _ -> Store.delete(i, then) })
        Phone.present(ask)
    }

    override fun play(movie: Kept) = Store.play(movie as Store.Item)

    // ---------------------------------------------------------------------- background

    private var hidden = false
    private var task = UIBackgroundTaskInvalid

    /** The system stops the app soon after this: the camera has to hear goodbye before. */
    fun hide() {
        wifi.hide()
        if (link.busy()) {
            hidden = true
            task = UIApplication.sharedApplication.beginBackgroundTaskWithExpirationHandler { leave() }
            Phone.later(AWAY_MS) { leave() }
        }
    }

    fun show() {
        hidden = false
        wifi.show()
        rest()
        front.look() // the person may have deleted some
        redraw()
    }

    private fun leave() {
        if (hidden) {
            hidden = false
            if (link.busy()) {
                link.leave()
            }
            Phone.later(GOODBYE_MS) { rest() }
        }
    }

    private fun rest() {
        if (task != UIBackgroundTaskInvalid) {
            UIApplication.sharedApplication.endBackgroundTask(task)
            task = UIBackgroundTaskInvalid
        }
    }

    /** The system gives about thirty seconds. */
    private const val AWAY_MS = 20000
    private const val GOODBYE_MS = 1500
    private const val TELL_MS = 400
}
