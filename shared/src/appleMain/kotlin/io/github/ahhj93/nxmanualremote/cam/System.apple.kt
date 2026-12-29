@file:OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class, BetaInteropApi::class)

package io.github.ahhj93.nxmanualremote.cam

import kotlin.concurrent.Volatile
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.createCleaner
import kotlin.time.TimeSource
import kotlinx.cinterop.Arena
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.autoreleasepool
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.toLong
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.Foundation.NSQualityOfServiceUserInitiated
import platform.Foundation.NSThread
import platform.posix.AF_INET
import platform.posix.EAGAIN
import platform.posix.EINPROGRESS
import platform.posix.EINTR
import platform.posix.F_GETFL
import platform.posix.F_SETFL
import platform.posix.IPPROTO_ICMP
import platform.posix.IPPROTO_IP
import platform.posix.IPPROTO_TCP
import platform.posix.IP_ADD_MEMBERSHIP
import platform.posix.IP_MULTICAST_IF
import platform.posix.O_NONBLOCK
import platform.posix.POLLIN
import platform.posix.POLLOUT
import platform.posix.SHUT_RDWR
import platform.posix.SOCK_DGRAM
import platform.posix.SOCK_STREAM
import platform.posix.SOL_SOCKET
import platform.posix.SO_ERROR
import platform.posix.SO_NOSIGPIPE
import platform.posix.SO_REUSEADDR
import platform.posix.SO_REUSEPORT
import platform.posix.TCP_NODELAY
import platform.posix.errno
import platform.posix.fclose
import platform.posix.fcntl
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fwrite
import platform.posix.getsockname
import platform.posix.getsockopt
import platform.posix.in_addr
import platform.posix.ip_mreq
import platform.posix.memset
import platform.posix.mktime
import platform.posix.poll
import platform.posix.pollfd
import platform.posix.pthread_cond_broadcast
import platform.posix.pthread_cond_destroy
import platform.posix.pthread_cond_init
import platform.posix.pthread_cond_t
import platform.posix.pthread_cond_timedwait_relative_np
import platform.posix.pthread_cond_wait
import platform.posix.pthread_mutex_destroy
import platform.posix.pthread_mutex_init
import platform.posix.pthread_mutex_lock
import platform.posix.pthread_mutex_t
import platform.posix.pthread_mutex_unlock
import platform.posix.pthread_self
import platform.posix.recv
import platform.posix.recvfrom
import platform.posix.rename
import platform.posix.sendto
import platform.posix.setsockopt
import platform.posix.shutdown
import platform.posix.sockaddr_in
import platform.posix.socket
import platform.posix.socklen_tVar
import platform.posix.strerror
import platform.posix.timespec
import platform.posix.tm
import platform.posix.accept as acceptOn
import platform.posix.bind as bindTo
import platform.posix.close as closeFile
import platform.posix.connect as connectTo
import platform.posix.listen as listenOn
import platform.posix.send as sendOn

/*
 * For the iPhone, and for the Mac that runs the tests: the sockets, threads and files of the
 * system, behaving like those of Java, from which the shared code comes.
 */

actual open class IOException actual constructor(message: String?) : Exception(message) {
    actual constructor() : this(null)
}

/** Nothing came in time. The connection is still there. */
internal class Quiet(message: String) : IOException(message)

actual abstract class InputStream actual constructor() {
    actual abstract fun read(): Int

    actual open fun read(b: ByteArray, off: Int, len: Int): Int {
        for (i in 0 until len) {
            val c = read()
            if (c < 0) {
                return if (i == 0) -1 else i
            }
            b[off + i] = c.toByte()
        }
        return len
    }

    actual open fun available(): Int = 0
}

actual abstract class OutputStream actual constructor() {
    actual abstract fun write(b: Int)

    actual open fun write(b: ByteArray, off: Int, len: Int) {
        for (i in off until off + len) {
            write(b[i].toInt())
        }
    }

    actual open fun flush() {
    }

    actual open fun close() {
    }
}

