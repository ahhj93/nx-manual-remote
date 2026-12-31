package io.github.ahhj93.nxmanualremote.page

import io.github.ahhj93.nxmanualremote.app.Link
import io.github.ahhj93.nxmanualremote.app.Option
import io.github.ahhj93.nxmanualremote.app.Whereabouts
import io.github.ahhj93.nxmanualremote.cam.Camera
import io.github.ahhj93.nxmanualremote.cam.Log
import io.github.ahhj93.nxmanualremote.cam.Monitor
import io.github.ahhj93.nxmanualremote.cam.Position
import io.github.ahhj93.nxmanualremote.cam.Setting
import io.github.ahhj93.nxmanualremote.cam.nanoTime
import io.github.ahhj93.nxmanualremote.cam.sleep
import io.github.ahhj93.nxmanualremote.screen.Area
import io.github.ahhj93.nxmanualremote.screen.FakeScreen
import io.github.ahhj93.nxmanualremote.screen.Viewfinder
import io.github.ahhj93.nxmanualremote.screen.Words
import kotlin.math.min

/**
 * The whole app, with app/test/fake_camera.py: from the search to the goodbye, as a finger
 * does it on a phone that only exists here. Run on a Mac by PagesTest, and elsewhere by
 * app/test/test.sh.
 */
internal class Rehearsal(host: String, address: String, verbose: Boolean, private val check: (String, Boolean) -> Unit) {
    private val lines = ArrayList<String>()
    private val lock = Monitor()

    init {
        Log.to(object : Log.Sink {
            override fun write(line: String) {
                lock.hold { lines.add(line) }
                if (verbose) {
                    println("      $line")
                }
            }
        })
    }

    private fun wrote(what: String): Int = lock.hold { lines.count { it.contains(what) } }

    private val phone = FakePhone(host, address)
    private val link = phone.link

    private fun until(what: String, ms: Int, done: () -> Boolean) {
        val end = nanoTime() + ms * 1000000L
        var ok = done()
        while (!ok && nanoTime() < end) {
            sleep(20)
            ok = done()
        }
        check(what, ok)
    }

    private fun tap(words: String) = check("touches \"$words\"", phone.tap(words))

    // ----------------------------------------------------------------- how the pages look

    /** Each page on each screen: what is on it now. */
    private fun looks(page: String) {
        val before = phone.frame
        val end = phone.end
        for (french in listOf(false, true)) {
            phone.ask { Words.french = french }
            for (s in SIZES) {
                for (letters in listOf(1f, 1.3f, 2f)) {
                    phone.end = s[3] + s[4] > 0
                    phone.size(Frame(s[0], s[1], s[2], letters, Area(s[4], s[3], s[4], s[5])))
                    look("$page on ${s[0].toInt()}x${s[1].toInt()}, letters $letters" + if (french) ", in French" else "")
                }
            }
        }
        phone.ask { Words.french = false }
        phone.end = end
        phone.size(before)
    }

    private fun look(what: String) {
        val f = phone.frame
        val wrong = ArrayList(FakeScreen.faults(phone.draw(), f.width.toInt(), f.height.toInt()))
        val spots = phone.spots().filter { it.act != null }
        for ((i, a) in spots.withIndex()) {
            if (a.at.left < f.edges.left || a.at.right > f.width - f.edges.right + 1 || a.at.top < f.edges.top || a.at.bottom > f.height + 1) {
                wrong.add("${a.words} is not on the screen")
            }
            // what is at the end of the screen can be cut
            if (min(a.at.width, a.at.height) < SMALLEST * f.d && !a.words.startsWith("SAM_") && a.at.bottom < f.height) {
                wrong.add("${a.words} is ${a.at.width / f.d} x ${a.at.height / f.d} dp")
            }
            for (b in spots.subList(i + 1, spots.size)) {
                if (a.at.left < b.at.right - 1 && b.at.left < a.at.right - 1 && a.at.top < b.at.bottom - 1 && b.at.top < a.at.bottom - 1) {
                    wrong.add("${a.words} and ${b.words}")
                }
            }
        }
        if (wrong.isNotEmpty() || spots.isEmpty()) {
            check("$what: everything can be read and touched $wrong", false)
        }
        looked++
    }

