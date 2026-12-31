package io.github.ahhj93.nxmanualremote.cam

import io.github.ahhj93.nxmanualremote.screen.Card
import kotlin.math.roundToLong
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A session with app/test/fake_camera.py, on a system without Java. app/test/SessionTest.kt
 * looks at much more: this one is there for System.kt, which is not the same code elsewhere.
 */
class SessionTest : Camera.Listener {
    private val lock = Monitor()
    private val seen = ArrayList<String>()
    private var sent: Photo? = null
    private var small: Photo? = null

    private fun check(what: String, ok: Boolean) {
        println((if (ok) "ok    " else "FAIL  ") + what)
        assertTrue(ok, what)
    }

    private fun see(what: String) = lock.hold {
        seen.add(what)
        lock.wake()
    }

    private fun told(): String = lock.hold {
        val s = seen.toString()
        seen.clear()
        s
    }

    private fun until(ms: Long, done: () -> Boolean): Boolean {
        val end = nanoTime() + ms * 1000000
        while (!done()) {
            if (nanoTime() > end) {
                return false
            }
            sleep(20)
        }
        return true
    }

    private fun idle(c: Camera) {
        sleep(60)
        check("the camera answered", until(10000) { !c.working() && c.phase() == Camera.Phase.READY })
    }

    private fun set(c: Camera, s: Setting, value: String) {
        c.set(s, value)
        check("$s = $value at once", c.value(s) == value)
        idle(c)
        check("$s = $value", c.state().current(s) == value)
    }

    @Test
    fun locks() {
        val m = Monitor()
        var sum = 0
        var ended = 0
        for (t in 0 until 8) {
            inThread("adds", true) {
                repeat(20000) { m.hold { m.hold { sum++ } } }
                m.hold {
                    ended++
                    m.wake()
                }
            }
        }
        m.hold {
            m.hold {
                // taken twice, and still given to the others meanwhile
                while (ended < 8) {
                    m.pause(5000)
                }
            }
        }
        check("8 threads count to $sum", sum == 160000)
        val t = nanoTime()
        m.hold { m.pause(150) }
        val ms = (nanoTime() - t) / 1000000
        check("a pause of $ms ms", ms in 140..600)
        val w = Worker("in order")
        val order = ArrayList<Int>()
        for (i in 0 until 100) {
            w.execute { order.add(i) }
        }
        w.shutdown()
        w.await(5000)
        check("one after the other", order == (0 until 100).toList() && !w.execute { })
    }

    @Test
    fun files() {
        val path = "/tmp/nx-manual-remote-test.txt"
        val text = "é, 日本\n" + "0123456789".repeat(3000)
        check("written and read again", writeFile(path, "before") && writeFile(path, text) && readFile(path) == text)
        check("no file", readFile("$path.none") == null)
        check("a day", localTime("2026:12:27 12:00:00") - localTime("2026:12:26 12:00:00") == 86400000L)
        val utc = 1798286400000L // on December 26 at 12:00 in London
        check("the right year", localTime("2026:12:26 12:00:00") in utc - 15 * 3600000L..utc + 15 * 3600000L)
        check("no date", localTime("") == 0L && localTime("yesterday") == 0L)
    }

    @Test
    fun sockets() {
        val s = serve(0)
        inThread("server", true) {
            val c = s.accept()
            val b = ByteArray(100000)
            var n = 0
            while (n < b.size) {
                val more = c.getInputStream().read(b, n, b.size - n)
                if (more < 0) {
                    break
                }
                n += more
            }
            c.getOutputStream().write(b, 0, n)
            c.close()
        }
        val c = connect("127.0.0.1", s.getLocalPort(), 2000, 3000)
        val b = ByteArray(100000) { (it * 7).toByte() }
        c.getOutputStream().write(b, 0, b.size)
        val back = Bytes()
        while (true) {
            val one = c.getInputStream().read()
            if (one < 0) {
                break
            }
            back.write(one)
        }
        check("100 KB there and back", back.all().contentEquals(b))
        c.close()
        check("nobody there", refused { connect("127.0.0.1", 9, 2000, 2000) })

        val silent = connect("127.0.0.1", s.getLocalPort(), 2000, 300)
        var t = nanoTime()
        check("nothing came", refused { silent.getInputStream().read() })
        check("in ${(nanoTime() - t) / 1000000} ms", (nanoTime() - t) / 1000000 in 250..900)
        silent.setSoTimeout(0)
        inThread("closes", true) {
            sleep(200)
            silent.close()
        }
        t = nanoTime()
        check("closed by another thread", refused { silent.getInputStream().read() } && (nanoTime() - t) / 1000000 < 900)

        var stopped = false
        inThread("waits", true) {
            stopped = refused {
                s.accept()
                s.accept() // the first one is the silent one
            }
        }
        sleep(200)
        s.close()
        check("the server too", until(1000) { stopped } && s.isClosed())
    }

