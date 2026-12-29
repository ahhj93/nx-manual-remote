package io.github.ahhj93.nxmanualremote.cam

import java.io.BufferedInputStream
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale

actual typealias IOException = java.io.IOException
actual typealias InputStream = java.io.InputStream
actual typealias OutputStream = java.io.OutputStream
actual typealias Socket = java.net.Socket
actual typealias ServerSocket = java.net.ServerSocket

internal actual class Udp(private val s: DatagramSocket) {
    private val packet = DatagramPacket(ByteArray(4096), 4096)

    actual fun send(b: ByteArray, host: String, port: Int) = s.send(DatagramPacket(b, b.size, InetAddress.getByName(host), port))

    actual fun receive(): Datagram? {
        try {
            packet.length = 4096
            s.receive(packet)
        } catch (e: SocketTimeoutException) {
            return null
        }
        return Datagram(packet.address.hostAddress ?: "", packet.data.copyOf(packet.length))
    }

    actual fun isClosed(): Boolean = s.isClosed

    actual fun close() = s.close()
}

@Suppress("PLATFORM_CLASS_MAPPED_TO_KOTLIN")
internal actual class Monitor {
    actual fun <T> hold(block: () -> T): T = synchronized(this) { block() }

    actual fun pause(ms: Long) {
        try {
            (this as Object).wait(ms)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("interrupted")
        }
    }

    actual fun wake() = (this as Object).notifyAll()
}

internal actual fun connect(host: String, port: Int, connectMs: Int, readMs: Int): Socket {
    val s = Socket()
    try {
        s.tcpNoDelay = true
        s.connect(InetSocketAddress(host, port), connectMs)
        s.soTimeout = readMs
        return s
    } catch (e: IOException) {
        s.close()
        throw e
    }
}

internal actual fun buffered(from: InputStream): InputStream = BufferedInputStream(from, 65536)

internal actual fun quiet(e: IOException): Boolean = e is SocketTimeoutException

internal actual fun Socket.late(): Long = 0

internal actual fun serve(port: Int): ServerSocket {
    val s = ServerSocket()
    try {
        s.reuseAddress = true
        s.bind(InetSocketAddress(port))
        return s
    } catch (e: IOException) {
        s.close()
        throw e
    }
}

internal actual fun udp(phone: String, waitMs: Int): Udp {
    val s = DatagramSocket(InetSocketAddress(InetAddress.getByName(phone), 0))
    s.soTimeout = waitMs
    return Udp(s)
}

internal actual fun hear(group: String, port: Int, phone: String): Udp {
    val s = MulticastSocket(null)
    try {
        s.reuseAddress = true
        s.bind(InetSocketAddress(port))
        // the network of the camera is not the one the phone would choose
        val on = NetworkInterface.getByInetAddress(InetAddress.getByName(phone))
        if (on == null) {
            @Suppress("DEPRECATION")
            s.joinGroup(InetAddress.getByName(group))
        } else {
            s.joinGroup(InetSocketAddress(group, port), on)
        }
        return Udp(s)
    } catch (e: IOException) {
        s.close()
        throw e
    }
}

internal actual fun inThread(name: String, background: Boolean, block: () -> Unit) {
    val t = Thread(block, name)
    t.isDaemon = background
    t.start()
}

internal actual fun sleep(ms: Long) {
    try {
        Thread.sleep(ms)
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
    }
}

internal actual fun nanoTime(): Long = System.nanoTime()

internal actual fun localTime(date: String): Long = try {
    if (date.isEmpty()) 0 else SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.ENGLISH).parse(date)?.time ?: 0
} catch (e: ParseException) {
    0
}

internal actual fun readFile(path: String): String? = try {
    File(path).readText()
} catch (e: IOException) {
    null
}

internal actual fun writeFile(path: String, text: String): Boolean {
    val part = File("$path.part")
    part.writeText(text)
    return part.renameTo(File(path))
}
