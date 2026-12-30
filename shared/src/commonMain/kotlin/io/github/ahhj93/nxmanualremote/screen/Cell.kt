package io.github.ahhj93.nxmanualremote.screen

import io.github.ahhj93.nxmanualremote.screen.Words.tr

/** A photo in a page of photos: a square with its small image, and what there is to know about it. */
object Cell {
    /** w: its side, in pixels. d: pixels in a unit. picked: it will be copied. here: it already was. down: a finger is on it. */
    fun draw(pen: Pen, w: Float, d: Float, image: Picture?, movie: Boolean, picked: Boolean, here: Boolean, down: Boolean) {
        val all = Area(0f, 0f, w, w)
        pen.box(all, Colors.TILE, 0f)
        if (image != null) {
            val k = w / minOf(image.width, image.height)
            val across = image.width * k
            val down = image.height * k
            pen.save()
            pen.clip(all)
            pen.picture(image, Area((w - across) / 2, (w - down) / 2, (w + across) / 2, (w + down) / 2))
            pen.restore()
        } else {
            Glyph.draw(pen, Glyph.PHOTO, "", w / 2, w / 2, 26 * d, Colors.LINE)
        }
        if (movie) {
            val r = 13 * d
            val c = w / 2
            pen.disc(c, c, r, 0x99000000.toInt())
            pen.trace(Trace().move(c - r * 0.32f, c - r * 0.48f).line(c + r * 0.52f, c).line(c - r * 0.32f, c + r * 0.48f).close(), Colors.WHITE, 0f, false)
        }
        if (here) {
            pen.box(all, 0x88000000.toInt(), 0f)
            pen.text(tr("copiée", "copied"), 6 * d, w - 7 * d, 12 * d, true, Colors.WHITE, true)
        }
        if (down) {
            pen.box(all, 0x33FFFFFF, 0f)
        }
        if (picked) {
            pen.frame(Area(1.5f * d, 1.5f * d, w - 1.5f * d, w - 1.5f * d), Colors.ORANGE, 3 * d, 0f)
            val x = w - 15 * d
            val y = 15 * d
            pen.disc(x, y, 10 * d, Colors.ORANGE)
            pen.trace(Trace().move(x - 4 * d, y + 0.5f * d).line(x - d, y + 3.5f * d).line(x + 4.5f * d, y - 3 * d), Colors.BLACK, 2 * d, true)
        }
    }
}