    private fun refused(block: () -> Unit): Boolean = try {
        block()
        false
    } catch (e: IOException) {
        println("      $e")
        true
    }

    @Test
    fun session() {
        val contact = Contact(CAMERA, PHONE, "02:12:34:56:78:9a")
        contact.open(null)
        if (contact.mode() == Contact.Mode.ALBUM) {
            album(contact)
            return
        }
        val c = Camera.connect(contact)
        c.start(this)
        val state = c.state()
        check("name", c.name() == "NX3000")
        check("speeds", c.value(Setting.MODE) == "M" && state.available(Setting.SHUTTER) && state.values(Setting.SHUTTER).size == 17)
        liveView(c)
        set(c, Setting.ISO, "1600")
        set(c, Setting.SHUTTER, "1/60")
        check("nothing told", told() == "[]")
        set(c, Setting.STREAM, "low")
        check("live view opened again", told() == "[reopen]")
        c.focusAt(25, 21)
        idle(c)
        check("focus", c.focus() == Camera.Focus.GOOD && c.focusX() == 25)
        c.press()
        check("waits for the finger", until(3000) { c.phase() == Camera.Phase.FOCUSED })
        c.release(true)
        idle(c)
        check("photo", told() == "[live false, photo SAM_8843.JPG, live true]")
        val photo = sent!!
        check("its small image", small?.shutter == "1/40" && small!!.data.size < 20000)
        check("what it says: ${photo.shutter} ${photo.aperture} ${photo.iso}", photo.shutter == "1/40" && photo.aperture == "F4.5" && photo.iso == "1600")
        val there = Position(-33.8567844, 151.2152967, 12.3, 5.0, 1798299494000L)
        val read = Gps.of(Gps.tag(photo.data, photo.data.size, there)!!)!!
        check("a position in it", read.latitude in -33.85679..-33.85678 && read.longitude in 151.21529..151.21530)
        c.close(true)
        sleep(700)
        check("the end", !told().contains("failed"))
    }

    private fun liveView(c: Camera) {
        val at = c.stream()
        val s = Http.open(at[0], at[1].toInt(), 5000)
        val ask = Http.bytes("GET ${at[2]} HTTP/1.0\r\n\r\n")
        s.getOutputStream().write(ask, 0, ask.size)
        Http.readHead(s.getInputStream())
        val avi = AviReader(s.getInputStream())
        var images = 0
        val waits = ArrayList<Long>()
        var last = nanoTime()
        while (images < 45 && avi.next() > 0) {
            images++
            waits.add((nanoTime() - last) / 1000000)
            last = nanoTime()
        }
        waits.sort()
        println("      an image every ${waits[waits.size / 2]} ms, 95% ${waits[waits.size * 95 / 100]}, worst ${waits.last()}")
        check("live view: $images images", images == 45 && avi.codec() == "H264" && avi.width() == 640 && avi.skipped() == 0L)
        s.close()
    }

    private fun album(contact: Contact) {
        val items = ArrayList<Album.Item>()
        val album = Album(contact)
        album.start(object : Album.Listener {
            override fun found(more: List<Album.Item>, all: Boolean) {
                items.addAll(more)
                see("${more.size}" + if (all) " all" else "")
            }

            override fun failed(detail: String) = see("failed $detail")

            override fun gone(detail: String) = see("gone $detail")
        })
        check("list", until(10000) { lock.hold { seen.contains("0 all") } } && told() == "[100, 100, 30, 0 all]")
        check("small image", album.thumbnail(items[0]) != null)
        val out = Bytes()
        check("copy", album.copy(items[0], out, null) == items[0].size && out.size.toLong() == items[0].size)
        copies(album, items)
        album.close(true)
        sleep(700)
    }

