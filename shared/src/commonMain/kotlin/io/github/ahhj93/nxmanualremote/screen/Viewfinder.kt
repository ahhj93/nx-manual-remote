package io.github.ahhj93.nxmanualremote.screen

import io.github.ahhj93.nxmanualremote.cam.Camera
import io.github.ahhj93.nxmanualremote.cam.Setting
import io.github.ahhj93.nxmanualremote.cam.cut
import io.github.ahhj93.nxmanualremote.cam.nanoTime
import io.github.ahhj93.nxmanualremote.cam.trimmed
import io.github.ahhj93.nxmanualremote.screen.Words.tr
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Everything over and around the live image: settings, exposure, buttons, messages. The same
 * as FinderView.java of the Android app, which does not use this one yet. Main thread only.
 *
 * On its side, the image fills the screen beside the release button, and the settings lie
 * over it. Upright, there is room under the image for everything.
 */
class Viewfinder(private val cam: Camera, private val host: Host) {
    /** What the phone does for this screen. */
    interface Host {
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

    private val state = cam.state()

    /** Calls this once, later, unless it is stopped or set again meanwhile. */
    private inner class Alarm(private val run: () -> Unit) {
        private var turn = 0

        fun set(ms: Int) {
            val mine = ++turn
            host.later(ms) {
                if (mine == turn && !closed) {
                    turn++
                    run()
                }
            }
        }

        fun stop() {
            turn++
        }
    }

    private var closed = false

    /** The screen is no longer there. */
    fun close() {
        closed = true
    }

    private fun now(): Long = nanoTime() / 1000000

    private fun invalidate() = host.redraw()

    // ---------------------------------------------------------------------- geometry

    private var w = 0
    private var h = 0
    /** Pixels of a dp. */
    private var d = 1f
    private var land = false
    /** The unit of the drawings: about 1 dp on a phone. */
    private var u = 1f
    /** Place for the image, then the photo in it, without the black bars of the stream. */
    private val img = Area()
    private val pic = Area()
    private val stream = Area()
    private var topBar = 0
    private var bar = 0
    private var ctrlTop = 0
    /** The camera lets the phone choose at least one of the speed, the aperture, the exposure and the ISO. */
    private var exposure = false
    private var degrees = 0

    private val shutter = Area()
    private val record = Area()
    private val thumb = Area()
    private val infoButton = Area()
    private val zoomIn = Area()
    private val zoomOut = Area()
    private val dialRect = Area()
    private val reviewRect = Area()
    private val fixRect = Area()
    /** Leads to the photos on the card, beside the focus mode. */
    private val cardButton = Area()
    private val endButton = Area()
    private val tmp = Area()
    /** What lies over the image when the phone is on its side: 0 all, 1 no settings, 2 nothing. */
    private var info = 0

    private fun px(v: Int): Int = (v * d).roundToInt()

    fun size(width: Int, height: Int, density: Float) {
        if (width != w || height != h || density != d) {
            w = width
            h = height
            d = density
            arrange()
        }
    }

    private fun arrange() {
        if (w <= 0 || h <= 0) {
            return
        }
        val turned = degrees % 180 != 0
        land = w > h
        exposure = params.any { it.id != Setting.MODE && cam.has(it.id) }
        icons.clear()
        for (i in everyIcon) {
            i.r.clear()
            if (if (i.id == null) i.option != PEAKING || host.peaks() else cam.has(i.id)) {
                icons.add(i)
            }
        }
        if (land) {
            u = min(h / 360f, 1.35f * d)
            shutterCol = min(px(84), w / 7)
            bar = if (exposure) (40 * u).roundToInt() else 0
            img.set(0f, 0f, (w - shutterCol).toFloat(), h.toFloat())
            ctrlTop = h
        } else {
            u = min(w / 360f, 1.35f * d)
            topBar = min(px(36), (h * 0.055f).roundToInt())
            bar = if (exposure) (52 * u).roundToInt() else 0
            val ctrl = (h * 0.125f).roundToInt().coerceIn(px(72), px(104))
            val ih = if (turned) min(w * 4 / 3, h - topBar - ctrl - px(196)) else w * 3 / 4
            img.set(0f, topBar.toFloat(), w.toFloat(), (topBar + max(ih, px(80))).toFloat())
            ctrlTop = h - ctrl
        }
        placeImage(turned)
        for (p in params) {
            p.r.clear()
        }
        cardButton.clear()
        endButton.clear()
        if (land) {
            layoutLand()
        } else {
            layoutPort()
        }
        val side = if (land) columns() else 4 * u
        val bottom = if (land) h - bar - 2 * u else img.bottom - 3 * u
        dialRect.set(img.left + side, bottom - 46 * u, img.right - side, bottom)
        reviewRect.set(0f, 0f, img.right, (if (land) h else ctrlTop).toFloat())
        strip?.place()
        invalidate()
    }

    private var shutterCol = 0

    /** The photo as large as it can be, and the stream around it: its bars fall outside. */
    private fun placeImage(turned: Boolean) {
        val size = host.streamSize()
        val bars = state.bars()
        val bw = bars[0] * size[0] / 640f
        val bh = bars[1] * size[1] / 480f
        val bx = if (turned) bh else bw
        val by = if (turned) bw else bh
        val sw = (if (turned) size[1] else size[0]) - 2 * bx
        val sh = (if (turned) size[0] else size[1]) - 2 * by
        val k = min(img.width / sw, img.height / sh)
        val pw = sw * k
        val ph = sh * k
        pic.set(img.centerX - pw / 2, img.centerY - ph / 2, img.centerX + pw / 2, img.centerY + ph / 2)
        stream.set(pic.left - bx * k, pic.top - by * k, pic.right + bx * k, pic.bottom + by * k)
        enlarge()
    }

    // --------------------------------------------------------------------- magnifier

    /** By how much the image is enlarged, and the middle of what is seen, in parts of the photo. */
    private var zoom = 1f
    private var midX = 0.5f
    private var midY = 0.5f
    /** The same when the image was last enlarged, to come back there. */
    private var keptX = 0.5f
    private var keptY = 0.5f
    private var dragTold = false

    private fun enlargedX(x: Float): Float = (x - pic.left - midX * pic.width) * zoom + pic.centerX

    private fun enlargedY(y: Float): Float = (y - pic.top - midY * pic.height) * zoom + pic.centerY

    private fun enlarged(a: Area) = a.set(enlargedX(a.left), enlargedY(a.top), enlargedX(a.right), enlargedY(a.bottom))

    /** Shows the image with this zoom. */
    private fun enlarge() {
        val half = 0.5f / zoom
        midX = midX.coerceIn(half, 1 - half)
        midY = midY.coerceIn(half, 1 - half)
        val all = Area()
        all.set(stream)
        enlarged(all)
        host.place(all, pic, zoom, degrees)
        invalidate()
    }

    /** The place in the photo, from 0 to 1, that is under this point of the screen. */
    private fun photoX(x: Float): Float = midX + (x - pic.centerX) / pic.width / zoom

    private fun photoY(y: Float): Float = midY + (y - pic.centerY) / pic.height / zoom

    /** What was under the first point goes under the second one. */
    private fun magnify(to: Float, fromX: Float, fromY: Float, toX: Float, toY: Float) {
        val x = photoX(fromX)
        val y = photoY(fromY)
        zoom = to.coerceIn(1f, MAX_ZOOM)
        midX = x - (toX - pic.centerX) / pic.width / zoom
        midY = y - (toY - pic.centerY) / pic.height / zoom
        enlarge()
    }

    private fun wholeImage() {
        if (zoom != 1f) {
            keptX = midX
            keptY = midY
            zoom = 1f
            enlarge()
        }
    }

    /** Once, twice, four times, and once again. */
    private fun nextZoom() {
        if (zoom >= 4) {
            wholeImage()
            return
        }
        if (zoom == 1f) {
            val point = !state.manualFocus() && pointed()
            midX = if (point) focusX() else keptX
            midY = if (point) focusY() else keptY
        }
        zoom = if (zoom < 2) 2f else 4f
        enlarge()
        if (!dragTold) {
            dragTold = true
            say(tr("Glisse sur l'image pour la déplacer", "Drag the image to move it"))
        }
    }

    /** Where the camera focuses, in the photo as it is shown. */
    private fun focusX(): Float {
        val a = cam.focusX() / 100f
        val b = cam.focusY() / 100f
        return if (degrees == 90) 1 - b else if (degrees == 270) b else if (degrees == 180) 1 - a else a
    }

    private fun focusY(): Float {
        val a = cam.focusX() / 100f
        val b = cam.focusY() / 100f
        return if (degrees == 90) a else if (degrees == 270) 1 - a else if (degrees == 180) 1 - b else b
    }

