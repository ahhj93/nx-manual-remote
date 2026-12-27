package io.github.ahhj93.nxmanualremote;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.LruCache;
import io.github.ahhj93.nxmanualremote.screen.Area;
import io.github.ahhj93.nxmanualremote.screen.Pen;
import io.github.ahhj93.nxmanualremote.screen.Picture;
import io.github.ahhj93.nxmanualremote.screen.Trace;
import kotlin.Unit;
import kotlin.jvm.functions.Function1;

/** Draws the shared screens on Android. Main thread only. */
final class Paper implements Pen {
    /** An image that this pen can draw. */
    static final class Image implements Picture {
        final Bitmap bitmap;

        Image(Bitmap bitmap) {
            this.bitmap = bitmap;
        }

        @Override
        public int getWidth() {
            return bitmap.getWidth();
        }

        @Override
        public int getHeight() {
            return bitmap.getHeight();
        }
    }

    private static final LruCache<String, Bitmap> stamps = new LruCache<String, Bitmap>(96);

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint photo = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint copy = new Paint();
    private final Path path = new Path();
    private final RectF r = new RectF();
    private final Rect whole = new Rect();
    private Canvas c;

    Paper() {
        stroke.setStyle(Paint.Style.STROKE);
    }

    /** Before each drawing. */
    Paper on(Canvas canvas) {
        c = canvas;
        return this;
    }

    private RectF rect(Area a) {
        r.set(a.getLeft(), a.getTop(), a.getRight(), a.getBottom());
        return r;
    }

    private Paint line(int color, float width, boolean round) {
        stroke.setColor(color);
        stroke.setStrokeWidth(width);
        stroke.setStrokeCap(round ? Paint.Cap.ROUND : Paint.Cap.BUTT);
        stroke.setStrokeJoin(round ? Paint.Join.ROUND : Paint.Join.MITER);
        return stroke;
    }

    private void rounded(Area a, float radius, Paint p) {
        if (radius > 0) {
            c.drawRoundRect(rect(a), radius, radius, p);
        } else {
            c.drawRect(rect(a), p);
        }
    }

    @Override
    public void box(Area a, int color, float radius) {
        if (!a.getEmpty()) {
            fill.setColor(color);
            rounded(a, radius, fill);
        }
    }

    @Override
    public void frame(Area a, int color, float width, float radius) {
        rounded(a, radius, line(color, width, false));
    }

    @Override
    public void disc(float x, float y, float radius, int color) {
        fill.setColor(color);
        c.drawCircle(x, y, radius, fill);
    }

    @Override
    public void ring(float x, float y, float radius, int color, float width) {
        c.drawCircle(x, y, radius, line(color, width, false));
    }

    @Override
    public void line(float x1, float y1, float x2, float y2, int color, float width) {
        c.drawLine(x1, y1, x2, y2, line(color, width, false));
    }

    @Override
    public void trace(Trace t, int color, float width, boolean round) {
        path.rewind();
        for (Trace.Piece piece : t.getPieces()) {
            float[] a = piece.getAt();
            switch (piece.getKind()) {
                case 'M':
                    path.moveTo(a[0], a[1]);
                    break;
                case 'L':
                    path.lineTo(a[0], a[1]);
                    break;
                case 'Q':
                    path.quadTo(a[0], a[1], a[2], a[3]);
                    break;
                case 'C':
                    path.cubicTo(a[0], a[1], a[2], a[3], a[4], a[5]);
                    break;
                case 'A':
                    r.set(a[0], a[1], a[2], a[3]);
                    path.addArc(r, a[4], a[5]);
                    break;
                default:
                    path.close();
                    break;
            }
        }
        if (width == 0) {
            fill.setColor(color);
            c.drawPath(path, fill);
        } else {
            c.drawPath(path, line(color, width, round));
        }
    }

    private Paint letters(float size, boolean bold) {
        text.setTypeface(bold ? Ui.BOLD : Ui.REGULAR);
        text.setTextSize(size);
        return text;
    }

    @Override
    public void text(String s, float x, float baseline, float size, boolean bold, int color, boolean fromLeft) {
        letters(size, bold);
        text.setTextAlign(fromLeft ? Paint.Align.LEFT : Paint.Align.CENTER);
        text.setColor(color);
        c.drawText(s, x, baseline, text);
    }

    @Override
    public float measure(String s, float size, boolean bold) {
        return letters(size, bold).measureText(s);
    }

    @Override
    public float drop(float size, boolean bold) {
        letters(size, bold);
        return -(text.ascent() + text.descent()) / 2;
    }

    @Override
    public void picture(Picture p, Area to) {
        c.drawBitmap(((Image) p).bitmap, null, rect(to), photo);
    }

    @Override
    public void save() {
        c.save();
    }

    @Override
    public void restore() {
        c.restore();
    }

    @Override
    public void clip(Area a) {
        c.clipRect(rect(a));
    }

    @Override
    public void move(float x, float y) {
        c.translate(x, y);
    }

    /** Only in a stamp: before Android 9 the graphics card draws a path at its first size, then stretches it. */
    @Override
    public void scale(float k) {
        c.scale(k, k);
    }

    @Override
    public void rotate(float degrees, float x, float y) {
        c.rotate(degrees, x, y);
    }

    /** Drawn once into a bitmap of the right size, without the graphics card, and copied from there. */
    @Override
    public void stamp(String name, int side, int x, int y, Function1<? super Pen, Unit> paint) {
        Bitmap b = stamps.get(name);
        if (b == null) {
            b = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
            paint.invoke(new Paper().on(new Canvas(b)));
            stamps.put(name, b);
        }
        // whole pixels, and the size of the bitmap: nothing to stretch
        whole.set(x, y, x + side, y + side);
        c.drawBitmap(b, null, whole, copy);
    }
}
