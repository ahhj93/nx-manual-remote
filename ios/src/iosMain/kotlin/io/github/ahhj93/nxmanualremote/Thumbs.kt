package io.github.ahhj93.nxmanualremote

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import io.github.ahhj93.nxmanualremote.Phone.onMain
import io.github.ahhj93.nxmanualremote.cam.Monitor
import io.github.ahhj93.nxmanualremote.cam.inThread

/** Loads small images one after the other, the last asked first: those are on the screen. */
internal class Thumbs(private val load: (Any) -> ImageBitmap?) {
    /** What is loaded. Main thread, like all that is not private. */
    val images = mutableStateMapOf<Any, ImageBitmap>()
    /** The same, the oldest first. */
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

    /** Its place is on the screen. */
    fun want(key: Any) {
        shown.add(key)
        if (key in images) {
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
                onMain { loaded(key, image) }
            }
        }
    }

    private fun loaded(key: Any, image: ImageBitmap) {
        images[key] = image
        order.remove(key)
        order.add(key)
        var i = 0
        while (order.size > MOST && i < order.size) {
            if (order[i] in shown) {
                i++
            } else {
                images.remove(order.removeAt(i))
            }
        }
    }

    private companion object {
        /** More than some screens hold. */
        const val MOST = 200
    }
}