    /** Which part of the photo is seen, in a corner. */
    private fun drawMap(c: Pen) {
        var mw = 60 * u
        var mh = mw * pic.height / pic.width
        if (mh > 60 * u) {
            mw *= 60 * u / mh
            mh = 60 * u
        }
        val left = (if (land) max(pic.left, img.left + if (showSettings()) columns() else 0f) else pic.left) + 8 * u
        val bottom = (if (land && showExposure()) (h - bar).toFloat() else pic.bottom) - 8 * u
        tmp.set(left, bottom - mh, left + mw, bottom)
        c.box(tmp, DENSE, 0f)
        c.frame(tmp, 0xB0FFFFFF.toInt(), 1.1f * u, 0f)
        val half = 0.5f / zoom
        tmp.set(left + (midX - half) * mw, bottom - mh + (midY - half) * mh, left + (midX + half) * mw, bottom - mh + (midY + half) * mh)
        c.frame(tmp, ORANGE, 1.8f * u, 0f)
        tmp.set(left + mw + 5 * u, bottom - 20 * u, left + mw + 45 * u, bottom)
        c.box(tmp, DENSE, 3 * u)
        put(c, Choice.times(zoom), tmp.centerX, tmp.centerY, 14 * u, WHITE, 36 * u)
    }

    // The fingers on the image: their middle and how far they are from it.
    private var dragged = false
    private var handX = 0f
    private var handY = 0f
    private var handSpan = 0f
    private var hands = 0

    /** at: x and y of each finger that stays. */
    private fun hold(at: FloatArray) {
        hands = at.size / 2
        handX = 0f
        handY = 0f
        handSpan = 0f
        for (i in 0 until hands) {
            handX += at[2 * i] / hands
            handY += at[2 * i + 1] / hands
        }
        for (i in 0 until hands) {
            handSpan += hypot(at[2 * i] - handX, at[2 * i + 1] - handY) / hands
        }
    }

    private fun dragImage(at: FloatArray) {
        if (!dragged) {
            if (zoom == 1f || hypot(at[0] - downX, at[1] - downY) < 8 * d) {
                return
            }
            dragged = true
            closeAll()
            hold(at)
            return
        }
        val x = handX
        val y = handY
        val span = handSpan
        hold(at)
        magnify(if (hands > 1 && span > 4 * d) zoom * handSpan / span else zoom, x, y, handX, handY)
    }

    /** Width of a column of settings over the image, with its margins. */
    private fun columns(): Float = 60 * u

    private fun showSettings(): Boolean = !land || info == 0

    private fun showExposure(): Boolean = !land || info < 2

    private fun top(y: Float) {
        if (cam.has(Setting.MODE)) {
            params[0].r.set(8 * u, y, 46 * u, y + 28 * u)
        } else {
            params[0].r.set(2 * u, y, 2 * u, y + 28 * u) // only the line of what stands beside it
        }
        var right = img.right - 47 * u
        if (host.hasEnd()) {
            endButton.set(right - 34 * u, y, right, y + 28 * u)
            right -= 40 * u
        }
        if (host.hasCard()) {
            cardButton.set(right - 82 * u, y, right, y + 28 * u)
        }
    }

    /** The exposure bar: speed, aperture, scale and ISO, between x and x + width. */
    private fun layoutBar(from: Float, width: Float, top: Float, bottom: Float) {
        val gap = 4 * u
        val weight = floatArrayOf(118f, 80f, 188f, 118f)
        var sum = 0f
        for (i in weight.indices) {
            weight[i] = if (cam.has(params[i + 1].id)) weight[i] else 0f
            sum += weight[i]
        }
        val unit = if (sum == 0f) 0f else min((width + gap) / sum, 1.6f * u)
        var x = from + (width + gap - unit * sum) / 2
        for (i in weight.indices) {
            if (weight[i] > 0) {
                params[i + 1].r.set(x, top, x + weight[i] * unit - gap, bottom)
                x += weight[i] * unit
            }
        }
    }

    private fun layoutLand() {
        // settings: two columns over the sides of the image
        val cw = 48 * u
        val margin = 6 * u
        val top = 41 * u
        val half = max(6, (icons.size + 1) / 2)
        val step = min((h - bar - 2 * u - top) / half, 56 * u)
        for (i in icons.indices) {
            if (!showSettings()) {
                icons[i].r.clear()
                continue
            }
            val x = if (i < half) margin else img.right - margin - cw
            val y = top + i % half * step
            icons[i].r.set(x, y, x + cw, y + step - 5 * u)
        }
        // exposure: the mode at the top, the rest at the bottom
        if (showExposure()) {
            top(6 * u)
            layoutBar(6 * u, img.right - 12 * u, h - bar + 2 * u, h - 4 * u)
        }
        // beside the image: photos, information, release button, movie
        val gap = px(3)
        val cx = img.right + shutterCol / 2f
        val big = min(px(72), shutterCol - 2 * gap)
        shutter.square(cx, h / 2f, big.toFloat())
        val free = (h - big) / 2f
        val small = min(px(52).toFloat(), free * 0.4f)
        thumb.square(cx, free * 0.28f, small)
        val iy = free * 0.72f
        val ih = min(px(30).toFloat(), free / 4)
        infoButton.set(cx - big / 3f, iy - ih / 2, cx + big / 3f, iy + ih / 2)
        record.square(cx, h - free / 2, small)
        if (cam.zooms()) {
            val x = columns() + 4 * u
            val zy = (top + h - bar) / 2
            zoomIn.set(x, zy - 50 * u, x + 44 * u, zy - 2 * u)
            zoomOut.set(x, zy + 2 * u, x + 44 * u, zy + 50 * u)
        } else {
            zoomIn.clear()
            zoomOut.clear()
        }
    }

    private fun layoutPort() {
        val gap = px(3)
        top((topBar - 28 * u) / 2f)
        layoutBar(4 * u, w - 8 * u, img.bottom + 4 * u, img.bottom + bar)

        val top = img.bottom + bar + gap
        val n = icons.size
        val cols = if (ctrlTop - top < px(180)) max(6, (n + 1) / 2) else max(4, (n + 2) / 3)
        val rows = (n + cols - 1) / cols
        val unit = min((ctrlTop - top) / max(1, rows), 76 * u)
        val y0 = top + (ctrlTop - top - unit * rows) / 2f
        val cw = (w - 2f * gap) / cols
        val half = gap / 2f + 0.5f * u
        for (i in 0 until n) {
            val x = gap + i % cols * cw
            val y = y0 + i / cols * unit
            icons[i].r.set(x + half, y + half, x + cw - half, y + unit - half)
        }
        val ch = h - ctrlTop
        val cy = ctrlTop + ch / 2f
        shutter.square(w / 2f, cy, min(px(76), ch - px(10)).toFloat())
        val small = min(px(54), ch - px(16)).toFloat()
        thumb.square(w * 0.17f, cy, small)
        record.square(w * 0.83f, cy, small)
        infoButton.clear()
        if (cam.zooms()) {
            val y = pic.top + 8 * u
            zoomOut.set(img.centerX - 48 * u, y, img.centerX - 2 * u, y + 40 * u)
            zoomIn.set(img.centerX + 2 * u, y, img.centerX + 48 * u, y + 40 * u)
        } else {
            zoomIn.clear()
            zoomOut.clear()
        }
    }

    /** Whether a finger can choose where to focus. */
    private fun pointed(): Boolean = cam.can("touchAF") || cam.can("touchAFPoint")

    // ------------------------------------------------------------------------- state

    private class Param(val id: Setting) {
        val r = Area()
    }

    /** id: null for what the app does itself, with its option. */
    private class Icon(val id: Setting?, val option: String, val label: String) {
        val r = Area()
    }

    private val params = arrayOf(Param(Setting.MODE), Param(Setting.SHUTTER), Param(Setting.APERTURE), Param(Setting.EV), Param(Setting.ISO))

    /** Upright: three rows. On its side: the first half on the left, the others on the right. */
    private val icons = ArrayList<Icon>()
    private val everyIcon = arrayOf(
        Icon(Setting.AREA, "", tr("Zone AF", "AF area")),
        Icon(Setting.TOUCH, "", tr("AF tactile", "Touch AF")),
        Icon(null, PEAKING, "Peaking"),
        Icon(null, MAGNIFIER, tr("Loupe", "Magnify")),
        Icon(Setting.DRIVE, "", tr("Acquisition", "Drive")),
        Icon(Setting.METERING, "", tr("Mesure", "Metering")),
        Icon(Setting.QUALITY, "", tr("Qualité", "Quality")),
        Icon(Setting.SIZE, "", tr("Taille", "Size")),
        Icon(Setting.WB, "", tr("Bal. blancs", "White bal.")),
        Icon(Setting.FLASH, "", "Flash"),
        Icon(Setting.MOVIE, "", tr("Vidéo", "Movie")),
        Icon(Setting.STREAM, "", tr("Flux", "Stream")),
        Icon(Setting.STORAGE, "", tr("Stockage", "Storage")),
        Icon(null, REVIEW, tr("Aperçu", "Review")),
    )

