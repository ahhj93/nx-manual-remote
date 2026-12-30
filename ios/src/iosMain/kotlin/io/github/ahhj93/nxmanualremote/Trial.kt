package io.github.ahhj93.nxmanualremote

import io.github.ahhj93.nxmanualremote.app.Option
import io.github.ahhj93.nxmanualremote.page.Spot
import io.github.ahhj93.nxmanualremote.screen.Viewfinder.Touch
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
    private val front get() = Home.front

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
        val scene = front.scene()
        val card = Home.link.transfer?.card
        var wait = 0
        when (words[0]) {
            "connect" -> Home.link.connect()
            "wait" -> wait = words[1].toInt()
            // a setting, an option or a button of the viewfinder; or a place in the image, in percent
            "tap" -> if (scene != null) {
                val at = scene.finder.spot(words[1])
                if (at == null) {
                    println("try: no ${words[1]}")
                } else {
                    tap(at.centerX + scene.edges.left, at.centerY + scene.edges.top)
                    wait = 160
                }
            }
            "focus" -> LiveView.photo?.let {
                tap(it.left + it.width * words[1].toInt() / 100, it.top + it.height * words[2].toInt() / 100)
            }
            "peaking" -> scene?.peaking(words[1].toInt())
            // on the page of the card: the first photos, those that are not here yet, then what its button does
            "pick" -> card?.let { c -> c.items.take(words[1].toInt()).forEach { c.touch(it) } }
            "new" -> card?.pick(false)
            "press" -> card?.press()
            "words" -> println("try: " + (card?.let { "${it.body()} | ${it.status()} | ${it.button()}" } ?: "no card") +
                " | on the phone: ${Store.items.map { it.name + if (it.file) " in Files" else "" }}")
            "finder" -> Home.link.transfer?.finder()
            "look" -> Store.items.filter { !it.movie }.getOrNull(words[1].toInt())?.let { front.open(it) }
            "options" -> touch(find("Options"))
            "option" -> find(Option.name(words[1])).let { if (it != null && it.on != (words[2] == "on")) touch(it) }
            "shut" -> front.back()
            // from the bottom to the top, as a finger does
            "scroll" -> {
                val h = find("Options")?.at?.centerX ?: 300f // about the width of the screen
                scroll(h / 2, h * 1.6f, h * 0.6f, 0)
                wait = 300
            }
            "say" -> println("try: " + front.spots().joinToString(" | ") { it.words + if (it.on == null) "" else " (${it.on})" })
            "turn" -> (UIApplication.sharedApplication.connectedScenes.firstOrNull() as? UIWindowScene)?.requestGeometryUpdateWithPreferences(
                UIWindowSceneGeometryPreferencesIOS(if (words[1] == "landscape") UIInterfaceOrientationMaskLandscapeRight else UIInterfaceOrientationMaskPortrait), null)
            "quit" -> Home.link.quit()
        }
        println("try: ${steps[0]}${if (scene == null) " (no viewfinder)" else ""}")
        if (words[0] == "shot") {
            shot(words[1], 0) { next(steps.drop(1)) }
        } else {
            Phone.later(maxOf(wait, 50)) { next(steps.drop(1)) }
        }
    }

    /** What says this, or begins with it. */
    private fun find(words: String): Spot? = front.spots().firstOrNull { it.act != null && it.words.startsWith(words) }

    private fun touch(s: Spot?) = if (s == null) println("try: it is not there") else tap(s.at.centerX, s.at.centerY)

    private fun tap(x: Float, y: Float) {
        val at = floatArrayOf(x, y)
        front.touch(Touch.DOWN, at)
        front.touch(Touch.UP, at)
    }

    private fun scroll(x: Float, from: Float, to: Float, step: Int) {
        val at = floatArrayOf(x, from + (to - from) * step / STEPS)
        front.touch(if (step == 0) Touch.DOWN else if (step == STEPS) Touch.UP else Touch.MOVE, at)
        if (step < STEPS) {
            Phone.later(15) { scroll(x, from, to, step + 1) }
        }
    }

    private fun shot(name: String, turn: Int, then: () -> Unit) {
        if (turn > 400 || NSFileManager.defaultManager.fileExistsAtPath("${Phone.given("NXMR_DONE")}/$name")) {
            then()
        } else {
            Phone.later(200) { shot(name, turn + 1, then) }
        }
    }

    private const val STEPS = 10
}
