package io.github.ahhj93.nxmanualremote

import io.github.ahhj93.nxmanualremote.screen.Viewfinder
import platform.UIKit.UIApplication
import platform.UIKit.UIInterfaceOrientationMaskLandscapeRight
import platform.UIKit.UIInterfaceOrientationMaskPortrait
import platform.UIKit.UIWindowScene
import platform.UIKit.UIWindowSceneGeometryPreferencesIOS

/**
 * What ios/simulator.sh wants done, as nobody touches the screen there:
 * NXMR_TRY="connect;wait 5000;tap ISO;shot iso;focus 30 60;tap shutter". Nothing without it.
 * After "shot" it waits, as a screenshot is slow there.
 */
internal object Trial {
    fun start(link: Link) {
        val steps = Phone.given("NXMR_TRY") ?: return
        println("try: letters ${Paper.check()}")
        next(link, steps.split(";").map { it.trim() }.filter { it.isNotEmpty() })
    }

    private fun next(link: Link, steps: List<String>) {
        if (steps.isEmpty()) {
            return
        }
        val words = steps[0].split(" ", limit = 3)
        val finder = link.screen?.finder
        var wait = 0
        when (words[0]) {
            "connect" -> link.connect()
            "wait" -> wait = words[1].toInt()
            // a setting, an option or a button of the viewfinder; or a place in the image, in percent
            "tap" -> finder?.let { f ->
                val at = f.spot(words[1])
                if (at == null) {
                    println("try: no ${words[1]}")
                } else {
                    f.touch(Viewfinder.Touch.DOWN, at)
                    Link.after(80) { f.touch(Viewfinder.Touch.UP, at) }
                    wait = 160
                }
            }
            "focus" -> finder?.let { f ->
                val a = link.screen!!.photo!!
                val at = floatArrayOf(a.left + a.width * words[1].toInt() / 100, a.top + a.height * words[2].toInt() / 100)
                f.touch(Viewfinder.Touch.DOWN, at)
                f.touch(Viewfinder.Touch.UP, at)
            }
            "peaking" -> link.screen?.peaking(words[1].toInt())
            "shot" -> wait = 12000
            "turn" -> (UIApplication.sharedApplication.connectedScenes.firstOrNull() as? UIWindowScene)?.requestGeometryUpdateWithPreferences(
                UIWindowSceneGeometryPreferencesIOS(if (words[1] == "landscape") UIInterfaceOrientationMaskLandscapeRight else UIInterfaceOrientationMaskPortrait), null)
            "quit" -> link.quit("")
        }
        println("try: ${steps[0]}${if (finder == null) " (no camera)" else ""}")
        Link.after(maxOf(wait, 50)) { next(link, steps.drop(1)) }
    }
}
