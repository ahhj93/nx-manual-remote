package io.github.ahhj93.nxmanualremote

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.ScanResult
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PatternMatcher
import android.os.SystemClock
import android.provider.Settings
import io.github.ahhj93.nxmanualremote.app.Network
import io.github.ahhj93.nxmanualremote.app.Network.Problem
import io.github.ahhj93.nxmanualremote.app.Network.Spot
import io.github.ahhj93.nxmanualremote.cam.Contact
import io.github.ahhj93.nxmanualremote.cam.Log
import io.github.ahhj93.nxmanualremote.cam.inThread
import io.github.ahhj93.nxmanualremote.cam.sleep
import io.github.ahhj93.nxmanualremote.screen.Words.tr
import java.io.IOException
import java.net.Inet4Address

/**
 * Finds the network of the camera, joins it, and keeps the app on it: there is no
 * internet behind it, so the phone would rather use another one.
 *
 * Before Android 10 the app looks for the network and joins it. Since then only the phone
 * may do it, with a panel of its own. Main thread only, except where it is said.
 */
@Suppress("DEPRECATION")
internal class Wifi(private val c: Context, private val listener: Network.Listener) : Network {
    private val main = Handler(Looper.getMainLooper())
    private val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val wm = c.getSystemService(Context.WIFI_SERVICE) as WifiManager

    private var watching: ConnectivityManager.NetworkCallback? = null
    private var bound: android.net.Network? = null
    /** Changes when everything starts again: old answers do not count. */
    @Volatile
    private var round = 0
    private var sought = false
    private var scanning = false
    private var tries = 0
    private var scans = 0
    private var joining: Spot? = null
    /** Our own entry in the list of networks of the phone, before Android 10. */
    private var added = -1
    private var moved = false
    private var awake: WifiManager.WifiLock? = null
    private var hearing: WifiManager.MulticastLock? = null

    private fun later(ms: Int, block: () -> Unit) {
        main.postDelayed(block, ms.toLong())
    }

    override fun howTo(): String = tr("Sur l'appareil photo, ouvre le Wi-Fi, puis :\n•  « Remote Viewfinder » pour le piloter\n•  « MobileLink » pour copier ses photos",
        "On the camera, open the Wi-Fi menu, then:\n•  “Remote Viewfinder” to control it\n•  “MobileLink” to copy its photos")

    override fun rejoin(): String = ""

    override fun byHand(): String = tr("Choisir le Wi-Fi à la main", "Choose the Wi-Fi by hand")

    /** Since Android 10 the phone looks for the camera itself. */
    override fun asks(): Boolean = PANEL

    private fun problem(what: Problem) = listener.problem(what, when (what) {
        Problem.OFF -> tr("Le Wi-Fi du téléphone est éteint.", "The Wi-Fi of the phone is off.")
        Problem.NO_PERMISSION -> tr("Android demande l'accès à la position pour chercher un réseau Wi-Fi. L'app ne lit pas ta position, sauf si tu choisis de la mettre dans les photos.",
            "Android needs the location permission to look for a Wi-Fi network. The app does not read your location, unless you choose to have it in the photos.")
        Problem.LOCATION_OFF -> tr("Active la localisation du téléphone : sans elle, Android ne donne pas la liste des réseaux Wi-Fi.",
            "Turn on the location of the phone: without it, Android does not give the list of Wi-Fi networks.")
        Problem.PASSWORD -> tr("Mot de passe refusé.", "The password was refused.")
        Problem.NOTHING -> tr("Aucun appareil trouvé. Vérifie que « Remote Viewfinder » ou « MobileLink » est ouvert sur l'appareil photo.",
            "No camera found. Check that “Remote Viewfinder” or “MobileLink” is open on the camera.")
        Problem.NOT_JOINED -> tr("Le téléphone n'a pas réussi à rejoindre le Wi-Fi de l'appareil photo.", "The phone could not join the Wi-Fi of the camera.")
    })

    // ------------------------------------------------------------------------ search

    override fun start() {
        stop()
        val now = ++round
        sought = false
        tries = 0
        if (!wm.isWifiEnabled) {
            if (PANEL || !wm.setWifiEnabled(true)) {
                problem(Problem.OFF)
                return
            }
            Log.d("wifi: turned on")
        }
        watch(null)
        // the network of the camera first, when the phone chose it already
        later(FIRST_MS) {
            if (now == round && bound == null) {
                seek()
            }
        }
    }

