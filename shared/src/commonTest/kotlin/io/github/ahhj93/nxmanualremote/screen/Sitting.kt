package io.github.ahhj93.nxmanualremote.screen

import io.github.ahhj93.nxmanualremote.cam.Camera
import io.github.ahhj93.nxmanualremote.cam.Setting
import kotlin.math.abs
import kotlin.math.min

/**
 * What the viewfinder shows and what a finger does there, with app/test/fake_camera.py and a
 * screen that only exists here. Run on a Mac by ViewfinderTest, and elsewhere by
 * app/test/test.sh. Nobody looks at the drawings themselves: only words and places are checked.
 */
internal class Sitting(host: String, address: String, private val check: (String, Boolean) -> Unit) {
    private val s = FakeScreen(host, address)
    private val cam = s.cam
    private val finder = s.finder

    /** With a camera that has every setting. */
    fun session() {
        s.size(1080, 2160, 3f)
        s.settle()
        places()
        dial()
        strip()
        closing()
        magnifier()
        focus()
        turned()
        messages()
        photos()
        raw()
        buttons()
        s.close()
    }

    /** With any camera. */
    fun places() {
        for (french in listOf(false, true)) {
            Words.french = french
            for (turn in listOf("D", "L")) {
                cam.state().put("RVF_ROTATION_STATUS", turn)
                for (size in SIZES) {
                    s.size(size[0], size[1], size[2] / 100f)
                    s.settle()
                    place("${size[0]}x${size[1]}" + (if (turn == "D") "" else ", turned") + if (french) ", in French" else "")
                }
            }
        }
        Words.french = false
        cam.state().put("RVF_ROTATION_STATUS", "D")
        s.size(1080, 2160, 3f)
        s.settle()
    }

    private fun place(what: String) {
        val faults = FakeScreen.faults(s.draw(), s.width, s.height)
        check("$what: everything can be read $faults", faults.isEmpty())
        val spots = FakeScreen.SPOTS.mapNotNull { name -> finder.spot(name)?.let { Pair(name, it) } }
        val wrong = ArrayList<String>()
        for ((i, a) in spots.withIndex()) {
            val (name, r) = a
            if (r.left < 0 || r.top < 0 || r.right > s.width || r.bottom > s.height) {
                wrong.add("$name is not on the screen")
            }
            if (min(r.width, r.height) < SMALLEST * s.density) {
                wrong.add("$name is ${r.width / s.density} x ${r.height / s.density} dp")
            }
            for ((other, o) in spots.subList(i + 1, spots.size)) {
                if (r.left < o.right && o.left < r.right && r.top < o.bottom && o.top < r.bottom) {
                    wrong.add("$name and $other")
                }
            }
        }
        check("$what: ${spots.size} places to touch, large enough and apart from each other $wrong", spots.size > 8 && wrong.isEmpty())
    }

    private fun dial() {
        check("the ISO is ${cam.value(Setting.ISO)}", cam.value(Setting.ISO) == "400" && !s.reads("1600"))
        s.tap("ISO")
        val at = finder.spot("ISO")!!
        val y = at.centerY - 0.06f * s.height
        s.tap(s.width / 2f + 0.16f * s.width, y) // beside the middle: the next value
        s.wait(1000)
        s.settle()
        check("a touch beside the middle of the dial chooses the next one: ${cam.value(Setting.ISO)}", cam.value(Setting.ISO) == "800")
        // a finger that moves turns it by as much
        s.touch(s.width / 2f, y)
        for (i in 1..20) {
            s.wait(30)
            s.move(s.width / 2f + i * 0.016f * s.width, y)
        }
        s.wait(300)
        s.letGo(s.width / 2f + 0.32f * s.width, y)
        s.wait(1000)
        s.settle()
        check("and a finger that moves turns it: ${cam.value(Setting.ISO)}", cam.value(Setting.ISO) == "200")
        s.wait(7000)
        s.settle()
        s.tap(s.width / 2f + 0.16f * s.width, y)
        s.wait(1000)
        s.settle()
        check("it closes by itself: ${cam.value(Setting.ISO)}", cam.value(Setting.ISO) == "200")
    }

    private fun strip() {
        check("no strip", !s.reads("RAW + JPEG"))
        s.tap("QUALITY")
        check("the strip of the quality", s.reads("RAW + JPEG"))
        val faults = FakeScreen.faults(FakePen().also { p -> s.draw().texts.filter { it.at.top > s.height * 0.89f }.forEach { p.texts.add(it) } }, s.width, s.height)
        check("which can be read $faults", faults.isEmpty())
        check("a choice", s.tapWords("N"))
        check("is what the camera has: ${cam.value(Setting.QUALITY)}", cam.value(Setting.QUALITY) == "Normal" && !s.reads("JPEG normal"))
        s.tap("QUALITY")
        s.tap("QUALITY")
        check("a second touch closes it", !s.reads("JPEG normal"))
        s.tap(Viewfinder.PEAKING)
        check("the peaking has one too", s.reads("Off"))
        finder.back()
    }

