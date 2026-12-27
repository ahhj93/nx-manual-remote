package io.github.ahhj93.nxmanualremote.cam

import kotlin.concurrent.Volatile
import kotlin.jvm.JvmField

/**
 * The photos on the card of a camera in MobileLink mode, which shares them as any UPnP media
 * server does. One request at a time.
 */
class Album(private val contact: Contact) {
    class Item internal constructor(
        /** "SAM_0420.JPG" */
        @JvmField val name: String,
        /** "2026-12-24", with the time when the camera gives it, or "". */
        @JvmField val date: String,
        /** Bytes, or -1. */
        @JvmField val size: Long,
        @JvmField val type: String,
        internal val url: String,
        /** A small image of it, or null. */
        internal val small: String?
    ) {
        fun movie(): Boolean = type.startsWith("video/")
    }

    interface Listener {
        /** Some more, in the order of the camera. all: there is nothing else. Any thread. */
        fun found(more: List<Item>, all: Boolean)

        /** The list could not be read to the end. */
        fun failed(detail: String)

        fun gone(detail: String)
    }

    interface Copying {
        /** False to stop. */
        fun copied(bytes: Long): Boolean
    }

    /** Held during each request. */
    private val line = Monitor()

    @Volatile
    private var listener: Listener? = null

    @Volatile
    private var closed = false

    fun name(): String = contact.name()

    /** Reads the list, on a thread of its own. */
    fun start(l: Listener) {
        listener = l
        contact.watch(object : Contact.Listener {
            override fun told(values: Map<String, String>) {
            }

            override fun left(detail: String) {
                listener?.gone(detail)
            }
        })
        inThread("album", true) {
            try {
                list()
            } catch (e: IOException) {
                fail(e)
            } catch (e: RuntimeException) {
                fail(e)
            }
        }
    }

    private fun fail(e: Exception) {
        Log.d("album: $e")
        listener?.failed(e.message.toString())
    }

    /**
     * Asks the camera for its viewfinder, once it has answered the request before. Takes a
     * while. The contact then goes on without this album; or with it, when this is refused.
     */
    @Throws(IOException::class)
    fun change() {
        line.hold {
            contact.change(Contact.Mode.VIEWFINDER)
            closed = true
        }
        listener = null
    }

    fun close(goodbye: Boolean) {
        closed = true
        listener = null
        contact.giveUp()
        inThread("album end", false) { contact.close(goodbye) }
    }

    // ------------------------------------------------------------------------- list

    /** The folders can show the same photos sorted in several ways: each is kept once. */
    private fun list() {
        val seen = HashSet<String>()
        val folders = ArrayList<String>()
        folders.add("0")
        seen.add("0")
        var total = 0
        while (folders.isNotEmpty() && !closed) {
            val folder = folders.removeAt(0)
            var from = 0
            while (!closed) {
                val answer = line.hold { if (closed) null else browse(folder, from, if (seen.size == 1) TRIES else 1) } ?: return
                val items = ArrayList<Item>()
                var n = 0
                val result = Xml.text(answer, "Result")
                if (total == 0) {
                    Log.d("album: folder $folder, ${Xml.text(answer, "TotalMatches")} in it: " + result.take(1500).replace(BLANKS, " "))
                }
                if (result.isNotEmpty()) {
                    for (e in Xml.parse(result).children) {
                        n++
                        if (e.name == "container") {
                            val id = e.attribute("id")
                            if (id.isNotEmpty() && seen.add(id)) {
                                folders.add(id)
                            }
                        } else if (e.name == "item") {
                            val i = item(e)
                            if (i != null && seen.add(i.url)) {
                                items.add(i)
                            }
                        }
                    }
                }
                total += items.size
                if (items.isNotEmpty()) {
                    listener?.found(items, false)
                }
                from += n
                if (n == 0 || from >= number(Xml.text(answer, "TotalMatches"), if (n < PAGE) 0 else Int.MAX_VALUE)) {
                    break
                }
            }
        }
        Log.d("album: $total files")
        listener?.found(ArrayList(), true)
    }

    private fun browse(folder: String, from: Int, tries: Int): Element {
        var left = tries
        while (true) {
            try {
                return contact.call("Browse", READ_MS, "ObjectID", folder, "BrowseFlag", "BrowseDirectChildren", "Filter", "*",
                    "StartingIndex", from.toString(), "RequestedCount", PAGE.toString(), "SortCriteria", "")
            } catch (e: IOException) {
                Log.d("album: $e")
                if (--left <= 0 || closed) {
                    throw e
                }
                sleep(AGAIN_MS)
            }
        }
    }

    // ------------------------------------------------------------------------ files

    /** A small JPEG of the photo, or null when the camera has none. */
    @Throws(IOException::class)
    fun thumbnail(i: Item): ByteArray? {
        val out = Bytes()
        if (i.small != null) {
            read(i.small, out, 4 * 1024 * 1024, null)
            return out.all()
        }
        if (i.type != "image/jpeg") {
            return null
        }
        read(i.url, out, START_OF_FILE, null)
        return Photo.inside(out.all())
    }