    private var bars = intArrayOf(0, 0)
    private var zoomed = false
    private var lastFocus = Camera.Focus.NONE
    private var focusShownUntil = 0L
    private var noImageSince = 0L
    private val again = Alarm { invalidate() }
    private val stillNone = Alarm { invalidate() }
    private val focusOver = Alarm { invalidate() }

    private fun noImage() {
        noImageSince = now()
        again.set(NO_IMAGE_MS + 50)
        stillNone.set(STUCK_MS + 50)
    }

    /** The camera, the live view or an option changed. */
    fun refresh() {
        if (closed) {
            return
        }
        val side = state.rotation()
        val turn = if (side == 'L') 270 else if (side == 'R') 90 else if (side == 'U') 180 else 0
        val b = state.bars()
        if (turn != degrees || b[0] != bars[0] || b[1] != bars[1] || cam.zooms() != zoomed) {
            if (turn != degrees) {
                zoom = 1f
                keptX = 0.5f
                keptY = 0.5f
            }
            degrees = turn
            bars = b
            zoomed = cam.zooms()
            arrange()
        }
        val f = cam.focus()
        if (f != lastFocus) {
            if (f == Camera.Focus.GOOD) {
                host.tick(false)
            }
            lastFocus = f
            focusShownUntil = now() + 2000
            focusOver.set(2050)
        }
        if (cam.phase() != Camera.Phase.READY) {
            closeDial()
        }
        val open = strip
        if (open != null && !(usable(open.icon) && available(open.icon))) {
            strip = null
        }
        if (host.live()) {
            noImageSince = 0
        } else if (noImageSince == 0L) {
            noImage()
        }
        syncDial()
        second.stop()
        if (cam.phase() == Camera.Phase.RECORDING) {
            second.set(250)
        }
        invalidate()
    }

    /** The size of the images of the stream is known, or changed. */
    fun resized() = arrange()

    private val second: Alarm = Alarm { recordingOn() }

    private fun recordingOn() {
        invalidate()
        second.set(250)
    }

    private fun idle(): Boolean = cam.phase() == Camera.Phase.READY

    private fun editable(s: Setting): Boolean = idle() && state.available(s)

    /** Taking a photo is short: nothing is greyed for it. */
    private fun calm(): Boolean {
        val p = cam.phase()
        return p == Camera.Phase.READY || p == Camera.Phase.FOCUSING || p == Camera.Phase.FOCUSED || p == Camera.Phase.SHOOTING
    }

    /** What helps to focus also works during a movie: the camera has nothing to do with it. */
    private fun usable(i: Icon): Boolean = idle() || cam.phase() == Camera.Phase.RECORDING && (i.option == PEAKING || i.option == MAGNIFIER)

    private fun available(i: Icon): Boolean = i.id == null || state.available(i.id)

    // ---------------------------------------------------------------------- messages

    private var message = ""
    /** Where and when a touch only warned that there is nothing to focus on. */
    private var warnedX = 0
    private var warnedY = 0
    private var looks = 0
    private var warnedAt = 0L
    private val forget = Alarm {
        message = ""
        invalidate()
    }

    fun say(s: String) = say(s, MESSAGE_MS)

    /** ms: for how long. */
    fun say(s: String, ms: Int) {
        message = s
        forget.set(ms)
        invalidate()
    }

    fun failed(p: Camera.Problem) {
        when (p) {
            Camera.Problem.FOCUS -> say(tr("Mise au point impossible", "Could not focus"))
            Camera.Problem.SHOT -> say(tr("L'appareil n'a pas pris la photo", "The camera did not take the photo"))
            Camera.Problem.MOVIE -> say(tr("L'appareil a refusé la vidéo", "The camera refused the movie"))
            Camera.Problem.RAW_NOT_SENT -> if (!rawTold && host.on(REVIEW)) {
                rawTold = true
                noPhoto(true)
            }
            Camera.Problem.NO_PHOTO -> noPhoto(false)
            Camera.Problem.NO_ANSWER -> say(tr("L'appareil ne répond pas", "The camera does not answer"))
            Camera.Problem.SETTING -> say(tr("L'appareil a refusé ce réglage", "The camera refused this setting"))
        }
        syncDial()
    }

    // ------------------------------------------------------------------------ review

    /** The photo just taken. It leaves the release button free, so that shooting can go on. */
    private var review: Review? = null
    private var reviewHeld = false
    private var reviewDown = false
    private var rawReason = false
    private var rawTold = false
    private var last: Picture? = null
    private val endReview = Alarm {
        if (!reviewHeld && !reviewDown) {
            closeReview()
        }
    }
    private val holdReview = Alarm {
        if (review != null && reviewDown) {
            reviewDown = false
            reviewHeld = true
            host.tick(true)
            invalidate()
        }
    }

    fun photo(r: Review) {
        if (r.picture != null) {
            last = r.picture
        }
        val before = review
        if (host.on(REVIEW) && !left) {
            val held = reviewHeld && before?.coming == true
            open(r, REVIEW_MS)
            reviewHeld = held
        } else {
            invalidate()
        }
    }

    /** The small image of a photo that is on its way. */
    fun coming(r: Review) {
        r.coming = true
        left = false
        if (host.on(REVIEW)) {
            open(r, 0)
        }
    }

    /** The person closed it before it was there. */
    private var left = false

    /** Until it is touched. */
    /** Beside the release button: the last photo of the phone, before there is a new one. */
    fun last(p: Picture) {
        last = p
        invalidate()
    }

    /** The back key: closes what is open. False when nothing was. */
    fun back(): Boolean {
        if (review != null) {
            closeReview()
        } else if (strip != null) {
            strip = null
            invalidate()
        } else if (dialId != null) {
            closeDial()
        } else if (zoom > 1f) {
            wholeImage()
        } else {
            return false
        }
        return true
    }

    fun show(r: Review) {
        open(r, 0)
        reviewHeld = true
    }

    private fun noPhoto(raw: Boolean) {
        rawReason = raw
        open(Review(null, "", "", "", ""), 8000)
    }

    private fun open(r: Review, ms: Int) {
        review = r
        reviewHeld = false
        reviewDown = false
        if (r.coming) endReview.stop() else endReview.set(ms)
        invalidate()
    }

    private fun closeReview() {
        left = left || review?.coming == true
        review = null
        reviewDown = false
        holdReview.stop()
        endReview.stop()
        invalidate()
    }

    /** "RAW + JPEG", as this camera writes it, or null. */
    private fun rawAndJpeg(): String? = state.values(Setting.QUALITY).firstOrNull { it.uppercase().startsWith("RAW") && it.contains("+") }

    private fun line(c: Pen, s: String, bold: Boolean, color: Int, size: Float, y: Float) =
        centred(c, s, reviewRect.centerX, y, fit(c, s, size * u, bold, reviewRect.width * 0.94f), bold, color)

    private fun drawNoPhoto(c: Pen) {
        val y = reviewRect.centerY
        line(c, tr("Aperçu impossible", "No preview"), true, WHITE, 20f, y - 64f * u)
        line(c, if (rawReason) tr("L'appareil photo n'envoie pas les fichiers RAW au téléphone", "The camera does not send RAW files to the phone")
            else tr("La photo est sur la carte, mais elle n'est pas arrivée", "The photo is on the card, but it did not arrive"), false, GREY, 15f, y - 34f * u)
        fixRect.clear()
        if (rawReason && rawAndJpeg() != null) {
            val half = min(130f * u, reviewRect.width * 0.46f)
            fixRect.set(reviewRect.centerX - half, y - 12f * u, reviewRect.centerX + half, y + 36f * u)
            c.box(fixRect, ORANGE, 6f * u)
            line(c, tr("Passer en RAW + JPEG", "Switch to RAW + JPEG"), true, Colors.BLACK, 16f, fixRect.centerY)
        }
        line(c, tr("Appuie pour fermer", "Tap to close"), false, GREY, 13f, y + 62f * u)
    }

    /** What the photo says, or else the settings, but nothing that is not sure. */
    private fun exposureOf(r: Review): String {
        val shutter = r.shutter.ifEmpty { setting(Setting.SHUTTER) }
        val aperture = r.aperture.ifEmpty { setting(Setting.APERTURE) }
        val iso = r.iso.ifEmpty { setting(Setting.ISO) }
        val s = (if (shutter.isNotEmpty()) label(Setting.SHUTTER, shutter) + "   " else "") +
            (if (aperture.isNotEmpty()) apertureLabel(aperture) + "   " else "") + (if (iso.isNotEmpty()) "ISO " + label(Setting.ISO, iso) else "")
        return if (s.isEmpty()) r.name else s.trim()
    }

    private fun setting(s: Setting): String = if (exposure && state.known(s)) state.current(s) else ""

