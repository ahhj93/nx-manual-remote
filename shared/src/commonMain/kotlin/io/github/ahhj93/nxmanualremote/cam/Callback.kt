package io.github.ahhj93.nxmanualremote.cam

import kotlin.concurrent.Volatile

/**
 * A very small server for what the camera tells by itself: its mode, its events.
 *
 * Takes the port, or any other one when it is not free. received: the body of a request.
 */
internal class Callback(port: Int, name: String, private val received: (String) -> Unit) {
    private val server: ServerSocket = try {
        serve(port)
    } catch (e: IOException) {
        serve(0)
    }

    @Volatile
    private var closed = false

    init {
        inThread(name, true) { loop() }
    }

    fun port(): Int = server.getLocalPort()

    fun close() {
        closed = true
        try {
            server.close()
        } catch (e: IOException) {
            Log.d("callback: $e")
        }
    }

    private fun loop() {
        while (!closed) {
            try {
                val s = server.accept()
                try {
                    s.setSoTimeout(3000)
                    val from = s.getInputStream()
                    val head = Http.readHead(from)
                    val body = Http.utf8(Http.readBody(from, Http.length(head).coerceIn(0, 1L shl 20).toInt()))
                    Http.send(s, "HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                    if (!closed) {
                        received(body)
                    }
                } finally {
                    s.close()
                }
            } catch (e: IOException) {
                if (!closed) {
                    Log.d("callback: $e")
                }
            } catch (e: RuntimeException) {
                Log.d("callback: $e")
            }
        }
    }
}
