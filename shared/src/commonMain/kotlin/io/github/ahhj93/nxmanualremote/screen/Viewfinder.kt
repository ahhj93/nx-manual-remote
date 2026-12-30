package io.github.ahhj93.nxmanualremote.screen

import io.github.ahhj93.nxmanualremote.cam.Camera
import io.github.ahhj93.nxmanualremote.cam.Setting
import io.github.ahhj93.nxmanualremote.screen.Words.tr
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Everything over and around the live image: where it is, what is touched, the buttons and the
 * messages. Its other parts have their own files: ExposureBar, Dial, Tile, Strip, Magnifier,
 * FocusFrame and ReviewPane. Main thread only.
 *
 * On its side, the image fills the screen beside the release button, and the settings lie
 * over it. Upright, there is room under the image for everything.
 */
class Viewfinder(private val cam: Camera, private val host: Host) {
    /** What the phone does for this screen. */
    interface Host {
        /** Milliseconds, that never go back. */
        fun now(): Long

        /** Something has to be drawn again. */
        fun redraw()

        /** Not before that many milliseconds, on this thread. */
        fun later(ms: Int, block: () -> Unit)

        /**
         * Where the whole image of the stream goes once enlarged by zoom, bars included, and the
         * place of the photo: only what is there is seen. degrees: clockwise, then its sides are swapped.
         */
        fun place(stream: Area, photo: Area, zoom: Float, degrees: Int)

        fun streamSize(): IntArray

        fun live(): Boolean

        fun stats(): String

        fun openPhotos()

        /** Whether the photos on the card can be reached from here. */
        fun hasCard(): Boolean

        fun openCard()

        /** A phone without a back key needs a button to leave. */
        fun hasEnd(): Boolean

        fun end()

        /** Whether this phone can show what is in focus. */
        fun peaks(): Boolean

        /** How much is shown of it. 0: nothing. */
        fun peaking(): Int

        fun peaking(level: Int)

        /** Looks at the live view around a place of this screen, which takes a moment: whether there is nothing to focus on. */
        fun look(x: Float, y: Float, then: (Boolean) -> Unit)

        /** Whether the phone knows where it is, for the photos. */
        fun fix(): Fix

        fun on(option: String): Boolean

        fun turn(option: String, on: Boolean)

        /** Whether a photo is kept on the phone, even when it is not shown. */
        fun keeps(): Boolean

        fun click()

        /** strong: for a long press. */
        fun tick(strong: Boolean)
    }

    enum class Fix { OFF, SEARCHING, KNOWN }

    /** A photo just taken. picture: null when it did not arrive. */
    class Review(val picture: Picture?, val name: String, val shutter: String, val aperture: String, val iso: String,
        val small: Boolean = false, val place: Boolean = false,
        /** On the phone. That is known a moment later. */
        var saved: Boolean = false, var notSaved: Boolean = false) {
        /** This is only its small image: the photo is on its way. */
        internal var coming = false
    }

    enum class Touch { DOWN, MOVE, MORE, LESS, UP, CANCEL }

    private val stage = Stage(cam, host)
    private val state = stage.state
    private val img = stage.img
    private val pic = stage.pic

    private val magnifier = Magnifier(stage)
    private val dial = Dial(stage)
    private val review = ReviewPane(stage)
    private val focus = FocusFrame(stage, magnifier, { say(it) }, { message = "" })
    private val mode = Param(Setting.MODE)
    private val bar = ExposureBar(stage) { dial.id == it || pressed?.id == it }
    /** Those that this camera has. */
    private val tiles = ArrayList<Tile>()
    private val everyTile = Tile.all(stage)
    private var strip: Strip? = null

    /** The screen is no longer there. */
    fun close() {
        stage.closed = true
    }

    private fun now(): Long = host.now()

    // ----------------------------------------------------------------------- buttons

    /** words: for a person who does not see it. reach: how far around it a finger still touches it, in dp. */
    private class Button(val name: String, val words: String, val reach: Int, val tap: () -> Unit = {}) {
        val r = Area()
    }