    private fun drawReview(c: Pen, review: Review) {
        val r = reviewRect
        c.box(r, Colors.BLACK, 0f)
        val picture = review.picture
        if (picture == null) {
            drawNoPhoto(c)
            return
        }
        val line = 34f * u
        val k = min(r.width / picture.width, (if (land) r.height else r.height - line) / picture.height)
        val cy = if (land) r.centerY else r.centerY - line / 2f
        tmp.set(r.centerX - picture.width * k / 2f, cy - picture.height * k / 2f, r.centerX + picture.width * k / 2f, cy + picture.height * k / 2f)
        c.picture(picture, tmp)

        // settings of the photo: over it on its side, below it upright
        val bottom = if (land) r.bottom else min(r.bottom, cy + picture.height * k / 2f + line)
        tmp.set(r.left, bottom - line, r.right, bottom)
        c.box(tmp, 0x99000000.toInt(), 0f)
        var s = exposureOf(review)
        s += if (review.small) "   " + tr("copie réduite", "small copy") else ""
        s += if (review.place) "   GPS" else ""
        s += if (review.coming) "   " + tr("arrive… ", "coming… ") + "${max(0, cam.loading())} %" else ""
        s += if (review.notSaved) "   " + tr("pas enregistrée", "not saved") else if (review.saved) "   " + tr("enregistrée", "saved") else ""
        centred(c, s, r.centerX, bottom - line / 2f, fit(c, s, 17f * u, true, r.width * 0.9f), true, if (review.notSaved) ORANGE else WHITE)
        if (reviewHeld) {
            line(c, tr("Appuie pour fermer", "Tap to close"), false, ORANGE, 13f, r.top + 18f * u)
        }
    }

    // ----------------------------------------------------------------------- drawing

    /** The size with which it is not wider than that. */
    private fun fit(c: Pen, s: String, size: Float, bold: Boolean, maxWidth: Float): Float {
        val width = c.measure(s, size, bold)
        return if (width > maxWidth && width > 0) size * maxWidth / width else size
    }

    /** Text centred on (cx, cy), the same way whatever its letters are. */
    private fun centred(c: Pen, s: String, cx: Float, cy: Float, size: Float, bold: Boolean, color: Int) =
        c.text(s, cx, cy + c.drop(size, bold), size, bold, color, false)

    private fun put(c: Pen, s: String, cx: Float, cy: Float, size: Float, color: Int, maxWidth: Float) =
        centred(c, s, cx, cy, fit(c, s, size, true, maxWidth), true, color)

    /** Points to the right, turned by deg clockwise. */
    private fun triangle(c: Pen, cx: Float, cy: Float, size: Float, deg: Float, color: Int) {
        c.save()
        c.rotate(deg, cx, cy)
        c.trace(Trace().move(cx + size * 0.6f, cy).line(cx - size * 0.4f, cy - size * 0.6f).line(cx - size * 0.4f, cy + size * 0.6f).close(), color, 0f, false)
        c.restore()
    }

    fun draw(c: Pen) {
        if (w == 0) {
            return
        }
        // everything around the photo is black: the bars of the stream are under it
        c.box(Area(0f, 0f, w.toFloat(), pic.top), Colors.BLACK, 0f)
        c.box(Area(0f, pic.bottom, w.toFloat(), h.toFloat()), Colors.BLACK, 0f)
        c.box(Area(0f, pic.top, pic.left, pic.bottom), Colors.BLACK, 0f)
        c.box(Area(pic.right, pic.top, w.toFloat(), pic.bottom), Colors.BLACK, 0f)

        c.save()
        c.clip(pic)
        drawImageMarks(c)
        c.restore()
        if (zoom > 1) {
            drawMap(c)
        }
        val open = strip
        if (land && open != null) {
            c.box(img, 0x50000000, 0f)
        }
        if (showExposure()) {
            drawTop(c)
            if (!land || open == null) {
                drawBar(c)
            }
        } else if (cam.phase() == Camera.Phase.RECORDING) {
            drawRecording(c, 8 * u, 20 * u)
        }
        for (i in icons) {
            if (!i.r.empty) {
                drawIcon(c, i)
            }
        }
        drawButtons(c)
        if (dialId != null) {
            drawDial(c)
        }
        open?.draw(c)
        drawMessages(c)
        review?.let { drawReview(c, it) }
    }

    // ----------------------------------------------------------------- on the image

    /** Thirds and focus frame. */
    private fun drawImageMarks(c: Pen) {
        if (host.on(GRID) && zoom == 1f) {
            for (i in 1 until 3) {
                val x = pic.left + pic.width * i / 3f
                val y = pic.top + pic.height * i / 3f
                c.line(x, pic.top, x, pic.bottom, 0x70FFFFFF, max(1f, 0.7f * u))
                c.line(pic.left, y, pic.right, y, 0x70FFFFFF, max(1f, 0.7f * u))
            }
        }
        if (state.manualFocus() || !host.live()) {
            return
        }
        val f = cam.focus()
        val multi = !pointed() || state.current(Setting.AREA).uppercase().startsWith("MULTI")
        val recent = now() < focusShownUntil || cam.phase() == Camera.Phase.FOCUSED
        val plain = 0xB0FFFFFF.toInt()
        val color = if (f == Camera.Focus.BUSY) ORANGE else if (f == Camera.Focus.GOOD && recent) Colors.GREEN else if (f == Camera.Focus.BAD && recent) RED else plain
        var hw = 24 * u
        var hh = 18 * u
        var cx: Float
        var cy: Float
        if (multi) {
            if (color == plain) {
                return
            }
            cx = pic.centerX
            cy = pic.centerY
            hw = pic.width * 0.3f
            hh = pic.height * 0.3f
        } else {
            if (degrees % 180 != 0) {
                val t = hw
                hw = hh
                hh = t
            }
            cx = max(pic.left + hw, min(pic.right - hw, pic.left + focusX() * pic.width))
            cy = max(pic.top + hh, min(pic.bottom - hh, pic.top + focusY() * pic.height))
        }
        tmp.set(cx - hw, cy - hh, cx + hw, cy + hh)
        enlarged(tmp)
        cx = tmp.centerX
        cy = tmp.centerY
        hw = tmp.width / 2
        hh = tmp.height / 2
        // a dark line under it keeps it visible on a bright image
        for (pass in 0 until 2) {
            val s = min(min(hw, hh) * 0.55f, 16 * u)
            for (i in 0 until 4) {
                val sx = if (i % 2 == 0) -1 else 1
                val sy = if (i < 2) -1 else 1
                c.trace(Trace().move(cx + sx * hw, cy + sy * (hh - s)).line(cx + sx * hw, cy + sy * hh).line(cx + sx * (hw - s), cy + sy * hh),
                    if (pass == 0) 0x80000000.toInt() else color, (if (pass == 0) 3.4f else 1.8f) * u, false)
            }
        }
    }

    private fun drawMessages(c: Pen) {
        var s = message
        if (cam.phase() == Camera.Phase.COUNTDOWN) {
            tmp.set(img.centerX - 52 * u, pic.centerY - 52 * u, img.centerX + 52 * u, pic.centerY + 52 * u)
            c.box(tmp, DENSE, 52 * u)
            c.frame(tmp, ORANGE, 3 * u, 52 * u)
            put(c, cam.countdown().toString(), img.centerX, pic.centerY, 60 * u, WHITE, 90 * u)
            s = tr("Appuie sur le déclencheur pour annuler", "Press the release button to cancel")
        } else if (s.isEmpty() && noImageSince > 0 && now() - noImageSince > NO_IMAGE_MS && review == null && (idle() || cam.phase() == Camera.Phase.RECORDING)) {
            s = if (now() - noImageSince > STUCK_MS) tr("Pas d'image : relance le Wi-Fi de l'appareil", "No image: start the Wi-Fi of the camera again")
                else tr("En attente de l'image…", "Waiting for the image…")
        }
        if (s.isEmpty()) {
            return
        }
        val size = fit(c, s, 15 * u, false, img.width - if (land) 2 * columns() + 30 * u else 40 * u)
        val half = c.measure(s, size, false) / 2 + 12 * u
        val cy = if (land) 56 * u else pic.top + 24 * u
        tmp.set(img.centerX - half, cy - 15 * u, img.centerX + half, cy + 15 * u)
        c.box(tmp, DENSE, 15 * u)
        centred(c, s, img.centerX, cy, size, false, WHITE)
    }

    // ---------------------------------------------------------------------- exposure

    /** A value that the camera sets itself is greyed, but must stay readable over the image. */
    private fun color(p: Param): Int =
        if (dialId == p.id || pressed === p) ORANGE else if (calm() && state.available(p.id)) WHITE else if (land) 0xFFC0C0C6.toInt() else GREY

