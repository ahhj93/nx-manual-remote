import io.github.ahhj93.nxmanualremote.cam.Aim
import io.github.ahhj93.nxmanualremote.cam.Album
import io.github.ahhj93.nxmanualremote.cam.AviReader
import io.github.ahhj93.nxmanualremote.cam.Camera
import io.github.ahhj93.nxmanualremote.cam.Contact
import io.github.ahhj93.nxmanualremote.cam.Gps
import io.github.ahhj93.nxmanualremote.cam.H264
import io.github.ahhj93.nxmanualremote.cam.Http
import io.github.ahhj93.nxmanualremote.cam.Late
import io.github.ahhj93.nxmanualremote.cam.Log
import io.github.ahhj93.nxmanualremote.cam.Nudge
import io.github.ahhj93.nxmanualremote.cam.Peaks
import io.github.ahhj93.nxmanualremote.cam.Photo
import io.github.ahhj93.nxmanualremote.cam.Places
import io.github.ahhj93.nxmanualremote.cam.Position
import io.github.ahhj93.nxmanualremote.cam.Push
import io.github.ahhj93.nxmanualremote.cam.Setting
import io.github.ahhj93.nxmanualremote.cam.Stamp
import io.github.ahhj93.nxmanualremote.cam.State
import io.github.ahhj93.nxmanualremote.cam.Tagger
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Locale
import java.util.Random
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.system.exitProcess

/** A whole session with fake_camera.py, without Android. Run by test.sh: host, phone, then the options of the fake camera. */
fun main(a: Array<String>) {
    val verbose = System.getenv("VERBOSE") != null
    Log.to(object : Log.Sink {
        override fun write(line: String) {
            if (verbose) {
                println("      $line")
            }
        }
    })
    SessionTest(a[0], a[1], a.drop(2)).run()
}

private class SessionTest(private val host: String, private val phone: String, private val options: List<String>) : Camera.Listener {
    private val seen = Collections.synchronizedList(ArrayList<String>())
    private var failures = 0
    private lateinit var camera: Camera
    @Volatile
    private var exposure = ""
    @Volatile
    private var sent: Photo? = null
    @Volatile
    private var taken = ""
    /** The small image of the photo that arrives, and how much of it was there. */
    @Volatile
    private var small: Photo? = null
    @Volatile
    private var smallAt = -1

    private fun check(what: String, ok: Boolean) {
        println((if (ok) "ok    " else "FAIL  ") + what)
        failures += if (ok) 0 else 1
    }

    private fun end(): Nothing {
        Thread.sleep(700)
        println(if (failures == 0) "all fine" else "$failures failures")
        exitProcess(if (failures == 0) 0 else 1)
    }

    /** What the listener was told since the last time. */
    private fun told(): String {
        val s = seen.toString()
        seen.clear()
        return s
    }

    /** What comes after this option, or "". */
    private fun option(name: String): String = if (name in options) options[options.indexOf(name) + 1] else ""

    private fun until(ms: Int, done: () -> Boolean) {
        val end = System.nanoTime() + ms * 1000000L
        while (!done() && System.nanoTime() < end) {
            Thread.sleep(20)
        }
    }

    private fun idle() {
        Thread.sleep(60)
        until(10000) { !camera.working() && camera.phase() == Camera.Phase.READY }
    }

    private fun set(s: Setting, value: String) {
        camera.set(s, value)
        check("$s = $value at once", camera.value(s) == value)
        idle()
        check("$s = $value", camera.state().current(s) == value)
    }

    /** One photo, or what the button does in this mode. */
    private fun shoot() {
        camera.press()
        camera.release(true)
    }