    private val shutter = Button("shutter", tr("Déclencheur", "Release button"), 6)
    private val record = Button("record", tr("Filmer", "Record a movie"), 6) {
        closeAll()
        if (stage.idle()) {
            host.click()
            cam.movie()
        }
    }
    private val thumb = Button("thumb", tr("Dernière photo", "Last photo"), 6) {
        if (stage.idle()) {
            host.openPhotos()
        }
    }
    private val end = Button("end", tr("Quitter", "Leave"), 6) {
        host.click()
        closeAll()
        host.end()
    }
    /** Leads to the photos on the card, beside the focus mode. */
    private val card = Button("card", tr("Photos de la carte", "Photos on the card"), 6) {
        if (stage.idle()) {
            host.click()
            closeAll()
            host.openCard()
        }
    }
    private val info = Button("info", tr("Montrer plus ou moins", "Show more or less"), 2) {
        closeAll()
        hidden = (hidden + 1) % 3
        arrange()
    }
    private val zoomIn = Button("closer", tr("Zoom avant", "Zoom in"), 2)
    private val zoomOut = Button("wider", tr("Zoom arrière", "Zoom out"), 2)
    private val buttons = listOf(shutter, record, thumb, end, card, info, zoomIn, zoomOut)

    /** What does not lie over the image when the phone is on its side: 0 nothing, 1 the settings, 2 the exposure too. */
    private var hidden = 0

    private fun showTiles(): Boolean = !stage.land || hidden == 0

    private fun showExposure(): Boolean = !stage.land || hidden < 2

    // ---------------------------------------------------------------------- geometry

    private var topBar = 0
    /** Height of the exposure bar. */
    private var barHeight = 0
    /** On its side: width of the column of the release button. Upright: where its row begins. */
    private var shutterCol = 0
    private var ctrlTop = 0

    fun size(width: Int, height: Int, density: Float) {
        if (width != stage.w || height != stage.h || density != stage.d) {
            stage.w = width
            stage.h = height
            stage.d = density
            arrange()
        }
    }

    /** The size of the images of the stream is known, or changed. */
    fun resized() = arrange()

    private fun arrange() {
        val w = stage.w
        val h = stage.h
        if (w <= 0 || h <= 0) {
            return
        }
        stage.land = w > h
        stage.exposure = bar.params.any { cam.has(it.id) }
        tiles.clear()
        for (t in everyTile) {
            t.r.clear()
            if (t.offered()) {
                tiles.add(t)
            }
        }
        if (stage.land) frameLand(w, h) else framePort(w, h)
        magnifier.place()
        mode.r.clear()
        bar.clear()
        card.r.clear()
        end.r.clear()
        if (stage.land) layoutLand(h) else layoutPort(w, h)
        val u = stage.u
        val side = if (stage.land) stage.columns else 4 * u
        val bottom = if (stage.land) h - barHeight - 2 * u else img.bottom - 3 * u
        dial.r.set(img.left + side, bottom - 46 * u, img.right - side, bottom)
        review.r.set(0f, 0f, img.right, (if (stage.land) h else ctrlTop).toFloat())
        strip?.place()
        stage.redraw()
    }

    /** The place of the image, and what is left for the rest. */
    private fun frameLand(w: Int, h: Int) {
        stage.u = min(h / 360f, 1.35f * stage.d)
        shutterCol = min(stage.px(84), w / 7)
        barHeight = if (stage.exposure) (40 * stage.u).roundToInt() else 0
        img.set(0f, 0f, (w - shutterCol).toFloat(), h.toFloat())
        ctrlTop = h
    }

    private fun framePort(w: Int, h: Int) {
        stage.u = min(w / 360f, 1.35f * stage.d)
        topBar = max(min(stage.px(36), (h * 0.055f).roundToInt()), (30 * stage.u).roundToInt())
        barHeight = if (stage.exposure) (52 * stage.u).roundToInt() else 0
        val ctrl = (h * 0.125f).roundToInt().coerceIn(stage.px(72), stage.px(104))
        val image = if (magnifier.turned) min(w * 4 / 3, h - topBar - ctrl - stage.px(196)) else w * 3 / 4
        img.set(0f, topBar.toFloat(), w.toFloat(), (topBar + max(image, stage.px(80))).toFloat())
        ctrlTop = h - ctrl
    }

    /** The line of the mode. */
    private fun layoutTop(y: Float) {
        val u = stage.u
        if (cam.has(Setting.MODE)) {
            mode.r.set(8 * u, y, 46 * u, y + 28 * u)
        } else {
            mode.r.set(2 * u, y, 2 * u, y + 28 * u) // only the line of what stands beside it
        }
        var right = img.right - 47 * u
        if (host.hasEnd()) {
            end.r.set(right - 34 * u, y, right, y + 28 * u)
            right -= 40 * u
        }
        if (host.hasCard()) {
            card.r.set(right - 82 * u, y, right, y + 28 * u)
        }
    }