private fun failure(what: String, error: Int): IOException = IOException("$what: ${strerror(error)?.toKString() ?: error}")

/**
 * From tcp.h of Apple: "always ack every other packet". Without it, once a stream runs well the
 * system only answers now and then, and a camera that waits for this sends its images by bursts.
 */
private const val TCP_SENDMOREACKS = 0x103

/** From tcp.h too: what the system knows of a connection. */
private const val TCP_CONNECTION_INFO = 0x106

/** From socket.h: the kind of traffic, here "responsive multimedia", for which the Wi-Fi of the phone should not take breaks. */
private const val SO_NET_SERVICE_TYPE = 0x1116
private const val NET_SERVICE_TYPE_RV = 5
/** A voice: what waits the least. */
private const val NET_SERVICE_TYPE_VO = 4

/** received: bytes in all. late: those among them that had to wait for a lost piece. */
internal class Traffic(val received: Long, val late: Long)

/** The other order of the two bytes: that of the network. */
private fun swapped(port: Int): UShort = ((port and 0xFF shl 8) or (port shr 8 and 0xFF)).toUShort()

/** "192.168.107.1" as the system wants it. The cameras give no names. */
private fun number(host: String): UInt {
    val parts = host.cut('.').map { it.toIntOrNull() ?: -1 }
    if (parts.size != 4 || parts.any { it !in 0..255 }) {
        throw IOException("not an address: $host")
    }
    return (parts[0] or (parts[1] shl 8) or (parts[2] shl 16) or (parts[3] shl 24)).toUInt()
}

internal fun text(address: UInt): String = (0..3).joinToString(".") { (address shr (8 * it) and 0xFFu).toString() }

private fun sockaddr_in.set(host: String, port: Int) {
    memset(ptr, 0, sizeOf<sockaddr_in>().convert())
    sin_len = sizeOf<sockaddr_in>().convert()
    sin_family = AF_INET.convert()
    sin_port = swapped(port)
    sin_addr.s_addr = number(host)
}

/**
 * A socket of the system. Another thread may close it while one waits for it. Its number is
 * given back once nobody uses it any more, as the system gives the same one to the next socket.
 */
internal class Handle(private val fd: Int, what: String) {
    private val lock = Monitor()
    private var users = 0
    @Volatile
    private var closed = false

    init {
        if (fd < 0) {
            throw failure(what, errno)
        }
        fcntl(fd, F_SETFL, fcntl(fd, F_GETFL) or O_NONBLOCK)
        // an error when the other end is gone, not the end of the app
        option(SOL_SOCKET, SO_NOSIGPIPE)
    }

    fun closed(): Boolean = closed

    fun close() = lock.hold {
        if (!closed) {
            closed = true
            shutdown(fd, SHUT_RDWR)
            if (users == 0) {
                closeFile(fd)
            }
        }
    }

    private fun <T> using(block: () -> T): T {
        lock.hold {
            if (closed) {
                throw IOException("socket closed")
            }
            users++
        }
        try {
            return block()
        } finally {
            lock.hold {
                users--
                if (closed && users == 0) {
                    closeFile(fd)
                }
            }
        }
    }

    /** Until there is something to do, at most that long, or for ever with 0. False when nothing came. */
    private fun ready(events: Int, ms: Int): Boolean {
        val end = nanoTime() + ms * 1000000L
        while (true) {
            if (closed) {
                throw IOException("socket closed")
            }
            val left = if (ms == 0) SLICE_MS else maxOf(0, minOf(SLICE_MS, (end - nanoTime()) / 1000000))
            val n = memScoped {
                val p = alloc<pollfd>()
                p.fd = fd
                p.events = events.convert()
                p.revents = 0
                if (poll(p.ptr, 1u, left.toInt()) < 0) -errno else p.revents.toInt()
            }
            if (n > 0) {
                return true
            }
            if (n < 0 && n != -EINTR) {
                throw failure("poll", -n)
            }
            if (left == 0L) {
                return false
            }
        }
    }

