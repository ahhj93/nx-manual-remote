package io.github.ahhj93.nxmanualremote.cam

import kotlin.jvm.JvmField
import kotlin.jvm.JvmStatic

/** One request per connection on a plain socket: the servers of the camera are very simple. */
object Http {
    internal const val CONNECT_MS = 4000
    private const val MAX = 32 * 1024 * 1024

    /** head: status line and headers. */
    class Reply internal constructor(@JvmField val status: Int, @JvmField val head: String, @JvmField val body: ByteArray) {
        fun ok(): Boolean = status / 100 == 2

        fun header(name: String): String = header(head, name)

        fun text(): String = utf8(body)
    }

    @JvmStatic
    @Throws(IOException::class)
    fun open(host: String, port: Int, readMs: Int): Socket = connect(host, port, CONNECT_MS, readMs)

    /** head: everything before the body, without the empty line. */
    internal fun ask(host: String, port: Int, head: String, body: String, readMs: Int): Reply = ask(open(host, port, readMs), head, body)

    /** The same on a connection that is already open, and that this closes. */
    internal fun ask(s: Socket, head: String, body: String): Reply {
        try {
            val all = bytes(head + "\r\n") + bytes(body)
            s.getOutputStream().write(all, 0, all.size)
            s.getOutputStream().flush()
            val from = s.getInputStream()
            val answer = readHead(from)
            val empty = head.startsWith("HEAD")
            return Reply(status(answer), answer, if (empty) ByteArray(0) else readBody(from, minOf(MAX.toLong(), length(answer)).toInt()))
        } finally {
            s.close()
        }
    }

    internal fun send(s: Socket, text: String) {
        val b = bytes(text)
        s.getOutputStream().write(b, 0, b.size)
        s.getOutputStream().flush()
    }

    /** Lines up to the first empty one, separated by \n. */
    @JvmStatic
    @Throws(IOException::class)
    fun readHead(from: InputStream): String {
        val b = StringBuilder()
        while (true) {
            val c = from.read()
            if (c < 0) {
                if (b.isEmpty()) {
                    throw IOException("no answer")
                }
                return b.toString()
            }
            if (c == '\r'.code) {
                continue
            }
            if (c == '\n'.code && (b.isEmpty() || b[b.length - 1] == '\n')) {
                if (b.isEmpty()) {
                    continue
                }
                return b.toString()
            }
            b.append(c.toChar())
            if (b.length > 16384) {
                throw IOException("answer without end")
            }
        }
    }

    /** length: -1 to read until the other side closes. */
    internal fun readBody(from: InputStream, length: Int): ByteArray {
        val out = Bytes(if (length > 0) minOf(length, MAX) else 4096)
        val buf = ByteArray(8192)
        var left = if (length < 0) MAX else minOf(length, MAX)
        while (left > 0) {
            val n = from.read(buf, 0, minOf(buf.size, left))
            if (n < 0) {
                break
            }
            out.write(buf, 0, n)
            left -= n
        }
        return out.all()
    }

    @JvmStatic
    fun status(head: String): Int {
        val p = head.take(200).cut(' ', '\n')
        return if (p.size > 1 && p[0].startsWith("HTTP/")) p[1].trimmed().toIntOrNull() ?: 0 else 0
    }

    /** -1 when it is not known. */
    internal fun length(head: String): Long = header(head, "Content-Length").toLongOrNull() ?: -1

    /** "" when it is not there. The camera also writes "Name : value". */
    internal fun header(head: String, name: String): String {
        for (line in head.cut('\n')) {
            val colon = line.indexOf(':')
            if (colon > 0 && line.substring(0, colon).trimmed().equals(name, ignoreCase = true)) {
                return line.substring(colon + 1).trimmed()
            }
        }
        return ""
    }

    @JvmStatic
    fun bytes(s: String): ByteArray = s.encodeToByteArray()

    internal fun utf8(b: ByteArray): String = b.decodeToString()

    internal class Address(val host: String, val port: Int, val path: String)

    /** The parts of "http://host:port/path". host, port: when it does not name them. */
    internal fun split(url: String, host: String, port: Int): Address {
        val s = url.trimmed()
        if (!s.startsWith("http://", ignoreCase = true)) {
            return Address(host, port, if (s.startsWith("/")) s else "/$s")
        }
        val slash = s.indexOf('/', 7)
        val place = if (slash < 0) s.substring(7) else s.substring(7, slash)
        val colon = place.indexOf(':')
        return Address(if (colon < 0) place else place.substring(0, colon), if (colon < 0) 80 else place.substring(colon + 1).toIntOrNull() ?: 80,
            if (slash < 0) "/" else s.substring(slash))
    }
}