    private fun layoutLand(h: Int) {
        val u = stage.u
        // settings: two columns over the sides of the image
        val cw = 48 * u
        val margin = 6 * u
        val top = 41 * u
        val half = max(6, (tiles.size + 1) / 2)
        val step = min((h - barHeight - 2 * u - top) / half, 56 * u)
        if (showTiles()) {
            for (i in tiles.indices) {
                val x = if (i < half) margin else img.right - margin - cw
                val y = top + i % half * step
                tiles[i].r.set(x, y, x + cw, y + step - 5 * u)
            }
        }
        // exposure: the mode at the top, the rest at the bottom
        if (showExposure()) {
            layoutTop(6 * u)
            bar.place(6 * u, img.right - 12 * u, h - barHeight + 2 * u, h - 4 * u)
        }
        // beside the image: photos, information, release button, movie
        val gap = stage.px(3)
        val cx = img.right + shutterCol / 2f
        val big = min(stage.px(72), shutterCol - 2 * gap)
        shutter.r.square(cx, h / 2f, big.toFloat())
        val free = (h - big) / 2f
        val small = min(stage.px(52).toFloat(), free * 0.4f)
        thumb.r.square(cx, free * 0.28f, small)
        val iy = free * 0.72f
        val ih = min(stage.px(30).toFloat(), free / 4)
        info.r.set(cx - big / 3f, iy - ih / 2, cx + big / 3f, iy + ih / 2)
        record.r.square(cx, h - free / 2, small)
        if (cam.zooms()) {
            val x = stage.columns + 4 * u
            val zy = (top + h - barHeight) / 2
            zoomIn.r.set(x, zy - 50 * u, x + 44 * u, zy - 2 * u)
            zoomOut.r.set(x, zy + 2 * u, x + 44 * u, zy + 50 * u)
        } else {
            zoomIn.r.clear()
            zoomOut.r.clear()
        }
    }

    private fun layoutPort(w: Int, h: Int) {
        val u = stage.u
        val gap = stage.px(3)
        layoutTop((topBar - 28 * u) / 2f)
        bar.place(4 * u, w - 8 * u, img.bottom + 4 * u, img.bottom + barHeight)

        val top = img.bottom + barHeight + gap
        val n = tiles.size
        val cols = if (ctrlTop - top < stage.px(180)) max(6, (n + 1) / 2) else max(4, (n + 2) / 3)
        val rows = (n + cols - 1) / cols
        val unit = min((ctrlTop - top) / max(1, rows), 76 * u)
        val y0 = top + (ctrlTop - top - unit * rows) / 2f
        val cw = (w - 2f * gap) / cols
        val half = gap / 2f + 0.5f * u
        for (i in 0 until n) {
            val x = gap + i % cols * cw
            val y = y0 + i / cols * unit
            tiles[i].r.set(x + half, y + half, x + cw - half, y + unit - half)
        }
        val ch = h - ctrlTop
        val cy = ctrlTop + ch / 2f
        shutter.r.square(w / 2f, cy, min(stage.px(76), ch - stage.px(10)).toFloat())
        val small = min(stage.px(54), ch - stage.px(16)).toFloat()
        thumb.r.square(w * 0.17f, cy, small)
        record.r.square(w * 0.83f, cy, small)
        info.r.clear()
        if (cam.zooms()) {
            val y = pic.top + 8 * u
            zoomOut.r.set(img.centerX - 48 * u, y, img.centerX - 2 * u, y + 40 * u)
            zoomIn.r.set(img.centerX + 2 * u, y, img.centerX + 48 * u, y + 40 * u)
        } else {
            zoomIn.r.clear()
            zoomOut.r.clear()
        }
    }

    // ------------------------------------------------------------------------- state

    private var bars = intArrayOf(0, 0)
    private var zooms = false
    private var noImageSince = 0L
    private val still = stage.Alarm { stage.redraw() }
    private val stuck = stage.Alarm { stage.redraw() }
    private val second = stage.Alarm { recordingOn() }

    /** The camera, the live view or an option changed. */
    fun refresh() {
        if (stage.closed) {
            return
        }
        followImage()
        focus.follow()
        if (!stage.idle()) {
            dial.close()
        }
        val open = strip
        if (open != null && !(open.tile.usable() && open.tile.available())) {
            strip = null
        }
        if (host.live()) {
            noImageSince = 0
        } else if (noImageSince == 0L) {
            noImageSince = now()
            still.set(NO_IMAGE_MS + 50)
            stuck.set(STUCK_MS + 50)
        }
        dial.sync()
        second.stop()
        if (stage.recording()) {
            second.set(250)
        }
        stage.redraw()
    }

    /** The camera was turned, or its image has other proportions. */
    private fun followImage() {
        val degrees = when (state.rotation()) {
            'L' -> 270
            'R' -> 90
            'U' -> 180
            else -> 0
        }
        val b = state.bars()
        if (degrees != magnifier.degrees || b[0] != bars[0] || b[1] != bars[1] || cam.zooms() != zooms) {
            magnifier.turn(degrees)
            bars = b
            zooms = cam.zooms()
            arrange()
        }
    }