    /** What the system answers, 0 or more. It answers a negative number for an error, and again when it has to wait. */
    private fun again(what: String, events: Int, ms: Int, block: () -> Int): Int = using {
        var n = block()
        while (n < 0) {
            if (n == -EAGAIN) {
                if (!ready(events, ms)) {
                    throw Quiet("$what: nothing for $ms ms")
                }
            } else if (n != -EINTR) {
                throw failure(what, -n)
            }
            n = block()
        }
        n
    }

    fun option(level: Int, name: Int, value: Int = 1) = memScoped {
        val on = alloc<IntVar>()
        on.value = value
        setsockopt(fd, level, name, on.ptr, sizeOf<IntVar>().convert()) == 0
    }

    fun bind(host: String, port: Int) = memScoped {
        val a = alloc<sockaddr_in>()
        a.set(host, port)
        if (bindTo(fd, a.ptr.reinterpret(), sizeOf<sockaddr_in>().convert()) != 0) {
            throw failure("bind to $host:$port", errno)
        }
    }

    fun traffic(): Traffic? = using {
        val b = ByteArray(256)
        val got = memScoped {
            val size = alloc<socklen_tVar>()
            size.value = b.size.convert()
            if (b.usePinned { getsockopt(fd, IPPROTO_TCP, TCP_CONNECTION_INFO, it.addressOf(0), size.ptr) } == 0) size.value.toInt() else 0
        }

        fun long(at: Int): Long = (7 downTo 0).fold(0L) { sum, i -> sum shl 8 or (b[at + i].toLong() and 0xFF) }
        // struct tcp_connection_info: 14 numbers of 4 bytes, then packets and bytes of 8
        if (got < 104) null else Traffic(long(88), long(96))
    }

    fun port(): Int = memScoped {
        val a = alloc<sockaddr_in>()
        val size = alloc<socklen_tVar>()
        size.value = sizeOf<sockaddr_in>().convert()
        if (getsockname(fd, a.ptr.reinterpret(), size.ptr) == 0) swapped(a.sin_port.toInt()).toInt() else -1
    }

    fun connect(host: String, port: Int, ms: Int) = using {
        memScoped {
            val a = alloc<sockaddr_in>()
            a.set(host, port)
            if (connectTo(fd, a.ptr.reinterpret(), sizeOf<sockaddr_in>().convert()) != 0) {
                val e = errno
                if (e != EINPROGRESS && e != EINTR) {
                    throw failure("connect to $host:$port", e)
                }
                if (!ready(POLLOUT, ms)) {
                    throw IOException("connect to $host:$port: no answer in $ms ms")
                }
                val result = alloc<IntVar>()
                val size = alloc<socklen_tVar>()
                size.value = sizeOf<IntVar>().convert()
                getsockopt(fd, SOL_SOCKET, SO_ERROR, result.ptr, size.ptr)
                if (result.value != 0) {
                    throw failure("connect to $host:$port", result.value)
                }
            }
        }
    }

    fun listen() {
        if (listenOn(fd, 50) != 0) {
            throw failure("listen", errno)
        }
    }

    fun accept(): Handle = Handle(again("accept", POLLIN, 0) {
        val n = acceptOn(fd, null, null)
        if (n < 0) -errno else n
    }, "accept")

    /** 0 when the other end closed it. */
    fun receive(b: ByteArray, off: Int, len: Int, ms: Int): Int {
        val got = again("receive", POLLIN, ms) {
            b.usePinned {
                val n = recv(fd, it.addressOf(off), len.convert(), 0)
                if (n < 0) -errno else n.toInt()
            }
        }
        if (got == 0 && closed) {
            throw IOException("socket closed")
        }
        return got
    }

    fun send(b: ByteArray, off: Int, len: Int) {
        var done = 0
        while (done < len) {
            done += again("send", POLLOUT, 0) {
                b.usePinned {
                    val n = sendOn(fd, it.addressOf(off + done), (len - done).convert(), 0)
                    if (n < 0) -errno else n.toInt()
                }
            }
        }
    }

