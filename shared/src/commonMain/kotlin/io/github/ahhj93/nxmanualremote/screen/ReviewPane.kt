package io.github.ahhj93.nxmanualremote.screen

import io.github.ahhj93.nxmanualremote.cam.Setting
import io.github.ahhj93.nxmanualremote.screen.Words.tr
import kotlin.math.max
import kotlin.math.min

/** The photo just taken, over the live view. It leaves the release button free, so that shooting can go on. */
internal class ReviewPane(private val stage: Stage) {
    val r = Area()
    /** The button that asks for a JPEG too. */
    private val fix = Area()
    private var review: Viewfinder.Review? = null
    /** Until it is touched. */
    private var held = false
    private var down = false
    /** Why there is no photo: the camera keeps the RAW files for itself. That is only said once. */
    private var raw = false
    private var rawTold = false
    /** The person closed it before the photo was there. */
    private var left = false
    private val end = stage.Alarm {
        if (!held && !down) {
            close()
        }
    }
    private val hold = stage.Alarm {
        if (review != null && down) {
            down = false
            held = true
            stage.host.tick(true)
            stage.redraw()
        }
    }

    val open: Boolean get() = review != null

    private fun wanted(): Boolean = stage.host.on(Viewfinder.REVIEW)

    // ------------------------------------------------------------------- what it shows

    fun photo(new: Viewfinder.Review) {
        if (!wanted() || left) {
            stage.redraw()
            return
        }
        val stays = held && review?.coming == true
        open(new, REVIEW_MS)
        held = stays
    }

    /** The small image of a photo that is on its way. */
    fun coming(new: Viewfinder.Review) {
        new.coming = true
        left = false
        if (wanted()) {
            open(new, 0)
        }
    }

    /** Until it is touched. */
    fun show(new: Viewfinder.Review) {
        open(new, 0)
        held = true
    }

    fun rawNotSent() {
        if (!rawTold && wanted()) {
            rawTold = true
            noPhoto(true)
        }
    }

    fun noPhoto(raw: Boolean = false) {
        this.raw = raw
        open(Viewfinder.Review(null, "", "", "", ""), NO_PHOTO_MS)
    }

    private fun open(new: Viewfinder.Review, ms: Int) {
        review = new
        held = false
        down = false
        if (new.coming) end.stop() else end.set(ms)
        stage.redraw()
    }

    fun close() {
        left = left || review?.coming == true
        review = null
        down = false
        hold.stop()
        end.stop()
        stage.redraw()
    }

    /** Another photo is about to be taken. */
    fun next() {
        left = false
    }

    // ------------------------------------------------------------------------- the finger

    fun down() {
        down = true
        hold.set(Viewfinder.LONG_MS)
    }

    /** done: false when the system took the finger away. */
    fun up(x: Float, y: Float, done: Boolean) {
        hold.stop()
        if (down && done) {
            val wanted = review?.let { it.picture == null } == true && fix.contains(x, y)
            close()
            val both = rawAndJpeg()
            if (wanted && both != null) {
                stage.cam.set(Setting.QUALITY, both)
            }
        }
        down = false
    }

    /** "RAW + JPEG", as this camera writes it, or null. */
    private fun rawAndJpeg(): String? = stage.state.values(Setting.QUALITY).firstOrNull { it.uppercase().startsWith("RAW") && it.contains("+") }

    // --------------------------------------------------------------------------- drawing

    fun draw(c: Pen) {
        val shown = review ?: return
        c.box(r, Colors.BLACK, 0f)
        val picture = shown.picture
        if (picture == null) {
            drawNoPhoto(c)
        } else {
            drawPhoto(c, shown, picture)
        }
    }

    private fun drawPhoto(c: Pen, shown: Viewfinder.Review, picture: Picture) {
        val u = stage.u
        val line = 34f * u
        val k = min(r.width / picture.width, (if (stage.land) r.height else r.height - line) / picture.height)
        val cy = if (stage.land) r.centerY else r.centerY - line / 2f
        c.picture(picture, Area(r.centerX - picture.width * k / 2f, cy - picture.height * k / 2f, r.centerX + picture.width * k / 2f, cy + picture.height * k / 2f))

        // settings of the photo: over it on its side, below it upright
        val bottom = if (stage.land) r.bottom else min(r.bottom, cy + picture.height * k / 2f + line)
        c.box(Area(r.left, bottom - line, r.right, bottom), 0x99000000.toInt(), 0f)
        val s = words(shown)
        c.centred(s, r.centerX, bottom - line / 2f, c.fit(s, 17f * u, true, r.width * 0.9f), true, if (shown.notSaved) Colors.ORANGE else Colors.WHITE)
        if (held) {
            line(c, tr("Appuie pour fermer", "Tap to close"), false, Colors.ORANGE, 13f, r.top + 18f * u)
        }
    }

    private fun drawNoPhoto(c: Pen) {
        val u = stage.u
        val y = r.centerY
        line(c, tr("Aperçu impossible", "No preview"), true, Colors.WHITE, 20f, y - 64f * u)
        line(c, if (raw) tr("L'appareil photo n'envoie pas les fichiers RAW au téléphone", "The camera does not send RAW files to the phone")
            else tr("La photo est sur la carte, mais elle n'est pas arrivée", "The photo is on the card, but it did not arrive"), false, Colors.GREY, 15f, y - 34f * u)
        fix.clear()
        if (raw && rawAndJpeg() != null) {
            val half = min(130f * u, r.width * 0.46f)
            fix.set(r.centerX - half, y - 12f * u, r.centerX + half, y + 36f * u)
            c.box(fix, Colors.ORANGE, 6f * u)
            line(c, tr("Passer en RAW + JPEG", "Switch to RAW + JPEG"), true, Colors.BLACK, 16f, fix.centerY)
        }
        line(c, tr("Appuie pour fermer", "Tap to close"), false, Colors.GREY, 13f, y + 62f * u)
    }

    private fun line(c: Pen, s: String, bold: Boolean, color: Int, size: Float, y: Float) =
        c.centred(s, r.centerX, y, c.fit(s, size * stage.u, bold, r.width * 0.94f), bold, color)

    private fun words(shown: Viewfinder.Review): String {
        var s = exposure(shown)
        s += if (shown.small) "   " + tr("copie réduite", "small copy") else ""
        s += if (shown.place) "   GPS" else ""
        s += if (shown.coming) "   " + tr("arrive… ", "coming… ") + "${max(0, stage.cam.loading())} %" else ""
        s += if (shown.notSaved) "   " + tr("pas enregistrée", "not saved") else if (shown.saved) "   " + tr("enregistrée", "saved") else ""
        return s
    }

    /** What the photo says, or else the settings, but nothing that is not sure. */
    private fun exposure(shown: Viewfinder.Review): String {
        val shutter = shown.shutter.ifEmpty { setting(Setting.SHUTTER) }
        val aperture = shown.aperture.ifEmpty { setting(Setting.APERTURE) }
        val iso = shown.iso.ifEmpty { setting(Setting.ISO) }
        val s = (if (shutter.isNotEmpty()) Labels.of(Setting.SHUTTER, shutter) + "   " else "") +
            (if (aperture.isNotEmpty()) Labels.aperture(aperture) + "   " else "") + (if (iso.isNotEmpty()) "ISO " + Labels.of(Setting.ISO, iso) else "")
        return if (s.isEmpty()) shown.name else s.trim()
    }

    private fun setting(s: Setting): String = if (stage.exposure && stage.state.known(s)) stage.state.current(s) else ""

    private companion object {
        const val REVIEW_MS = 3000
        const val NO_PHOTO_MS = 8000
    }
}