    /** The time of the movie goes on. */
    private fun recordingOn() {
        stage.redraw()
        second.set(250)
    }

    // ---------------------------------------------------------------------- messages

    private var message = ""
    private val forget = stage.Alarm {
        message = ""
        stage.redraw()
    }

    fun say(s: String) = say(s, MESSAGE_MS)

    /** ms: for how long. */
    fun say(s: String, ms: Int) {
        message = s
        forget.set(ms)
        stage.redraw()
    }

    fun failed(p: Camera.Problem) {
        when (p) {
            Camera.Problem.FOCUS -> say(tr("Mise au point impossible", "Could not focus"))
            Camera.Problem.SHOT -> say(tr("L'appareil n'a pas pris la photo", "The camera did not take the photo"))
            Camera.Problem.MOVIE -> say(tr("L'appareil a refusé la vidéo", "The camera refused the movie"))
            Camera.Problem.RAW_NOT_SENT -> review.rawNotSent()
            Camera.Problem.NO_PHOTO -> review.noPhoto()
            Camera.Problem.NO_ANSWER -> say(tr("L'appareil ne répond pas", "The camera does not answer"))
            Camera.Problem.SETTING -> say(tr("L'appareil a refusé ce réglage", "The camera refused this setting"))
        }
        dial.sync()
    }

    /** What has to be read now, or "". */
    private fun words(): String = when {
        cam.phase() == Camera.Phase.COUNTDOWN -> tr("Appuie sur le déclencheur pour annuler", "Press the release button to cancel")
        message.isNotEmpty() -> message
        noImageSince == 0L || now() - noImageSince <= NO_IMAGE_MS || review.open || !(stage.idle() || stage.recording()) -> ""
        now() - noImageSince > STUCK_MS -> tr("Pas d'image : relance le Wi-Fi de l'appareil", "No image: start the Wi-Fi of the camera again")
        else -> tr("En attente de l'image…", "Waiting for the image…")
    }

    // ------------------------------------------------------------------------ photos

    /** Beside the release button: the last photo of the phone, before there is a new one. */
    private var last: Picture? = null

    fun last(p: Picture) {
        last = p
        stage.redraw()
    }

    fun photo(r: Review) {
        last = r.picture ?: last
        review.photo(r)
    }

    /** The small image of a photo that is on its way. */
    fun coming(r: Review) = review.coming(r)

    /** Until it is touched. */
    fun show(r: Review) = review.show(r)

    /** The back key: closes what is open. False when nothing was. */
    fun back(): Boolean {
        if (review.open) {
            review.close()
        } else if (strip != null) {
            strip = null
            stage.redraw()
        } else if (dial.id != null) {
            dial.close()
        } else if (magnifier.zoom > 1f) {
            magnifier.whole()
        } else {
            return false
        }
        return true
    }

    // ----------------------------------------------------------------------- drawing

    fun draw(c: Pen) {
        if (stage.w == 0) {
            return
        }
        // everything around the photo is black: the bars of the stream are under it
        val w = stage.w.toFloat()
        c.box(Area(0f, 0f, w, pic.top), Colors.BLACK, 0f)
        c.box(Area(0f, pic.bottom, w, stage.h.toFloat()), Colors.BLACK, 0f)
        c.box(Area(0f, pic.top, pic.left, pic.bottom), Colors.BLACK, 0f)
        c.box(Area(pic.right, pic.top, w, pic.bottom), Colors.BLACK, 0f)

        c.save()
        c.clip(pic)
        drawGrid(c)
        focus.draw(c)
        c.restore()
        if (magnifier.zoom > 1) {
            val x = if (stage.land) max(pic.left, img.left + if (showTiles()) stage.columns else 0f) else pic.left
            magnifier.drawMap(c, x, if (stage.land && showExposure()) (stage.h - barHeight).toFloat() else pic.bottom)
        }
        val open = strip
        if (stage.land && open != null) {
            c.box(img, 0x50000000, 0f)
        }
        if (showExposure()) {
            drawTop(c)
            if (!stage.land || open == null) {
                bar.draw(c)
            }
        } else if (stage.recording()) {
            drawRecording(c, 8 * stage.u, 20 * stage.u)
        }
        for (t in tiles) {
            if (!t.r.empty) {
                t.draw(c, touched === t, open?.tile === t || t.option == Tile.MAGNIFIER && magnifier.zoom > 1, magnifier.zoom)
            }
        }
        drawButtons(c)
        dial.draw(c)
        open?.draw(c)
        drawMessages(c)
        review.draw(c)
    }