    override fun signal() {
        val info = (if (bound == null) null else wm.connectionInfo) ?: return
        Log.d("wifi: ${info.rssi} dBm, ${info.linkSpeed} Mbit/s")
    }

    /** The phone only notices after 4 to 15 s that this network is closed. Until then it would not look for it. */
    override fun leave(): Boolean {
        if (PANEL) {
            return false
        }
        moved = moved || bound != null
        stop()
        return true
    }

    override fun again(): Boolean {
        check(bound ?: return false, 0)
        return true
    }

    private fun seek() {
        if (sought) {
            return
        }
        sought = true
        if (PANEL) show(null) else search()
    }

    private fun search() {
        if (Build.VERSION.SDK_INT >= 23) {
            if (c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                problem(Problem.NO_PERMISSION)
                return
            }
            if (Settings.Secure.getInt(c.contentResolver, Settings.Secure.LOCATION_MODE, 1) == 0) {
                problem(Problem.LOCATION_OFF)
                return
            }
        }
        scanning = true
        c.registerReceiver(results, IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION))
        c.registerReceiver(refused, IntentFilter(WifiManager.SUPPLICANT_STATE_CHANGED_ACTION))
        scan()
    }

    private fun scan() {
        val now = round
        val turn = ++tries
        scans = 0
        main.post { scan(now, turn) }
    }

    private fun scan(now: Int, turn: Int) {
        if (now != round || turn != tries || !scanning || joining != null || bound != null) {
            return
        }
        if (scans++ * SCAN_MS >= SEARCH_MS) {
            problem(Problem.NOTHING)
            return
        }
        Log.d("wifi: scan ${wm.startScan()}")
        read()
        later(SCAN_MS) { scan(now, turn) }
    }

    private val results = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = read()
    }

    private fun read() {
        if (joining != null || bound != null) {
            return
        }
        val spots = ArrayList<Spot>()
        val all: List<ScanResult>
        try {
            all = wm.scanResults
        } catch (e: SecurityException) {
            problem(Problem.NO_PERMISSION)
            return
        }
        for (r in all) {
            val ssid: String? = r.SSID
            val how: String? = r.capabilities
            // some phones do not write when they saw it: after a while, any answer is good
            val fresh = SystemClock.elapsedRealtime() - r.timestamp / 1000 < FRESH_MS
            if (ssid != null && Network.isCamera(ssid) && (fresh || scans > 3) && spots.none { it.ssid == ssid }) {
                spots.add(Spot(ssid, how != null && (how.contains("WPA") || how.contains("WEP"))))
            }
        }
        if (spots.isNotEmpty()) {
            listener.found(spots)
        }
    }

    // -------------------------------------------------------------------------- join

    /** The networks that the phone knows. */
    @SuppressLint("MissingPermission")
    private fun known(): List<WifiConfiguration> = wm.configuredNetworks ?: ArrayList()

    /** Before Android 10. */
    override fun join(spot: Spot, password: String?) {
        joining = spot
        Log.d("wifi: join ${spot.ssid}" + if (password == null) "" else ", with a password")
        val quoted = "\"${spot.ssid}\""
        val mine = known().lastOrNull { it.SSID == quoted }
        var id = -1
        if (mine == null || password != null) {
            val w = WifiConfiguration()
            w.SSID = quoted
            if (password == null) {
                w.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE)
            } else {
                w.preSharedKey = "\"$password\""
            }
            if (mine != null) {
                w.networkId = mine.networkId
                id = wm.updateNetwork(w)
            } else {
                id = wm.addNetwork(w)
                added = id
            }
        }
        if (id < 0 && mine != null) {
            id = mine.networkId // the phone knew it, and only its settings may change it
        }
        // all three, whatever they answer
        val ok = id >= 0 && (wm.disconnect() and wm.enableNetwork(id, true) and wm.reconnect())
        moved = true
        Log.d("wifi: network $id" + (if (mine == null) ", new" else ", known") + ", $ok")
        if (!ok) {
            joining = null
            problem(Problem.NOT_JOINED)
            return
        }
        val now = round
        val turn = tries
        later(JOIN_MS) {
            if (now == round && turn == tries && bound == null && joining != null) {
                notJoined()
            }
        }
    }

    /** Looks for the camera again, or gives up. */
    private fun notJoined() {
        joining = null
        if (tries < TRIES && scanning) {
            Log.d("wifi: not joined, looking again")
            listener.searching()
            scan()
        } else {
            problem(Problem.NOT_JOINED)
        }
    }

    private val refused = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (joining?.secured == true && intent.getIntExtra(WifiManager.EXTRA_SUPPLICANT_ERROR, 0) == WifiManager.ERROR_AUTHENTICATING) {
                joining = null
                problem(Problem.PASSWORD)
            }
        }
    }

    override fun ask(password: String) = show(password)

    /** Since Android 10: the phone shows the cameras it finds. */
    private fun show(password: String?) {
        unwatch()
        try {
            // unknown to the version of Android this app is compiled with
            val type = Class.forName("android.net.wifi.WifiNetworkSpecifier\$Builder")
            val b = type.newInstance()
            type.getMethod("setSsidPattern", PatternMatcher::class.java).invoke(b, PatternMatcher(Network.PREFIX, PatternMatcher.PATTERN_PREFIX))
            if (password != null) {
                type.getMethod("setWpa2Passphrase", String::class.java).invoke(b, password)
            }
            watch(type.getMethod("build").invoke(b))
        } catch (e: Exception) {
            Log.e("wifi panel", e)
            problem(Problem.NOT_JOINED)
        }
    }

    // ------------------------------------------------------------------------- watch

    /** What Android tells of the networks, on a thread of its own. */
    private inner class Watch(private val now: Int) : ConnectivityManager.NetworkCallback() {
        private fun tell(block: () -> Unit) {
            main.post {
                if (now == round) {
                    block()
                }
            }
        }

        override fun onAvailable(n: android.net.Network) = tell {
            if (bound == null) {
                check(n, 0)
            }
        }

        override fun onLost(n: android.net.Network) {
            Log.d("wifi: lost $n")
            tell {
                if (n == bound) {
                    bind(null)
                    listener.lost()
                }
            }
        }

        /** Since Android 8: nothing was chosen in the panel. */
        @Suppress("unused")
        fun onUnavailable() {
            Log.d("wifi: nothing chosen")
            tell {
                if (bound == null) {
                    problem(Problem.NOTHING)
                }
            }
        }
    }

    /** wanted: a WifiNetworkSpecifier, or null for the Wi-Fi the phone is on. */
    private fun watch(wanted: Any?) {
        val cb = Watch(round)
        val b = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
        try {
            if (wanted != null) {
                b.removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                NetworkRequest.Builder::class.java.getMethod("setNetworkSpecifier", Class.forName("android.net.NetworkSpecifier")).invoke(b, wanted)
            }
            cm.requestNetwork(b.build(), cb)
            watching = cb
        } catch (e: Exception) {
            // Android 6.0 does not let an app ask: it can still watch
            Log.d("wifi: $e")
            if (wanted == null) {
                cm.registerNetworkCallback(b.build(), cb)
                watching = cb
            } else {
                problem(Problem.NOT_JOINED)
            }
        }
    }

    private fun unwatch() {
        val cb = watching ?: return
        watching = null
        try {
            cm.unregisterNetworkCallback(cb)
        } catch (e: IllegalArgumentException) {
            Log.d("wifi: $e")
        }
    }

    /** Is the camera there? */
    private fun check(n: android.net.Network, turn: Int) {
        val lp = cm.getLinkProperties(n)
        val phone = lp?.linkAddresses?.mapNotNull { it.address as? Inet4Address }?.lastOrNull()?.hostAddress ?: ""
        val camera = lp?.routes?.filter { it.isDefaultRoute }?.mapNotNull { it.gateway as? Inet4Address }?.lastOrNull { !it.isAnyLocalAddress }?.hostAddress
            ?: gateway(phone)
        val ssid = wm.connectionInfo?.ssid?.replace("\"", "") ?: ""
        val named = !PANEL && Network.isCamera(ssid)
        val other = !PANEL && ssid.isNotEmpty() && !ssid.contains("unknown ssid") && !named
        if (turn == 0 || !other) {
            Log.d("wifi: on $n" + if (other) ", another network" else ", $ssid, $phone to $camera")
        }
        val now = round
        if (other && joining != null && turn == 8) {
            notJoined() // the phone went back to its usual network: the one of the camera is gone
        } else if ((phone.isEmpty() || other && joining != null) && turn < 20) {
            later(300) {
                if (now == round && bound == null) {
                    check(n, turn + 1)
                }
            }
        } else if (phone.isNotEmpty() && !other) {
            bind(n)
            // a network without a name may be the one of the house: see whether a camera answers there
            if (named || PANEL && sought || OURS.matches(phone)) {
                joining = null
                listener.joined(camera, phone)
            } else {
                probe(n, camera, phone, if (joining != null) 8 else 1)
            }
        }
    }

    private fun gateway(phone: String): String {
        val g = wm.dhcpInfo?.gateway ?: 0
        return if (g != 0) "${g and 255}.${g shr 8 and 255}.${g shr 16 and 255}.${g shr 24 and 255}"
            else if (phone.isNotEmpty()) phone.substring(0, phone.lastIndexOf('.')) + ".1" else ""
    }

    /** turns: how many times it is asked, as the camera may still be starting its mode. */
    private fun probe(n: android.net.Network, camera: String, phone: String, turns: Int) {
        val now = round
        inThread("contact", false) {
            var there = false
            var turn = 0
            while (turn++ < turns && !there && now == round) {
                try {
                    Contact.probe(camera)
                    there = true
                } catch (e: IOException) {
                    Log.d("wifi: $camera, ${e.message}")
                    sleep(500)
                }
            }
            val found = there
            main.post {
                if (now == round && n == bound) {
                    if (found) {
                        joining = null
                        listener.joined(camera, phone)
                    } else {
                        bind(null)
                        if (joining != null || PANEL && sought) {
                            joining = null
                            problem(Problem.NOT_JOINED)
                        } else {
                            seek()
                        }
                    }
                }
            }
        }
    }

    private fun bind(n: android.net.Network?) {
        bound = n
        try {
            val ok = if (Build.VERSION.SDK_INT >= 23) cm.bindProcessToNetwork(n) else ConnectivityManager.setProcessDefaultNetwork(n)
            Log.d("wifi: app on $n, $ok")
        } catch (e: RuntimeException) {
            Log.d("wifi: $e")
        }
    }

    override fun stayAwake() = stayAwake(true)

    /** Without this the phone lets its Wi-Fi sleep between packets, which delays the live view. */
    private fun stayAwake(on: Boolean) {
        try {
            if (on) {
                val a = awake ?: wm.createWifiLock(if (PANEL) LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF, Journal.TAG).apply { setReferenceCounted(false) }
                awake = a
                // the older cameras tell this way that they were turned
                val h = hearing ?: wm.createMulticastLock(Journal.TAG).apply { setReferenceCounted(false) }
                hearing = h
                h.acquire()
                a.acquire()
            } else {
                hearing?.let { if (it.isHeld) it.release() }
                awake?.let { if (it.isHeld) it.release() }
            }
        } catch (e: RuntimeException) {
            Log.d("wifi lock: $e")
        }
    }

    // -------------------------------------------------------------------------- stop

    override fun stop() {
        round++
        joining = null
        if (scanning) {
            scanning = false
            c.unregisterReceiver(results)
            c.unregisterReceiver(refused)
        }
        stayAwake(false)
        unwatch()
        if (bound != null) {
            bind(null)
        }
        if (!moved) {
            return
        }
        moved = false
        if (added >= 0) {
            wm.removeNetwork(added)
            added = -1
        }
        // joining a network turned the others off
        for (w in known()) {
            val ssid: String? = w.SSID
            if (ssid == null || !Network.isCamera(ssid.replace("\"", ""))) {
                wm.enableNetwork(w.networkId, false)
            }
        }
        wm.disconnect()
        wm.reconnect()
        Log.d("wifi: back to the networks of the phone")
    }

    private companion object {
        val PANEL = Build.VERSION.SDK_INT >= 29
        const val FIRST_MS = 1500
        const val SCAN_MS = 4000
        const val SEARCH_MS = 24000
        const val JOIN_MS = 25000

        /** The phone also lists the networks that are gone, for a while. */
        const val FRESH_MS = 12000

        /** How many times it may go back to its usual network instead of joining the camera. */
        const val TRIES = 3

        /** WIFI_MODE_FULL_LOW_LATENCY, since Android 10. */
        const val LOW_LATENCY = 4

        /** The addresses that the cameras give. */
        val OURS = Regex("192\\.168\\.10[2-7]\\..*")
    }
}