    /** Mode, photos left or movie time, focus. */
    private fun drawTop(c: Pen) {
        val m = params[0].r
        val cy = m.centerY
        val glass = if (land) GLASS else Colors.TILE
        var left = m.right + 6 * u
        if (!m.empty) {
            val color = color(params[0])
            c.box(m, glass, 3 * u)
            c.frame(m, color, 1.4f * u, 3 * u)
            put(c, label(Setting.MODE, cam.value(Setting.MODE)), m.centerX, cy, 19 * u, color, m.width - 6 * u)
        }
        val recording = cam.phase() == Camera.Phase.RECORDING
        if (recording) {
            drawRecording(c, left, cy)
        } else if (state.shots() >= 0) {
            val n = "[${state.shots()}]"
            tmp.set(left, m.top + 2 * u, left + 16 * u + c.measure(n, 15 * u, false), m.bottom - 2 * u)
            c.box(tmp, glass, 3 * u)
            centred(c, n, tmp.centerX, cy, 15 * u, false, WHITE)
            left = tmp.right + 6 * u
        }
        if (host.fix() != Fix.OFF && !recording) {
            // grey: it does not know yet where it is
            tmp.set(left, m.top + 2 * u, left + 40 * u, m.bottom - 2 * u)
            c.box(tmp, glass, 3 * u)
            put(c, "GPS", tmp.centerX, cy, 14 * u, if (host.fix() == Fix.KNOWN) WHITE else DIM, 34 * u)
        }
        val right = img.right - 6 * u
        tmp.set(right - 34 * u, m.top + 2 * u, right, m.bottom - 2 * u)
        c.box(tmp, glass, 3 * u)
        put(c, if (state.manualFocus()) "MF" else "AF", tmp.centerX, cy, 15 * u, if (state.manualFocus()) ORANGE else WHITE, 30 * u)
        if (!cardButton.empty && !recording) {
            val b = cardButton
            val color = if (!calm()) DIM else if (touched === b) ORANGE else WHITE
            button(c, b, glass)
            Glyph.draw(c, Glyph.CARD, "", b.left + 15 * u, cy, 19 * u, color)
            put(c, "Photos", b.left + 53 * u, cy, 14 * u, color, 52 * u)
        }
        if (!endButton.empty && !recording) {
            button(c, endButton, glass)
            cross(c, endButton.centerX, cy, if (touched === endButton) ORANGE else WHITE)
        }
    }

    private fun button(c: Pen, b: Area, glass: Int) {
        c.box(b, if (touched === b) Colors.PRESSED else glass, 3 * u)
        c.frame(b, if (touched === b) ORANGE else if (land) EDGE else Colors.LINE, 1.2f * u, 3 * u)
    }

    private fun cross(c: Pen, x: Float, y: Float, color: Int) {
        val k = 5 * u
        c.line(x - k, y - k, x + k, y + k, color, 1.8f * u)
        c.line(x - k, y + k, x + k, y - k, color, 1.8f * u)
    }

    private fun drawRecording(c: Pen, left: Float, cy: Float) {
        val s = time(cam.recorded()) + if (state.movieSeconds() > 0) " / " + time(state.movieSeconds()) else ""
        tmp.set(left, cy - 13 * u, left + 34 * u + c.measure(s, 16 * u, true), cy + 13 * u)
        c.box(tmp, DENSE, 3 * u)
        if (now() / 500 % 2 == 0L) {
            c.disc(left + 13 * u, cy, 5.5f * u, RED)
        }
        centred(c, s, tmp.centerX + 9 * u, cy, 16 * u, true, WHITE)
    }

    /** The camera chooses it and does not say what. */
    private fun secret(s: Setting): Boolean = (s == Setting.SHUTTER || s == Setting.APERTURE || s == Setting.ISO) && !state.available(s) && !state.known(s) &&
        cam.value(Setting.MODE).isNotEmpty()

    private fun drawBar(c: Pen) {
        for (p in params) {
            val r = p.r
            if (p.id == Setting.MODE || r.empty) {
                continue
            }
            val sel = dialId == p.id || pressed === p
            val color = color(p)
            c.box(r, if (land) BLOCK else Colors.TILE, 4 * u)
            c.frame(r, if (sel) ORANGE else if (land) EDGE else Colors.LINE, (if (sel) 2f else 1.1f) * u, 4 * u)
            if (p.id == Setting.EV) {
                // in M the scale is the exposure level indicator, so it stays bright
                drawScale(c, r, if (!sel && cam.value(Setting.MODE).equals("M", ignoreCase = true)) WHITE else color)
            } else if (p.id == Setting.ISO) {
                drawIso(c, r, color)
            } else {
                val secret = secret(p.id)
                put(c, if (secret) "AUTO" else label(p.id, cam.value(p.id)), r.centerX, r.centerY, (if (secret) 17 else 23) * u, color, r.width - 10 * u)
            }
        }
    }

    private fun drawIso(c: Pen, r: Area, color: Int) {
        val left = r.left + 6 * u
        tmp.set(left, r.centerY - 6.5f * u, left + 23 * u, r.centerY + 6.5f * u)
        c.box(tmp, color, 2 * u)
        put(c, "ISO", tmp.centerX, tmp.centerY, 11 * u, Colors.BLACK, 21 * u)
        val secret = secret(Setting.ISO)
        put(c, if (secret) "AUTO" else label(Setting.ISO, cam.value(Setting.ISO)), (tmp.right + r.right) / 2f, r.centerY, (if (secret) 17 else 23) * u, color,
            r.right - tmp.right - 8 * u)
    }

    /** "-3..2..1..0..1..2..3+" and the marker underneath. */
    private fun drawScale(c: Pen, r: Area, color: Int) {
        val mark = calm() && state.available(Setting.EV)
        val left = r.left + 5 * u
        val right = r.right - (if (mark) 24 else 5) * u
        val mid = (left + right) / 2f
        val unit = min((right - left) / 7.2f, 30 * u)
        val cy = r.centerY
        val y = cy - 6 * u
        for (i in -9..9) {
            val x = mid + unit * i / 3f
            if (i == 0) {
                triangle(c, x, y, 9 * u, 90f, color)
            } else if (i % 3 == 0) {
                put(c, abs(i / 3).toString(), x, y, 14 * u, color, unit * 0.7f)
            } else {
                c.box(Area(x - 0.8f * u, y + 3 * u, x + 0.8f * u, y + 4.6f * u), color, 0f)
            }
        }
        put(c, "−", mid - unit * 3.42f, y - 3 * u, 10 * u, color, unit)
        put(c, "+", mid + unit * 3.42f, y - 3 * u, 10 * u, color, unit)
        if (mark) {
            drawCompensation(c, r.right - 14 * u, y, 6 * u, color)
        }
        val v = parseEv(cam.value(Setting.EV))
        if (v.isNaN()) {
            return
        }
        if (abs(v) > 3.05f) {
            // off the scale: arrow at the end
            triangle(c, mid + unit * (if (v > 0) 3.2f else -3.2f), cy + 9 * u, 9 * u, if (v > 0) 0f else 180f, ORANGE)
        } else {
            val x = mid + unit * v
            tmp.set(x - 1.8f * u, cy + 4 * u, x + 1.8f * u, min(cy + 14 * u, r.bottom - 2.5f * u))
            c.box(tmp, ORANGE, 0.8f * u)
        }
    }

    /** The +/- symbol of exposure compensation. */
    private fun drawCompensation(c: Pen, cx: Float, cy: Float, k: Float, color: Int) {
        tmp.set(cx - k, cy - k, cx + k, cy + k)
        c.box(tmp, color, k * 0.2f)
        val w = k * 0.17f
        c.line(cx - k * 0.75f, cy + k * 0.75f, cx + k * 0.75f, cy - k * 0.75f, Colors.BLACK, w)
        c.line(cx - k * 0.72f, cy - k * 0.38f, cx - k * 0.08f, cy - k * 0.38f, Colors.BLACK, w)
        c.line(cx - k * 0.4f, cy - k * 0.7f, cx - k * 0.4f, cy - k * 0.06f, Colors.BLACK, w)
        c.line(cx + k * 0.1f, cy + k * 0.45f, cx + k * 0.7f, cy + k * 0.45f, Colors.BLACK, w)
    }

    // ------------------------------------------------------------- tiles and buttons

    /** A drawing, or one or two lines of text. */
    private fun drawChoice(c: Pen, v: Choice, cx: Float, cy: Float, width: Float, color: Int) {
        if (v.icon != Glyph.NONE) {
            Glyph.draw(c, v.icon, v.tag, cx, cy, min(25 * u, width), color)
            return
        }
        val cut = v.text.indexOf('\n')
        if (cut < 0) {
            put(c, v.text, cx, cy, 15 * u, color, width - 6 * u)
        } else {
            put(c, v.text.substring(0, cut), cx, cy - 7 * u, 13 * u, color, width - 6 * u)
            put(c, v.text.substring(cut + 1), cx, cy + 7 * u, 13 * u, color, width - 6 * u)
        }
    }