    // ----------------------------------------------------------------- on the image

    private fun drawGrid(c: Pen) {
        if (!host.on(GRID) || magnifier.zoom != 1f) {
            return
        }
        for (i in 1 until 3) {
            val x = pic.left + pic.width * i / 3f
            val y = pic.top + pic.height * i / 3f
            c.line(x, pic.top, x, pic.bottom, 0x70FFFFFF, max(1f, 0.7f * stage.u))
            c.line(pic.left, y, pic.right, y, 0x70FFFFFF, max(1f, 0.7f * stage.u))
        }
    }

    private fun drawMessages(c: Pen) {
        val u = stage.u
        if (cam.phase() == Camera.Phase.COUNTDOWN) {
            val r = Area(img.centerX - 52 * u, pic.centerY - 52 * u, img.centerX + 52 * u, pic.centerY + 52 * u)
            c.box(r, Colors.DENSE, 52 * u)
            c.frame(r, Colors.ORANGE, 3 * u, 52 * u)
            c.put(cam.countdown().toString(), img.centerX, pic.centerY, 60 * u, Colors.WHITE, 90 * u)
        }
        val s = words()
        if (s.isEmpty()) {
            return
        }
        val size = c.fit(s, 15 * u, false, img.width - if (stage.land) 2 * stage.columns + 30 * u else 40 * u)
        val half = c.measure(s, size, false) / 2 + 12 * u
        val cy = if (stage.land) 56 * u else pic.top + 24 * u
        c.box(Area(img.centerX - half, cy - 15 * u, img.centerX + half, cy + 15 * u), Colors.DENSE, 15 * u)
        c.centred(s, img.centerX, cy, size, false, Colors.WHITE)
    }

    // ------------------------------------------------------------- the line of the mode

    /** Mode, photos left or movie time, focus. */
    private fun drawTop(c: Pen) {
        val u = stage.u
        val m = mode.r
        val cy = m.centerY
        val glass = if (stage.land) Colors.GLASS else Colors.TILE
        var left = m.right + 6 * u
        val label = Area(0f, m.top + 2 * u, 0f, m.bottom - 2 * u)
        if (!m.empty) {
            val color = bar.color(Setting.MODE)
            c.box(m, glass, 3 * u)
            c.frame(m, color, 1.4f * u, 3 * u)
            c.put(Labels.of(Setting.MODE, cam.value(Setting.MODE)), m.centerX, cy, 19 * u, color, m.width - 6 * u)
        }
        val recording = stage.recording()
        if (recording) {
            drawRecording(c, left, cy)
        } else if (state.shots() >= 0) {
            val n = "[${state.shots()}]"
            label.left = left
            label.right = left + 16 * u + c.measure(n, 15 * u, false)
            c.box(label, glass, 3 * u)
            c.centred(n, label.centerX, cy, 15 * u, false, Colors.WHITE)
            left = label.right + 6 * u
        }
        if (host.fix() != Fix.OFF && !recording) {
            // grey: it does not know yet where it is
            label.left = left
            label.right = left + 40 * u
            c.box(label, glass, 3 * u)
            c.put("GPS", label.centerX, cy, 14 * u, if (host.fix() == Fix.KNOWN) Colors.WHITE else Colors.DIM, 34 * u)
        }
        label.right = img.right - 6 * u
        label.left = label.right - 34 * u
        c.box(label, glass, 3 * u)
        val byHand = state.manualFocus()
        c.put(if (byHand) "MF" else "AF", label.centerX, cy, 15 * u, if (byHand) Colors.ORANGE else Colors.WHITE, 30 * u)
        if (!card.r.empty && !recording) {
            val b = card.r
            val color = if (!stage.calm()) Colors.DIM else if (touched === card) Colors.ORANGE else Colors.WHITE
            drawPlate(c, card, glass)
            Glyph.draw(c, Glyph.CARD, "", b.left + 15 * u, cy, 19 * u, color)
            c.put("Photos", b.left + 53 * u, cy, 14 * u, color, 52 * u)
        }
        if (!end.r.empty && !recording) {
            drawPlate(c, end, glass)
            c.cross(end.r.centerX, cy, u, if (touched === end) Colors.ORANGE else Colors.WHITE)
        }
    }

    private fun drawPlate(c: Pen, b: Button, glass: Int) {
        val down = touched === b
        c.box(b.r, if (down) Colors.PRESSED else glass, 3 * stage.u)
        c.frame(b.r, if (down) Colors.ORANGE else if (stage.land) Colors.EDGE else Colors.LINE, 1.2f * stage.u, 3 * stage.u)
    }