    fun send(b: ByteArray, host: String, port: Int) {
        again("send to $host:$port", POLLOUT, 0) {
            memScoped {
                val a = alloc<sockaddr_in>()
                a.set(host, port)
                b.usePinned {
                    val n = sendto(fd, it.addressOf(0), b.size.convert(), 0, a.ptr.reinterpret(), sizeOf<sockaddr_in>().convert())
                    if (n < 0) -errno else n.toInt()
                }
            }
        }
    }

    /** null when none came in time. */
    fun datagram(b: ByteArray, ms: Int): Datagram? = using {
        var found: Datagram? = null
        while (found == null && ready(POLLIN, ms)) {
            memScoped {
                val a = alloc<sockaddr_in>()
                val size = alloc<socklen_tVar>()
                size.value = sizeOf<sockaddr_in>().convert()
                val n = b.usePinned {
                    val got = recvfrom(fd, it.addressOf(0), b.size.convert(), 0, a.ptr.reinterpret(), size.ptr)
                    if (got < 0) -errno else got.toInt()
                }
                if (n >= 0) {
                    found = Datagram(text(a.sin_addr.s_addr), b.copyOf(n))
                } else if (n != -EAGAIN && n != -EINTR) {
                    throw failure("receive", -n)
                }
            }
        }
        found
    }

    /** What is sent to a group goes out on the network of this address. */
    fun groupsOn(phone: String) = memScoped {
        val a = alloc<in_addr>()
        a.s_addr = number(phone)
        setsockopt(fd, IPPROTO_IP, IP_MULTICAST_IF, a.ptr, sizeOf<in_addr>().convert())
        Unit
    }

    fun join(group: String, phone: String) = memScoped {
        val m = alloc<ip_mreq>()
        m.imr_multiaddr.s_addr = number(group)
        m.imr_interface.s_addr = number(phone)
        if (setsockopt(fd, IPPROTO_IP, IP_ADD_MEMBERSHIP, m.ptr, sizeOf<ip_mreq>().convert()) != 0) {
            throw failure("join $group", errno)
        }
    }

    private companion object {
        /** How long a thread that waits may take to see that its socket was closed. */
        const val SLICE_MS = 100L
    }
}

actual open class Socket private constructor(private val handle: Handle) {
    @Volatile
    private var waits = 0
    private val input = Input()
    private val output = Output()

    actual open fun getInputStream(): InputStream = input

    actual open fun getOutputStream(): OutputStream = output

    actual open fun setSoTimeout(ms: Int) {
        waits = ms
    }

    actual open fun close() = handle.close()

    internal fun traffic(): Traffic? = try {
        handle.traffic()
    } catch (e: IOException) {
        null
    }

    /** With a buffer: the head of an answer is read byte by byte. */
    private inner class Input : InputStream() {
        private val kept = ByteArray(16384)
        private var at = 0
        private var end = 0

        private fun fill(): Boolean {
            at = 0
            end = 0
            end = handle.receive(kept, 0, kept.size, waits)
            return end > 0
        }

        override fun read(): Int = if (at < end || fill()) kept[at++].toInt() and 0xFF else -1

        override fun available(): Int = end - at

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len <= 0) {
                return 0
            }
            if (at == end) {
                if (len >= kept.size) {
                    val n = handle.receive(b, off, len, waits)
                    return if (n == 0) -1 else n
                }
                if (!fill()) {
                    return -1
                }
            }
            val n = minOf(len, end - at)
            kept.copyInto(b, off, at, at + n)
            at += n
            return n
        }
    }

    private inner class Output : OutputStream() {
        override fun write(b: Int) = handle.send(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) = handle.send(b, off, len)

        override fun close() = handle.close()
    }

    internal companion object {
        internal fun open(host: String, port: Int, connectMs: Int, readMs: Int): Socket {
            val h = Handle(socket(AF_INET, SOCK_STREAM, 0), "socket")
            try {
                h.option(IPPROTO_TCP, TCP_NODELAY)
                h.option(SOL_SOCKET, SO_NET_SERVICE_TYPE, NET_SERVICE_TYPE_RV)
                if (!h.option(IPPROTO_TCP, TCP_SENDMOREACKS)) {
                    Log.d("socket: no early answers, " + (strerror(errno)?.toKString() ?: ""))
                }
                h.connect(host, port, connectMs)
            } catch (e: IOException) {
                h.close()
                throw e
            }
            val s = Socket(h)
            s.setSoTimeout(readMs)
            return s
        }

        internal fun from(server: ServerSocket): Socket = Socket(server.next())
    }
}