    private var looked = 0

    // ---------------------------------------------------------- without the camera

    /** The photos on the phone, in rows, then one at a time. */
    private fun photos() {
        for (i in 1..200) {
            val name = "SAM_" + (1000 + i) + if (i % 50 == 0) ".MP4" else ".JPG"
            phone.files[name] = 1000
            phone.days[name] = 1L + i / 40
        }
        phone.ask { phone.front.look() }
        until("the photos on the phone", 3000) { phone.says("SAM_1001.JPG") && phone.says("Day 1") }
        until("their small images: ${phone.squares}", 3000) { phone.squares in 6..40 && phone.draw().pictures >= 6 }
        looks("the photos")
        phone.swipe(500f, 1500f, 0f, -1200f)
        val at = phone.spots().first { it.words.startsWith("SAM_") }.words
        sleep(400)
        val then = phone.spots().first { it.words.startsWith("SAM_") }.words
        check("the page goes on when the finger left: $at, $then", at != "SAM_1001.JPG" && at < then)
        for (i in 1..40) {
            phone.swipe(500f, 1900f, 0f, -1700f)
        }
        until("down to its end", 3000) { phone.says("Free project") && phone.says("SAM_1200") }
        until("with what it needs of small images: ${phone.squares}", 3000) { phone.squares <= 200 && phone.draw().pictures >= 6 }
        sleep(300) // a finger on a page that moves only stops it
        tap("SAM_1200.MP4, movie")
        check("a movie: ${phone.asked}", phone.asked.last() == "play SAM_1200.MP4")
        tap("SAM_1199.JPG")
        until("a photo", 3000) { phone.says("196/196   SAM_1199.JPG") && phone.draw().pictures == 1 }
        looks("a photo")
        phone.swipe(300f, 1000f, 600f, 10f)
        until("the one before", 3000) { phone.says("195/196   SAM_1198.JPG") }
        phone.tap(500f, 1000f)
        phone.tap(500f, 1000f)
        phone.swipe(300f, 1000f, 600f, 10f)
        sleep(500)
        check("a larger one is pushed", phone.says("195/196"))
        tap("Share")
        check("it is shared: ${phone.asked}", phone.asked.last() == "share SAM_1198.JPG")
        tap("Delete")
        until("the next one takes its place", 3000) { phone.says("195/195   SAM_1199.JPG") }
        check("back", phone.back() && phone.says("NX Manual Remote") && !phone.back())
        phone.files.clear()
        phone.ask { phone.front.look() }
        until("none", 3000) { phone.says("Your photos arrive here and elsewhere") }
        looks("the first page")
        phone.trouble = Front.Note("They cannot go there. ".repeat(5).trim(), "Do something") { phone.asked.add("something") }
        looks("the first page, with something wrong")
        tap("Do something")
        phone.trouble = null
        check("it was done", phone.asked.last() == "something")
    }