    private fun drawRecording(c: Pen, left: Float, cy: Float) {
        val u = stage.u
        val s = Labels.time(cam.recorded()) + if (state.movieSeconds() > 0) " / " + Labels.time(state.movieSeconds()) else ""
        val r = Area(left, cy - 13 * u, left + 34 * u + c.measure(s, 16 * u, true), cy + 13 * u)
        c.box(r, Colors.DENSE, 3 * u)
        if (now() / 500 % 2 == 0L) {
            c.disc(left + 13 * u, cy, 5.5f * u, Colors.RED)
        }
        c.centred(s, r.centerX + 9 * u, cy, 16 * u, true, Colors.WHITE)
    }

    // ------------------------------------------------------------ the buttons, drawn

    private fun drawButtons(c: Pen) {
        drawShutter(c)
        if (cam.can("StartRecord") && !stage.recording()) {
            val calm = stage.calm()
            ring(c, record.r, if (!calm) Colors.DIM else if (touched === record) Colors.ORANGE else Colors.WHITE)
            c.disc(record.r.centerX, record.r.centerY, (record.r.width / 2f - 7f * stage.d) * 0.72f, if (calm) Colors.RED else 0xFF5A2A28.toInt())
        }
        drawThumb(c)
        if (stage.land) {
            val u = stage.u
            val r = info.r
            c.box(r, if (touched === info) Colors.PRESSED else Colors.TILE, 4 * u)
            c.frame(r, Colors.LINE, u, 4 * u)
            c.put("INFO", r.centerX, r.centerY, 12 * u, if (hidden == 0) Colors.WHITE else Colors.ORANGE, r.width - 4 * u)
        }
        if (!zoomIn.r.empty) {
            drawZoom(c, zoomIn, "T")
            drawZoom(c, zoomOut, "W")
        }
    }

    private fun ring(c: Pen, r: Area, color: Int) = c.ring(r.centerX, r.centerY, r.width / 2f - 2f * stage.d, color, 3f * stage.d)

    private fun drawShutter(c: Pen) {
        val p = cam.phase()
        val r = shutter.r
        val d = stage.d
        val down = touched === shutter
        val inner = r.width / 2f - (if (down) 9f else 7f) * d
        if (p == Camera.Phase.RECORDING) {
            // it ends the movie
            ring(c, r, if (down) Colors.ORANGE else Colors.WHITE)
            val stop = Area()
            stop.square(r.centerX, r.centerY, inner * 1.04f)
            c.box(stop, Colors.RED, 3 * d)
            return
        }
        // while a photo arrives another one can be taken, unless the first one has to be kept
        val free = cam.loading() >= 0 && !host.keeps()
        if (p == Camera.Phase.SHOOTING && !free) {
            ring(c, r, Colors.DIM)
            c.disc(r.centerX, r.centerY, inner, 0xFF3A3A3F.toInt())
        } else {
            ring(c, r, if (down || p != Camera.Phase.READY && !free) Colors.ORANGE else Colors.WHITE)
            c.disc(r.centerX, r.centerY, inner, if (down || p == Camera.Phase.BURST) Colors.ORANGE else 0xFFE9E9EC.toInt())
        }
    }

    /** The last photo, and how much of the next one is here. */
    private fun drawThumb(c: Pen) {
        val u = stage.u
        val r = thumb.r
        val picture = last
        if (picture != null) {
            // its middle, as a square
            val k = r.width / min(picture.width, picture.height)
            c.save()
            c.clip(r)
            c.picture(picture, Area(r.centerX - picture.width * k / 2, r.centerY - picture.height * k / 2, r.centerX + picture.width * k / 2, r.centerY + picture.height * k / 2))
            c.restore()
        } else {
            c.box(r, Colors.TILE, 3 * u)
            Glyph.draw(c, Glyph.PHOTO, "", r.centerX, r.centerY, r.width * 0.55f, Colors.GREY)
        }
        c.frame(r, if (touched === thumb) Colors.ORANGE else Colors.LINE, 1.2f * u, if (picture != null) 0f else 3 * u)
        val here = cam.loading()
        if (here >= 0) {
            c.box(Area(r.left, r.bottom - 4 * u, r.right, r.bottom), Colors.LINE, 0f)
            c.box(Area(r.left, r.bottom - 4 * u, r.left + r.width * here / 100, r.bottom), Colors.ORANGE, 0f)
        }
    }

    private fun drawZoom(c: Pen, b: Button, letter: String) {
        val u = stage.u
        val down = touched === b
        c.box(b.r, if (down) Colors.PRESSED else Colors.DENSE, 4 * u)
        c.frame(b.r, if (down) Colors.ORANGE else Colors.EDGE, u, 4 * u)
        c.put(letter, b.r.centerX, b.r.centerY, 18 * u, Colors.WHITE, b.r.width)
    }

