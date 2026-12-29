package io.github.ahhj93.nxmanualremote

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import io.github.ahhj93.nxmanualremote.cam.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * What the app and the camera said to each other, kept on the phone so that a problem can
 * be understood later. Nothing is sent unless its owner shares it.
 */
internal object Journal : Log.Sink {
    const val TAG = "NXMR"
    const val NAME = "nx-manual-remote-journal.txt"
    private const val MAX = 700 * 1024L

    private var now: File? = null
    private var before: File? = null
    private var out: OutputStream? = null
    private var size = 0L
    private val clock = SimpleDateFormat("MM-dd HH:mm:ss.SSS ", Locale.ENGLISH)

    fun open(c: Context) {
        now = File(c.filesDir, "journal.txt")
        before = File(c.filesDir, "journal-before.txt")
        start()
        Log.to(this)
        Log.d("---- NX Manual Remote ${Ui.version(c)} (${Ui.build(c)}), ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} " +
            "(${Build.VERSION.SDK_INT}), ${Build.HARDWARE}")
        val next = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            Log.e("the app stopped, thread ${t.name}", e)
            next?.uncaughtException(t, e)
        }
    }

    private fun start() {
        try {
            size = now!!.length()
            out = FileOutputStream(now, true)
        } catch (e: IOException) {
            android.util.Log.w(TAG, "journal", e)
            out = null
        }
    }

    @Synchronized
    override fun write(line: String) {
        android.util.Log.d(TAG, line)
        val to = out ?: return
        try {
            val b = (clock.format(Date()) + line + "\n").toByteArray()
            to.write(b)
            size += b.size
            if (size > MAX) {
                to.close()
                before!!.delete()
                now!!.renameTo(before)
                start()
            }
        } catch (e: IOException) {
            android.util.Log.w(TAG, "journal", e)
        }
    }

    @Synchronized
    private fun read(): ByteArray {
        var all = ByteArray(0)
        for (f in arrayOf(before!!, now!!)) {
            if (f.exists()) {
                all += f.readBytes()
            }
        }
        return all
    }

    /** Writes it to the Downloads folder. Returns its address, or null. */
    fun save(c: Context): Uri? = try {
        Store.download(c, NAME, "text/plain", read())
    } catch (e: IOException) {
        Log.e("journal not saved", e)
        null
    }

    fun share(uri: Uri): Intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}