    private fun options() {
        tap("Options")
        val grid = Option.name(Option.GRID)
        check("an option is off", phone.find(grid)?.on == false)
        tap(grid)
        check("then on", phone.find(grid)?.on == true && phone.on(Option.GRID))
        phone.place = Front.Place(false, Front.Note("Nobody knows where this is, and nobody will. ".repeat(3).trim(), "Look for it") { phone.asked.add("place") })
        val place = Option.name(Option.PLACE) + ". " + Option.about(Option.PLACE)
        tap(place)
        until("the position is refused", 3000) { phone.says("Nobody knows") && phone.find(place)?.on == false && !phone.on(Option.PLACE) }
        looks("the options")
        tap("Look for it")
        tap("Share the journal")
        check("what was asked: ${phone.asked}", phone.asked.takeLast(2) == listOf("place", "journal"))
        phone.place = Front.Place(true, Front.Note("The phone does not look for it.", "Turn it on") { })
        tap(place)
        until("it is allowed, but not known", 3000) { phone.says("The phone does not look") && phone.find(place)?.on == true }
        phone.place = Front.Place(true, null)
        phone.ask {
            phone.front.hide()
            phone.front.show()
        }
        until("the position is given", 3000) { !phone.says("Nobody knows") && phone.find(place)?.on == true }
        tap("Close")
        check("the first page again", phone.says("Connect the camera"))
    }

    // ------------------------------------------------------------------------ with it

    private fun connects() {
        check("the first page", phone.says("Connect the camera") && phone.says("how to"))
        tap("Connect")
        check("then it looks for the camera", phone.says("Looking for the camera…") && phone.says("nothing yet") && phone.find("Cancel") != null)
        until("the viewfinder", 15000) { phone.ask { phone.scene != null } }
        until("live view", 8000) { (phone.shown?.images ?: 0) > 70 && phone.ask { phone.scene!!.live() } }
        until("what it says of it: ${phone.ask { phone.scene!!.stats() }}", 3000) { phone.ask { phone.scene!!.stats() }.let { it.startsWith("640x480, ") && it.endsWith(" ms in the phone") } }
    }

    private fun quits() {
        tap("Leave")
        until("goodbye", 3000) { phone.ask { link.step == Link.Step.IDLE && phone.scene == null && phone.shown!!.closed && phone.wifi.stops > 1 } }
        check("back to the first page", phone.says("Connect the camera"))
        sleep(500)
    }

    private fun shoot() = tap("Release button")

    private fun phase(): Camera.Phase = phone.ask { link.camera!!.phase() }

    /** With a camera that stays: a photo, then its card and back. */
    fun session() {
        phone.open()
        photos()
        options()
        connects()
        val shown = phone.ask { phone.shown!! }
        phone.ask {
            phone.whereabouts.source = object : Whereabouts.Source {
                override fun allowed(): Boolean = true

                override fun run(on: Boolean) = phone.whereabouts.take(Position(48.0, 2.0, Double.NaN, 10.0, phone.date()), "nobody")
            }
            link.locate()
        }
        check("the position is known", phone.ask { phone.whereabouts.fix() } == Viewfinder.Fix.KNOWN)
        val before = Area().also { it.set(phone.photo) }
        phone.size(Frame(1080f, 2160f, 3f, 1f, Area(0f, 120f, 0f, 60f)))
        check("below what the system hides: ${phone.photo.top}", phone.photo.top >= before.top + 60 && phone.spots().all { it.at.top >= 120 && it.at.bottom <= 2100 })
        for (i in 3..4) {
            shoot()
            until("photo $i, which is only looked at", 12000) { wrote("photo: SAM_884$i.JPG, ") > 0 && phase() == Camera.Phase.READY }
        }
        check("this camera makes no small copy: it was asked ${wrote("_SM: HTTP 400")} time", wrote("_SM: HTTP 400") == 1 && phone.ask { phone.files.isEmpty() })
        phone.ask { link.camera!!.set(Setting.STORAGE, "Smartphone+Camera") }
        until("the storage", 3000) { phone.ask { Link.keeps(link.camera!!) && !link.camera!!.working() } }
        if (phone.find("Close the photo") != null) {
            tap("Close the photo")
        }
        shoot()
        until("a photo is kept", 12000) { phone.ask { phone.files.containsKey("SAM_8845.JPG") } }
        check("with its position", wrote("saved: SAM_8845.JPG with its position") == 1)
        until("ready again", 5000) { phase() == Camera.Phase.READY }
        val n = shown.images
        until("and the live view goes on", 5000) { shown.images > n + 30 }
        if (phone.find("Close the photo") != null) {
            tap("Close the photo")
        }
        tap("Last photo")
        until("it is on the phone", 3000) { phone.says("1/1   SAM_8845.JPG") }
        check("the keys do nothing there", phone.ask { phone.front.scene() } == null)
        tap("Close")
        check("the viewfinder again", phone.find("Release button") != null && phone.ask { phone.front.scene() } === phone.scene)
        phone.again()
        until("also after the app was opened again", 8000) { phone.find("Release button") != null && phone.viewfinders == 2 && phone.shown!!.images > 30 }
        card()
        quits()
        until("the photos that were taken and copied", 3000) { phone.says("SAM_8845.JPG") && phone.says("SAM_0230.JPG") }
        check("$looked looks at the pages", looked > 300)
    }