    // ------------------------------------------------------------------------- touch

    /** What can be touched, besides a Button, a Tile or a Param. */
    private enum class Part { REVIEW, STRIP, DIAL, IMAGE }

    /** What is under the finger. */
    private var touched: Any? = null
    private var pressed: Param? = null
    private var downX = 0f
    private var downY = 0f
    /** The image moves with the finger. */
    private var dragged = false
    private var longDone = false
    private val longPress = stage.Alarm {
        if ((touched as? Tile)?.id == Setting.STREAM) {
            longDone = true
            host.tick(true)
            say(host.stats().ifEmpty { tr("Pas encore de mesure", "No figures yet") })
        }
    }

    /** What is there, from the top to the bottom. */
    private fun at(x: Float, y: Float): Any? = when {
        review.open && review.r.contains(x, y) -> Part.REVIEW
        strip?.r?.contains(x, y) == true -> Part.STRIP
        dial.id != null && dial.r.contains(x, y) -> Part.DIAL
        else -> buttons.firstOrNull { it.r.near(x, y, it.reach * stage.d) }
            ?: tiles.firstOrNull { it.r.near(x, y, 2 * stage.u) }
            ?: param(x, y)
            ?: if (pic.contains(x, y)) Part.IMAGE else null
    }

    private fun param(x: Float, y: Float): Param? = when {
        stage.land && strip != null -> null // it lies over them
        mode.r.near(x, y, 7 * stage.u) -> mode
        else -> bar.params.firstOrNull { it.r.near(x, y, 2 * stage.u) }
    }

    /** Only for the tests: the place of a setting, "ISO", of an option, "magnifier", or of a button. null when it is not there. */
    internal fun spot(name: String): Area? {
        val r = (bar.params + mode).firstOrNull { it.id.name == name }?.r
            ?: tiles.firstOrNull { (it.id?.name ?: it.option) == name }?.r
            ?: buttons.firstOrNull { it.name == name }?.r
            ?: if (name == "image") pic else null
        return if (r == null || r.empty) null else r
    }

    /** What can be touched now, for a person who does not see it. */
    fun spots(): List<Pair<String, Area>> {
        val all = ArrayList<Pair<String, Area>>()
        if (review.open) {
            all.add(Pair(tr("Fermer la photo", "Close the photo"), review.r))
            for (b in arrayOf(thumb, shutter, record)) {
                all.add(Pair(b.words, b.r))
            }
            return all.filter { (_, r) -> !r.empty }
        }
        for (p in listOf(mode) + bar.params) {
            all.add(Pair(Labels.name(p.id) + " " + Labels.of(p.id, cam.value(p.id)), p.r))
        }
        for (b in buttons) {
            all.add(Pair(b.words, b.r))
        }
        for (t in tiles) {
            all.add(Pair(t.words(), t.r))
        }
        val open = strip?.r
        return dial.spots() + strip?.spots().orEmpty() + all.filter { (_, r) -> !r.empty && !(open != null && open.contains(r.centerX, r.centerY)) }
    }

    /** at: x and y of each finger on the screen, the first one first. With UP and CANCEL, of the last one that was there. */
    fun touch(what: Touch, at: FloatArray) {
        val x = at[0]
        val y = at[1]
        when (what) {
            Touch.DOWN -> down(x, y)
            Touch.MOVE -> if (touched == Part.DIAL) dial.move(x) else if (touched == Part.IMAGE) dragImage(at)
            Touch.MORE, Touch.LESS -> if (touched == Part.IMAGE) {
                dragged = true
                magnifier.hold(at)
            }
            Touch.UP -> up(x, y, true)
            Touch.CANCEL -> up(x, y, false)
        }
        stage.redraw()
    }

    private fun down(x: Float, y: Float) {
        val t = at(x, y)
        touched = t
        longDone = false
        dragged = false
        downX = x
        downY = y
        if (review.open && t != Part.REVIEW) {
            review.close()
        }
        when {
            t == Part.REVIEW -> review.down()
            t == Part.STRIP -> strip?.down(x, y)
            t == Part.DIAL -> dial.down(x)
            t === shutter -> press()
            t === zoomIn || t === zoomOut -> cam.zoom(t === zoomIn, true)
            t is Param -> pressed = if (stage.editable(t.id)) t else null
            t is Tile -> longPress.set(LONG_MS)
        }
    }

