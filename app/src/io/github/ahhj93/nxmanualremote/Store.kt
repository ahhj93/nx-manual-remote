package io.github.ahhj93.nxmanualremote

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import io.github.ahhj93.nxmanualremote.app.Kept
import io.github.ahhj93.nxmanualremote.cam.Copier
import io.github.ahhj93.nxmanualremote.cam.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The photos and movies received from the camera, in Pictures/NX Manual Remote. */
internal object Store {
    const val FOLDER = "NX Manual Remote"
    private val PHOTOS: Uri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    private val MOVIES: Uri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    private val DOWNLOADS: Uri = Uri.parse("content://media/external/downloads")

    /** Since then an app has a place for its own files, without a permission for all of them. */
    private val TEN = Build.VERSION.SDK_INT >= 29

    class Item(val number: Long, name: String?, time: Long, /** Degrees, clockwise. */ val rotation: Int, size: Long, movie: Boolean) :
        Kept((if (movie) "movie/" else "photo/") + number, name ?: "", size, time, movie) {
        val uri: Uri = ContentUris.withAppendedId(if (movie) MOVIES else PHOTOS, number)
    }

    /** Before Android 10 the folders of the phone need a permission. */
    fun needsPermission(): Boolean = Build.VERSION.SDK_INT >= 23 && !TEN

    fun download(c: Context, name: String, type: String, data: ByteArray): Uri? {
        val s = Sink(c, Environment.DIRECTORY_DOWNLOADS, "", name, type)
        try {
            s.out().write(data)
            s.done()
            return s.address
        } catch (e: IOException) {
            s.cancel()
            throw e
        }
    }

    /** For a photo or a movie of any size. */
    fun create(c: Context, name: String, type: String): Copier.File = Sink(c, Environment.DIRECTORY_PICTURES, FOLDER, name, type)

    /** A file being written: nobody sees it before it is complete. */
    private class Sink(private val c: Context, place: String, folder: String, name: String, private val type: String) : Copier.File {
        private val out: OutputStream
        /** Since Android 10. */
        private val uri: Uri?
        /** Before. */
        private val part: File?
        private val file: File?
        /** For other apps, once it is done. */
        var address: Uri? = null
            private set

        init {
            if (TEN) {
                part = null
                file = null
                val v = ContentValues()
                v.put("_display_name", name)
                v.put("mime_type", type)
                v.put("relative_path", if (folder.isEmpty()) place else "$place/$folder")
                v.put("is_pending", 1)
                val to = c.contentResolver.insert(if (type.startsWith("image/")) PHOTOS else if (type.startsWith("video/")) MOVIES else DOWNLOADS, v)
                    ?: throw IOException("no place for $name")
                uri = to
                out = c.contentResolver.openOutputStream(to) ?: throw IOException("no file for $name")
            } else {
                uri = null
                val top = Environment.getExternalStoragePublicDirectory(place)
                val dir = if (folder.isEmpty()) top else File(top, folder)
                if (!dir.isDirectory && !dir.mkdirs()) {
                    throw IOException("no folder $dir")
                }
                var f = File(dir, name)
                // the camera counts from 1 again after 9999, and the journal is written several times
                val dot = name.lastIndexOf('.')
                var i = 2
                while (f.exists() && folder.isNotEmpty()) {
                    f = File(dir, name.substring(0, dot) + "-" + i++ + name.substring(dot))
                }
                file = f
                part = File(dir, "." + f.name + ".part")
                out = FileOutputStream(part)
            }
        }

        override fun out(): OutputStream = out

        override fun done() {
            out.close()
            if (uri != null) {
                val v = ContentValues()
                v.put("is_pending", 0)
                c.contentResolver.update(uri, v, null, null)
                address = uri
                return
            }
            if (file!!.exists() && !file.delete() || !part!!.renameTo(file)) {
                throw IOException("could not name $file")
            }
            address = scan(c, file, type)
        }

        override fun cancel() {
            try {
                out.close()
            } catch (e: IOException) {
                Log.d("cancel: $e")
            }
            if (uri != null) {
                c.contentResolver.delete(uri, null, null)
            } else if (!part!!.delete()) {
                Log.d("cancel: ${part.name} stays")
            }
        }
    }

