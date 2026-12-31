package io.github.ahhj93.nxmanualremote.cam


/**
 * A JPEG read from the camera after it was taken.
 *
 * name: "SAM_8842.JPG"
 */
class Photo private constructor(val name: String, val data: ByteArray, x: Exif) {
    /** Degrees to turn it clockwise. */
    val rotation: Int
    /** As the camera writes them, "1/125", "F4.0" and "400", or "" when the photo does not say. */
    val shutter: String
    val aperture: String
    val iso: String
    /** "2026:12:26 15:28:14", by the clock of the camera, or "". */
    val date: String
    /** Not a small copy. */
    val whole: Boolean get() = !name.endsWith(COPY)

    init {
        rotation = x.rotation()
        shutter = x.shutter()
        aperture = x.aperture()
        iso = x.iso()
        date = x.date()
    }

    /** What is told while it arrives. */
    internal interface Coming {
        /** How many bytes there are, of how many, or -1. False to give up. */
        fun coming(got: Int, of: Int): Boolean

        /** The small image that its first bytes carry. What it says of itself is that of the photo. */
        fun small(photo: Photo)

        /** The camera makes no small copies. */
        fun noSmall()
    }

    /** Nobody waits for it any more. */
    internal class Skipped(message: String) : IOException(message)

    internal companion object {
        private const val COPY = "_SMALL.JPG"
        private const val MAX = 40 * 1024 * 1024
        private const val READ_MS = 4000
        /** Once it has begun: a piece lost by the Wi-Fi is sent again after 1 s, then 2, then 4. */
        private const val STALL_MS = 9000
        /** How long it is asked for when nothing comes. */
        private const val LIMIT_MS = 25000L
        private const val TOTAL_MS = 240000L
        private val SMALL = Regex("(\\.[A-Z]+)?_SM$")

        private fun at(d: ByteArray, i: Int, v: Int): Boolean = d[i].toInt() and 0xFF == v

        /** small: the small copy first, if the camera makes one. As long as it arrives, this waits for it. */
        fun download(url: String, small: Boolean, coming: Coming): Photo {
            val start = nanoTime()
            var end = start + LIMIT_MS * 1000000
            var first: IOException? = null // the first address is the one to name
            val parts = HashMap<String, Bytes>()
            var most = 0
            // the camera needs a moment to write the file
            var round = 0
            while (round < 6 && nanoTime() < end) {
                sleep(round * 600L)
                for (address in addresses(url, small)) {
                    val part = parts.getOrPut(address) { Bytes(1 shl 20) }
                    try {
                        return read(address, part, coming)
                    } catch (e: Skipped) {
                        throw e
                    } catch (e: IOException) {
                        Log.d("photo: ${e.message}")
                        first = first ?: e
                    }
                    if (part.size > most) {
                        // it was on its way
                        most = part.size
                        end = minOf(start + TOTAL_MS * 1000000, nanoTime() + LIMIT_MS * 1000000)
                        round = 0
                        break
                    }
                }
                round++
            }
            throw first ?: IOException("no photo")
        }

        /** With RAW + JPEG the camera can name the RAW file, which it never sends. */
        fun addresses(url: String, small: Boolean): List<String> {
            val dot = url.lastIndexOf('.')
            if (dot > url.lastIndexOf('/') && url.substring(dot + 1).equals("SRW", ignoreCase = true)) {
                return listOf(url.substring(0, dot + 1) + (if (url.endsWith("srw")) "jpg" else "JPG"))
            }
            return if (small) listOf(url + "_SM", url) else listOf(url, url + "_SM")
        }

        /** out: what is there already, from an attempt that was cut short. */
        private fun read(address: String, out: Bytes, coming: Coming): Photo {
            val at = Http.split(address, "", 80)
            val name = at.path.substring(at.path.lastIndexOf('/') + 1)
            // the photo itself stays in the camera: its copy does not take its name
            val file = name.uppercase().let { if (it.endsWith("_SM")) it.replace(SMALL, "") + COPY else it }
            val s = Http.open(at.host, at.port, READ_MS)
            try {
                val had = out.size
                Http.send(s, "GET ${at.path} HTTP/1.0\r\nHost: ${at.host}:${at.port}\r\n" + (if (had > 0) "Range: bytes=$had-\r\n" else "") + "Connection: close\r\n\r\n")
                val from = s.getInputStream()
                val head = Http.readHead(from)
                if (Http.status(head) / 100 != 2) {
                    if (Http.status(head) == 400 && file != name) {
                        coming.noSmall()
                    }
                    throw IOException("$name: HTTP ${Http.status(head)}")
                }
                if (had > 0) {
                    val rest = Http.status(head) == 206 && Http.header(head, "Content-Range").startsWith("bytes $had-")
                    Log.d("photo: $name, " + if (rest) "goes on after ${had / 1024} KB" else "from the start again")
                    if (!rest) {
                        out.clear()
                    }
                }
                val length = minOf(MAX.toLong(), Http.length(head)).toInt().let { if (it > 0) it + out.size else -1 }
                val buf = ByteArray(32768)
                val t = nanoTime()
                val before = out.size
                s.setSoTimeout(STALL_MS)
                var seen = had > 0
                while (out.size != length) {
                    val n = from.read(buf, 0, buf.size)
                    if (n < 0) {
                        break
                    }
                    out.write(buf, 0, n)
                    if (out.size > MAX) {
                        throw IOException("$name: too large")
                    }
                    if (!coming.coming(out.size, length)) {
                        throw Skipped("$name: ${out.size / 1024} KB, not wanted any more")
                    }
                    if (!seen && out.size < LARGE_HEAD) {
                        seen = small(file, out.all(), coming)
                    }
                }
                val d = out.all()
                Log.d("photo: $name, ${d.size / 1024} KB in ${(nanoTime() - t) / 1000000} ms" + if (before > 0) ", ${before / 1024} of them before" else "")
                if (d.size < length) {
                    throw IOException("$name: ${d.size} bytes of $length")
                }
                if (d.size < 4 || !at(d, 0, 0xFF) || !at(d, 1, 0xD8)) {
                    out.clear()
                    throw IOException("$name: not a JPEG")
                }
                return Photo(file, d, Exif(d)).also { Log.d("photo: ${it.shutter} ${it.aperture} ISO ${it.iso}") }
            } finally {
                s.close()
            }
        }

        /** More than what comes before the image. */
        private const val LARGE_HEAD = 1 shl 20

        /** d: the first bytes. False when more of them are needed. */
        private fun small(file: String, d: ByteArray, coming: Coming): Boolean {
            val end = head(d)
            if (end < 0) {
                return false
            }
            val all = images(d, end)
            Log.d("photo: carries " + (if (all.isEmpty()) "nothing" else all.joinToString { "${it.width}x${it.height} in ${it.size / 1024} KB" }) + ", image after ${end / 1024} KB")
            val i = all.maxByOrNull { it.width }
            if (i != null) {
                coming.small(Photo(file, d.copyOfRange(i.at, i.at + i.size), Exif(d)))
            }
            return true
        }

        private fun word(d: ByteArray, i: Int): Int = (d[i].toInt() and 0xFF shl 8) or (d[i + 1].toInt() and 0xFF)

        /** Where the image begins, after all that is said about it. -1: further than that. */
        private fun head(d: ByteArray): Int {
            var p = 2
            while (p + 4 <= d.size) {
                if (!at(d, p, 0xFF)) {
                    return p
                }
                val kind = d[p + 1].toInt() and 0xFF
                if (kind !in 0xE0..0xEF && kind != 0xFE) {
                    return p
                }
                p += 2 + word(d, p + 2)
            }
            return -1
        }

        private class Inner(val at: Int, val size: Int, val width: Int, val height: Int)

        /** The whole JPEGs that are before this place. */
        private fun images(d: ByteArray, end: Int): List<Inner> {
            val all = ArrayList<Inner>()
            var i = 4
            while (i < end - 3) {
                if (at(d, i, 0xFF) && at(d, i + 1, 0xD8) && at(d, i + 2, 0xFF)) {
                    var p = i + 2
                    var width = 0
                    var height = 0
                    while (p + 9 < end && at(d, p, 0xFF) && !at(d, p + 1, 0xDA)) {
                        val kind = d[p + 1].toInt() and 0xFF
                        if (kind in 0xC0..0xC3) {
                            height = word(d, p + 5)
                            width = word(d, p + 7)
                        }
                        p += 2 + word(d, p + 2)
                    }
                    while (p < end - 1 && !(at(d, p, 0xFF) && at(d, p + 1, 0xD9))) {
                        p++
                    }
                    if (width > 0 && p < end - 1) {
                        all.add(Inner(i, p + 2 - i, width, height))
                        i = p
                    }
                }
                i++
            }
            return all
        }

        /** The small JPEG that a JPEG carries in its first bytes, or null. */
        fun inside(d: ByteArray): ByteArray? {
            for (i in 4 until d.size - 3) {
                if (at(d, i, 0xFF) && at(d, i + 1, 0xD8) && at(d, i + 2, 0xFF)) {
                    for (j in i + 3 until d.size - 1) {
                        if (at(d, j, 0xFF) && at(d, j + 1, 0xD9)) {
                            return d.copyOfRange(i, j + 2)
                        }
                    }
                    return null
                }
            }
            return null
        }
    }
}