    private fun dragImage(at: FloatArray) {
        if (dragged) {
            magnifier.drag(at)
        } else if (magnifier.zoom != 1f && hypot(at[0] - downX, at[1] - downY) >= 8 * stage.d) {
            dragged = true
            closeAll()
            magnifier.hold(at)
        }
    }

    /** done: false when the system took the finger away. */
    private fun up(x: Float, y: Float, done: Boolean) {
        val t = touched
        val same = done && t != null && at(x, y) === t
        touched = null
        pressed = null
        longPress.stop()
        when {
            t == Part.REVIEW -> review.up(x, y, done)
            t == Part.STRIP -> strip?.up(x, y, done)
            t == Part.DIAL -> dial.up(x, done)
            t === shutter -> letGo(done && shutter.r.near(x, y, 40 * stage.d))
            t === zoomIn || t === zoomOut -> cam.zoom(t === zoomIn, false)
            t == Part.IMAGE && dragged -> magnifier.letGo()
            same && !longDone -> tap(t, x, y)
        }
    }

    private fun tap(t: Any?, x: Float, y: Float) {
        when (t) {
            is Button -> t.tap()
            is Tile -> tapTile(t)
            is Param -> tapParam(t.id)
            Part.IMAGE -> if (strip != null || dial.id != null) {
                closeAll() // a tap elsewhere only closes what is open
            } else {
                tapImage(x, y)
            }
        }
    }

    private fun closeAll() {
        strip = null
        dial.close()
    }

    private fun tapParam(id: Setting) {
        strip = null
        val was = dial.id == id
        dial.close()
        if (!was && stage.editable(id)) {
            host.click()
            dial.open(id)
        }
    }

    private fun tapTile(t: Tile) {
        val was = strip?.tile === t
        closeAll()
        if (!t.usable()) {
            return
        }
        host.click()
        if (t.option == REVIEW) {
            val on = !host.on(REVIEW)
            host.turn(REVIEW, on)
            say(if (on) tr("Aperçu après la photo : activé", "Photo review: on") else tr("Aperçu après la photo : désactivé", "Photo review: off"))
        } else if (t.option == Tile.MAGNIFIER) {
            nextZoom()
        } else if (!was && t.available()) {
            strip = Strip(stage, t) { strip = null }
        } else if (!was && t.id == Setting.FLASH && state.noFlash()) {
            say(tr("Pas de flash sur l'appareil photo", "No flash on the camera"))
        } else if (!was) {
            say(t.label + " : " + tr("pas disponible maintenant", "not available now"))
        }
    }

    private var dragTold = false

    private fun nextZoom() {
        magnifier.next(!state.manualFocus() && focus.pointed())
        if (magnifier.zoom > 1 && !dragTold) {
            dragTold = true
            say(tr("Glisse sur l'image pour la déplacer", "Drag the image to move it"))
        }
    }

    // ------------------------------------------------------------------------- focus

    private fun tapImage(x: Float, y: Float) {
        if (!stage.idle()) {
            return
        }
        if (state.manualFocus()) {
            magnifier.closer(x, y) // the lens is turned by hand: a closer look is what helps
            return
        }
        if (!focus.pointed()) {
            say(tr("Cet appareil choisit lui-même où faire la mise au point", "This camera chooses where to focus by itself"))
            return
        }
        val at = magnifier.seen(x, y)
        val option = cam.value(Setting.TOUCH).uppercase()
        if (option == "OFF") {
            say(tr("L'AF tactile est désactivé", "Touch AF is off"))
        } else if (option.contains("SHOT")) {
            cam.focusPoint(at[0], at[1])
            press()
            letGo(true)
        } else {
            focus.at(at[0], at[1], x, y)
        }
    }

    // ---------------------------------------------------------------- release button

    /** Also for the keys of the phone. */
    fun press() {
        review.close()
        closeAll()
        if (stage.recording()) {
            cam.movie()
            return
        }
        if (cam.loading() >= 0) {
            if (host.keeps()) {
                say(tr("La photo d'avant arrive encore : ", "The photo before is still coming: ") + "${cam.loading()} %")
                return
            }
            cam.skipPhoto() // it stays on the card
        }
        review.next()
        host.tick(false)
        magnifier.whole() // as it will be in the photo
        cam.wantPhotos(host.on(REVIEW) || host.keeps())
        cam.press()
        refresh()
    }

    fun letGo(shoot: Boolean) = cam.release(shoot)

    companion object {
        // the options of the phone
        const val REVIEW = "review"
        const val GRID = "grid"
        const val PEAKING = "peaking"

        internal const val LONG_MS = 500
        private const val MESSAGE_MS = 3000
        private const val NO_IMAGE_MS = 2500
        private const val STUCK_MS = 15000
    }
}
