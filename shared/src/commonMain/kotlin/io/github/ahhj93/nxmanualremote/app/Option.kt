package io.github.ahhj93.nxmanualremote.app

import io.github.ahhj93.nxmanualremote.screen.Viewfinder
import io.github.ahhj93.nxmanualremote.screen.Words.tr
import kotlin.random.Random

/** What the person chose once and for all, by the names under which the phone keeps it. */
object Option {
    const val REVIEW = Viewfinder.REVIEW
    const val GRID = Viewfinder.GRID
    const val PEAKING = Viewfinder.PEAKING
    const val VOLUME = "volume"
    const val PLACE = "place"
    const val STREAM = "stream"
    private const val ID = "id"

    /** Before the person chose. */
    fun first(option: String): Boolean = option != GRID && option != PLACE

    fun name(option: String): String = when (option) {
        REVIEW -> tr("Montrer la photo après la prise", "Show the photo after it is taken")
        GRID -> tr("Grille des tiers", "Rule of thirds grid")
        VOLUME -> tr("Touches de volume = déclencheur", "Volume keys = release button")
        PLACE -> tr("Position GPS dans les photos", "GPS position in the photos")
        else -> option
    }

    /** What there is to know before choosing it, or "". */
    fun about(option: String): String = if (option != PLACE) "" else
        tr("Celle du téléphone, pour les photos prises avec l'app. Elle est aussi donnée à l'appareil photo, et ne va nulle part ailleurs.",
            "That of the phone, for the photos taken with the app. It is given to the camera too, and goes nowhere else.")

    /**
     * The camera remembers the phones it was told to allow by an address. This one is made
     * up once, so the real one of the phone is never needed.
     */
    fun id(d: Device): String {
        d.text(ID)?.let { return it }
        val s = StringBuilder("02")
        repeat(5) {
            val n = Random.nextInt(256)
            s.append(':').append(HEX[n shr 4]).append(HEX[n and 15])
        }
        d.text(ID, s.toString())
        return s.toString()
    }

    private const val HEX = "0123456789abcdef"
}