    /** The page of the card: what it says, and what it copies. */
    private fun copies(album: Album, items: List<Album.Item>) {
        val kept = LinkedHashMap<String, Long>()
        var broken = ""
        var place: Position? = null
        val copier = Copier(object : Copier.Host {
            override fun create(name: String, type: String): Copier.File {
                val out = Bytes()
                return object : Copier.File {
                    override fun out(): OutputStream = out

                    override fun done() {
                        if (name == broken) {
                            throw IOException("no room")
                        }
                        kept[name] = out.size.toLong()
                    }

                    override fun cancel() = see("cancelled $name")
                }
            }

            override fun place(name: String, date: String): Position? = place

            override fun busy(on: Boolean) = see(if (on) "busy" else "free")

            override fun copying() {
            }
        })
        var looks = 0
        val card = Card(album, copier, object : Card.Host {
            override fun redraw() {
            }

            override fun look() {
                looks++
            }

            override fun leave() {
            }

            override fun where(): String = "there"
        })
        fun ends() {
            check("the copy ended", until(20000) { !copier.running() })
            card.copying()
        }
        check("before the list: ${card.body()}", card.body() == "Reading the card… " && !card.choosing())
        card.found(items.subList(0, 100), false)
        card.found(items.subList(100, items.size), true)
        check("the newest first", card.items.size == 230 && card.items[0].name == "SAM_0230.JPG" && card.body() == "230 files")
        check("nothing chosen", card.status() == "Tap the photos to copy." && card.button() == "" && card.progress() < 0)
        card.touch(card.items[0])
        card.touch(card.items[1])
        card.touch(card.items[2])
        card.touch(card.items[1])
        val bytes = card.items[0].size + card.items[2].size
        check("two chosen: ${card.button()}", card.button() == "Copy 2 files  (${maxOf(1, (bytes / 1e6).roundToLong())} MB)" && card.picked(card.items[2]))
        check("one has a small copy, the other not", card.items[0].small != null && items.any { it.small == null })
        told()
        card.press()
        card.press() // stops
        ends()
        check("stopped at once, ${copier.done()} done", copier.done() < 2 && copier.failed() == 0)
        card.touch(card.items[0])
        card.touch(card.items[2])
        kept.clear()
        card.press()
        card.touch(card.items[5])
        check("nothing is chosen during a copy", !card.picked(card.items[5]) && card.button() == "Stop" && !card.choosing())
        ends()
        check("the oldest first: $kept", kept.keys.toList() == listOf("SAM_0228.JPG", "SAM_0230.JPG") && kept.values.first() == card.items[2].size)
        check("then: ${card.status()}", card.status() == "2 files there" && looks == 2 && card.button() == "")
        card.marks(HashSet(kept.flatMap { Copier.marks(it.key, it.value) }))
        check("already copied: ${card.body()}", card.here(card.items[2]) && !card.here(card.items[1]) && card.body() == "230 files, 228 not copied yet")
        card.pick(false)
        check("the new ones: ${card.button()}", card.button().startsWith("Copy 228 files") && card.all() == "All")
        card.pick(true)
        check("all", card.button().startsWith("Copy 230 files") && card.all() == "None")
        card.pick(true)
        broken = card.items[0].name
        card.touch(card.items[0])
        told()
        card.press()
        ends()
        check("one that fails three times: ${card.status()}", card.status() == "1 file failed, try again" && card.picked(card.items[0]) &&
            told() == "[busy, cancelled $broken, cancelled $broken, cancelled $broken, free]")
        broken = ""
        place = Position(48.0, 2.0, Double.NaN, 10.0, 0)
        card.press()
        ends()
        check("with a position", kept["SAM_0230.JPG"] == card.items[0].size + Gps.ADDED && card.status() == "1 file there")
        card.marks(HashSet(Copier.marks("SAM_0230-2.JPG", card.items[0].size + Gps.ADDED)))
        check("known under another name, with a position", card.here(card.items[0]))
    }

    override fun changed() {
    }

    override fun reopen() = see("reopen")

    override fun liveView(allowed: Boolean) = see("live $allowed")

    override fun place(): Position? = null

    override fun taken(file: String) {
    }

    override fun coming(photo: Photo) {
        small = photo
    }

    override fun photo(photo: Photo) {
        sent = photo
        see("photo ${photo.name}")
    }

    override fun failed(problem: Camera.Problem, detail: String) = see("failed $problem")

    override fun gone(detail: String) = see("gone $detail")

    private companion object {
        /** Where the fake camera is, and from where it is reached. */
        const val CAMERA = "127.0.0.2"
        const val PHONE = "127.0.0.1"
    }
}