    private fun closing() {
        check("nothing to close", !finder.back())
        s.tap("WB")
        check("the back key closes a strip", finder.back() && !finder.back())
        s.tap("SHUTTER")
        check("and a dial", finder.back() && !finder.back())
        s.tap("magnifier")
        check("and the magnifier", s.zoom == 2f && finder.back() && s.zoom == 1f && !finder.back())
    }

    private fun magnifier() {
        val image = finder.spot("image")!!
        s.tap("magnifier")
        check("twice, and says how: ${s.zoom}", s.zoom == 2f && s.reads("Drag the image"))
        s.wait(4000)
        s.tap("magnifier")
        check("four times: ${s.zoom}", s.zoom == 4f)
        s.touch(image.centerX, image.centerY)
        s.move(image.centerX + 100, image.centerY)
        s.move(image.centerX + 200, image.centerY)
        s.letGo(image.centerX + 200, image.centerY)
        s.settle()
        check("it can be moved, which focuses nothing", s.zoom == 4f && cam.focus() == Camera.Focus.NONE && !s.reads("Drag the image"))
        s.tap("magnifier")
        check("and once again: ${s.zoom}", s.zoom == 1f)
    }

    private fun focus() {
        cam.set(Setting.AREA, "Selection AF")
        s.settle()
        val p = s.photo
        s.tap(p.left + p.width * 0.25f, p.top + p.height * 0.75f)
        check("a touch focuses there: ${cam.focusX()}, ${cam.focusY()}", abs(cam.focusX() - 25) < 2 && abs(cam.focusY() - 75) < 2 && cam.focus() == Camera.Focus.GOOD)
        s.poor = true
        s.tap(p.left + p.width * 0.6f, p.top + p.height * 0.4f)
        check("where there is nothing to see it only warns", s.reads("Touch again to try anyway") && cam.focusX() in 59..60)
        s.tap(p.left + p.width * 0.62f, p.top + p.height * 0.42f)
        check("the first time", !s.reads("Touch again to try anyway") && cam.focusX() in 61..62)
        s.poor = false
        s.wait(5000)
    }

    /** With the camera on its side, the image is turned back. */
    private fun turned() {
        cam.state().put("RVF_ROTATION_STATUS", "R")
        s.settle()
        val p = s.photo
        check("the photo stands upright: ${p.width} x ${p.height}", s.degrees == 90 && p.height > p.width)
        s.tap(p.left + p.width * 0.2f, p.top + p.height * 0.1f)
        check("and is still touched where it is seen: ${cam.focusX()}, ${cam.focusY()}", abs(cam.focusX() - 10) < 2 && abs(cam.focusY() - 80) < 2)
        cam.state().put("RVF_ROTATION_STATUS", "D")
        s.settle()
        check("back", s.degrees == 0 && s.photo.width > s.photo.height)
    }

    private fun messages() {
        finder.say("Hello")
        check("a message", s.reads("Hello"))
        s.wait(3100)
        check("leaves by itself", !s.reads("Hello"))
        s.live = false
        s.settle()
        check("no image, but not for long", !s.reads("image"))
        s.wait(2600)
        check("then it says so", s.reads("Waiting for the image"))
        s.wait(13000)
        check("and what to do", s.reads("No image: start the Wi-Fi"))
        s.live = true
        s.settle()
        check("until there is one", !s.reads("image"))
        s.where = Viewfinder.Fix.SEARCHING
        val grey = s.draw().texts.first { it.words == "GPS" }.color
        s.where = Viewfinder.Fix.KNOWN
        check("GPS, grey until the phone knows where it is", grey != s.draw().texts.first { it.words == "GPS" }.color)
        s.where = Viewfinder.Fix.OFF
    }

