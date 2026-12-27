package io.github.ahhj93.nxmanualremote

import io.github.ahhj93.nxmanualremote.Phone.tr
import io.github.ahhj93.nxmanualremote.cam.Setting
import kotlin.math.abs
import kotlin.math.roundToInt

/** How a value sent by the camera is shown: short in its tile, and its name. One that is not known here keeps the words of the camera. */
internal class Shown(val text: String, val name: String)

internal fun shown(setting: Setting, raw: String): Shown {
    val v = raw.trim { it <= ' ' }
    // "Center-Weighted", "CENTERWEIGHTED" and "Fluorescent_NW" are written in several ways
    val k = v.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }
    val known = when (setting) {
        Setting.MODE -> Shown(v.uppercase().ifEmpty { "–" }, v)
        Setting.SHUTTER -> (if (v.isEmpty()) "––" else if (v.all { it.isDigit() || it == '.' }) "$v\"" else v).let { Shown(it, it) }
        Setting.APERTURE -> ("F" + v.trimStart('f', 'F', '/', ' ').ifEmpty { "––" }).let { Shown(it, it) }
        Setting.ISO -> v.uppercase().replace("ISO", "").trim().ifEmpty { "––" }.let { Shown(it, it) }
        Setting.EV -> v.ifEmpty { "––" }.let { Shown(it, it) }
        Setting.WB -> when (k) {
            "AUTO", "AWB" -> Shown("AWB", tr("Automatique", "Auto"))
            "DAYLIGHT" -> Shown(tr("Jour", "Day"), tr("Lumière du jour", "Daylight"))
            "CLOUDY" -> Shown(tr("Nuages", "Cloudy"), tr("Nuageux", "Cloudy"))
            "FLUORESCENTW" -> Shown("Fluo W", tr("Fluorescent blanc", "Fluorescent white"))
            "FLUORESCENTN", "FLUORESCENTNW" -> Shown("Fluo N", tr("Fluorescent neutre", "Fluorescent neutral"))
            "FLUORESCENTD" -> Shown("Fluo D", tr("Fluorescent jour", "Fluorescent daylight"))
            "TUNGSTEN" -> Shown("Tung.", tr("Tungstène", "Tungsten"))
            "FLASHWB" -> Shown("Flash", "Flash")
            "CUSTOM" -> Shown(tr("Perso", "Custom"), tr("Personnalisée", "Custom"))
            "COLORTEMP", "K" -> Shown("K", tr("Température de couleur", "Colour temperature"))
            else -> null
        }
        Setting.METERING -> when (k) {
            "MULTI" -> Shown("Multi", tr("Multizone", "Multi"))
            "CENTERWEIGHTED" -> Shown(tr("Centre", "Center"), tr("Centrale pondérée", "Center-weighted"))
            "SPOT" -> Shown("Spot", "Spot")
            else -> null
        }
        Setting.DRIVE -> when {
            k == "SINGLE" -> Shown(tr("1 vue", "Single"), tr("Vue par vue", "Single"))
            k == "CONTINUOUS" -> Shown(tr("Rafale", "Burst"), tr("Rafale", "Continuous"))
            k == "TIMERDOUBLE" -> Shown("×2", tr("Retardateur double", "Double timer"))
            k.startsWith("TIMER") && k.endsWith("SEC") && k.length > 8 -> k.substring(5, k.length - 3).let { Shown("$it s", tr("Retardateur", "Timer") + " $it s") }
            else -> null
        }
        Setting.FLASH -> when (k) {
            "OFF", "" -> Shown("Off", tr("Désactivé", "Off"))
            "AUTO" -> Shown("Auto", tr("Automatique", "Auto"))
            "FILLIN" -> Shown(tr("Forcé", "Fill-in"), tr("Forcé", "Fill-in"))
            "FILLINRED", "FILLINREDEYE" -> Shown(tr("Forcé R", "Fill-in R"), tr("Forcé, anti yeux rouges", "Fill-in, red-eye reduction"))
            "1STCURTAIN" -> Shown("1", tr("Premier rideau", "1st curtain"))
            "2NDCURTAIN" -> Shown("2", tr("Second rideau", "2nd curtain"))
            else -> null
        }
        Setting.AREA -> when {
            k == "SELECTIONAF" -> Shown(tr("Point", "Point"), tr("Un collimateur", "Selection AF"))
            k == "MULTIAF" -> Shown("Multi", tr("Toute l'image", "Multi AF"))
            k.startsWith("FACE") -> Shown(tr("Visages", "Faces"), tr("Visages", "Face detection AF"))
            else -> null
        }
        Setting.TOUCH -> when (k) {
            "OFF" -> Shown("Off", tr("Désactivé", "Off"))
            "TOUCHAF" -> Shown("AF", tr("Mise au point au doigt", "Touch AF"))
            "AFPOINT" -> Shown("Point", tr("Placer le collimateur", "AF point"))
            "ONETOUCHSHOT" -> Shown("Photo", tr("Photo au doigt", "One touch shot"))
            else -> null
        }
        Setting.QUALITY -> when {
            k == "SUPERFINE" -> Shown("JPG SF", "JPEG super fine")
            k == "FINE" -> Shown("JPG F", "JPEG fine")
            k == "NORMAL" -> Shown("JPG N", tr("JPEG normale", "JPEG normal"))
            k == "RAW" -> Shown("RAW", "RAW")
            k.startsWith("RAW") -> Shown("RAW+J", "RAW + JPEG")
            else -> null
        }
        Setting.SIZE -> numbers(v)?.let { (w, h) ->
            val tenths = (w / 1000.0 * h / 100.0).roundToInt()
            val m = (if (tenths % 10 == 0) "${tenths / 10}" else "${tenths / 10}.${tenths % 10}") + "M"
            val ratio = listOf("3:2" to 1.5, "16:9" to 16 / 9.0, "1:1" to 1.0, "4:3" to 4 / 3.0).firstOrNull { abs(w.toDouble() / h - it.second) < 0.03 }?.first ?: ""
            Shown("$m\n$ratio".trim(), "$m  $ratio  $w×$h")
        }
        Setting.MOVIE -> if (k == "FORSHARING") Shown("WEB", tr("Pour le partage", "For sharing")) else numbers(v)?.let { (w, h) ->
            val rate = v.substringAfter('(', "").substringBefore(')')
            Shown("$h\n$rate".trim(), "$w×$h  $rate".trim())
        }
        Setting.STREAM -> when (k) {
            "HIGH", "VGA" -> Shown("LV\n640", "640×480")
            "LOW", "QVGA" -> Shown("LV\n320", "320×240")
            else -> null
        }
        Setting.STORAGE -> when {
            k == "CAMERA" -> Shown(tr("Appareil", "Camera"), tr("Appareil photo seulement", "Camera only"))
            k.contains("SMARTPHONE") || k.contains("PHONE") -> Shown(tr("App. +\ntél.", "Cam +\nphone"), tr("Appareil photo et téléphone", "Camera and phone"))
            else -> null
        }
    }
    val words = v.replace('_', ' ').ifEmpty { "–" }
    return known ?: Shown(words, words)
}

