package io.github.ahhj93.nxmanualremote.cam

/*
 * All that this package needs from the system it runs on, and nothing else. On Android these
 * are the classes of Java.
 */

expect open class IOException : Exception {
    constructor()
    constructor(message: String?)
}

expect abstract class InputStream() {
    /** One byte, or -1 at the end. */
    abstract fun read(): Int

    /** How many were read, or -1 at the end. */
    open fun read(b: ByteArray, off: Int, len: Int): Int

    /** How many can be read at once without waiting, as far as it is known. */
    open fun available(): Int
}

expect abstract class OutputStream() {
    abstract fun write(b: Int)

    open fun write(b: ByteArray, off: Int, len: Int)

    open fun flush()

    open fun close()
}

expect open class Socket {
    open fun getInputStream(): InputStream

    open fun getOutputStream(): OutputStream

    /** How long read() waits. */
    open fun setSoTimeout(ms: Int)

    open fun close()
}

expect open class ServerSocket {
    open fun accept(): Socket

    open fun getLocalPort(): Int

    open fun isClosed(): Boolean

    open fun close()
}

internal class Datagram(val from: String, val data: ByteArray)

internal expect class Udp {
    fun send(b: ByteArray, host: String, port: Int)

    /** The next one, or null when none came in time. */
    fun receive(): Datagram?

    fun isClosed(): Boolean

    fun close()
}

/** A lock that the same thread can take again, and on which others can wait. */
internal expect class Monitor() {
    fun <T> hold(block: () -> T): T

    /** With the lock, which others can take meanwhile. Until wake(), or for that long. */
    fun pause(ms: Long)

    /** With the lock. */
    fun wake()
}

/** Without delay: each request is one small packet. */
internal expect fun connect(host: String, port: Int, connectMs: Int, readMs: Int): Socket

/** So that it can be read byte by byte. */
internal expect fun buffered(from: InputStream): InputStream

/** Whether nothing came in time, and the connection is still there. */
internal expect fun quiet(e: IOException): Boolean

/** How many bytes had to wait for a piece that the Wi-Fi lost, since the beginning. 0 when the system does not tell. */
internal expect fun Socket.late(): Long

/** port: 0 for any free one. */
internal expect fun serve(port: Int): ServerSocket

/** To ask everybody on the network of this address. receive() waits that long. */
internal expect fun udp(phone: String, waitMs: Int): Udp

/** To hear what is said to this group on the network of this address. */
internal expect fun hear(group: String, port: Int, phone: String): Udp

/** background: the app does not wait for it to end. */
internal expect fun inThread(name: String, background: Boolean, block: () -> Unit)

internal expect fun sleep(ms: Long)

/** Only to measure how long something takes. */
internal expect fun nanoTime(): Long

/** Milliseconds since 1970 of "2026:12:26 15:28:14" on the clock of the phone, or 0. */
internal expect fun localTime(date: String): Long

/** A whole file, or null when it cannot be read. */
internal expect fun readFile(path: String): String?

/** At once or not at all: what was there stays when this fails. */
internal expect fun writeFile(path: String, text: String): Boolean

/** Without spaces and control characters around it, as some cameras fill their texts with zeros. */
internal fun String.trimmed(): String = trim { it <= ' ' }

/** The parts between these letters. split() of Kotlin needs a more recent Android. */
internal fun String.cut(vararg at: Char): List<String> {
    val all = ArrayList<String>()
    var from = 0
    for (i in indices) {
        if (this[i] in at) {
            all.add(substring(from, i))
            from = i + 1
        }
    }
    all.add(substring(from))
    return all
}

/** Keeps what is written. */
internal class Bytes(size: Int = 4096) : OutputStream() {
    private var d = ByteArray(maxOf(size, 16))

    var size = 0
        private set

    private fun room(more: Int) {
        if (d.size - size < more) {
            d = d.copyOf(maxOf(d.size * 2, size + more))
        }
    }

    override fun write(b: Int) {
        room(1)
        d[size++] = b.toByte()
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        room(len)
        b.copyInto(d, size, off, off + len)
        size += len
    }

    fun all(): ByteArray = d.copyOf(size)

    fun clear() {
        size = 0
    }
}

/** Runs what it is given on one thread, in this order. */
internal class Worker(private val name: String) {
    private val lock = Monitor()
    private val jobs = ArrayList<() -> Unit>()
    private var started = false
    private var ending = false
    private var ended = false

    /** False after shutdown(). */
    fun execute(job: () -> Unit): Boolean = lock.hold {
        if (ending) {
            false
        } else {
            jobs.add(job)
            if (!started) {
                started = true
                inThread(name, true) { loop() }
            }
            lock.wake()
            true
        }
    }

    /** What it was already given is still done. */
    fun shutdown() {
        lock.hold {
            ending = true
            ended = ended || !started
            lock.wake()
        }
    }

    /** Waits for the end, at most that long. */
    fun await(ms: Long) {
        val end = nanoTime() + ms * 1000000
        lock.hold {
            while (!ended) {
                val left = (end - nanoTime()) / 1000000
                if (left <= 0) {
                    break
                }
                lock.pause(left)
            }
        }
    }

    private fun loop() {
        try {
            while (true) {
                val job = lock.hold {
                    while (jobs.isEmpty() && !ending) {
                        lock.pause(60000)
                    }
                    if (jobs.isEmpty()) null else jobs.removeAt(0)
                } ?: break
                job()
            }
        } finally {
            lock.hold {
                ended = true
                lock.wake()
            }
        }
    }
}
