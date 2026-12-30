package io.github.ahhj93.nxmanualremote.screen

import io.github.ahhj93.nxmanualremote.cam.Setting
import io.github.ahhj93.nxmanualremote.cam.cut
import io.github.ahhj93.nxmanualremote.cam.trimmed
import io.github.ahhj93.nxmanualremote.screen.Words.tr

/** How the viewfinder writes the values of the camera. */
internal object Labels {
    fun of(id: Setting, v: String): String {
        val s = v.trimmed()
        return when {
            id == Setting.APERTURE -> aperture(s)
            s.isEmpty() -> if (id == Setting.MODE) "–" else "––"
            id == Setting.MODE -> s.uppercase()
            id == Setting.ISO -> s.uppercase().replace("ISO", "").trimmed()
            id == Setting.SHUTTER -> if (s.all { it in '0'..'9' || it == '.' }) s + "\"" else s
            else -> s
        }
    }

    /** For a person who does not see where it is. */
    fun name(id: Setting): String = when (id) {
        Setting.SHUTTER -> tr("Vitesse", "Shutter speed")
        Setting.APERTURE -> tr("Ouverture", "Aperture")
        Setting.EV -> tr("Exposition", "Exposure")
        Setting.MODE -> "Mode"
        else -> id.name
    }

    fun aperture(v: String): String {
        var s = v.trimmed()
        if (s.isEmpty()) {
            return "F––"
        }
        if (s[0] == 'f' || s[0] == 'F') {
            s = s.substring(1).trimmed()
            if (s.startsWith("/")) {
                s = s.substring(1).trimmed()
            }
        }
        return "F$s"
    }

    /** "+0.3", "-1", "+1 1/3", "2/3EV"... NaN when it is not a number. */
    fun ev(v: String): Float {
        var s = v.uppercase().replace("EV", "").replace('(', ' ').replace(')', ' ').replace(',', '.').replace('−', '-').trimmed()
        if (s.isEmpty()) {
            return Float.NaN
        }
        val sign = if (s[0] == '-') -1f else 1f
        if (s[0] == '-' || s[0] == '+' || s[0] == '±') {
            s = s.substring(1).trimmed()
        }
        val parts = s.cut(' ', '\t').filter { it.isNotEmpty() }
        var sum = 0f
        for (part in parts) {
            val slash = part.indexOf('/')
            sum += if (slash > 0) {
                (part.substring(0, slash).toFloatOrNull() ?: return Float.NaN) / (part.substring(slash + 1).toFloatOrNull() ?: return Float.NaN)
            } else {
                part.toFloatOrNull() ?: return Float.NaN
            }
        }
        return if (parts.isEmpty() || sum.isInfinite()) Float.NaN else sign * sum
    }

    /** "1:05" */
    fun time(seconds: Int): String = "${seconds / 60}:" + (seconds % 60).toString().padStart(2, '0')
}
