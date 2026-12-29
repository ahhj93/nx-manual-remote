package io.github.ahhj93.nxmanualremote.app

import io.github.ahhj93.nxmanualremote.app.Link.Help
import io.github.ahhj93.nxmanualremote.app.Link.Step
import io.github.ahhj93.nxmanualremote.screen.Words.tr

/** What the first page says of the camera, and the buttons under it. It is made again each time something changes. */
class Panel private constructor(private val link: Link, private val host: Host) {
    /** What only the phone can do. */
    interface Host {
        /** Connects, once the phone was asked for what it needs. */
        fun connect()

        /** The page of the camera, that of its photos or its viewfinder. */
        fun open()

        /** Asks the person for the password of this camera, or of one that is not known yet. */
        fun password(spot: Network.Spot?)

        /** The settings of the phone. It connects when the person comes back. */
        fun wifi()

        fun location()

        /** Asks for the permission again, or shows where to give it. */
        fun allow()
    }

    class Button(val text: String, /** The one that is expected to be used. */ val main: Boolean, val act: () -> Unit)

    var title = ""
        private set
    /** Something is going on. */
    var busy = false
        private set
    /** May be "". */
    var body = ""
        private set
    /** Whether body says what went wrong. */
    var problem = false
        private set
    val buttons = ArrayList<Button>()

    init {
        val finder = link.camera != null
        val name = link.spot?.name() ?: tr("l'appareil photo", "the camera")
        val searches = link.step == Step.SEARCHING || link.step == Step.JOINING || link.step == Step.CONTACT
        if (link.expected.isNotEmpty() && searches) {
            says(tr("Reconnexion à ", "Reconnecting to ") + link.expected + "…", true)
            val more = link.network.rejoin()
            body = tr("Il a coupé la liaison. S'il ne revient pas, relance « Remote Viewfinder » dessus : l'app se reconnecte toute seule, avec tes réglages.",
                "It closed the link. If it does not come back, start “Remote Viewfinder” on it again: the app connects by itself, with your settings.") +
                if (more.isEmpty()) "" else "\n$more"
            cancel()
        } else when (link.step) {
            Step.IDLE -> idle()
            Step.SEARCHING -> {
                says(tr("Recherche de l'appareil photo…", "Looking for the camera…"), true)
                body = link.hint.ifEmpty { link.network.howTo() }
                if (link.network.asks()) {
                    button(tr("L'appareil affiche un mot de passe", "The camera shows a password"), false) { host.password(null) }
                }
                cancel()
            }
            Step.CHOOSING -> {
                says(tr("Quel appareil photo ?", "Which camera?"), false)
                for (s in link.spots) {
                    button(s.name() + "   " + s.ssid.substring(s.ssid.lastIndexOf('-') + 1), true) { if (s.secured) host.password(s) else link.choose(s, null) }
                }
                cancel()
            }
            Step.JOINING -> {
                says(tr("Connexion au Wi-Fi de ", "Joining the Wi-Fi of ") + name + "…", true)
                cancel()
            }
            Step.CONTACT -> {
                says(tr("Contact avec ", "Contacting ") + name + "…", true)
                cancel()
            }
            Step.PERMISSION -> {
                says(tr("Accepte sur l'appareil photo", "Accept on the camera"), true)
                body = tr("Son écran demande s'il faut autoriser ce téléphone.", "Its screen asks whether to allow this phone.")
                cancel()
            }
            Step.CHANGING -> {
                says(if (link.restarting()) tr("Pas d'image, relance du viseur…", "No image, starting the viewfinder again…")
                    else if (finder) tr("Ouverture des photos de la carte…", "Opening the photos on the card…")
                    else tr("Ouverture du viseur…", "Opening the viewfinder…"), true)
                cancel()
            }
            Step.READY -> {
                val viewfinder = tr("Ouvrir le viseur", "Open the viewfinder")
                val photos = tr("Copier des photos", "Copy photos")
                says(link.name() + tr(" est relié", " is connected"), false)
                button(if (finder) viewfinder else photos, true) { host.open() }
                if (link.switches()) {
                    button(if (finder) photos else viewfinder, false) { link.change() }
                }
                button(tr("Déconnecter", "Disconnect"), false) { link.quit() }
            }
        }
    }

    private fun says(title: String, busy: Boolean) {
        this.title = title
        this.busy = busy
    }

    private fun button(text: String, main: Boolean, act: () -> Unit) {
        buttons.add(Button(text, main, act))
    }

    private fun cancel() = button(tr("Annuler", "Cancel"), false) { link.quit() }

    private fun byHand() = button(link.network.byHand(), false) { host.wifi() }

    private fun idle() {
        problem = link.message.isNotEmpty()
        says(if (problem) tr("Pas de liaison", "Not connected") else tr("Relier l'appareil photo", "Connect the camera"), false)
        body = link.message.ifEmpty { link.network.howTo() }
        when (link.help) {
            Help.NONE -> button(tr("Connecter", "Connect"), true) { host.connect() }
            Help.RETRY -> {
                button(tr("Réessayer", "Try again"), true) { host.connect() }
                byHand()
            }
            Help.WIFI -> button(tr("Allumer le Wi-Fi", "Turn on the Wi-Fi"), true) { host.wifi() }
            Help.LOCATION -> {
                button(tr("Activer la localisation", "Turn on the location"), true) { host.location() }
                byHand()
            }
            Help.ALLOW -> {
                button(tr("Autoriser", "Allow"), true) { host.allow() }
                byHand()
            }
            Help.PASSWORD -> button(tr("Saisir le mot de passe", "Enter the password"), true) { host.password(link.spot) }
        }
    }

    companion object {
        fun of(link: Link, host: Host) = Panel(link, host)

        const val APP = "NX Manual Remote"

        /** At the end of the page. */
        fun foot(version: String): String = "$APP $version\n" + tr("Projet libre, sans lien avec Samsung.", "Free project, not affiliated with Samsung.")

        /** Instead of the photos, when there are none. where: "dans Photos", or "" when that is only here. */
        fun empty(more: String): String = tr("Tes photos arrivent ici$more : celles que tu copies, et celles que tu prends si la tuile Stockage est sur « Téléphone et appareil photo ».",
            "Your photos arrive here$more: those you copy, and those you take when the Storage tile is on “Phone and camera”.")
    }
}