    /** Tells the phone about a new file, and gets the address other apps may read. */
    private fun scan(c: Context, f: File, type: String): Uri {
        val done = CountDownLatch(1)
        var found: Uri? = null
        MediaScannerConnection.scanFile(c, arrayOf(f.path), arrayOf(type)) { _, uri ->
            found = uri
            done.countDown()
        }
        try {
            done.await(5, TimeUnit.SECONDS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        return found ?: Uri.fromFile(f)
    }

    /** The newest first. */
    fun list(c: Context): List<Item> {
        val items = ArrayList<Item>()
        list(c, items, false)
        list(c, items, true)
        items.sortWith { a, b -> if (a.time != b.time) b.time.compareTo(a.time) else b.name.compareTo(a.name) }
        return items
    }

    private fun list(c: Context, items: ArrayList<Item>, movies: Boolean) {
        val columns = arrayOf("_id", "_display_name", "date_added", "_size")
        try {
            val q = c.contentResolver.query(if (movies) MOVIES else PHOTOS, if (movies) columns else columns + "orientation",
                if (TEN) "relative_path LIKE ?" else "_data LIKE ?", arrayOf(if (TEN) Environment.DIRECTORY_PICTURES + "/" + FOLDER + "%" else "%/$FOLDER/%"), null) ?: return
            try {
                while (q.moveToNext()) {
                    items.add(Item(q.getLong(0), q.getString(1), q.getLong(2) * 1000, if (movies) 0 else q.getInt(4), q.getLong(3), movies))
                }
            } finally {
                q.close()
            }
        } catch (e: RuntimeException) {
            Log.d("photos: $e") // no permission yet
        }
    }

    fun delete(c: Context, i: Item): Boolean = try {
        c.contentResolver.delete(i.uri, null, null) > 0
    } catch (e: RuntimeException) {
        Log.d("delete: $e")
        false
    }

    // ------------------------------------------------------------------------ images

    /** The photo, upright, at least about as large as asked. */
    fun load(c: Context, i: Item, w: Int, h: Int): Bitmap? {
        try {
            if (i.movie) {
                return MediaStore.Video.Thumbnails.getThumbnail(c.contentResolver, i.number, MediaStore.Video.Thumbnails.MINI_KIND, null)
            }
            val turned = i.rotation % 180 != 0
            return upright(decode(if (turned) h else w, if (turned) w else h, Bitmap.Config.RGB_565) { o ->
                val from = c.contentResolver.openInputStream(i.uri) ?: throw IOException("no file")
                try {
                    BitmapFactory.decodeStream(from, null, o)
                } finally {
                    from.close()
                }
            }, i.rotation)
        } catch (e: IOException) {
            Log.d("${i.name}: $e")
        } catch (e: RuntimeException) {
            Log.d("${i.name}: $e")
        } catch (e: OutOfMemoryError) {
            Log.d("${i.name}: $e")
        }
        return null
    }

    fun decode(d: ByteArray, w: Int, h: Int, kind: Bitmap.Config): Bitmap? = decode(w, h, kind) { BitmapFactory.decodeByteArray(d, 0, d.size, it) }

    /** In half its size, and again, while it stays at least that large. */
    private fun decode(w: Int, h: Int, kind: Bitmap.Config, read: (BitmapFactory.Options) -> Bitmap?): Bitmap? {
        val o = BitmapFactory.Options()
        o.inJustDecodeBounds = true
        read(o)
        val width = o.outWidth
        val height = o.outHeight
        o.inJustDecodeBounds = false
        o.inPreferredConfig = kind
        o.inSampleSize = 1
        while (width / (o.inSampleSize * 2) >= w && height / (o.inSampleSize * 2) >= h && o.inSampleSize < 64) {
            o.inSampleSize *= 2
        }
        return read(o)
    }

    /** degrees: clockwise. */
    fun upright(b: Bitmap?, degrees: Int): Bitmap? {
        if (b == null || degrees == 0) {
            return b
        }
        val m = Matrix()
        m.postRotate(degrees.toFloat())
        return Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
    }
}