    private fun drawIcon(c: Pen, i: Icon) {
        val off = if (i.option == PEAKING) host.peaking() == 0 else i.option == REVIEW && !host.on(REVIEW)
        val v = when {
            i.id != null -> Choice.of(i.id, cam.value(i.id))
            i.option == PEAKING -> Choice.icon(if (off) Glyph.PEAKING_OFF else Glyph.PEAKING, i.label)
            i.option == MAGNIFIER -> Choice.magnifier(zoom)
            else -> Choice.icon(if (off) Glyph.PHOTO_OFF else Glyph.PHOTO, i.label)
        }
        val on = (calm() || usable(i)) && available(i)
        val open = strip?.icon === i || i.option == MAGNIFIER && zoom > 1
        val label = !land && i.r.height >= 46 * u && i.r.width >= 44 * u
        c.box(i.r, if (touched === i) Colors.PRESSED else if (land) GLASS else Colors.TILE, 4 * u)
        drawChoice(c, v, i.r.centerX, i.r.centerY - if (label) 7 * u else 0f, i.r.width, if (open) ORANGE else if (!on || off) DIM else WHITE)
        if (label) {
            c.text(i.label, i.r.centerX, i.r.bottom - 6 * u, fit(c, i.label, 11f * u, false, i.r.width * 0.94f), false, if (on) GREY else DIM, false)
        }
        if (open) {
            tmp.set(i.r)
            tmp.inset(u)
            c.frame(tmp, ORANGE, 2.2f * u, 4 * u)
        }
    }

    private fun ring(c: Pen, r: Area, color: Int) = c.ring(r.centerX, r.centerY, r.width / 2f - 2f * d, color, 3f * d)

    private fun drawButtons(c: Pen) {
        val p = cam.phase()
        val recording = p == Camera.Phase.RECORDING
        val down = touched === shutter
        val inner = shutter.width / 2f - (if (down) 9f else 7f) * d
        if (recording) {
            // the release button ends the movie
            ring(c, shutter, if (down) ORANGE else WHITE)
            tmp.square(shutter.centerX, shutter.centerY, inner * 1.04f)
            c.box(tmp, RED, 3 * d)
        } else {
            // while a photo arrives another one can be taken, unless the first one has to be kept
            val free = cam.loading() >= 0 && !host.keeps()
            val on = p != Camera.Phase.SHOOTING || free
            ring(c, shutter, if (!on) DIM else if (down || p != Camera.Phase.READY && !free) ORANGE else WHITE)
            c.disc(shutter.centerX, shutter.centerY, inner, if (!on) 0xFF3A3A3F.toInt() else if (down || p == Camera.Phase.BURST) ORANGE else 0xFFE9E9EC.toInt())
        }
        if (cam.can("StartRecord") && !recording) {
            ring(c, record, if (!calm()) DIM else if (touched === record) ORANGE else WHITE)
            c.disc(record.centerX, record.centerY, (record.width / 2f - 7f * d) * 0.72f, if (calm()) RED else 0xFF5A2A28.toInt())
        }
        val picture = last
        if (picture != null) {
            // its middle, as a square
            val k = thumb.width / min(picture.width, picture.height)
            tmp.set(thumb.centerX - picture.width * k / 2, thumb.centerY - picture.height * k / 2, thumb.centerX + picture.width * k / 2, thumb.centerY + picture.height * k / 2)
            c.save()
            c.clip(thumb)
            c.picture(picture, tmp)
            c.restore()
        } else {
            c.box(thumb, Colors.TILE, 3 * u)
            Glyph.draw(c, Glyph.PHOTO, "", thumb.centerX, thumb.centerY, thumb.width * 0.55f, GREY)
        }
        c.frame(thumb, if (touched === thumb) ORANGE else Colors.LINE, 1.2f * u, if (picture != null) 0f else 3 * u)
        val coming = cam.loading()
        if (coming >= 0) {
            tmp.set(thumb.left, thumb.bottom - 4 * u, thumb.right, thumb.bottom)
            c.box(tmp, Colors.LINE, 0f)
            tmp.right = thumb.left + thumb.width * coming / 100
            c.box(tmp, ORANGE, 0f)
        }
        if (land) {
            c.box(infoButton, if (touched === infoButton) Colors.PRESSED else Colors.TILE, 4 * u)
            c.frame(infoButton, Colors.LINE, u, 4 * u)
            put(c, "INFO", infoButton.centerX, infoButton.centerY, 12 * u, if (info == 0) WHITE else ORANGE, infoButton.width - 4 * u)
        }
        if (!zoomIn.empty) {
            for (z in arrayOf(zoomIn, zoomOut)) {
                c.box(z, if (touched === z) Colors.PRESSED else DENSE, 4 * u)
                c.frame(z, if (touched === z) ORANGE else EDGE, u, 4 * u)
                put(c, if (z === zoomIn) "T" else "W", z.centerX, z.centerY, 18 * u, WHITE, z.width)
            }
        }
    }

    // -------------------------------------------------------------------------- dial

    private var dialId: Setting? = null
    private var dialItems: List<String> = emptyList()
    private var dialPos = 0f
    private var dialTick = 0
    private var dialTarget = 0
    private var dialDrag = false
    private var dialMoved = false
    private var dialPending = false
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private val commit = Alarm { commitDial() }
    private val autoClose = Alarm { closeDial() }

    /** An odd number of values fits exactly between the arrows, so none is cut in half. */
    private fun spacing(): Float {
        val free = dialRect.width - 2 * arrow()
        val n = (free / (56 * u)).toInt()
        return free / max(3, if (n % 2 == 0) n - 1 else n)
    }

    private fun arrow(): Float = 32 * u

    /** The values move under a frame that stays in the middle. */
    private fun drawDial(c: Pen) {
        val id = dialId ?: return
        val r = dialRect
        c.box(r, if (land) 0xB4000000.toInt() else 0xD20C0C0E.toInt(), 5 * u)
        val cx = r.centerX
        val cy = r.centerY
        val sp = spacing()
        val left = r.left + arrow()
        val right = r.right - arrow()
        val n = dialItems.size
        val near = dialPos.roundToInt()
        c.save()
        c.clip(Area(left, r.top, right, r.bottom))
        for (i in 0 until n) {
            val x = cx + (i - dialPos) * sp
            if (x < left - sp || x > right + sp) {
                continue
            }
            val dist = min(1f, abs(i - dialPos))
            val s = label(id, dialItems[i])
            centred(c, s, x, cy, fit(c, s, (21f - 5f * dist) * u, i == near, sp - 8 * u), i == near, if (i == near) ORANGE else WHITE)
        }
        c.restore()
        tmp.set(cx - sp / 2f + u, r.top + 5 * u, cx + sp / 2f - u, r.bottom - 5 * u)
        c.frame(tmp, ORANGE, 1.8f * u, 4 * u)
        c.frame(r, EDGE, 1.1f * u, 5 * u)
        triangle(c, r.left + arrow() / 2f, cy, 12 * u, 180f, if (near > 0) ORANGE else DIM)
        triangle(c, r.right - arrow() / 2f, cy, 12 * u, 0f, if (near < n - 1) ORANGE else DIM)
    }

    private fun openDial(id: Setting) {
        closeDial()
        val values = state.values(id)
        if (values.isEmpty()) {
            return
        }
        dialId = id
        dialItems = values
        dialPos = max(0, values.indexOf(cam.value(id))).toFloat()
        dialTick = dialPos.roundToInt()
        autoClose.set(DIAL_CLOSE_MS)
        invalidate()
    }

    private fun closeDial() {
        if (dialId == null) {
            return
        }
        slide = null
        autoClose.stop()
        commitDial()
        dialDrag = false
        dialId = null
        invalidate()
    }

    /** Follow the camera: a value it refused or corrected snaps back here. */
    private fun syncDial() {
        val id = dialId
        if (id == null || dialDrag || dialPending || slide != null) {
            return
        }
        if (!editable(id)) {
            closeDial()
            return
        }
        dialItems = state.values(id)
        val i = max(0, dialItems.indexOf(cam.value(id)))
        if (i.toFloat() != dialPos) {
            dialPos = i.toFloat()
            dialTick = i
            invalidate()
        }
    }

    private fun turnDial(p: Float) {
        dialPos = max(0f, min(dialItems.size - 1f, p))
        val t = dialPos.roundToInt()
        if (t != dialTick) {
            dialTick = t
            host.tick(false)
        }
        invalidate()
    }

    /** The dial on its way to a value, slower and slower. */
    private class Slide(val from: Float, val to: Int, val start: Long, val ms: Int)

    private var slide: Slide? = null
    private val step = Alarm { slideOn() }

    private fun settle(to: Int) {
        val target = to.coerceIn(0, max(0, dialItems.size - 1))
        dialPending = true
        dialTarget = target
        slide = Slide(dialPos, target, now(), (120 + 40 * abs(target - dialPos)).roundToInt().coerceIn(120, 420))
        slideOn()
    }

    private fun slideOn() {
        val s = slide ?: return
        val part = min(1f, (now() - s.start) / s.ms.toFloat())
        if (part < 1) {
            turnDial(s.from + (s.to - s.from) * (1 - (1 - part) * (1 - part)))
            step.set(8)
        } else {
            slide = null
            turnDial(s.to.toFloat())
            commit.set(COMMIT_MS)
        }
    }