actual open class ServerSocket internal constructor(port: Int) {
    private val handle = Handle(socket(AF_INET, SOCK_STREAM, 0), "socket")

    init {
        try {
            handle.option(SOL_SOCKET, SO_REUSEADDR)
            handle.bind("0.0.0.0", port)
            handle.listen()
        } catch (e: IOException) {
            handle.close()
            throw e
        }
    }

    internal fun next(): Handle = handle.accept()

    actual open fun accept(): Socket = Socket.from(this)

    actual open fun getLocalPort(): Int = handle.port()

    actual open fun isClosed(): Boolean = handle.closed()

    actual open fun close() = handle.close()
}

internal actual class Udp(private val waits: Int) {
    private val handle = Handle(socket(AF_INET, SOCK_DGRAM, 0), "socket")
    private val data = ByteArray(4096)

    fun ask(phone: String) = orClose {
        handle.bind(phone, 0)
        handle.groupsOn(phone)
    }

    fun hear(group: String, port: Int, phone: String) = orClose {
        handle.option(SOL_SOCKET, SO_REUSEADDR)
        handle.option(SOL_SOCKET, SO_REUSEPORT)
        handle.bind("0.0.0.0", port)
        handle.join(group, phone)
    }

    private fun orClose(block: () -> Unit): Udp {
        try {
            block()
            return this
        } catch (e: IOException) {
            handle.close()
            throw e
        }
    }

    actual fun send(b: ByteArray, host: String, port: Int) = handle.send(b, host, port)

    actual fun receive(): Datagram? = handle.datagram(data, waits)

    actual fun isClosed(): Boolean = handle.closed()

    actual fun close() = handle.close()
}

private class SystemLock {
    private val memory = Arena()
    val mutex = memory.alloc<pthread_mutex_t>().ptr
    val woken = memory.alloc<pthread_cond_t>().ptr

    init {
        pthread_mutex_init(mutex, null)
        pthread_cond_init(woken, null)
    }

    fun free() {
        pthread_cond_destroy(woken)
        pthread_mutex_destroy(mutex)
        memory.clear()
    }
}

internal actual class Monitor actual constructor() {
    private val system = SystemLock()
    @Suppress("unused")
    private val cleaner = createCleaner(system) { it.free() }
    /** The thread that has it. Another one never finds itself here. */
    @Volatile
    private var owner = 0L
    /** How many times it has it. */
    private var depth = 0

    actual fun <T> hold(block: () -> T): T {
        val me = pthread_self().toLong()
        if (owner != me) {
            pthread_mutex_lock(system.mutex)
            owner = me
        }
        depth++
        try {
            return block()
        } finally {
            if (--depth == 0) {
                owner = 0
                pthread_mutex_unlock(system.mutex)
            }
        }
    }

    actual fun pause(ms: Long) {
        val me = owner
        val times = depth
        owner = 0
        depth = 0
        if (ms <= 0) {
            pthread_cond_wait(system.woken, system.mutex)
        } else {
            memScoped {
                val t = alloc<timespec>()
                t.tv_sec = ms / 1000
                t.tv_nsec = ms % 1000 * 1000000
                pthread_cond_timedwait_relative_np(system.woken, system.mutex, t.ptr)
            }
        }
        owner = me
        depth = times
    }

    actual fun wake() {
        pthread_cond_broadcast(system.woken)
    }
}

