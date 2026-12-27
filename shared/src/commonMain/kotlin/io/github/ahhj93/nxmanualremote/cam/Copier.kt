package io.github.ahhj93.nxmanualremote.cam

import kotlin.concurrent.Volatile
import kotlin.jvm.JvmStatic

/**
 * Brings files from the camera to the phone, whoever chose them. It belongs to the
 * connection: it goes on when its screen is not shown.
 */
class Copier(private val host: Host) : Push.Listener {
    interface Host {
        /** Where this file goes. */
        @Throws(IOException::class)
        fun create(name: String, type: String): File

        /** Where the phone was when it took this photo, or null. date: as in Tagger. */
        fun place(name: String, date: String): Position?

        /** The phone may not fall asleep while this lasts. */
        fun busy(on: Boolean)

        /** Something of what this class tells changed. Any thread. */
        fun copying()
    }

    /** Nobody sees it before it is complete. */
    interface File {
        fun out(): OutputStream

        @Throws(IOException::class)
        fun done()

        fun cancel()
    }

    @Volatile
    private var running = false

    @Volatile
    private var stop = false

    @Volatile
    private var over = false

    /** 0 when the camera chooses. */
    @Volatile
    private var total = 0

    @Volatile
    private var done = 0

    @Volatile
    private var failed = 0

    @Volatile
    private var name = ""

    @Volatile
    private var bytes = 0L

    @Volatile
    private var size = 0L

    @Volatile
    private var results = 0
    private var told = 0L

    // -------------------------------------------------------------------- for the screen

    fun running(): Boolean = running

    /** The camera said that it has nothing more to send. */
    fun over(): Boolean = over

    fun total(): Int = total

    fun done(): Int = done

    fun failed(): Int = failed

    fun name(): String = name

    /** Changes each time something is on the phone, or failed. */
    fun results(): Int = results

    /** Of the whole copy when its size is known, otherwise of this file: 0 to 1. */
    fun progress(): Float {
        val file = if (size > 0) minOf(1f, bytes / size.toFloat()) else 0f
        return if (total > 0) minOf(1f, (done + failed + file) / total) else file
    }

    private fun changed(now: Boolean) {
        val t = nanoTime()
        if (now || t - told > 120000000) {
            told = t
            host.copying()
        }
    }

    // ------------------------------------------------------------- chosen on the phone

    fun copy(album: Album, items: List<Album.Item>) {
        if (running) {
            return
        }
        running = true
        stop = false
        total = items.size
        done = 0
        failed = 0
        host.busy(true)
        inThread("copy", false) {
            try {
                album.announce(items.size)
                for (i in items) {
                    if (stop) {
                        break
                    }
                    if (one(album, i)) {
                        done++
                    } else if (!stop) {
                        failed++
                    }
                }
            } finally {
                running = false
                results++
                host.busy(false)
                Log.d("copy: $done of $total, $failed failed" + if (stop) ", stopped" else "")
                changed(true)
            }
        }
        changed(true)
    }

    private fun one(album: Album, i: Album.Item): Boolean {
        for (turn in 0 until TURNS) {
            sleep(turn * 1000L)
            if (stop) {
                break
            }
            begun(i.name, i.size)
            var file: File? = null
            try {
                file = host.create(i.name, i.type)
                val out = tagger(i.name, file)
                album.copy(i, out, object : Album.Copying {
                    override fun copied(bytes: Long): Boolean {
                        this@Copier.bytes = bytes
                        changed(false)
                        return !stop
                    }
                })
                out.end()
                file.done()
                return true
            } catch (e: IOException) {
                Log.d("copy: ${i.name}, $e")
            } catch (e: RuntimeException) {
                Log.d("copy: ${i.name}, $e")
            }
            file?.cancel()
        }
        return false
    }

    /** The position the phone had when it took this photo goes into its copy. */
    private fun tagger(name: String, file: File): Tagger = Tagger(file.out(), object : Tagger.Places {
        override fun at(date: String): Position? {
            val p = host.place(name, date)
            if (p != null) {
                Log.d("copy: $name with its position")
            }
            return p
        }
    })

    private fun begun(file: String, length: Long) {
        name = file
        size = length
        bytes = 0
        changed(true)
    }

    fun stop() {
        stop = true
    }

    // ------------------------------------------------------------ chosen on the camera

    override fun begin(name: String, size: Long): Push.Target {
        running = true
        over = false
        host.busy(true)
        begun(name, size)
        val file: File
        try {
            file = host.create(name, type(name))
        } catch (e: IOException) {
            ended(false)
            throw e
        }
        val out = tagger(name, file)
        return object : Push.Target {
            override fun out(): OutputStream = out

            override fun received(bytes: Long) {
                this@Copier.bytes = bytes
                changed(false)
            }

            override fun end(complete: Boolean) {
                var kept = false
                try {
                    if (complete) {
                        out.end()
                        file.done()
                        kept = true
                    }
                } finally {
                    if (!kept) {
                        file.cancel()
                    }
                    ended(kept)
                }
            }
        }
    }

    private fun ended(kept: Boolean) {
        running = false
        host.busy(false)
        if (kept) {
            done++
        } else {
            failed++
        }
        results++
        changed(true)
    }

    override fun over(detail: String) {
        Log.d("push over: $detail")
        over = true
        changed(true)
    }

    companion object {
        /** A camera that stops for a moment is asked again. */
        private const val TURNS = 3

        private val ENDS = Regex("([-_ ]\\(?\\d\\)?)?\\.[A-Z0-9]+$")

        private fun type(file: String): String {
            val s = file.lowercase()
            return if (s.endsWith(".mp4")) "video/mp4" else if (s.endsWith(".avi")) "video/avi"
                else if (s.endsWith(".srw")) "image/x-samsung-srw" else "image/jpeg"
        }

        /** What tells that a file is on the phone already. The copy can have another number at the end of its name. */
        @JvmStatic
        fun mark(name: String, size: Long): String = name.uppercase().replace(ENDS, "") + "/" + size

        /** All that a file on the phone can be the copy of: with a position it is larger, and some cameras do not give the sizes. */
        @JvmStatic
        fun marks(name: String, size: Long): List<String> = listOf(mark(name, size), mark(name, size - Gps.ADDED), mark(name, -1))
    }
}
