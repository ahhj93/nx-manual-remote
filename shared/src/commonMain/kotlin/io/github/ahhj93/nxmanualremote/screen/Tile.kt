package io.github.ahhj93.nxmanualremote.screen

import io.github.ahhj93.nxmanualremote.cam.Setting
import io.github.ahhj93.nxmanualremote.screen.Words.tr

/** A setting beside the exposure. id: null for what the app does itself, with its option. */
internal class Tile(private val stage: Stage, val id: Setting?, val option: String, val label: String) {
    val r = Area()

    /** What helps to focus also works during a movie: the camera has nothing to do with it. */
    fun usable(): Boolean = stage.idle() || stage.recording() && (option == Viewfinder.PEAKING || option == MAGNIFIER)

    fun available(): Boolean = id == null || stage.state.available(id)

    /** Whether this camera, or this phone, has it. */
    fun offered(): Boolean = if (id == null) option != Viewfinder.PEAKING || stage.host.peaks() else stage.cam.has(id)

    private fun off(): Boolean = when (option) {
        Viewfinder.PEAKING -> stage.host.peaking() == 0
        Viewfinder.REVIEW -> !stage.host.on(Viewfinder.REVIEW)
        else -> false
    }

    /** For a person who does not see it. */
    fun words(): String = label + when {
        id != null -> ", " + Choice.of(id, stage.cam.value(id)).name
        option == MAGNIFIER -> ""
        else -> ", " + if (off()) tr("désactivé", "off") else tr("activé", "on")
    }

    /** open: its values are shown, or it is on. */
    fun draw(c: Pen, pressed: Boolean, open: Boolean, zoom: Float) {
        val u = stage.u
        val off = off()
        val v = when {
            id != null -> Choice.of(id, stage.cam.value(id))
            option == Viewfinder.PEAKING -> Choice.icon(if (off) Glyph.PEAKING_OFF else Glyph.PEAKING, label)
            option == MAGNIFIER -> Choice.magnifier(zoom)
            else -> Choice.icon(if (off) Glyph.PHOTO_OFF else Glyph.PHOTO, label)
        }
        val on = (stage.calm() || usable()) && available()
        val named = !stage.land && r.height >= 46 * u && r.width >= 44 * u
        c.box(r, if (pressed) Colors.PRESSED else if (stage.land) Colors.GLASS else Colors.TILE, 4 * u)
        val color = if (open) Colors.ORANGE else if (!on || off) Colors.DIM else Colors.WHITE
        c.choice(v, r.centerX, r.centerY - if (named) 7 * u else 0f, r.width, u, color)
        if (named) {
            c.text(label, r.centerX, r.bottom - 6 * u, c.fit(label, 11f * u, false, r.width * 0.94f), false, if (on) Colors.GREY else Colors.DIM, false)
        }
        if (open) {
            val inside = Area()
            inside.set(r)
            inside.inset(u)
            c.frame(inside, Colors.ORANGE, 2.2f * u, 4 * u)
        }
    }

    companion object {
        /** Not kept: the viewfinder always starts with the whole image. */
        const val MAGNIFIER = "magnifier"

        /** In the order of the screen. Upright: three rows. On its side: the first half on the left, the others on the right. */
        fun all(stage: Stage): List<Tile> = listOf(
            Tile(stage, Setting.AREA, "", tr("Zone AF", "AF area")),
            Tile(stage, Setting.TOUCH, "", tr("AF tactile", "Touch AF")),
            Tile(stage, null, Viewfinder.PEAKING, "Peaking"),
            Tile(stage, null, MAGNIFIER, tr("Loupe", "Magnify")),
            Tile(stage, Setting.DRIVE, "", tr("Acquisition", "Drive")),
            Tile(stage, Setting.METERING, "", tr("Mesure", "Metering")),
            Tile(stage, Setting.QUALITY, "", tr("Qualité", "Quality")),
            Tile(stage, Setting.SIZE, "", tr("Taille", "Size")),
            Tile(stage, Setting.WB, "", tr("Bal. blancs", "White bal.")),
            Tile(stage, Setting.FLASH, "", "Flash"),
            Tile(stage, Setting.MOVIE, "", tr("Vidéo", "Movie")),
            Tile(stage, Setting.STREAM, "", tr("Flux", "Stream")),
            Tile(stage, Setting.STORAGE, "", tr("Stockage", "Storage")),
            Tile(stage, null, Viewfinder.REVIEW, tr("Aperçu", "Review")),
        )
    }
}