    private fun card() {
        tap("Photos on the card")
        until("to its card", 15000) { phone.ask { link.transfer?.card?.items?.size == 230 && link.step == Link.Step.READY } }
        check("the viewfinder is closed", phone.ask { phone.scene } == null && phone.shown!!.closed)
        until("what it says", 3000) { phone.says("NX3000") && phone.says("230 files") && phone.says("SAM_0230.JPG") }
        tap("SAM_0230.JPG")
        check("it is chosen", phone.says("SAM_0230.JPG, chosen"))
        looks("the card")
        phone.again()
        check("the same after the app was opened again", phone.says("230 files") && phone.says("SAM_0230.JPG, chosen"))
        tap(phone.spots().last { it.act != null }.words)
        until("a copy", 15000) { phone.ask { phone.files.containsKey("SAM_0230.JPG") && !link.transfer!!.running() } && phone.says("SAM_0230.JPG, copied") }
        check("what it says of it", phone.says("1 file there") && phone.says("229 not copied yet"))
        looks("the card after a copy")
        tap("Live")
        until("and back", 15000) { phone.ask { phone.viewfinders == 3 && (phone.shown?.images ?: 0) > 30 } }
        tap("Last photo")
        until("with what was copied", 3000) { phone.says("1/2   SAM_8845.JPG") }
        check("the back key", phone.back() && phone.find("Release button") != null)
    }

    /**
     * With --live keep --bursts: the live view has gaps after a photo, which are waited for. To
     * open it again leaves the camera silent, until its viewfinder is started again.
     */
    fun gaps() {
        phone.open()
        connects()
        shoot()
        until("a photo", 12000) { wrote("photo: SAM_8843.JPG, ") > 0 && phase() == Camera.Phase.READY }
        val shown = phone.ask { phone.shown!! }
        val before = shown.images
        until("four gaps", 25000) { wrote("live: nothing for 1") + wrote("live: nothing for 2") >= 4 }
        check("the live view goes on in the same connection: ${wrote("first image after")}", wrote("first image after") == 1 && shown.images > before + 100)
        phone.ask { phone.scene!!.stream.reopen() }
        until("silent, so its viewfinder is started again", 25000) { phone.ask { phone.viewfinders } == 2 && wrote("link: no image") == 1 }
        until("the live view is back", 15000) { phone.ask { (phone.shown?.images ?: 0) > 30 && phone.scene!!.live() } }
        quits()
    }