    private fun commitDial() {
        commit.stop()
        val id = dialId
        if (id == null || !dialPending || dialItems.isEmpty()) {
            return
        }
        dialPending = false
        val v = dialItems[dialTarget.coerceIn(0, dialItems.size - 1)]
        if (idle() && v != cam.value(id)) {
            cam.set(id, v)
        }
    }

    // ------------------------------------------------------------------------- strip

    private var strip: Strip? = null

    /** The values of a tile, over the bottom of the screen. */
    private inner class Strip(val icon: Icon) {
        private val values: List<String> = if (icon.id == null) listOf("0", "1", "2", "3") else state.values(icon.id)
        private val choices = values.map { if (icon.id == null) Choice.peaking(it.toInt()) else Choice.of(icon.id, it) }
        val r = Area()
        private val cell = Area()
        private var cols = 1
        private var cw = 0f
        private var ch = 0f
        private var down = -1

        init {
            place()
        }

        private fun value(): String = if (icon.id == null) host.peaking().toString() else cam.value(icon.id)

        private fun choose(v: String) {
            if (icon.id == null) {
                host.peaking(v.toInt())
            } else if (v != value()) {
                cam.set(icon.id, v)
            }
        }

        fun place() {
            val left = if (land) columns() else 4 * u
            val right = if (land) img.right - columns() else w - 4 * u
            val n = max(1, choices.size)
            val fit = max(1, ((right - left - 8 * u) / (54 * u)).toInt())
            val rows = (n + fit - 1) / fit
            cols = (n + rows - 1) / rows
            cw = min(78 * u, (right - left - 8 * u) / cols)
            ch = 48 * u
            val bottom = h - 4 * u
            r.set(left, bottom - 34 * u - rows * ch, right, bottom)
        }

        private fun cell(i: Int) {
            val x = r.centerX - cols * cw / 2f + i % cols * cw
            val y = r.top + 30 * u + i / cols * ch
            cell.set(x + 2 * u, y + 2 * u, x + cw - 2 * u, y + ch - 2 * u)
        }

        private fun at(x: Float, y: Float): Int {
            for (i in choices.indices) {
                cell(i)
                cell.inset(-2 * u)
                if (cell.contains(x, y)) {
                    return i
                }
            }
            return -1
        }

        fun draw(c: Pen) {
            c.box(r, if (land) 0xEE121214.toInt() else 0xFF121214.toInt(), 5 * u)
            c.frame(r, EDGE, 1.1f * u, 5 * u)
            val chosen = values.indexOf(value())
            val y = r.top + 16 * u
            val size = fit(c, icon.label, 14 * u, false, r.width * 0.4f)
            c.text(icon.label, r.left + 12 * u, y + c.drop(size, false), size, false, GREY, true)
            val x = r.left + 22 * u + c.measure(icon.label, size, false)
            if (chosen >= 0) {
                val name = choices[chosen].name
                val s = fit(c, name, 15 * u, true, r.right - 44 * u - x)
                c.text(name, x, y + c.drop(s, true), s, true, WHITE, true)
            }
            cross(c, r.right - 18 * u, y, GREY)
            for (i in choices.indices) {
                cell(i)
                val on = i == chosen
                c.box(cell, if (on || i == down) Colors.PRESSED else 0xFF26262A.toInt(), 4 * u)
                if (on) {
                    c.frame(cell, ORANGE, 2.2f * u, 4 * u)
                }
                drawChoice(c, choices[i], cell.centerX, cell.centerY, cell.width, WHITE)
            }
        }

        fun touch(what: Touch, x: Float, y: Float) {
            if (what == Touch.DOWN) {
                down = at(x, y)
                if (x > r.right - 44 * u && y < r.top + 32 * u) {
                    strip = null
                }
            } else if (what == Touch.UP) {
                val i = down
                down = -1
                if (i >= 0 && i == at(x, y) && usable(icon)) {
                    host.click()
                    choose(values[i])
                    strip = null
                }
            } else {
                down = -1
            }
            invalidate()
        }
    }

    // ------------------------------------------------------------------------- touch

    /** The button, the tile or the area under the finger. */
    private var touched: Any? = null
    private var pressed: Param? = null
    private var longDone = false
    private val longPress = Alarm {
        if ((touched as? Icon)?.id == Setting.STREAM) {
            longDone = true
            host.tick(true)
            say(host.stats().ifEmpty { tr("Pas encore de mesure", "No figures yet") })
        }
    }

    /** What is there, from the top to the bottom. */
    private fun at(x: Float, y: Float): Any? {
        if (review != null && reviewRect.contains(x, y)) {
            return REVIEWED
        }
        if (strip?.r?.contains(x, y) == true) {
            return STRIP
        }
        if (dialId != null && dialRect.contains(x, y)) {
            return DIAL
        }
        for (b in arrayOf(shutter, record, thumb, endButton, cardButton, infoButton, zoomIn, zoomOut)) {
            if (b.near(x, y, if (b === shutter || b === record || b === thumb || b === cardButton || b === endButton) 6 * d else 2 * d)) {
                return b
            }
        }
        for (i in icons) {
            if (i.r.near(x, y, 2 * u)) {
                return i
            }
        }
        for (p in params) {
            if ((!land || strip == null) && p.r.near(x, y, if (p.id == Setting.MODE) 7 * u else 2 * u)) {
                return p
            }
        }
        return if (pic.contains(x, y)) IMAGE else null
    }

    /** Only for the tests: the middle of a setting, "ISO", of an option, "magnifier", or of a button. null when it is not there. */
    internal fun spot(name: String): FloatArray? {
        val r = params.firstOrNull { it.id.name == name }?.r ?: icons.firstOrNull { it.id?.name == name || it.id == null && it.option == name }?.r ?: when (name) {
            "shutter" -> shutter
            "record" -> record
            "thumb" -> thumb
            "info" -> infoButton
            "end" -> endButton
            "card" -> cardButton
            "image" -> pic
            else -> null
        }
        return if (r == null || r.empty) null else floatArrayOf(r.centerX, r.centerY)
    }

    /** The last places of the finger on the dial, and when, for its speed. */
    private val trail = ArrayList<Pair<Long, Float>>()

    /** at: x and y of each finger on the screen, the first one first. With UP and CANCEL, of the last one that was there. */
    fun touch(what: Touch, at: FloatArray) {
        val x = at[0]
        val y = at[1]
        when (what) {
            Touch.DOWN -> down(x, y)
            Touch.MOVE -> if (touched === DIAL && dialDrag) drag(x) else if (touched === IMAGE) dragImage(at)
            Touch.MORE, Touch.LESS -> if (touched === IMAGE) {
                dragged = true
                hold(at)
            }
            Touch.UP -> up(x, y, true)
            Touch.CANCEL -> up(x, y, false)
        }
        invalidate()
    }

    private fun down(x: Float, y: Float) {
        val t = at(x, y)
        touched = t
        longDone = false
        dragged = false
        downX = x
        downY = y
        if (review != null && t !== REVIEWED) {
            closeReview()
        }
        if (t === REVIEWED) {
            reviewDown = true
            holdReview.set(LONG_MS)
        } else if (t === STRIP) {
            strip?.touch(Touch.DOWN, x, y)
        } else if (t === DIAL) {
            autoClose.set(DIAL_CLOSE_MS)
            slide = null
            commit.stop()
            dialDrag = true
            dialMoved = false
            lastX = x
            trail.clear()
            trail.add(Pair(now(), x))
        } else if (t === shutter) {
            press()
        } else if (t === zoomIn || t === zoomOut) {
            cam.zoom(t === zoomIn, true)
        } else if (t is Param) {
            pressed = if (editable(t.id)) t else null
        } else if (t is Icon) {
            longPress.set(LONG_MS)
        }
    }

    private fun drag(x: Float) {
        trail.add(Pair(now(), x))
        if (!dialMoved && abs(x - downX) > 8f * d) {
            dialMoved = true
            lastX = x
        }
        if (dialMoved) {
            turnDial(dialPos - (x - lastX) / spacing())
            lastX = x
        }
    }

