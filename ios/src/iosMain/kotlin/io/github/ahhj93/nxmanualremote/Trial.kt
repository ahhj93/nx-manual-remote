package io.github.ahhj93.nxmanualremote

import io.github.ahhj93.nxmanualremote.cam.Setting

/**
 * What ios/simulator.sh wants done, as nobody touches the screen there:
 * NXMR_TRY="connect;wait 5000;open ISO;set ISO 1600;focus 30 60;shoot". Nothing without it.
 */
internal object Trial {
    fun start(link: Link) {
        val steps = Phone.given("NXMR_TRY") ?: return
        next(link, steps.split(";").map { it.trim() }.filter { it.isNotEmpty() })
    }

    private fun next(link: Link, steps: List<String>) {
        if (steps.isEmpty()) {
            return
        }
        val words = steps[0].split(" ", limit = 3)
        val camera = link.camera
        var wait = 0
        when (words[0]) {
            "connect" -> link.connect()
            "wait" -> wait = words[1].toInt()
            "open" -> camera?.let { choose(link, it, Setting.valueOf(words[1])) }
            "set" -> camera?.set(Setting.valueOf(words[1]), words[2])
            "focus" -> camera?.let { touch(link, it, words[1].toInt() / 100f, words[2].toInt() / 100f) }
            "shoot" -> camera?.let {
                it.press()
                it.release(true)
            }
            "quit" -> link.quit("")
        }
        println("try: ${steps[0]}${if (camera == null) " (no camera)" else ""}")
        Link.after(maxOf(wait, 50)) { next(link, steps.drop(1)) }
    }
}
