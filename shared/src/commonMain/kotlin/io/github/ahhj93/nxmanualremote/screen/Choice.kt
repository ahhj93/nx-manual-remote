package io.github.ahhj93.nxmanualremote.screen

import io.github.ahhj93.nxmanualremote.cam.Peaks
import io.github.ahhj93.nxmanualremote.cam.Setting
import io.github.ahhj93.nxmanualremote.cam.trimmed
import kotlin.math.abs
import kotlin.math.roundToInt

/** "fr" or another language, for all the texts of the screens. Chosen once, when the app starts. */
object Words {
    var french = false

    fun tr(french: String, english: String): String = if (this.french) french else english
}

/**
 * How a value sent by the camera is shown: a drawing or a short text in its tile, and
 * its name. A value that is not known here keeps the words of the camera.
 *
 * icon: one of Glyph, or NONE when text is shown instead. tag: beside the drawing, may be empty.
 * text: one or two lines.
 */
class Choice private constructor(val icon: Int, val tag: String, val text: String, val name: String) {
    companion object {
        fun icon(icon: Int, name: String): Choice = Choice(icon, "", "", name)

        private fun icon(icon: Int, tag: String, name: String): Choice = Choice(icon, tag, "", name)

        private fun text(text: String, name: String): Choice = Choice(Glyph.NONE, "", text, name)

        /** How much the focus peaking shows: 0 is off. */
        fun peaking(level: Int): Choice {
            val fr = Words.french
            return when (level) {
                0 -> icon(Glyph.PEAKING_OFF, if (fr) "Désactivé" else "Off")
                Peaks.LOW -> text(if (fr) "Faible" else "Low", if (fr) "Seulement le plus net" else "Only the sharpest")
                Peaks.NORMAL -> text("Normal", "Normal")
                else -> text(if (fr) "Fort" else "High", if (fr) "Aussi ce qui l'est un peu moins" else "Also a little less sharp")
            }
        }

        /** By how much the live view is enlarged: 1 is not at all. */
        fun magnifier(zoom: Float): Choice {
            val name = Words.tr("Loupe", "Magnify")
            return if (zoom == 1f) icon(Glyph.MAGNIFIER, name) else text(times(zoom), name)
        }

        fun times(zoom: Float): String {
            val tenths = (zoom * 10).roundToInt()
            return "×" + tenths / 10 + if (tenths % 10 == 0) "" else (if (Words.french) "," else ".") + tenths % 10
        }

        fun of(setting: Setting, raw: String): Choice {
            val fr = Words.french
            val v = raw.trimmed()
            // "Center-Weighted", "CENTERWEIGHTED" and "Fluorescent_NW" are written in several ways
            val k = v.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }
            val c = when (setting) {
                Setting.WB -> white(k, fr)
                Setting.METERING -> metering(k, fr)
                Setting.DRIVE -> drive(k, fr)
                Setting.FLASH -> flash(k, fr)
                Setting.AREA -> area(k, fr)
                Setting.TOUCH -> touch(k, fr)
                Setting.QUALITY -> quality(k, fr)
                Setting.SIZE -> size(v)
                Setting.MOVIE -> movie(v, k, fr)
                Setting.STREAM -> stream(k)
                Setting.STORAGE -> storage(k, fr)
                else -> null
            }
            if (c != null) {
                return c
            }
            val words = v.replace('_', ' ')
            return text(if (words.isEmpty()) "–" else words.replaceFirst(" ", "\n"), words)
        }

