package io.github.ahhj93.nxmanualremote.cam


/** Lets a file go through, and adds its position when it is a photo taken at a known place. */
class Tagger(private val out: OutputStream, private val places: Places) : OutputStream() {
    interface Places {
        /** date: when the photo says it was taken, "2026:12:26 15:28:14" or "". null when nothing is known. */
        fun at(date: String): Position?
    }

    /** The beginning, until there is enough of it. Then null. */
    private var head: ByteArray? = ByteArray(Gps.HEAD)
    private var n = 0

    @Throws(IOException::class)
    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

    @Throws(IOException::class)
    override fun write(b: ByteArray, off: Int, len: Int) {
        var from = off
        var left = len
        val h = head
        if (h != null) {
            val part = minOf(left, h.size - n)
            b.copyInto(h, n, from, from + part)
            n += part
            if (n < h.size) {
                return
            }
            end()
            from += part
            left -= part
        }
        out.write(b, from, left)
    }

    /** To be called when the file is complete. */
    @Throws(IOException::class)
    fun end() {
        val h = head ?: return
        head = null
        var tagged: ByteArray? = null
        try {
            val p = places.at(Exif(h.copyOf(n)).date())
            tagged = if (p == null) null else Gps.tag(h, n, p)
        } catch (e: RuntimeException) {
            Log.d("position: $e") // the photo as it is
        }
        out.write(tagged ?: h, 0, tagged?.size ?: n)
    }
}
