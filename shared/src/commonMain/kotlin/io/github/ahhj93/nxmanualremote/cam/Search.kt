package io.github.ahhj93.nxmanualremote.cam

/**
 * What the cameras say to everybody on their network, as UPnP devices do: where their server
 * is, that they were turned, that they leave.
 */
internal object Search {
    private const val GROUP = "239.255.255.250"
    private const val PORT = 1900
    /** The cameras before 2014 use this one to share photos. */
    private const val OLD_PORT = 1901

    /** old: it answered as an older camera that shares photos. */
    class Found(val url: String, val old: Boolean)

    /** Asks where the server of this camera is, and waits that long. null when there is no answer. */
    fun camera(host: String, phone: String, ms: Int): Found? {
        val ports = intArrayOf(PORT, OLD_PORT)
        val sockets = ArrayList<Udp>()
        val end = nanoTime() + ms * 1000000L
        try {
            for (port in ports) {
                val s = udp(phone, 100)
                sockets.add(s)
                s.send(Http.bytes("M-SEARCH * HTTP/1.1\r\nHOST: $GROUP:$port\r\nMAN: \"ssdp:discover\"\r\nMX: 1\r\nST: ssdp:all\r\n\r\n"), GROUP, port)
            }
            var i = 0
            while (nanoTime() < end) {
                val p = sockets[i].receive()
                val port = ports[i]
                if (p == null) {
                    i = (i + 1) % ports.size
                    continue
                }
                val url = Http.header(Http.utf8(p.data), "LOCATION")
                if (host == p.from && url.startsWith("http")) {
                    Log.d("search: $url, asked on port $port")
                    return Found(url, port == OLD_PORT)
                }
                i = (i + 1) % ports.size
            }
        } catch (e: IOException) {
            Log.d("search: $e")
            sleep(maxOf(0, (end - nanoTime()) / 1000000)) // the caller tries again at once
        } finally {
            for (s in sockets) {
                s.close()
            }
        }
        return null
    }

    /**
     * Hears what this camera announces, "ssdp:rotationL", "ssdp:byebye"..., until the socket
     * is closed. null when it is not possible.
     */
    fun listen(host: String, phone: String, device: String, announced: (String) -> Unit): Udp? {
        try {
            val s = hear(GROUP, PORT, phone)
            inThread("announcements", true) {
                while (!s.isClosed()) {
                    val p = try {
                        s.receive()
                    } catch (e: IOException) {
                        if (!s.isClosed()) {
                            sleep(200)
                        }
                        null
                    } ?: continue
                    val m = Http.utf8(p.data)
                    if (m.startsWith("NOTIFY") && host == p.from && Http.header(m, "USN").contains(device)) {
                        announced(Http.header(m, "NTS"))
                    }
                }
            }
            return s
        } catch (e: IOException) {
            Log.d("announcements: $e")
            return null
        }
    }
}