    fun run() {
        late()
        aim()
        contours()
        headers()
        places()
        givenUp()
        val contact = Contact(host, phone, ID)
        contact.open(null)
        val change = option("--switch")
        if (contact.mode() == Contact.Mode.PUSH) {
            push(contact)
        } else if (contact.mode() == Contact.Mode.ALBUM) {
            if (change.isEmpty()) {
                album(contact)
            }
            val refused = refused(null, Album(contact))
            check("change to the viewfinder", refused == (change == "refuse" || change == "stay"))
            if (refused) {
                album(contact)
            }
            contact.again(null)
        }
        camera = Camera.connect(contact)
        camera.start(this)
        val state = camera.state()
        if ("--back" in options) {
            comeBack()
        }
        if ("--flash" in options) {
            flash(state)
        }
        if ("--by-hand" in options) {
            byHand(state, "told" in options)
        }
        if (!camera.has(Setting.SHUTTER)) {
            simple(state)
        }
        check("name", camera.name() == "NX3000")
        check("mode", state.current(Setting.MODE) == "M")
        check("speeds", state.available(Setting.SHUTTER) && state.values(Setting.SHUTTER).size == 17)
        check("no compensation in M", !state.available(Setting.EV))
        check("bars of 3:2", state.bars()[0] == 0 && state.bars()[1] == 28)
        liveView()
        nudged()
        if ("--photo-speed" in options) {
            slowly("--photo-cut" in options)
        }
        photos()
        modes(state)
        other(contact, change == "refuse" || change == "stay")
    }

    // ---------------------------------------------------------------- without a camera

    /** The live view that stays behind, and the one that only waits for a moment. */
    private fun late() {
        val l = Late()
        var all = true
        for (i in 0 until 300) {
            all = l.take(10000, i % 2 * 12000, i % 20 == 0) && all
        }
        check("live view in time", all && l.average() < 30)
        for (i in 0 until 20) {
            all = l.take(10000, (20 - i) * 10000, i % 20 == 0) && all
        }
        check("a pause", all && l.average() > 300)
        var i = 0
        while (l.take(10000, 80000, i % 20 == 0)) {
            i++
        }
        check("behind for $i images", i in 41..49 && l.skips() && l.ms() > 200)
        val shown = (0 until 7).count { l.take(10000, 70000 - it * 10000, false) } // not without a complete one
        check("leaves some out", shown == 0 && !l.take(10000, 60000, true))
        check("goes on with a complete one", l.take(10000, 0, true) && !l.skips() && l.take(10000, 0, false))
    }

    /** What there is to see around a place. */
    private fun aim() {
        val r = Random(1)
        val p = IntArray(160 * 120) { i ->
            val v = if (i % 160 < 80) 20 + r.nextInt(5) else if (i % 160 < 100) 60 else 180 // plain, with noise, then an edge
            0xFF000000.toInt() or (v shl 16) or (v shl 8) or v
        }
        fun look(x: Float, y: Float, vararg photo: Float): IntArray = Aim.look(p, 160, 120, if (photo.isEmpty()) floatArrayOf(0f, 0f, 1f, 1f) else photo, x, y)
        val plain = look(0.2f, 0.5f)
        val edge = look(0.62f, 0.5f)
        check("plain: ${plain[0]}, ${plain[1]}", plain[0] < Aim.POOR && plain[1] in 19..25)
        check("an edge: ${edge[0]}", edge[0] > 100)
        check("without the black bars", look(0.62f, 0.5f, 0.6f, 0f, 0.62f, 1f)[0] == 0)
        check("in a corner", look(0f, 1f)[0] < Aim.POOR && look(1.2f, -0.3f)[0] <= 255)
    }