    /**
     * With --places: the camera writes the position in its photos. It is told with its state, or
     * else with each photo: what comes back says which of them it knows. way: how it learns it.
     */
    fun places(way: String) {
        phone.open()
        phone.on(Option.PLACE)
        phone.turn(Option.PLACE, true)
        var latitude = 48.8583736
        phone.ask {
            phone.whereabouts.source = object : Whereabouts.Source {
                override fun allowed(): Boolean = true

                override fun run(on: Boolean) = phone.whereabouts.take(Position(latitude, -2.2944813, 35.0, 5.0, phone.date()), "nobody")
            }
        }
        connects()
        until("the camera knows where it is", 5000) { wrote("GetInfomation <GPSINFO>(place) -> ") == 1 }
        phone.ask { link.camera!!.set(Setting.STORAGE, "Smartphone+Camera") }
        for (i in 3..5) {
            if (i == 5) {
                latitude += 0.01
                phone.ask { phone.whereabouts.take(Position(latitude, -2.2944813, 35.0, 5.0, phone.date()), "nobody") }
            }
            shoot()
            until("photo $i", 12000) { phone.ask { phone.files.containsKey("SAM_884$i.JPG") } && phase() == Camera.Phase.READY }
            if (phone.find("Close the photo") != null) {
                tap("Close the photo")
            }
        }
        check("each copy has the position of the phone", wrote("with its position") == 3)
        val told = wrote("GetInfomation <GPSINFO>(place)")
        val shots = wrote("ShotWithGPS <GPSINFO>(place)")
        when (way) {
            "state" -> check("with its state: $told, $shots", wrote("place: written by the camera (STATE), ") == 1 && told == 2 && shots == 0)
            "shot" -> check("with each photo: $told, $shots", wrote("place: written by the camera (SHOT), ") == 1 && told == 1 && shots == 2)
            "refused" -> check("it wants neither: $told, $shots", wrote(" (STATE), next: SHOT") == 1 && wrote(" (SHOT), next: none") == 1 && told == 1 && shots == 1)
            else -> check("not at all: $told, $shots", wrote("place: written far from the phone (STATE)") == 1 && wrote("next: none") == 1 && told == 1 && shots == 1)
        }
        val unknown = wrote("<GPSINFO>UNKNOWN")
        phone.turn(Option.PLACE, false)
        phone.ask { link.locate() }
        if (way == "state") {
            until("it is told to forget it", 3000) { wrote("<GPSINFO>UNKNOWN") == unknown + 1 }
        }
        check("the place is hidden in the journal", wrote("17589") == 0 && wrote("48.8") == 0 && wrote("826") == 0)
        quits()
    }

    /** With --dark --back 6: the camera leaves during a focus, and the app follows it. */
    fun leaves() {
        phone.open()
        connects()
        phone.ask { link.camera!!.set(Setting.ISO, "1600") }
        until("a choice", 3000) { phone.ask { link.camera!!.state().current(Setting.ISO) == "1600" && !link.camera!!.working() } }
        phone.tap(phone.photo.left + phone.photo.width * 0.2f, phone.photo.top + phone.photo.height * 0.6f)
        until("it left", 8000) { phone.ask { link.expected == "NX3000" && phone.scene == null } }
        check("what it says", phone.says("Reconnecting to NX3000…"))
        looks("the page that waits for it")
        until("it is back", 40000) { phone.ask { phone.viewfinders == 2 && (phone.shown?.images ?: 0) > 30 } }
        until("with the same choice", 5000) { phone.ask { link.camera!!.state().current(Setting.ISO) } == "1600" }
        quits()
    }

    private companion object {
        /** Width, height, pixels of a dp, then what is hidden at the top, on each side and at the bottom. */
        val SIZES = listOf(
            floatArrayOf(1080f, 2160f, 3f, 0f, 0f, 0f), floatArrayOf(2160f, 1080f, 3f, 0f, 0f, 0f), floatArrayOf(720f, 1440f, 2f, 0f, 0f, 0f),
            floatArrayOf(480f, 800f, 1.5f, 0f, 0f, 0f), floatArrayOf(800f, 1280f, 1.33f, 0f, 0f, 0f), floatArrayOf(1179f, 2556f, 3f, 177f, 0f, 102f),
            floatArrayOf(2556f, 1179f, 3f, 0f, 177f, 63f), floatArrayOf(640f, 1136f, 2f, 40f, 0f, 0f)
        )

        /** In dp. */
        const val SMALLEST = 36
    }
}
