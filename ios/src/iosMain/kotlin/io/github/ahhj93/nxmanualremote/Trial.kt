package io.github.ahhj93.nxmanualremote

import io.github.ahhj93.nxmanualremote.screen.Viewfinder
import platform.Foundation.NSFileManager
import platform.UIKit.UIApplication
import platform.UIKit.UIInterfaceOrientationMaskLandscapeRight
import platform.UIKit.UIInterfaceOrientationMaskPortrait
import platform.UIKit.UIWindowScene
import platform.UIKit.UIWindowSceneGeometryPreferencesIOS

/**
 * What ios/simulator.sh wants done, as nobody touches the screen there:
 * NXMR_TRY="connect;wait 5000;tap ISO;shot iso;focus 30 60;tap shutter". Nothing without it.
 * After "shot" it waits until the screenshot is there: see NXMR_DONE.
 */
internal object Trial {
    fun start() {
        val steps = Phone.given("NXMR_TRY") ?: return
        println("try: letters ${Paper.check()}")
        next(steps.split(";").map { it.trim() }.filter { it.isNotEmpty() })
    }

    private fun next(steps: List<String>) {
        if (steps.isEmpty()) {
            return
        }
        val words = steps[0].split(" ", limit = 3)
        val finder = Front.screen?.finder
        var wait = 0
        when (words[0]) {
            "connect" -> Front.link.connect()
            "wait" -> wait = words[1].toInt()
            // a setting, an option or a button of the viewfinder; or a place in the image, in percent
            "tap" -> finder?.let { f ->
                val at = f.spot(words[1])?.let { floatArrayOf(it.centerX, it.centerY) }
                if (at == null) {
                    println("try: no ${words[1]}")
                } else {
                    f.touch(Viewfinder.Touch.DOWN, at)
                    Phone.later(80) { f.touch(Viewfinder.Touch.UP, at) }
                    wait = 160
                }
            }
            "focus" -> finder?.let { f ->
                val a = Front.screen!!.photo!!
                val at = floatArrayOf(a.left + a.width * words[1].toInt() / 100, a.top + a.height * words[2].toInt() / 100)
                f.touch(Viewfinder.Touch.DOWN, at)
                f.touch(Viewfinder.Touch.UP, at)
            }
            "peaking" -> Front.screen?.focus(words[1].toInt())
            // on the page of the card: the first photos, those that are not here yet, then what its button does
            "pick" -> Front.card?.card?.let { c -> c.items.take(words[1].toInt()).forEach { c.touch(it) } }
            "new" -> Front.card?.card?.pick(false)
            "press" -> Front.card?.card?.press()
            "words" -> println("try: " + (Front.card?.card?.let { "${it.body()} | ${it.status()} | ${it.button()}" } ?: "no card") +
                " | on the phone: ${Store.items.map { it.name + if (it.file) " in Files" else "" }}")
            "finder" -> Front.card?.finder()
            "look" -> Store.items.filter { !it.movie }.getOrNull(words[1].toInt())?.let { Viewer.open(it) }
            "options" -> Options.open = true
            "option" -> Options.turn(words[1], words[2] == "on")
            "shut" -> {
                Viewer.close()
                Options.open = false
            }
            "turn" -> (UIApplication.sharedApplication.connectedScenes.firstOrNull() as? UIWindowScene)?.requestGeometryUpdateWithPreferences(
                UIWindowSceneGeometryPreferencesIOS(if (words[1] == "landscape") UIInterfaceOrientationMaskLandscapeRight else UIInterfaceOrientationMaskPortrait), null)
            "quit" -> Front.link.quit()
        }
        println("try: ${steps[0]}${if (finder == null) " (no viewfinder)" else ""}")
        if (words[0] == "shot") {
            shot(words[1], 0) { next(steps.drop(1)) }
        } else {
            Phone.later(maxOf(wait, 50)) { next(steps.drop(1)) }
        }
    }

    private fun shot(name: String, turn: Int, then: () -> Unit) {
        if (turn > 400 || NSFileManager.defaultManager.fileExistsAtPath("${Phone.given("NXMR_DONE")}/$name")) {
            then()
        } else {
            Phone.later(200) { shot(name, turn + 1, then) }
        }
    }
}