    /** Two contours of the same contrast, one sharp and one blurred, in an image with some noise. */
    private fun contours() {
        val w = 640
        val h = 480
        val stride = 672
        val start = 5
        val random = Random(1)
        val y = ByteArray(start + stride * h)
        for (v in 0 until h) {
            for (u in 0 until w) {
                val sharp = if (u < 200) 0.0 else 1.0
                val blurred = ((u - 440) / 12.0).coerceIn(0.0, 1.0)
                y[start + v * stride + u] = (50 + 60 * sharp + 60 * blurred + 2 * random.nextGaussian()).toInt().toByte()
            }
        }
        val peaks = Peaks()
        val mask = ByteArray(w * h)
        var before = 0
        for (level in Peaks.LOW..Peaks.HIGH) {
            val all = peaks.find(y, start, stride, w, h, level, mask, w)
            val near = mask.indices.count { mask[it] != 0.toByte() && abs(it % w - 200) < 4 }
            check("contours, level $level: $near pixels on the sharp one, ${all - near} elsewhere", near > h * 3 / 2 && all - near < h / 20 && all >= before)
            before = all
        }
    }

    private fun bytes(vararg v: Int): ByteArray = ByteArray(v.size) { v[it].toByte() }

    /** The first image of an NX3000 has its headers twice. */
    private fun headers() {
        val image = bytes(0, 0, 0, 1, 0x67, 1, 2, 3, 0, 0, 0, 1, 0x68, 4, 0, 0, 1, 0x67, 1, 2, 3, 0, 0, 1, 0x68, 4, 0, 0, 1, 0x65, 5, 6, 9, 9)
        val wanted = bytes(0, 0, 0, 1, 0x67, 7, 0, 0, 0, 1, 0x68, 4, 0, 0, 1, 0x67, 7, 0, 0, 1, 0x68, 4, 0, 0, 1, 0x65, 5, 6)
        check("both headers replaced", H264.replace(image, image.size - 2, bytes(0x67, 7)).contentEquals(wanted))
        val none = bytes(0, 0, 1, 0x41, 5, 6, 9)
        check("no header", H264.replace(none, 6, bytes(0x67, 7)).contentEquals(none.copyOf(6)))
    }