/** "5472x3648" */
private fun numbers(v: String): Pair<Int, Int>? {
    val x = v.indexOf('x', ignoreCase = true)
    val w = if (x < 0) null else v.substring(0, x).trim().toIntOrNull()
    val h = if (x < 0) null else v.substring(x + 1).takeWhile { it.isDigit() }.toIntOrNull()
    return if (w == null || h == null || h == 0) null else Pair(w, h)
}

internal fun label(s: Setting): String = when (s) {
    Setting.AREA -> tr("Zone AF", "AF area")
    Setting.TOUCH -> tr("AF tactile", "Touch AF")
    Setting.DRIVE -> tr("Acquisition", "Drive")
    Setting.METERING -> tr("Mesure", "Metering")
    Setting.QUALITY -> tr("Qualité", "Quality")
    Setting.SIZE -> tr("Taille", "Size")
    Setting.WB -> tr("Bal. blancs", "White bal.")
    Setting.FLASH -> "Flash"
    Setting.MOVIE -> tr("Vidéo", "Movie")
    Setting.STREAM -> tr("Flux", "Stream")
    Setting.STORAGE -> tr("Stockage", "Storage")
    Setting.MODE -> "Mode"
    Setting.SHUTTER -> tr("Vitesse", "Shutter")
    Setting.APERTURE -> tr("Ouverture", "Aperture")
    Setting.EV -> tr("Correction", "Exposure")
    Setting.ISO -> "ISO"
}