    private fun up(x: Float, y: Float, done: Boolean) {
        val t = touched
        val same = done && t != null && at(x, y) === t
        touched = null
        pressed = null
        longPress.stop()
        if (t === REVIEWED) {
            holdReview.stop()
            if (reviewDown && done) {
                val fix = review?.let { it.picture == null } == true && fixRect.contains(x, y)
                closeReview()
                val raw = rawAndJpeg()
                if (fix && raw != null) {
                    cam.set(Setting.QUALITY, raw)
                }
            }
            reviewDown = false
        } else if (t === STRIP) {
            strip?.touch(if (done) Touch.UP else Touch.CANCEL, x, y)
        } else if (t === DIAL) {
            endDrag(x, done)
        } else if (t === shutter) {
            letGo(done && shutter.near(x, y, 40 * d))
        } else if (t === zoomIn || t === zoomOut) {
            cam.zoom(t === zoomIn, false)
        } else if (t === IMAGE && dragged) {
            if (zoom < NEARLY) {
                wholeImage()
            }
        } else if (longDone || !same) {
            return
        } else if (t === record) {
            closeAll()
            if (idle()) {
                host.click()
                cam.movie()
            }
        } else if (t === thumb) {
            if (idle()) {
                host.openPhotos()
            }
        } else if (t === endButton) {
            host.click()
            closeAll()
            host.end()
        } else if (t === cardButton) {
            if (idle()) {
                host.click()
                closeAll()
                host.openCard()
            }
        } else if (t === infoButton) {
            closeAll()
            info = (info + 1) % 3
            arrange()
        } else if (t is Icon) {
            touchIcon(t)
        } else if (t is Param) {
            strip = null
            if (dialId == t.id) {
                closeDial()
            } else {
                closeDial()
                if (editable(t.id)) {
                    host.click()
                    openDial(t.id)
                }
            }
        } else if (t === IMAGE) {
            if (strip != null || dialId != null) {
                closeAll() // a tap elsewhere only closes what is open
            } else {
                touchImage(x, y)
            }
        }
    }

    private fun closeAll() {
        strip = null
        closeDial()
    }

    private fun endDrag(x: Float, done: Boolean) {
        if (!dialDrag) {
            return
        }
        dialDrag = false
        autoClose.set(DIAL_CLOSE_MS)
        val near = dialPos.roundToInt()
        if (!done) {
            settle(near)
        } else if (dialMoved) {
            trail.add(Pair(now(), x))
            settle((dialPos - speed() * 0.12f / spacing()).roundToInt())
        } else if (x < dialRect.left + arrow()) {
            settle(near - 1)
        } else if (x > dialRect.right - arrow()) {
            settle(near + 1)
        } else {
            settle((dialPos + (x - dialRect.centerX) / spacing()).roundToInt())
        }
    }

    /** Pixels per second, over the last tenth of a second. */
    private fun speed(): Float {
        val end = trail.last()
        val start = trail.first { end.first - it.first <= 100 }
        val ms = end.first - start.first
        return if (ms < 5) 0f else (end.second - start.second) * 1000 / ms
    }

    private fun touchIcon(i: Icon) {
        val was = strip?.icon === i
        closeAll()
        if (!usable(i)) {
            return
        }
        host.click()
        if (i.option == REVIEW) {
            val on = !host.on(REVIEW)
            host.turn(REVIEW, on)
            say(if (on) tr("Aperçu après la photo : activé", "Photo review: on") else tr("Aperçu après la photo : désactivé", "Photo review: off"))
        } else if (i.option == MAGNIFIER) {
            nextZoom()
        } else if (!was && available(i)) {
            strip = Strip(i)
        } else if (!was && i.id == Setting.FLASH && state.noFlash()) {
            say(tr("Pas de flash sur l'appareil photo", "No flash on the camera"))
        } else if (!was) {
            say(i.label + " : " + tr("pas disponible maintenant", "not available now"))
        }
    }

    private fun touchImage(x: Float, y: Float) {
        val a = photoX(x)
        val b = photoY(y)
        // back to the image as the camera sees it
        val fx = if (degrees == 90) b else if (degrees == 270) 1 - b else if (degrees == 180) 1 - a else a
        val fy = if (degrees == 90) 1 - a else if (degrees == 270) a else if (degrees == 180) 1 - b else b
        val px = (fx * 100).toInt().coerceIn(0, 99)
        val py = (fy * 100).toInt().coerceIn(0, 99)
        if (!idle()) {
            return
        }
        if (state.manualFocus()) {
            // the lens is turned by hand: a closer look is what helps
            if (zoom > 1) {
                wholeImage()
            } else {
                magnify(2f, x, y, x, y)
            }
            return
        }
        if (!pointed()) {
            say(tr("Cet appareil choisit lui-même où faire la mise au point", "This camera chooses where to focus by itself"))
            return
        }
        val option = cam.value(Setting.TOUCH).uppercase()
        if (option == "OFF") {
            say(tr("L'AF tactile est désactivé", "Touch AF is off"))
        } else if (option.contains("SHOT")) {
            cam.focusPoint(px, py)
            press()
            letGo(true)
        } else {
            focus(px, py, x, y)
        }
    }

    /**
     * An NX3000 sometimes closes the link while it focuses, the more so the longer it takes.
     * Where there is nothing to see it searches for long, and in vain. So the first touch
     * there only warns.
     */
    private fun focus(px: Int, py: Int, x: Float, y: Float) {
        val sure = warnedAt > 0 && now() - warnedAt < SURE_MS && abs(px - warnedX) < NEAR && abs(py - warnedY) < NEAR
        if (warnedAt > 0) {
            warnedAt = 0
            message = ""
        }
        val look = ++looks
        if (sure || degrees != 0 || cam.value(Setting.TOUCH).uppercase().replace(" ", "") == "AFPOINT") {
            cam.focusAt(px, py)
            return
        }
        host.look(x, y) { poor ->
            if (look == looks && !closed) { // or else another place was touched since
                if (poor) {
                    warnedAt = now()
                    cam.focusPoint(px, py) // shows where
                    warnedX = px
                    warnedY = py
                    say(tr("Trop sombre ou trop uni ici. Retouche pour essayer quand même.", "Too dark or too plain here. Touch again to try anyway."))
                } else {
                    cam.focusAt(px, py)
                }
            }
        }
    }

    // ---------------------------------------------------------------- release button

    /** Also for the keys of the phone. */
    fun press() {
        closeReview()
        closeAll()
        if (cam.phase() == Camera.Phase.RECORDING) {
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
        left = false
        host.tick(false)
        wholeImage() // as it will be in the photo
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
        /** Not kept: the viewfinder always starts with the whole image. */
        private const val MAGNIFIER = "magnifier"

        /** Tiles over the live image, then the blocks of the exposure bar and their frame. */
        private const val GLASS = 0xA0242428.toInt()
        private const val BLOCK = 0xA0000000.toInt()
        private const val EDGE = 0x96C8C8CD.toInt()
        private const val DENSE = 0xD8141416.toInt()
        private const val WHITE = Colors.WHITE
        private const val GREY = Colors.GREY
        private const val DIM = Colors.DIM
        private const val ORANGE = Colors.ORANGE
        private const val RED = Colors.RED

        private const val COMMIT_MS = 350
        private const val DIAL_CLOSE_MS = 6000
        private const val REVIEW_MS = 3000
        private const val MESSAGE_MS = 3000
        private const val LONG_MS = 500
        /** A second touch at the same place, in percent of the photo, means that it is wanted. */
        private const val SURE_MS = 6000
        private const val NEAR = 12
        private const val NO_IMAGE_MS = 2500
        private const val STUCK_MS = 15000
        private const val MAX_ZOOM = 5f
        private const val NEARLY = 1.15f

        private val STRIP = Any()
        private val DIAL = Any()
        private val REVIEWED = Any()
        private val IMAGE = Any()

        fun apertureLabel(v: String): String {
            var s = v.trimmed()
            if (s.isEmpty()) {
                return "F––"
            }
            if (s[0] == 'f' || s[0] == 'F') {
                s = s.substring(1).trimmed()
                if (s.startsWith("/")) {
                    s = s.substring(1).trimmed()
                }
            }
            return "F$s"
        }

        fun label(id: Setting, v: String): String {
            val s = v.trimmed()
            return when {
                id == Setting.APERTURE -> apertureLabel(s)
                s.isEmpty() -> if (id == Setting.MODE) "–" else "––"
                id == Setting.MODE -> s.uppercase()
                id == Setting.ISO -> s.uppercase().replace("ISO", "").trimmed()
                id == Setting.SHUTTER -> if (s.all { it in '0'..'9' || it == '.' }) s + "\"" else s
                else -> s
            }
        }

        /** "+0.3", "-1", "+1 1/3", "2/3EV"... NaN when it is not a number. */
        fun parseEv(v: String): Float {
            var s = v.uppercase().replace("EV", "").replace('(', ' ').replace(')', ' ').replace(',', '.').replace('−', '-').trimmed()
            if (s.isEmpty()) {
                return Float.NaN
            }
            val sign = if (s[0] == '-') -1f else 1f
            if (s[0] == '-' || s[0] == '+' || s[0] == '±') {
                s = s.substring(1).trimmed()
            }
            var sum = 0f
            for (part in s.cut(' ', '\t').filter { it.isNotEmpty() }) {
                val slash = part.indexOf('/')
                sum += if (slash > 0) {
                    (part.substring(0, slash).toFloatOrNull() ?: return Float.NaN) / (part.substring(slash + 1).toFloatOrNull() ?: return Float.NaN)
                } else {
                    part.toFloatOrNull() ?: return Float.NaN
                }
            }
            return if (sum.isInfinite()) Float.NaN else sign * sum
        }

        private fun time(seconds: Int): String = "${seconds / 60}:" + (seconds % 60).toString().padStart(2, '0')
    }
}