    /** Which photo of the card was taken where. */
    private fun places() {
        val file = File.createTempFile("places", "")
        val t = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.ENGLISH).parse("2026:12:26 15:00:00")!!.time
        val one = Position(1.0, 1.0, Double.NaN, 5.0, t)
        val two = Position(2.0, 2.0, 100.0, 5.0, t)
        var p = Places(file.path)
        p.taken("SAM_0001.SRW", t, one)
        check("before the clock is known", p.of("SAM_0001.JPG", "2026:12:26 14:00:02") != null && p.of("SAM_0001.JPG", "2026:12:29 15:00:00") == null)
        p.taken("SAM_0002.JPG", t + 60000, two)
        p.dated("SAM_0002.JPG", "2026:12:26 14:01:01") // an hour late
        p.taken("SAM_0003.JPG", t + 120000, null)
        check("not known yet", p.of("SAM_0003.JPG", "2026:12:26 14:02:01") == null)
        p.found(two, t + 150000)
        p.taken("", t + 200000, one)
        p = Places(file.path)
        check("exact", p.of("SAM_0002_SMALL.JPG", "2026:12:26 14:01:01")?.latitude == 2.0)
        check("same name, another day", p.of("SAM_0002.JPG", "2026:12:20 14:01:01") == null && p.of("SAM_0001.JPG", "2026:12:26 15:00:02") == null)
        check("by the clock", p.of("SAM_0001.JPG", "2026:12:26 14:00:02")?.latitude == 1.0)
        check("known a little later", p.of("SAM_0003.JPG", "2026:12:26 14:02:01")?.latitude == 2.0)
        check("burst", p.of("SAM_0004.JPG", "2026:12:26 14:03:18")?.latitude == 1.0 && p.of("SAM_0009.JPG", "2026:12:26 14:10:00") == null)
        check("no date", p.of("SAM_0001.JPG", "") == null)
        p.taken("SAM_0010.JPG", t + 70L * 24 * 3600000, one)
        check("forgotten after two months", p.of("SAM_0002.JPG", "2026:12:26 14:01:01") == null)
        file.delete()
    }

    // ---------------------------------------------------------------------- connection

    /** Somebody who no longer wants to connect does not leave an attempt behind. */
    private fun givenUp() {
        val c = Contact(host, phone, ID)
        var end = "nothing"
        val t = thread {
            end = try {
                c.open(null)
                "open"
            } catch (e: IOException) {
                "stopped"
            }
        }
        Thread.sleep(150)
        c.giveUp()
        t.join(2500)
        check("given up: $end", end == "stopped")
    }

    /** Asks for the other mode. */
    private fun refused(from: Camera?, or: Album?): Boolean {
        val t = System.nanoTime()
        try {
            from?.change()
            or?.change()
            println("      changed in ${(System.nanoTime() - t) / 1000000} ms")
            return false
        } catch (e: Contact.Refused) {
            println("      ${e.message} after ${(System.nanoTime() - t) / 1000000} ms")
            return e.reason == Contact.Refused.NO_CHANGE
        }
    }

    /** The camera leaves during a focus and comes back with other settings. */
    private fun comeBack() {
        set(Setting.ISO, "1600")
        set(Setting.MODE, "A")
        set(Setting.APERTURE, "F8.0")
        told()
        camera.focusAt(20, 60)
        until(3000) { "gone focus" in seen }
        check("left while it focused", "gone focus" in seen)
        val before = camera.choices()
        check("what was chosen: $before", before.toString() == "{MODE=A, APERTURE=F8.0, ISO=1600}")
        camera.close(false)
        // the camera still is without a mode: the contact waits for it
        Thread.sleep(2000)
        val again = Contact(host, phone, ID)
        again.open(null)
        camera = Camera.connect(again)
        camera.start(this)
        check("its first settings", camera.value(Setting.ISO) == "400" && camera.value(Setting.MODE) == "M")
        camera.choose(before)
        idle()
        check("the same as before", camera.value(Setting.ISO) == "1600" && camera.value(Setting.MODE) == "A" && camera.value(Setting.APERTURE) == "F8.0")
        check("for the next time too", camera.choices() == before)
        camera.close(true)
        end()
    }

    /** To the photos on its card, and back. */
    private fun other(contact: Contact, stays: Boolean) {
        check("can change its mode", contact.switches())
        told()
        if (refused(camera, null)) {
            check("change refused", stays && !contact.left() && !camera.gone())
            set(Setting.ISO, "800") // the session goes on
            camera.close(true)
            end()
        }
        contact.again(null)
        check("photos on the card", contact.mode() == Contact.Mode.ALBUM && !stays)
        check("nothing told by the session before", told().let { it == "[]" || it == "[gone byebye]" })
        check("and back", !refused(null, Album(contact)))
        contact.again(null)
        camera = Camera.connect(contact)
        camera.start(this)
        liveView()
        set(Setting.ISO, "400")
        check("nothing else told", told() == "[]")
        camera.close(true)
        end()
    }

    // ------------------------------------------------------------------------- settings

    private fun flash(state: State) {
        fun off(): Boolean = state.noFlash() && !state.available(Setting.FLASH) && camera.value(Setting.FLASH) == "Off"
        if (option("--flash") == "off") {
            check("no flash", off())
        } else {
            check("a flash", !state.noFlash() && state.available(Setting.FLASH))
            set(Setting.FLASH, "2nd_Curtain")
            until(3000) { state.noFlash() }
            check("taken off", off())
            Thread.sleep(700)
            check("still off once asked", state.noFlash())
            until(4000) { camera.value(Setting.FLASH) == "Fill-in" }
            check("put back, with the mode of the camera: ${camera.value(Setting.FLASH)}", state.available(Setting.FLASH) && camera.value(Setting.FLASH) == "Fill-in")
        }
        camera.close(true)
        end()
    }

    /** The lens is switched to manual focus during the session. */
    private fun byHand(state: State, told: Boolean) {
        camera.focusAt(30, 30)
        idle()
        check("focus", camera.focus() == Camera.Focus.GOOD && !state.manualFocus())
        Thread.sleep(1000)
        if (told) {
            check("manual focus was told", state.manualFocus())
            Thread.sleep(2200)
            check("and automatic again", !state.manualFocus())
            camera.focusAt(40, 40)
            idle()
            check("focus again", camera.focus() == Camera.Focus.GOOD)
        } else {
            camera.focusAt(40, 40)
            idle()
            check("manual focus is known from the answer", state.manualFocus() && camera.focus() == Camera.Focus.NONE)
        }
        fun fast(): Boolean = "1/4000" in state.values(Setting.SHUTTER)
        check("speeds without a flash", !fast())
        set(Setting.FLASH, "Fill-in")
        set(Setting.FLASH, "Off")
        Thread.sleep(300)
        check("the fast speeds are there", fast())
        set(Setting.FLASH, "2nd_Curtain")
        Thread.sleep(300)
        check("not with a flash", !fast())
        camera.close(true)
        end()
    }

    private fun modes(state: State) {
        camera.movie()
        Thread.sleep(1800)
        check("movie", camera.phase() == Camera.Phase.RECORDING && camera.recorded() == 1)
        camera.movie()
        idle()
        check("end of the movie", state.movieSeconds() == 1190)
        set(Setting.MODE, "Auto")
        check("nothing to set in Auto", !state.available(Setting.ISO) && !state.available(Setting.SHUTTER))
        check("no trust in what Auto says", !state.known(Setting.ISO) && !state.known(Setting.SHUTTER) && !state.known(Setting.APERTURE))
        set(Setting.MODE, "P")
        check("compensation in P", state.available(Setting.EV) && !state.available(Setting.SHUTTER) && state.known(Setting.SHUTTER))
    }

    /** A camera without settings for the exposure. */
    private fun simple(state: State) {
        val nx = camera.name().startsWith("NX")
        check("name ${camera.name()}", camera.name() == "NX1000" || camera.name() == "WB250F")
        check("flash", camera.has(Setting.FLASH) && state.current(Setting.FLASH) == "off")
        check("self-timer of the phone", state.available(Setting.DRIVE) && camera.value(Setting.DRIVE) == "Single")
        check("nothing else", !camera.has(Setting.ISO) && !camera.has(Setting.MODE) && !camera.has(Setting.STORAGE))
        check("zoom", camera.zooms() != nx)
        liveView()
        set(Setting.FLASH, "auto")
        shoot()
        idle()
        check("photo", told() == "[live false, photo SAM_8843${if (nx) "_SMALL" else ""}.JPG, live true]")
        if (!nx) {
            camera.zoom(true, true)
            Thread.sleep(700)
            camera.zoom(true, false)
            idle()
        }
        set(Setting.DRIVE, "Timer (2sec)")
        shoot()
        Thread.sleep(900)
        check("countdown", camera.countdown() == 2)
        idle()
        check("photo after it", told().let { "failed" !in it && it.windowed(6).count { w -> w == "photo " } == 1 })
        until(4000) { state.rotation() == 'L' }
        check("turned", state.rotation() == 'L')
        camera.close(true)
        end()
    }

    // --------------------------------------------------------------------------- photos

    private fun photos() {
        set(Setting.ISO, "1600")
        set(Setting.SHUTTER, "1/60")
        set(Setting.STORAGE, "Smartphone+Camera")
        check("nothing told", told() == "[]")
        set(Setting.STREAM, "low")
        check("live view opened again", told() == "[reopen]" && "qvga" in camera.stream()[2])

        camera.focusAt(25, 21)
        idle()
        check("focus", camera.focus() == Camera.Focus.GOOD && camera.focusX() == 25)

        camera.press()
        Thread.sleep(800)
        check("waits for the finger", camera.phase() == Camera.Phase.FOCUSED)
        camera.release(true)
        idle()
        check("photo", told() == "[live false, photo SAM_8843.JPG, live true]")
        check("what the photo says: $exposure", exposure == "1/40 F4.5 1600")
        val s = small!!
        val photo = sent!!
        check("its small image before it", s.shutter == "1/40" && s.name == "SAM_8843.JPG" && s.data.size < 20000 && s.data[1] == 0xD8.toByte() && camera.loading() == -1)
        check("the name of the photo: $taken", taken.startsWith("SAM_") && photo.date == "2026:12:26 15:28:14")
        position(photo.data)
        camera.press()
        Thread.sleep(600)
        camera.release(false)
        idle()
        check("finger moved away", told() == "[]")

        set(Setting.DRIVE, "Timer (2sec)")
        shoot()
        Thread.sleep(900)
        check("countdown", camera.countdown() == 2 && camera.phase() == Camera.Phase.COUNTDOWN)
        idle()
        check("photo after it", told() == "[live false, photo SAM_8844.JPG, live true]")
        shoot()
        Thread.sleep(900)
        camera.press()
        idle()
        check("countdown stopped", told() == "[]")

        set(Setting.DRIVE, "Continuous")
        camera.press()
        Thread.sleep(1200)
        check("burst", camera.phase() == Camera.Phase.BURST)
        camera.release(true)
        idle()
        check("end of the burst", told() == "[live false, live true]")

        set(Setting.DRIVE, "Single")
        set(Setting.QUALITY, "RAW")
        shoot()
        idle()
        check("RAW is not sent", told() == "[live false, failed RAW_NOT_SENT, live true]")
    }

    /** The position in a photo, whole or as it comes from the card. */
    private fun position(photo: ByteArray) {
        val there = Position(-33.8567844, 151.2152967, 12.3, 5.0, 1798299494000L)
        val out = Gps.tag(photo, photo.size, there)!!
        val read = Gps.of(out)!!
        check("position in the photo", Gps.of(photo) == null && abs(read.latitude - there.latitude) < 1e-7 && abs(read.longitude - there.longitude) < 1e-7)
        fun last(d: ByteArray): List<Byte> = d.takeLast(50000)
        check("the image is the same", out.size == photo.size + Gps.ADDED && last(photo) == last(out))
        check("a position is never replaced", Gps.tag(out, out.size, there) == null)
        val better = Position(48.8583736, -2.2944813, Double.NaN, Double.NaN, 1798299494000L)
        val again = Gps.of(Gps.tag(out, out.size, better, true)!!)!!
        check("unless the new one is better", abs(again.latitude - better.latitude) < 1e-7 && abs(again.longitude - better.longitude) < 1e-7)
        stamp(there, better)
        check("a photo cut short", Gps.tag(photo, 12, there) == null && Gps.tag(bytes(1, 2, 3, 4, 5), 5, there) == null)
        for (known in booleanArrayOf(true, false)) {
            val file = ByteArrayOutputStream()
            val t = Tagger(file, object : Tagger.Places {
                override fun at(date: String): Position? = if (known && date == "2026:12:26 15:28:14") there else null
            })
            for (i in photo.indices step 4096) {
                t.write(photo, i, minOf(4096, photo.size - i))
            }
            t.end()
            check("copied " + if (known) "with its position" else "as it is", file.toByteArray().contentEquals(if (known) out else photo))
        }
    }

    /** What the camera is told of a position, and what its photos say of that. */
    private fun stamp(there: Position, other: Position) {
        fun at(latitude: Double, longitude: Double) = Position(latitude, longitude, Double.NaN, Double.NaN, 0)
        val texts = listOf(there, other, at(0.0, 0.0), at(-0.0001, 179.9999999), null).map { Stamp.text(it) }
        check("positions for the camera $texts", texts == listOf("S121884XE544375", "N175890XW8260", "N0XE0", "N0XE648000", "UNKNOWN"))
        val s = Stamp(Stamp.Way.values().toList())
        check("not told yet", s.old(there) && s.late(there) && !s.old(null))
        s.state(there)
        check("told", !s.old(there) && !s.old(at(there.latitude + 0.0003, there.longitude)))
        val far = at(there.latitude + 0.0005, there.longitude)
        check("it moved, a moment ago", s.old(far) && !s.late(far) && s.late(null))
        s.judge(there, null, false)
        check("a small copy proves nothing", s.way == Stamp.Way.STATE)
        s.judge(there, null, true)
        check("the other way, and nothing with the state", s.way == Stamp.Way.SHOT && s.state(there) == "UNKNOWN" && !s.old(there))
        s.judge(there, far, true)
        s.judge(there, null, true)
        check("it was written once: it stays", s.way == Stamp.Way.SHOT)
    }

    /** A weak Wi-Fi: 60 KB/s. cut: the first connection ends before the photo does. */
    private fun slowly(cut: Boolean) {
        val t = System.nanoTime()
        shoot()
        until(8000) { small != null }
        val first = (System.nanoTime() - t) / 1000000
        idle()
        val all = (System.nanoTime() - t) / 1000000
        check("the small image after $first ms, the photo after $all", smallAt in 0..59 && all - first > 1500)
        check("photo", told() == "[live false, photo SAM_8843.JPG, live true]")
        if (!cut) {
            small = null
            shoot()
            until(8000) { small != null }
            Thread.sleep(400)
            val here = camera.loading()
            camera.press()
            check("the button does nothing by itself while a photo arrives: $here %", here in 1..99 && camera.phase() == Camera.Phase.SHOOTING)
            camera.skipPhoto()
            shoot()
            idle()
            check("another photo instead", told() == "[live false, live true, live false, photo SAM_8845.JPG, live true]")
        }
        camera.close(true)
        end()
    }

    private fun album(contact: Contact): Nothing {
        val items = Collections.synchronizedList(ArrayList<Album.Item>())
        val album = Album(contact)
        album.start(object : Album.Listener {
            override fun found(more: List<Album.Item>, all: Boolean) {
                items.addAll(more)
                seen.add("${more.size}" + if (all) " all" else "")
            }

            override fun failed(detail: String) {
                seen.add("failed $detail")
            }

            override fun gone(detail: String) {
                seen.add("gone $detail")
            }
        })
        until(5000) { "0 all" in seen }
        check("list ${items.size}", told() == "[100, 100, 30, 0 all]")
        val first = items[0]
        val movie = items[21]
        check("photo", first.name == "SAM_0001.JPG" && first.type == "image/jpeg" && first.date.startsWith("20") && !first.movie())
        check("movie", movie.name == "SAM_0022.MP4" && movie.movie() && movie.size == 3000000L && album.thumbnail(movie) == null)
        check("small image", album.thumbnail(first) != null)
        album.announce(2)
        val out = ByteArrayOutputStream()
        check("copy", album.copy(first, out, null) == first.size && out.size().toLong() == first.size)
        var steps = 0
        out.reset()
        fun copy(goesOn: (Long) -> Boolean) = album.copy(movie, out, object : Album.Copying {
            override fun copied(bytes: Long): Boolean = goesOn(bytes)
        })
        copy {
            steps++
            true
        }
        check("copy of a movie", out.size() == 3000000 && steps > 10)
        val why = try {
            copy { it < 1000000 }
            "copied"
        } catch (e: IOException) {
            e.message
        }
        check("stopped", why == "stopped")
        album.close(true)
        end()
    }

    private fun push(contact: Contact) {
        val push = Push(contact)
        push.start(object : Push.Listener {
            override fun begin(name: String, size: Long): Push.Target {
                val file = ByteArrayOutputStream()
                return object : Push.Target {
                    override fun out(): OutputStream = file

                    override fun received(bytes: Long) {
                    }

                    override fun end(complete: Boolean) {
                        seen.add(name + if (complete && file.size().toLong() == size) "" else " incomplete")
                    }
                }
            }

            override fun over(detail: String) {
                seen.add("over")
            }
        })
        until(5000) { "over" in seen }
        check("received", told() == "[SAM_0001.JPG, SAM_0002.JPG, SAM_0003.MP4, over]")
        push.close(true)
        end()
    }

    // ------------------------------------------------------------------------ live view

    /** What the camera sends, as long as the block reads it. */
    private fun stream(read: (AviReader) -> Unit) {
        val at = camera.stream()
        val s = Http.open(at[0], at[1].toInt(), 5000)
        s.getOutputStream().write(Http.bytes("GET ${at[2]} HTTP/1.0\r\n\r\n"))
        val from = BufferedInputStream(s.getInputStream())
        Http.readHead(from)
        read(AviReader(from))
        s.close()
    }

    private fun liveView() = stream { avi ->
        var images = 0
        while (images < 45 && avi.next() > 0) {
            images++
        }
        check("live view", images == 45 && avi.codec() == "H264" && avi.width() == 640 && avi.skipped() == 0L)
    }

    /** Empty images between those of the camera: another decoder must show the same, each image several times. */
    private fun nudged() {
        val before = File("build/test/before.h264")
        val after = File("build/test/after.h264")
        val a = ByteArrayOutputStream()
        val b = ByteArrayOutputStream()
        val times = ArrayList<Int>()
        var nudge: Nudge? = null
        stream { avi ->
            for (i in 0 until 50) {
                val len = avi.next()
                a.write(avi.data(), 0, len)
                var d = avi.data().copyOf(len)
                val sps = H264.unit(d, len, H264.SPS)?.let { H264.live(it, true) }
                if (sps != null) {
                    d = H264.replace(d, len, sps)
                    nudge = nudge ?: Nudge.of(sps, H264.unit(d, d.size, H264.PPS))
                }
                b.write(d)
                val more = nudge!!.after(d, d.size)!!
                for (m in more) {
                    b.write(m)
                }
                times.add(1 + more.size)
            }
        }
        before.writeBytes(a.toByteArray())
        after.writeBytes(b.toByteArray())
        val once = sums(before)
        val wanted = once.indices.flatMap { i -> List(times[i]) { once[i] } }
        check("empty images change nothing: ${once.size} and ${wanted.size}", once.size == 50 && 3 in times && 2 in times && sums(after) == wanted)
        check("too special", Nudge.of(bytes(0x67, 77, 0), null) == null && nudge!!.after(bytes(0, 0, 1, 9, 48), 5) == null)
    }

    /** What ffmpeg makes of each image of a stream. */
    private fun sums(f: File): List<String> = ProcessBuilder("ffmpeg", "-v", "error", "-f", "h264", "-i", f.path, "-fps_mode", "passthrough", "-f", "framemd5", "-")
        .redirectErrorStream(true).start().inputStream.bufferedReader().readLines().filter { !it.startsWith("#") }.map { it.substringAfterLast(',').trim() }

    // --------------------------------------------------------------- what the camera says

    override fun changed() {
    }

    override fun reopen() {
        seen.add("reopen")
    }

    override fun liveView(allowed: Boolean) {
        seen.add("live $allowed")
    }

    override fun place(): Position? = null

    override fun taken(file: String) {
        taken = file
    }

    override fun coming(photo: Photo) {
        smallAt = camera.loading()
        small = photo
    }

    override fun photo(photo: Photo) {
        exposure = "${photo.shutter} ${photo.aperture} ${photo.iso}"
        sent = photo
        seen.add("photo ${photo.name}")
    }

    override fun failed(problem: Camera.Problem, detail: String) {
        seen.add("failed $problem")
    }

    override fun gone(detail: String) {
        seen.add("gone $detail")
    }

    private companion object {
        const val ID = "02:12:34:56:78:9a"
    }
}
