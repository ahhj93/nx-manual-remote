package io.github.ahhj93.nxmanualremote;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.view.View;
import io.github.ahhj93.nxmanualremote.screen.Glyph;

/** A photo in a grid: its small image, and what there is to know about it. */
final class Cell extends View {
    /** The photo it shows: an image that arrives late checks it. */
    Object key;
    private Bitmap image;
    private boolean movie, picked, here;
    private final Paper paper = new Paper();
    private final Paint photo = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Rect from = new Rect();
    private final RectF to = new RectF();
    private final float d;

    Cell(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        text.setTypeface(Ui.MEDIUM);
        text.setTextSize(11 * d);
        text.setColor(Ui.WHITE);
    }

    void show(Object key, String name, Bitmap image, boolean movie) {
        this.key = key;
        this.image = image;
        this.movie = movie;
        setContentDescription(name);
        invalidate();
    }

    void image(Bitmap b) {
        image = b;
        invalidate();
    }

    /** picked: it will be copied. here: it already was. */
    void mark(boolean picked, boolean here) {
        this.picked = picked;
        this.here = here;
        setSelected(picked);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth();
        int h = getHeight();
        fill.setColor(Ui.TILE);
        c.drawRect(0, 0, w, h, fill);
        if (image != null) {
            int side = Math.min(image.getWidth(), image.getHeight());
            int x = (image.getWidth() - side) / 2;
            int y = (image.getHeight() - side) / 2;
            from.set(x, y, x + side, y + side);
            to.set(0, 0, w, h);
            c.drawBitmap(image, from, to, photo);
        } else {
            Glyph.draw(paper.on(c), Glyph.PHOTO, "", w / 2f, h / 2f, 26 * d, Ui.LINE);
        }
        if (movie) {
            float r = 13 * d;
            fill.setColor(0x99000000);
            c.drawCircle(w / 2f, h / 2f, r, fill);
            path.rewind();
            path.moveTo(w / 2f - r * 0.32f, h / 2f - r * 0.48f);
            path.lineTo(w / 2f + r * 0.52f, h / 2f);
            path.lineTo(w / 2f - r * 0.32f, h / 2f + r * 0.48f);
            path.close();
            fill.setColor(Ui.WHITE);
            c.drawPath(path, fill);
        }
        if (here) {
            fill.setColor(0x88000000);
            c.drawRect(0, 0, w, h, fill);
            String s = Ui.tr("copiée", "copied");
            c.drawText(s, 6 * d, h - 7 * d, text);
        }
        if (picked) {
            line.setColor(Ui.ORANGE);
            line.setStrokeWidth(3 * d);
            c.drawRect(1.5f * d, 1.5f * d, w - 1.5f * d, h - 1.5f * d, line);
            float cx = w - 15 * d;
            float cy = 15 * d;
            fill.setColor(Ui.ORANGE);
            c.drawCircle(cx, cy, 10 * d, fill);
            line.setColor(Ui.BLACK);
            line.setStrokeWidth(2 * d);
            path.rewind();
            path.moveTo(cx - 4 * d, cy + 0.5f * d);
            path.lineTo(cx - 1 * d, cy + 3.5f * d);
            path.lineTo(cx + 4.5f * d, cy - 3 * d);
            c.drawPath(path, line);
        }
        if (isPressed()) {
            fill.setColor(0x33FFFFFF);
            c.drawRect(0, 0, w, h, fill);
        }
    }

    @Override
    protected void drawableStateChanged() {
        super.drawableStateChanged();
        invalidate();
    }
}