    private fun photos() {
        finder.photo(Viewfinder.Review(FakePicture(1080, 720), "SAM_0001.JPG", "1/125", "2.8", "200", saved = true))
        check("a photo and its settings", s.reads("1/125   F2.8   ISO 200   saved"))
        s.wait(3100)
        check("leaves by itself", !s.reads("ISO 200"))
        finder.photo(Viewfinder.Review(FakePicture(1080, 720), "SAM_0002.JPG", "1/125", "2.8", "200"))
        s.touch(s.width / 2f, s.height / 3f)
        s.wait(600)
        s.letGo(s.width / 2f, s.height / 3f)
        s.wait(20000)
        check("unless a finger was held on it", s.reads("Tap to close"))
        s.tap(s.width / 2f, s.height / 3f)
        check("then a touch closes it", !s.reads("ISO 200"))
        finder.coming(Viewfinder.Review(FakePicture(160, 120), "SAM_0003.JPG", "1/60", "4", "400"))
        s.wait(20000)
        check("one that is on its way stays", s.reads("coming… 0 %"))
        finder.back()
        finder.photo(Viewfinder.Review(FakePicture(1080, 720), "SAM_0003.JPG", "1/60", "4", "400"))
        check("but does not come back once it was closed", !s.reads("ISO 400"))
        s.options[Viewfinder.REVIEW] = false
        s.tap("shutter")
        check("without the review only its small image is there: ${s.draw().pictures}", s.draw().pictures == 1)
        s.tap(Viewfinder.REVIEW)
        check("a tile turns it on again", s.options[Viewfinder.REVIEW] == true && s.reads("Photo review: on"))
        s.wait(5000)
    }

    /** A camera keeps these files for itself. */
    private fun raw() {
        cam.set(Setting.QUALITY, "RAW")
        s.settle()
        s.tap("shutter")
        check("no RAW on the phone", s.reads("The camera does not send RAW files"))
        check("a button", s.tapWords("Switch to RAW + JPEG"))
        check("that adds a JPEG: ${cam.value(Setting.QUALITY)}", cam.value(Setting.QUALITY) == "RAW+JPEG" && !s.reads("The camera does not send"))
    }

    private fun buttons() {
        s.asked.clear()
        s.tap("thumb")
        s.tap("card")
        s.tap("end")
        check("the buttons: ${s.asked}", s.asked.toString() == "[photos, card, end]")
        val card = finder.spot("card")!!
        s.touch(card.centerX, card.centerY)
        s.letGo(s.width / 2f, s.height / 2f)
        check("a finger that leaves one does nothing", s.asked.size == 3)
        s.size(2160, 1080, 3f)
        s.settle()
        s.tap("info")
        check("on its side the settings can be hidden", finder.spot("WB") == null && finder.spot("ISO") != null)
        s.tap("info")
        check("and the exposure", finder.spot("ISO") == null && finder.spot("shutter") != null)
        s.tap("info")
        check("and come back", finder.spot("WB") != null && finder.spot("ISO") != null)
    }

    private companion object {
        /** Of a place to touch, in dp. */
        const val SMALLEST = 24

        /** Width, height, and hundredths of a pixel in a dp. */
        val SIZES = listOf(intArrayOf(1080, 2160, 300), intArrayOf(2160, 1080, 300), intArrayOf(720, 1280, 200), intArrayOf(1280, 720, 200),
            intArrayOf(1179, 2300, 300), intArrayOf(2350, 1100, 300), intArrayOf(800, 1280, 133), intArrayOf(1280, 800, 133), intArrayOf(480, 800, 150), intArrayOf(800, 480, 150))
    }
}

/** How the values of the camera are written. */
internal fun labels(check: (String, Boolean) -> Unit) {
    val written = listOf(
        Triple(Setting.SHUTTER, "1/60", "1/60"), Triple(Setting.SHUTTER, "0.5", "0.5\""), Triple(Setting.SHUTTER, "Bulb", "Bulb"),
        Triple(Setting.APERTURE, "4.0", "F4.0"), Triple(Setting.APERTURE, "f/2.8", "F2.8"), Triple(Setting.APERTURE, "", "F––"),
        Triple(Setting.ISO, "ISO 400", "400"), Triple(Setting.ISO, "Auto", "AUTO"), Triple(Setting.MODE, "m", "M"), Triple(Setting.MODE, "", "–"), Triple(Setting.EV, " ", "––"),
    )
    for ((setting, value, label) in written) {
        check("$setting \"$value\": ${Labels.of(setting, value)}", Labels.of(setting, value) == label)
    }
    val levels = listOf(Pair("+0.3", 0.3f), Pair("-1", -1f), Pair("−2.0", -2f), Pair("+1 1/3", 1.3333f), Pair("2/3EV", 0.6667f), Pair("-(1,5)", -1.5f), Pair("0.0", 0f))
    for ((value, level) in levels) {
        check("\"$value\": ${Labels.ev(value)}", abs(Labels.ev(value) - level) < 0.001f)
    }
    for (value in listOf("", "Auto", "1/0", "+")) {
        check("\"$value\" is not a number: ${Labels.ev(value)}", Labels.ev(value).isNaN())
    }
    check("a time: ${Labels.time(65)}, ${Labels.time(3600)}", Labels.time(65) == "1:05" && Labels.time(3600) == "60:00")
}
