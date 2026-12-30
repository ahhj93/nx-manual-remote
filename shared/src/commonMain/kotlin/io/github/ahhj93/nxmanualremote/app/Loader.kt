package io.github.ahhj93.nxmanualremote.app

import io.github.ahhj93.nxmanualremote.cam.Monitor
import io.github.ahhj93.nxmanualremote.cam.inThread
import io.github.ahhj93.nxmanualremote.screen.Picture

/**
 * Loads small images one after the other, the last asked first: those are on the screen.
 * Main thread only, except load.
 *
 * images: where they are kept. most: how many, but never less than what is on the screen.
 */
class Loader(private val device: Device, private val images: MutableMap<Any, Picture>, private val most: () -> Int, private val load: (Any) -> Picture?) {
    /** Told when one is there. */
    var loaded: ((Any, Picture) -> Unit)? = null
    /** Those that are there, the oldest first. */
    private val order = ArrayList<Any>()
    private val shown = HashSet<Any>()
    private val lock = Monitor()
    private val wishes = ArrayList<Any>()
    private val none = HashSet<Any>()
    private var paused = false
    private var closed = false

    init {
        inThread("thumbs", true) { work() }
    }

    operator fun get(key: Any): Picture? = images[key]

    /** Its place is on the screen. */
    fun want(key: Any) {
        shown.add(key)
        if (images.containsKey(key)) {
            return
        }
        lock.hold {
            if (key !in none) {
                wishes.remove(key)
                wishes.add(key)
                lock.wake()
            }
        }
    }

    fun leave(key: Any) {
        shown.remove(key)
        lock.hold { wishes.remove(key) }
    }

    /** While something more important needs the camera. */
    fun pause(yes: Boolean) = lock.hold {
        paused = yes
        lock.wake()
    }

    fun close() = lock.hold {
        closed = true
        lock.wake()
    }

    private fun work() {
        while (true) {
            val key = lock.hold {
                while (!closed && (paused || wishes.isEmpty())) {
                    lock.pause(60000)
                }
                if (closed) null else wishes.removeAt(wishes.size - 1)
            } ?: return
            val image = load(key)
            if (image == null) {
                lock.hold { none.add(key) }
            } else {
                device.onMain { keep(key, image) }
            }
        }
    }

    private fun keep(key: Any, image: Picture) {
        images[key] = image
        order.remove(key)
        order.add(key)
        var i = 0
        while (order.size > most() && i < order.size) {
            if (order[i] in shown) {
                i++
            } else {
                images.remove(order.removeAt(i))
            }
        }
        loaded?.invoke(key, image)
    }
}
