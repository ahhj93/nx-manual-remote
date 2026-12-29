package io.github.ahhj93.nxmanualremote

import android.content.Context
import android.graphics.Bitmap
import android.media.ThumbnailUtils
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import io.github.ahhj93.nxmanualremote.app.Device
import io.github.ahhj93.nxmanualremote.app.Kept
import io.github.ahhj93.nxmanualremote.app.Option
import io.github.ahhj93.nxmanualremote.cam.Copier
import io.github.ahhj93.nxmanualremote.cam.Log
import io.github.ahhj93.nxmanualremote.cam.Photo
import io.github.ahhj93.nxmanualremote.cam.Worker
import io.github.ahhj93.nxmanualremote.screen.Picture
import io.github.ahhj93.nxmanualremote.screen.Words.tr
import java.text.DateFormat
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What the shared part of the app asks from an Android phone. */
internal class Phone(private val c: Context) : Device {
    private val main = Handler(Looper.getMainLooper())
    private val options = c.getSharedPreferences("options", Context.MODE_PRIVATE)
    private val files = Worker("files")
    private val awake = (c.getSystemService(Context.POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nxmr:copy")
        .apply { setReferenceCounted(false) }

    override fun onMain(block: () -> Unit) {
        main.post(block)
    }

    override fun later(ms: Int, block: () -> Unit) {
        main.postDelayed(block, ms.toLong())
    }

    override fun now(): Long = SystemClock.elapsedRealtime()

    override fun date(): Long = System.currentTimeMillis()

    // ----------------------------------------------------------------------- options

    override fun on(option: String): Boolean = options.getBoolean(option, Option.first(option))

    override fun turn(option: String, on: Boolean) = options.edit().putBoolean(option, on).apply()

    override fun number(option: String): Int = options.getInt(option, 0)

    override fun number(option: String, value: Int) = options.edit().putInt(option, value).apply()

    override fun text(option: String): String? = options.getString(option, null)

    override fun text(option: String, value: String) = options.edit().putString(option, value).apply()

    // ------------------------------------------------------------------------ photos

    override fun files(then: (List<Kept>) -> Unit) = items { then(it) }

    fun items(then: (List<Store.Item>) -> Unit) {
        files.execute {
            val all = Store.list(c)
            onMain { then(all) }
        }
    }

    override fun thumb(photo: Kept, then: (Picture?) -> Unit) {
        files.execute {
            val p = square(photo, BESIDE)
            onMain { then(p) }
        }
    }

    /** Not on the main thread. */
    fun square(photo: Kept, side: Int): Picture? = Store.load(c, photo as Store.Item, side, side)?.let { Paper.Image(ThumbnailUtils.extractThumbnail(it, side, side)) }

    override fun where(): String = tr("dans Images/", "in Pictures/") + Store.FOLDER

    override fun create(name: String, type: String): Copier.File = Store.create(c, name, type)

    override fun busy(on: Boolean) = if (on) awake.acquire(COPY_MS) else awake.release()

    override fun picture(photo: Photo, coming: Boolean): Picture? {
        val m = c.resources.displayMetrics
        val side = minOf(m.widthPixels, m.heightPixels)
        return picture(photo.name) { Store.upright(Store.decode(photo.data, side, side * 2 / 3, Bitmap.Config.ARGB_8888), photo.rotation) }
    }

    override fun picture(jpeg: ByteArray): Picture? {
        val side = Ui.px(c, CELL)
        return picture("small image") { Store.decode(jpeg, side, side, Bitmap.Config.RGB_565) }
    }

    private fun picture(name: String, read: () -> Bitmap?): Picture? {
        try {
            return read()?.let { Paper.Image(it) }
        } catch (e: OutOfMemoryError) {
            Log.d("$name: $e")
        } catch (e: RuntimeException) {
            Log.d("$name: $e")
        }
        return null
    }

    override fun small(p: Picture): Picture = Paper.Image(ThumbnailUtils.extractThumbnail((p as Paper.Image).bitmap, BESIDE, BESIDE))

    override fun wantsSmall(): Boolean = false

    // ------------------------------------------------------------------------- camera

    override fun advice(): String = tr("Image saccadée ? Rapproche-toi de l'appareil photo", "Choppy image? Move closer to the camera")

    override fun linked(on: Boolean) = Goodbye.to(c, on)

    // -------------------------------------------------------------------------- days

    private val iso = SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH)
    private val days = HashMap<String, String>()

    /** "24 décembre 2026", from milliseconds. Main thread, as the next one. */
    fun day(ms: Long): String = DateFormat.getDateInstance(DateFormat.LONG).format(Date(ms))

    /** From "2026-12-24" and what follows. "" when it is not a date. */
    fun day(date: String): String = days.getOrPut(date.take(10)) {
        try {
            if (date.length < 10) "" else day(iso.parse(date.take(10))!!.time)
        } catch (e: ParseException) {
            ""
        }
    }

    companion object {
        /** The side of a photo in a page of photos, in dp, and of the one beside the release button. */
        const val CELL = 120f
        private const val BESIDE = 200
        private const val COPY_MS = 3 * 3600 * 1000L
    }
}
