package io.github.ahhj93.nxmanualremote

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.ahhj93.nxmanualremote.app.Link
import io.github.ahhj93.nxmanualremote.app.Network
import io.github.ahhj93.nxmanualremote.app.Panel
import platform.UIKit.UIApplication
import platform.UIKit.UIBackgroundTaskInvalid

/** Which page is on the screen: it follows the connection. Main thread only. */
internal object Front : Link.Watcher, Panel.Host {
    private lateinit var wifi: Wifi
    val link = Link(Phone, Locator.whereabouts) { l -> Wifi(l).also { wifi = it } }
    /** Changes when the first page has something else to say. */
    var turn by mutableIntStateOf(0)
        private set
    /** The viewfinder, when there is a camera. */
    var screen by mutableStateOf<Screen?>(null)
        private set
    /** The photos of the camera, when it is in that mode. */
    var card by mutableStateOf<CardPage?>(null)
        private set
    private var photos = 0

    fun start() {
        link.watch(this, true)
        Store.refresh()
    }

    override fun link() {
        val ready = link.step == Link.Step.READY
        val camera = link.camera
        val transfer = link.transfer
        if (ready && camera != null) {
            if (screen == null) {
                screen = Screen(link, camera)
            }
        } else {
            screen?.close()
            screen = null
        }
        if (ready && transfer != null) {
            if (card == null) {
                card = CardPage(transfer)
                link.here(this, true)
                if (transfer.sends()) {
                    Store.prepare()
                }
            }
        } else if (card != null) {
            card?.close()
            card = null
            link.here(this, false)
        }
        if (photos != link.photos) {
            photos = link.photos
            Store.refresh()
        }
        turn++
    }

    // ----------------------------------------------------------------- for the first page

    override fun connect() = link.connect()

    /** The pages open by themselves. */
    override fun open() {
    }

    override fun password(spot: Network.Spot?) {
    }

    /** The page of the app: the Wi-Fi is not far from it. The search goes on when the person comes back. */
    override fun wifi() {
        link.connect()
        Phone.settings()
    }

    override fun location() = Phone.settings()

    override fun allow() = Phone.settings()

    // ------------------------------------------------------------------------ background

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
        Store.refresh() // the person may have deleted some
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
}