        private fun white(k: String, fr: Boolean): Choice? {
            if (k == "AUTO" || k == "AWB") {
                return text("AWB", if (fr) "Automatique" else "Auto")
            } else if (k == "DAYLIGHT") {
                return icon(Glyph.SUN, if (fr) "Lumière du jour" else "Daylight")
            } else if (k == "CLOUDY") {
                return icon(Glyph.CLOUD, if (fr) "Nuageux" else "Cloudy")
            } else if (k == "FLUORESCENTW") {
                return icon(Glyph.TUBE, "W", if (fr) "Fluorescent blanc" else "Fluorescent white")
            } else if (k == "FLUORESCENTN" || k == "FLUORESCENTNW") {
                return icon(Glyph.TUBE, "N", if (fr) "Fluorescent neutre" else "Fluorescent neutral")
            } else if (k == "FLUORESCENTD") {
                return icon(Glyph.TUBE, "D", if (fr) "Fluorescent jour" else "Fluorescent daylight")
            } else if (k == "TUNGSTEN") {
                return icon(Glyph.BULB, if (fr) "Tungstène" else "Tungsten")
            } else if (k == "FLASHWB") {
                return icon(Glyph.FLASH, "Flash")
            } else if (k == "CUSTOM") {
                return text(if (fr) "PERSO" else "CUSTOM", if (fr) "Personnalisée" else "Custom")
            } else if (k == "COLORTEMP" || k == "K") {
                return text("K", if (fr) "Température de couleur" else "Colour temperature")
            }
            return null
        }

        private fun metering(k: String, fr: Boolean): Choice? {
            if (k == "MULTI") {
                return icon(Glyph.METER_MULTI, if (fr) "Multizone" else "Multi")
            } else if (k == "CENTERWEIGHTED") {
                return icon(Glyph.METER_CENTER, if (fr) "Centrale pondérée" else "Center-weighted")
            } else if (k == "SPOT") {
                return icon(Glyph.METER_SPOT, "Spot")
            }
            return null
        }

        private fun drive(k: String, fr: Boolean): Choice? {
            if (k == "SINGLE") {
                return icon(Glyph.SINGLE, if (fr) "Vue par vue" else "Single")
            } else if (k == "CONTINUOUS") {
                return icon(Glyph.BURST, if (fr) "Rafale" else "Continuous")
            } else if (k == "TIMERDOUBLE") {
                return icon(Glyph.TIMER, "x2", if (fr) "Retardateur double" else "Double timer")
            } else if (k.startsWith("TIMER") && k.endsWith("SEC") && k.length > 8) {
                val s = k.substring(5, k.length - 3)
                return icon(Glyph.TIMER, s, (if (fr) "Retardateur " else "Timer ") + s + " s")
            }
            return null
        }

        private fun flash(k: String, fr: Boolean): Choice? {
            if (k == "OFF" || k.isEmpty()) {
                return icon(Glyph.FLASH_OFF, if (fr) "Désactivé" else "Off")
            } else if (k == "AUTO") {
                return icon(Glyph.FLASH, "A", if (fr) "Automatique" else "Auto")
            } else if (k == "FILLIN") {
                return icon(Glyph.FLASH, if (fr) "Forcé" else "Fill-in")
            } else if (k == "FILLINRED" || k == "FILLINREDEYE") {
                return icon(Glyph.FLASH, "R", if (fr) "Forcé, anti yeux rouges" else "Fill-in, red-eye reduction")
            } else if (k == "1STCURTAIN") {
                return icon(Glyph.FLASH, "1", if (fr) "Premier rideau" else "1st curtain")
            } else if (k == "2NDCURTAIN") {
                return icon(Glyph.FLASH, "2", if (fr) "Second rideau" else "2nd curtain")
            }
            return null
        }

        private fun area(k: String, fr: Boolean): Choice? {
            if (k == "SELECTIONAF") {
                return icon(Glyph.AF_POINT, if (fr) "Un collimateur" else "Selection AF")
            } else if (k == "MULTIAF") {
                return icon(Glyph.AF_WHOLE, if (fr) "Toute l'image" else "Multi AF")
            } else if (k.startsWith("FACE")) {
                return icon(Glyph.AF_FACE, if (fr) "Visages" else "Face detection AF")
            }
            return null
        }