internal actual fun connect(host: String, port: Int, connectMs: Int, readMs: Int): Socket = Socket.open(host, port, connectMs, readMs)

/** A socket here already has its buffer. */
internal actual fun buffered(from: InputStream): InputStream = from

internal actual fun quiet(e: IOException): Boolean = e is Quiet

internal actual fun Socket.late(): Long = traffic()?.late ?: 0

internal actual fun serve(port: Int): ServerSocket = ServerSocket(port)

internal actual fun udp(phone: String, waitMs: Int): Udp = Udp(waitMs).ask(phone)

/** On an iPhone, only with the permission that Apple gives to some apps for this. */
internal actual fun hear(group: String, port: Int, phone: String): Udp = Udp(0).hear(group, port, phone)

/** background makes no difference: the system decides when an app ends. */
internal actual fun inThread(name: String, background: Boolean, block: () -> Unit) {
    val t = NSThread { autoreleasepool { block() } }
    t.setName(name)
    t.setQualityOfService(NSQualityOfServiceUserInitiated)
    t.start()
}

internal actual fun sleep(ms: Long) {
    if (ms > 0) {
        NSThread.sleepForTimeInterval(ms / 1000.0)
    }
}

private val start = TimeSource.Monotonic.markNow()

/** From one hour on, as 0 stands for "long ago" in some places. */
internal actual fun nanoTime(): Long = 3600000000000L + start.elapsedNow().inWholeNanoseconds

internal actual fun localTime(date: String): Long {
    val n = date.trimmed().cut(' ', ':').map { it.toIntOrNull() ?: return 0 }
    if (n.size != 6) {
        return 0
    }
    return memScoped {
        val t = alloc<tm>()
        memset(t.ptr, 0, sizeOf<tm>().convert())
        t.tm_year = n[0] - 1900
        t.tm_mon = n[1] - 1
        t.tm_mday = n[2]
        t.tm_hour = n[3]
        t.tm_min = n[4]
        t.tm_sec = n[5]
        t.tm_isdst = -1 // the system knows whether it was summer time
        maxOf(0, mktime(t.ptr) * 1000)
    }
}

internal actual fun readFile(path: String): String? {
    val f = fopen(path, "rb") ?: return null
    try {
        val all = Bytes()
        val b = ByteArray(8192)
        while (true) {
            val n = b.usePinned { fread(it.addressOf(0), 1u, b.size.convert(), f) }.toInt()
            if (n <= 0) {
                return all.all().decodeToString()
            }
            all.write(b, 0, n)
        }
    } finally {
        fclose(f)
    }
}

internal actual fun writeFile(path: String, text: String): Boolean {
    val f = fopen("$path.part", "wb") ?: return false
    val b = text.encodeToByteArray()
    val all = b.isEmpty() || b.usePinned { fwrite(it.addressOf(0), 1u, b.size.convert(), f) }.toInt() == b.size
    return fclose(f) == 0 && all && rename("$path.part", path) == 0
}

/**
 * Asks the camera for a sign of life many times a second. An iPhone lets its radio rest between
 * two images, or leaves the network for a moment to look for other devices, and what the camera
 * sends meanwhile can be lost. It rests less when something is always on its way. The answers
 * also tell when the radio was away: this is what the journal gets of it.
 */
internal class Echo(private val host: String) {
    private val handle = Handle(socket(AF_INET, SOCK_DGRAM, IPPROTO_ICMP), "socket").apply { option(SOL_SOCKET, SO_NET_SERVICE_TYPE, NET_SERVICE_TYPE_VO) }
    private val id = (nanoTime() / 1000).toInt() and 0xFFFF
    /** By number, over the last ones: when it was asked, and after how many ms it was answered, or -1. */
    private val asked = LongArray(SIZE)
    private val waits = IntArray(SIZE)

    @Volatile
    var answers = 0
        private set

