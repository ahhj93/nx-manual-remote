package io.github.ahhj93.nxmanualremote.cam

import kotlin.jvm.JvmField

/**
 * A JPEG read from the camera after it was taken.
 *
 * name: "SAM_8842.JPG"
 */
class Photo private constructor(@JvmField val name: String, @JvmField val data: ByteArray) {
    /** Degrees to turn it clockwise. */
    @JvmField
    val rotation: Int
    /** As the camera writes them, "1/125", "F4.0" and "400", or "" when the photo does not say. */
    @JvmField
    val shutter: String
    @JvmField
    val aperture: String
    @JvmField
    val iso: String
    /** "2026:12:26 15:28:14", by the clock of the camera, or "". */
    @JvmField
    val date: String

    init {
        val x = Exif(data)
        rotation = x.rotation()
        shutter = x.shutter()
        aperture = x.aperture()
        iso = x.iso()
        date = x.date()
        Log.d("photo: $shutter $aperture ISO $iso")
    }

    internal companion object {
        private const val MAX = 40 * 1024 * 1024
        private const val READ_MS = 4000
        /** The live view only comes back after the photo. */
        private const val LIMIT_MS = 25000L
        private val SMALL = Regex("(\\.[A-Z]+)?_SM$")

        private fun at(d: ByteArray, i: Int, v: Int): Boolean = d[i].toInt() and 0xFF == v

        /** small: this camera only sends a small copy. */
        fun download(url: String, small: Boolean): Photo {
            val end = nanoTime() + LIMIT_MS * 1000000
            var first: IOException? = null // the first address is the one to name
            // the camera needs a moment to write the file
            for (round in 0 until 6) {
                if (nanoTime() >= end) {
                    break
                }
                sleep(round * 600L)
                for (address in addresses(url, small)) {
                    try {
                        return read(address, end)
                    } catch (e: IOException) {
                        Log.d("photo: ${e.message}")
                        first = first ?: e
                    }
                }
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

        private fun read(address: String, end: Long): Photo {
            val at = Http.split(address, "", 80)
            val name = at.path.substring(at.path.lastIndexOf('/') + 1)
            val s = Http.open(at.host, at.port, READ_MS)
            try {
                Http.send(s, "GET ${at.path} HTTP/1.0\r\nHost: ${at.host}:${at.port}\r\nConnection: close\r\n\r\n")
                val from = s.getInputStream()
                val head = Http.readHead(from)
                if (Http.status(head) / 100 != 2) {
                    throw IOException("$name: HTTP ${Http.status(head)}")
                }
                val length = minOf(MAX.toLong(), Http.length(head)).toInt()
                val out = Bytes(if (length in 1 until MAX) length else 1 shl 20)
                val buf = ByteArray(32768)
                val t = nanoTime()
                while (true) {
                    val n = from.read(buf, 0, buf.size)
                    if (n < 0) {
                        break
                    }
                    out.write(buf, 0, n)
                    if (out.size == length) {
                        break
                    }
                    if (out.size > MAX || nanoTime() > end) {
                        throw IOException("$name: too slow, ${out.size / 1024} KB")
                    }
                }
                val d = out.all()
                Log.d("photo: $name, ${d.size / 1024} KB in ${(nanoTime() - t) / 1000000} ms")
                if (length > 0 && d.size < length) {
                    throw IOException("$name: ${d.size} bytes of $length")
                }
                if (d.size < 4 || !at(d, 0, 0xFF) || !at(d, 1, 0xD8)) {
                    throw IOException("$name: not a JPEG")
                }
                val file = name.uppercase()
                // the photo itself stays in the camera: its copy does not take its name
                return Photo(if (file.endsWith("_SM")) file.replace(SMALL, "") + "_SMALL.JPG" else file, d)
            } finally {
                s.close()
            }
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