        private fun touch(k: String, fr: Boolean): Choice? {
            if (k == "OFF") {
                return icon(Glyph.TOUCH_OFF, if (fr) "Désactivé" else "Off")
            } else if (k == "TOUCHAF") {
                return icon(Glyph.TOUCH, if (fr) "Mise au point au doigt" else "Touch AF")
            } else if (k == "AFPOINT") {
                return icon(Glyph.TOUCH_POINT, if (fr) "Placer le collimateur" else "AF point")
            } else if (k == "ONETOUCHSHOT") {
                return icon(Glyph.TOUCH_SHOT, if (fr) "Photo au doigt" else "One touch shot")
            }
            return null
        }

        private fun quality(k: String, fr: Boolean): Choice? {
            if (k == "SUPERFINE") {
                return text("JPG\nSF", if (fr) "JPEG super fine" else "JPEG super fine")
            } else if (k == "FINE") {
                return text("JPG\nF", "JPEG fine")
            } else if (k == "NORMAL") {
                return text("JPG\nN", if (fr) "JPEG normale" else "JPEG normal")
            } else if (k == "RAW") {
                return text("RAW", "RAW")
            } else if (k.startsWith("RAW")) {
                return text("RAW\n+J", "RAW + JPEG")
            }
            return null
        }

        /** "5472x3648" */
        private fun size(v: String): Choice? {
            val s = numbers(v) ?: return null
            val tenths = (s[0] / 1000f * s[1] / 100f).roundToInt()
            val mp = (if (tenths % 10 == 0) "${tenths / 10}" else "${tenths / 10}.${tenths % 10}") + "M"
            val ratio = ratio(s[0] / s[1].toFloat())
            return text(if (ratio.isEmpty()) mp else mp + "\n" + ratio, mp + (if (ratio.isEmpty()) "" else "  $ratio") + "  ${s[0]}×${s[1]}")
        }

        private fun ratio(r: Float): String {
            val names = arrayOf("3:2", "16:9", "1:1", "4:3")
            val values = floatArrayOf(1.5f, 16f / 9f, 1f, 4f / 3f)
            for (i in names.indices) {
                if (abs(r - values[i]) < 0.03f) {
                    return names[i]
                }
            }
            return ""
        }

        /** "1920x1080 (25p)" */
        private fun movie(v: String, k: String, fr: Boolean): Choice? {
            if (k == "FORSHARING") {
                return text("WEB", if (fr) "Pour le partage" else "For sharing")
            }
            val s = numbers(v) ?: return null
            val open = v.indexOf('(')
            val close = v.indexOf(')')
            val rate = if (open >= 0 && close > open) v.substring(open + 1, close) else ""
            return text("${s[1]}" + (if (rate.isEmpty()) "" else "\n" + rate), "${s[0]}×${s[1]}" + (if (rate.isEmpty()) "" else "  $rate"))
        }

        private fun stream(k: String): Choice? = when (k) {
            "HIGH", "VGA" -> text("LV\n640", "640×480")
            "LOW", "QVGA" -> text("LV\n320", "320×240")
            else -> null
        }

        private fun storage(k: String, fr: Boolean): Choice? = when (k) {
            "CAMERA" -> icon(Glyph.CARD, if (fr) "Appareil photo" else "Camera")
            "SMARTPHONECAMERA" -> icon(Glyph.PHONE_CARD, if (fr) "Téléphone et appareil photo" else "Phone and camera")
            else -> null
        }

        private fun numbers(v: String): IntArray? {
            val x = v.indexOf('x')
            val end = v.indexOf(' ')
            if (x < 0) {
                return null
            }
            val w = v.substring(0, x).toIntOrNull() ?: return null
            val h = v.substring(x + 1, if (end < x) v.length else end).toIntOrNull() ?: return null
            return if (w > 0 && h > 0) intArrayOf(w, h) else null
        }
    }
}
