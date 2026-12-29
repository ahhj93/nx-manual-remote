package io.github.ahhj93.nxmanualremote.app

/**
 * The Wi-Fi of the phone: how the app gets to the network of the camera, which is not the
 * same on every phone. Main thread only.
 */
interface Network {
    interface Listener {
        fun found(spots: List<Spot>)

        /** It was not there any more, and is looked for again. */
        fun searching()

        /** Something to tell the person while the search goes on. */
        fun hint(words: String)

        /** The camera answers there. phone: our address on its network. */
        fun joined(camera: String, phone: String)

        fun lost()

        /** words: for the person. */
        fun problem(what: Problem, words: String)
    }

    enum class Problem { OFF, NO_PERMISSION, LOCATION_OFF, NOTHING, PASSWORD, NOT_JOINED }

    /** The network of a camera. */
    class Spot(val ssid: String, val secured: Boolean) {
        /** "AP_SSC_NX3000_0-AB:CD:EF" is an NX3000. */
        fun name(): String {
            val s = ssid.removePrefix(PREFIX)
            var cut = s.indexOf('_')
            cut = if (cut < 0) s.indexOf('-') else cut
            return if (cut > 0) s.substring(0, cut) else s
        }
    }

    /** What the person has to do to connect the camera. */
    fun howTo(): String

    /** And to connect it again after it closed the link, or "" when the phone does that by itself. */
    fun rejoin(): String

    /** The name of the button that leads to the Wi-Fi settings of the phone. */
    fun byHand(): String

    /** Whether each attempt shows something of the phone over the app. */
    fun asks(): Boolean

    /** Goes to the camera when the phone already is on its network, otherwise looks for it. */
    fun start()

    /** Lets go of the network of the camera, and gives the phone its own back. */
    fun stop()

    /** password: null for an open network. */
    fun join(spot: Spot, password: String?)

    /** Shows again what the phone has to choose a network, for a camera with this password. */
    fun ask(password: String)

    /** Greets the camera again when the phone still is on its network. */
    fun again(): Boolean

    /** The camera closed its network, which the phone may only notice later. False when it has to notice that by itself. */
    fun leave(): Boolean

    /** How well the phone hears the camera, for the journal. */
    fun signal()

    /** While there is a camera. */
    fun stayAwake()

    companion object {
        const val PREFIX = "AP_SSC_"
        private val OTHERS = Regex("(NX|WB|ST|DV|EX|MV)\\d{1,4}[A-Z]?[_-].*")

        /** The first cameras do not write AP_SSC_ before their name. */
        fun isCamera(ssid: String): Boolean = ssid.startsWith(PREFIX) || OTHERS.matches(ssid)
    }
}
