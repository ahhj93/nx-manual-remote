package io.github.ahhj93.nxmanualremote.cam

import kotlin.concurrent.Volatile

/**
 * The photos chosen on the camera, which sends them itself: here the phone is the server.
 */
class Push(private val contact: Contact) {
    interface Listener {
        /** A file arrives. Returns where to write it. */
        @Throws(IOException::class)
        fun begin(name: String, size: Long): Target

        /** The camera has nothing more to send, or leaves. */
        fun over(detail: String)
    }

    interface Target {
        @Throws(IOException::class)
        fun out(): OutputStream

        fun received(bytes: Long)

        @Throws(IOException::class)
        fun end(complete: Boolean)
    }

    @Volatile
    private var listener: Listener? = null

    @Volatile
    private var server: ServerSocket? = null
    private var port = -1

    /** Takes a moment. Throws when the camera does not accept. */
    @Throws(IOException::class)
    fun start(l: Listener) {
        listener = l
        val s = serve(PORT)
        server = s
        inThread("push", true) {
            while (!s.isClosed()) {
                try {
                    val c = s.accept()
                    try {
                        receive(c)
                    } finally {
                        c.close()
                    }
                } catch (e: IOException) {
                    if (!s.isClosed()) {
                        Log.d("push: $e")
                        sleep(100)
                    }
                } catch (e: RuntimeException) {
                    Log.d("push: $e")
                }
            }
        }
        try {
            hello()
        } catch (e: IOException) {
            s.close()
            throw e
        }
        contact.watch(object : Contact.Listener {
            override fun told(values: Map<String, String>) {
            }

            override fun left(detail: String) = over(detail)
        })
    }

    private fun hello() {
        var why: IOException? = null
        for (turn in 0 until 12) {
            val p = CAMERA_PORT + turn % 4
            try {
                val r = control(p, true)
                Log.d("push: " + r.head.replace('\n', '|'))
                if (r.ok()) {
                    port = p
                    return
                } else if (r.status == 401) {
                    throw Contact.Refused(Contact.Refused.NOT_ALLOWED, "401")
                } else if (r.status == 503) {
                    throw Contact.Refused(Contact.Refused.OTHER_PHONE, "503")
                }
                why = IOException("push: HTTP " + r.status)
            } catch (e: Contact.Refused) {
                throw e
            } catch (e: IOException) {
                why = e
            }
            if (turn % 4 == 3) {
                sleep(1000)
            }
        }
        throw why ?: IOException("push")
    }

    private fun control(p: Int, alive: Boolean): Http.Reply = Http.ask(contact.host, p,
        "HEAD /sp/control HTTP/1.1\r\nHost: ${contact.host}:$p\r\nUser-Agent: SEC_SP_${contact.id}" +
            "\r\nData-Server : ${contact.phone}:$PORT\r\nData-Port : $PORT\r\nNTS : ${if (alive) "alive" else "byebye"}" +
            "\r\nHOST-PNumber : none\r\nAccess-Method : manual\r\n", "", READ_MS)

    private fun receive(c: Socket) {
        c.setSoTimeout(READ_MS)
        val from = c.getInputStream()
        val head = Http.readHead(from)
        Log.d("push: " + head.replace('\n', '|'))
        var name = ""
        for (word in head.substringBefore('\n').trimmed().cut(' ')) {
            if (word.contains("DCIM", ignoreCase = true)) {
                name = word.substring(word.lastIndexOf('/') + 1).replace(FORBIDDEN, "_")
            }
        }
        val size = Http.length(head)
        val request = (Http.header(head, "Command") + " " + Http.header(head, "Request")).lowercase()
        if (request.contains("getout") || request.contains("bye")) {
            Http.send(c, "HTTP/1.1 200 OK\r\nContent-Length: 0\r\nSub-ErrorCode: 0\r\n\r\n")
            over("camera:$request")
            return
        }
        val l = listener
        if (name.isEmpty() || size < 0 || l == null) {
            Http.send(c, "HTTP/1.1 500 Internal Server Error\r\nContent-Length: 0\r\nSub-ErrorCode: 2501\r\n\r\n")
            return
        }
        val target = l.begin(name, size)
        var complete = false
        try {
            val file = target.out()
            Http.send(c, "HTTP/1.1 100 Continue\r\n\r\n")
            val b = ByteArray(65536)
            var total = 0L
            while (total < size) {
                val n = from.read(b, 0, minOf(b.size.toLong(), size - total).toInt())
                if (n < 0) {
                    throw IOException("$name: $total bytes of $size")
                }
                file.write(b, 0, n)
                total += n
                target.received(total)
            }
            complete = true
        } finally {
            target.end(complete)
        }
        Http.send(c, "HTTP/1.1 200 OK\r\nContent-Length: 0\r\nSub-ErrorCode: 0\r\n\r\n")
        Log.d("push: received $name, ${size / 1024} KB")
    }

    private fun over(detail: String) {
        listener?.over(detail)
    }

    fun close(goodbye: Boolean) {
        listener = null
        inThread("push end", false) {
            try {
                server?.close()
                if (goodbye && port > 0) {
                    control(port, false)
                }
            } catch (e: IOException) {
                Log.d("push: $e")
            }
            contact.close(goodbye)
        }
    }

    private companion object {
        const val PORT = 18100
        const val CAMERA_PORT = 8100
        const val READ_MS = 60000
        val FORBIDDEN = Regex("[\\\\:*?\"<>|]")
    }
}
