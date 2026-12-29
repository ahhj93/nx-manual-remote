package io.github.ahhj93.nxmanualremote

import io.github.ahhj93.nxmanualremote.Phone.onMain
import io.github.ahhj93.nxmanualremote.app.Network
import io.github.ahhj93.nxmanualremote.cam.Contact
import io.github.ahhj93.nxmanualremote.cam.IOException
import io.github.ahhj93.nxmanualremote.cam.Log
import io.github.ahhj93.nxmanualremote.cam.inThread
import io.github.ahhj93.nxmanualremote.cam.nanoTime
import io.github.ahhj93.nxmanualremote.cam.sleep
import io.github.ahhj93.nxmanualremote.screen.Words.tr
import kotlin.concurrent.Volatile

/**
 * Looks for the camera on the network the iPhone is on. Only the person can join the right one,
 * in Settings: the search goes on when they come back. Main thread only, except where it is private.
 */
internal class Wifi(private val listener: Network.Listener) : Network {
    @Volatile
    private var round = 0
    /** The app is not on the screen: it does not begin anything there, as the system may stop it. */
    @Volatile
    private var hidden = false
    @Volatile
    private var since = 0L

    override fun howTo(): String = tr("1. Sur l'appareil photo, ouvre le Wi-Fi, puis « Remote Viewfinder » pour le piloter ou « MobileLink » pour copier ses photos.\n" +
            "2. Sur l'iPhone, dans Réglages > Wi-Fi, rejoins le réseau de l'appareil photo.\n" +
            "3. Reviens ici et appuie sur Connecter. Si l'iPhone demande l'accès au réseau local, accepte.",
        "1. On the camera, open Wi-Fi, then “Remote Viewfinder” to control it or “MobileLink” to copy its photos.\n" +
            "2. On the iPhone, in Settings > Wi-Fi, join the network of the camera.\n" +
            "3. Come back here and tap Connect. If the iPhone asks for the local network, allow it.")

    override fun rejoin(): String = tr("Si l'iPhone a changé de Wi-Fi, rejoins celui de l'appareil photo.", "If the iPhone changed its Wi-Fi, join the one of the camera.")

    /** No app may open the page of the Wi-Fi. */
    override fun byHand(): String = tr("Ouvrir Réglages", "Open Settings")

    override fun asks(): Boolean = false

    override fun start() {
        val now = ++round
        since = nanoTime()
        inThread("search", true) { search(now) }
    }

    override fun stop() {
        round++
    }

    fun hide() {
        hidden = true
    }

    /** The person may just have joined the right network: the search begins again. */
    fun show() {
        since = nanoTime()
        hidden = false
    }

    /** Until there is a camera. Also as long as the person has not allowed the app to use the local network. */
    private fun search(now: Int) {
        var before = ""
        var why = ""
        while (now == round) {
            if (hidden) {
                sleep(100)
                continue
            }
            val phone = Phone.address()
            if (phone != null) {
                val camera = Phone.camera(phone)
                if (phone != before) {
                    Log.d("search: $camera from $phone")
                    before = phone
                }
                try {
                    Contact.probe(camera)
                    if (!hidden) {
                        onMain {
                            if (now == round) {
                                listener.joined(camera, phone)
                            }
                        }
                        return
                    }
                } catch (e: IOException) {
                    why = e.toString()
                }
            }
            val ms = (nanoTime() - since) / 1000000
            if (ms > SEARCH_MS && !hidden) {
                Log.d("search: $why")
                onMain {
                    if (now == round) {
                        listener.problem(Network.Problem.NOTHING, nothing(phone != null))
                    }
                }
                return
            }
            if (ms > DOUBT_MS) {
                onMain {
                    if (now == round) {
                        listener.hint(tr("Rien trouvé pour l'instant. L'iPhone est-il bien sur le Wi-Fi de l'appareil photo ? Tu peux le changer maintenant dans Réglages, je continue de chercher à ton retour.",
                            "Nothing found yet. Is the iPhone on the Wi-Fi of the camera? You can change it now in Settings, the search goes on when you come back."))
                    }
                }
            }
            sleep(700)
        }
    }

    private fun nothing(wifi: Boolean): String = if (!wifi) tr("L'iPhone n'est sur aucun Wi-Fi. Rejoins celui de l'appareil photo dans Réglages > Wi-Fi.",
            "The iPhone is on no Wi-Fi. Join the one of the camera in Settings > Wi-Fi.")
        else tr("Aucun appareil trouvé. Vérifie que « Remote Viewfinder » ou « MobileLink » est ouvert sur l'appareil photo, que l'iPhone est sur son Wi-Fi, " +
                "et que l'app a droit au réseau local dans Réglages > Apps > NX Remote.",
            "No camera found. Check that “Remote Viewfinder” or “MobileLink” is open on the camera, that the iPhone is on its Wi-Fi, " +
                "and that the app may use the local network in Settings > Apps > NX Remote.")

    override fun join(spot: Network.Spot, password: String?) {
    }

    override fun ask(password: String) {
    }

    override fun again(): Boolean = false

    override fun leave(): Boolean = false

    override fun signal() {
    }

    override fun stayAwake() {
    }

    private companion object {
        const val SEARCH_MS = 40000
        const val DOUBT_MS = 5000
    }
}