    /** How many files will be copied: the camera can show it. */
    fun announce(files: Int) {
        if (contact.can("SetTotalCopyItems")) {
            try {
                line.hold { contact.call("SetTotalCopyItems", Contact.READ_MS, "TotalNumber", files.toString()) }
            } catch (e: IOException) {
                Log.d("album: $e")
            }
        }
    }

    /** Copies the whole file. Returns the number of bytes. */
    @Throws(IOException::class)
    fun copy(i: Item, out: OutputStream, copying: Copying?): Long {
        val t = nanoTime()
        val n = read(i.url, out, Long.MAX_VALUE, copying)
        val ms = maxOf(1, (nanoTime() - t) / 1000000)
        Log.d("copied: ${i.name}, ${n / 1024} KB in $ms ms, ${n / ms} KB/s")
        return n
    }

    private fun read(url: String, out: OutputStream, most: Long, copying: Copying?): Long = line.hold {
        if (closed) {
            throw IOException("closed")
        }
        val at = Http.split(url, contact.host, 80)
        val s = Http.open(at.host, at.port, READ_MS)
        try {
            Http.send(s, "GET ${at.path} HTTP/1.0\r\nHost: ${at.host}:${at.port}\r\nConnection: close\r\n\r\n")
            val from = s.getInputStream()
            val head = Http.readHead(from)
            if (Http.status(head) / 100 != 2) {
                throw IOException("${at.path}: HTTP ${Http.status(head)}")
            }
            val length = Http.length(head)
            val b = ByteArray(65536)
            var total = 0L
            while (total < most && (length < 0 || total < length)) {
                val n = from.read(b, 0, b.size)
                if (n < 0) {
                    break
                }
                out.write(b, 0, n)
                total += n
                if (copying != null && !copying.copied(total)) {
                    throw IOException("stopped")
                }
            }
            if (total < minOf(length, most)) {
                throw IOException("${at.path}: $total bytes of $length")
            }
            total
        } finally {
            s.close()
        }
    }

    private companion object {
        const val PAGE = 100
        /** Enough for the small image that a JPEG carries. */
        const val START_OF_FILE = 96L * 1024
        const val READ_MS = 30000
        /** The camera may still be reading its card. */
        const val TRIES = 5
        const val AGAIN_MS = 1500L

        val BLANKS = Regex("\\s+")
        val FORBIDDEN = Regex("[\\\\/:*?\"<>|]")
        val LETTERS = Regex("[A-Za-z0-9]+")

        /** Each version of a photo is a "res": the largest is the file itself. */
        fun item(e: Element): Item? {
            var url: String? = null
            var type = ""
            var small: String? = null
            var size = -1L
            var largest = -2L
            var smallest = Long.MAX_VALUE
            for (r in Xml.all(e, "res")) {
                val address = Xml.text(r)
                if (address.isEmpty()) {
                    continue
                }
                val info = r.attribute("protocolInfo")
                val mime = info.cut(':').getOrElse(2) { "" }.lowercase()
                val bytes = number(r.attribute("size"), -1).toLong()
                val pixels = pixels(r.attribute("resolution"))
                val tiny = info.contains("JPEG_TN")
                val reduced = tiny || info.contains("JPEG_SM") || info.contains("DLNA.ORG_CI=1")
                val rank = if (reduced) -1 else maxOf(bytes, pixels, 0)
                if (rank > largest) {
                    largest = rank
                    url = address
                    type = mime
                    size = bytes
                }
                if (mime.startsWith("image/") && (reduced || pixels in 1 until 1000000)) {
                    val weight = if (tiny) 0 else if (pixels > 0) pixels else if (bytes > 0) bytes else 1000000
                    if (weight < smallest) {
                        smallest = weight
                        small = address
                    }
                }
            }
            if (url == null) {
                return null
            }
            val title = Xml.text(e, "title")
            val file = url.substring(url.lastIndexOf('/') + 1).substringBefore('?')
            val extension = extension(title).ifEmpty { extension(file).ifEmpty { extensionOf(type) } }
            val name = if (title.isEmpty()) file else if (extension(title).isNotEmpty()) title else title + extension
            if (type.isEmpty() || type == "*") {
                type = type(name)
            }
            return Item(name.replace(FORBIDDEN, "_"), Xml.text(e, "date"), size, type, url, if (url == small) null else small)
        }

        fun extension(file: String): String {
            val dot = file.lastIndexOf('.')
            return if (dot > 0 && file.length - dot <= 5 && LETTERS.matches(file.substring(dot + 1))) file.substring(dot) else ""
        }

        fun extensionOf(type: String): String =
            if (type == "video/mp4") ".MP4" else if (type.startsWith("video/")) ".AVI" else if (type.contains("srw")) ".SRW" else ".JPG"

        fun type(name: String): String {
            val s = name.lowercase()
            return if (s.endsWith(".mp4")) "video/mp4" else if (s.endsWith(".avi")) "video/avi" else if (s.endsWith(".mov")) "video/quicktime"
                else if (s.endsWith(".srw")) "image/x-samsung-srw" else "image/jpeg"
        }

        fun pixels(resolution: String): Long {
            val s = resolution.cut('x', 'X')
            return if (s.size == 2) number(s[0], 0) * number(s[1], 0).toLong() else 0
        }

        fun number(s: String, otherwise: Int): Int = s.trimmed().toLongOrNull()?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt() ?: otherwise
    }
}
