package io.github.ahhj93.nxmanualremote

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.SurfaceView
import io.github.ahhj93.nxmanualremote.cam.Log
import java.lang.reflect.Proxy

/** The image that the live view shows, small. Android can tell since version 7. */
internal object Glimpse {
    const val WIDTH = 160
    const val HEIGHT = 120

    /** The touch waits for the answer. */
    private const val PATIENCE_MS = 250L

    /** then: once, on the main thread, with the pixels, or null when the phone does not tell. */
    fun take(from: SurfaceView, then: (IntArray?) -> Unit) {
        val main = Handler(Looper.getMainLooper())
        val to = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        var told = false
        fun tell(pixels: IntArray?, why: String) {
            if (!told) {
                told = true
                if (why.isNotEmpty()) {
                    Log.d("aim: $why")
                }
                then(pixels)
            }
        }
        try {
            // unknown to the version of Android this app is compiled with
            val copy = Class.forName("android.view.PixelCopy")
            val type = Class.forName("android.view.PixelCopy\$OnPixelCopyFinishedListener")
            val done = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { proxy, m, given ->
                if (m.declaringClass == Any::class.java) {
                    if (m.name == "equals") proxy === given[0] else if (m.name == "hashCode") 1 else "glimpse"
                } else {
                    val result = given[0] as Int
                    if (result == 0) {
                        val pixels = IntArray(WIDTH * HEIGHT)
                        to.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT)
                        tell(pixels, "")
                    } else {
                        tell(null, "error $result")
                    }
                    null
                }
            }
            copy.getMethod("request", SurfaceView::class.java, Bitmap::class.java, type, Handler::class.java).invoke(null, from, to, done, main)
            main.postDelayed({ tell(null, "no answer") }, PATIENCE_MS)
        } catch (e: ClassNotFoundException) {
            tell(null, "")
        } catch (e: Exception) {
            tell(null, "${e.cause ?: e}")
        }
    }
}