    fun start() = inThread("echo", true) {
        try {
            run()
        } catch (e: IOException) {
            if (!handle.closed()) {
                Log.d("echo: ${e.message}")
            }
        }
    }

    fun close() = handle.close()

    private fun run() {
        val b = ByteArray(256)
        var n = 0
        var refused = 0
        var next = nanoTime()
        while (!handle.closed()) {
            asked[n % SIZE] = nanoTime()
            waits[n % SIZE] = -1
            try {
                handle.send(question(n), host, 0)
            } catch (e: IOException) {
                if (handle.closed() || ++refused > SIZE) {
                    throw e
                }
            }
            n++
            next = maxOf(next + EVERY_MS * 1000000L, nanoTime())
            var left = EVERY_MS
            while (left > 0) {
                val d = handle.datagram(b, left) ?: break
                answered(d.data)
                left = ((next - nanoTime()) / 1000000).toInt()
            }
            if (n % REPORT == LATE && n > REPORT) {
                report(n - LATE - REPORT)
            }
        }
    }

    private fun question(n: Int): ByteArray {
        val b = ByteArray(16)
        b[0] = 8 // an echo is asked for
        b[4] = (id shr 8).toByte()
        b[5] = id.toByte()
        b[6] = (n shr 8).toByte()
        b[7] = n.toByte()
        var sum = 0
        for (i in b.indices step 2) {
            sum += (b[i].toInt() and 0xFF shl 8) or (b[i + 1].toInt() and 0xFF)
        }
        sum = (sum shr 16) + (sum and 0xFFFF)
        sum = (sum + (sum shr 16)).inv()
        b[2] = (sum shr 8).toByte()
        b[3] = sum.toByte()
        return b
    }

    private fun answered(d: ByteArray) {
        fun u8(i: Int): Int = d[i].toInt() and 0xFF
        // the system leaves the header of the packet before it
        val at = if (d.isNotEmpty() && u8(0) shr 4 == 4) (u8(0) and 15) * 4 else 0
        if (d.size < at + 8 || u8(at) != 0 || (u8(at + 4) shl 8 or u8(at + 5)) != id) {
            return
        }
        val i = (u8(at + 6) shl 8 or u8(at + 7)) % SIZE // 65536 is a multiple of SIZE
        if (waits[i] < 0) {
            waits[i] = ((nanoTime() - asked[i]) / 1000000).toInt()
            answers++
        }
    }

    /** From this number on. A run of questions that were lost, or answered late, tells that the radio was away. */
    private fun report(from: Int) {
        val good = ArrayList<Int>()
        val starts = ArrayList<Int>()
        var away = 0
        var longest = 0
        var run = 0
        for (n in from until from + REPORT) {
            val ms = waits[n % SIZE]
            if (ms >= 0) {
                good.add(ms)
            }
            if (ms in 0 until AWAY_MS) {
                run = 0
            } else {
                if (run++ == 0) {
                    starts.add(n)
                }
                away++
                longest = maxOf(longest, run)
            }
        }
        if (good.isEmpty()) {
            if (from == 0) {
                Log.d("echo: no answer")
            }
            return
        }
        good.sort()
        val between = starts.zipWithNext { a, b -> (b - a) * EVERY_MS }.sorted()
        Log.d("echo: ${REPORT - good.size} of $REPORT lost, answered in ${good[good.size / 2]} ms, 95% ${good[good.size * 95 / 100]}, worst ${good.last()}; " +
            "away ${starts.size} times, ${away * EVERY_MS} ms in all, longest ${longest * EVERY_MS}" + if (between.isEmpty()) "" else ", every ${between[between.size / 2]} ms")
    }

    private companion object {
        /** An iPhone rests after some tens of ms without anything. */
        const val EVERY_MS = 20
        const val SIZE = 1024
        const val REPORT = 500
        /** The answers to the last ones may still come. */
        const val LATE = 50
        /** The camera answers in a few ms. */
        const val AWAY_MS = 60
    }
}
