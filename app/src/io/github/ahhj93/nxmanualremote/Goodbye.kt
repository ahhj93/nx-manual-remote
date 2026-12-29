package io.github.ahhj93.nxmanualremote

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import io.github.ahhj93.nxmanualremote.cam.Log

/**
 * Says goodbye when the app is swiped away from the recent ones. A camera that never hears it
 * believes that the phone is still there, and may give no live view the next time.
 */
class Goodbye : Service() {
    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int = START_NOT_STICKY

    override fun onTaskRemoved(root: Intent?) {
        Log.d("swiped away")
        leaving = true
        App.link.quit()
        App.phone.later(LEAVE_MS) {
            leaving = false
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    internal companion object {
        private const val LEAVE_MS = 1500
        private var leaving = false

        /** Whether there is a camera to say goodbye to. */
        fun to(c: Context, camera: Boolean) {
            if (leaving) {
                return // the app has to live until the goodbye is said
            }
            val i = Intent(c, Goodbye::class.java)
            try {
                if (camera) c.startService(i) else c.stopService(i)
            } catch (e: RuntimeException) {
                Log.d("goodbye: $e") // the app is no longer in front
            }
        }
    }
}
