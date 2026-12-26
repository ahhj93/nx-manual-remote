package io.github.ahhj93.nxmanualremote;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.LruCache;

/**
 * The small drawings of the settings, on a grid of 24 units. Most of them come from
 * Aube (github.com/ahhj93/aube-camera), by the same author. Main thread only.
 *
 * Before Android 9 the graphics card draws a path at its original size and then enlarges
 * it, which leaves it blurred or jagged. So each icon is drawn once into a bitmap of the
 * right size, without the graphics card, and copied from there.
 */
final class Glyph {
    static final int NONE = 0, SINGLE = 1, BURST = 2, TIMER = 3, METER_MULTI = 4, METER_SPOT = 5, METER_CENTER = 6,
            AF_POINT = 7, AF_WHOLE = 8, AF_FACE = 9, SUN = 10, CLOUD = 11, BULB = 12, TUBE = 13, FLASH = 14, FLASH_OFF = 15,
            TOUCH = 16, TOUCH_OFF = 17, TOUCH_POINT = 18, TOUCH_SHOT = 19, PHOTO = 20, PHOTO_OFF = 21, CARD = 22,
            PHONE_CARD = 23, CAMERA = 24, PEAKING = 25, PEAKING_OFF = 26, MAGNIFIER = 27;

    private static final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint solid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final RectF r = new RectF();
    private static final Path p = new Path();

    /** Room around the grid of 24, for thick lines and long tags. */
    private static final int MARGIN = 3;
    private static final Paint copy = new Paint();
    private static final Rect place = new Rect();
    private static final LruCache<String, Bitmap> icons = new LruCache<String, Bitmap>(96);

    static {
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(1.7f);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        label.setTypeface(Ui.BOLD);
        label.setTextAlign(Paint.Align.CENTER);
    }

    private Glyph() {
    }

    /** tag: a letter or a number beside the drawing, may be empty. */
    static void draw(Canvas c, int icon, String tag, float cx, float cy, float size, int color) {
        int side = Math.round(size * (24 + 2 * MARGIN) / 24f);
        if (side <= 0) {
            return;
        }
        String key = icon + "/" + tag + "/" + side + "/" + color;
        Bitmap b = icons.get(key);
        if (b == null) {
            b = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
            Canvas own = new Canvas(b);
            float k = side / (24f + 2 * MARGIN);
            own.scale(k, k);
            own.translate(MARGIN, MARGIN);
            paint(own, icon, tag, color);
            icons.put(key, b);
        }
        // whole pixels, and the size of the bitmap: nothing to stretch
        int x = Math.round(cx - side / 2f);
        int y = Math.round(cy - side / 2f);
        place.set(x, y, x + side, y + side);
        c.drawBitmap(b, null, place, copy);
    }

    private static void paint(Canvas c, int icon, String tag, int color) {
        line.setColor(color);
        solid.setColor(color);
        label.setColor(color);
        boolean tagged = tag.length() > 0;
        switch (icon) {
            case SINGLE:
                rect(c, 4f, 6f, 20f, 18f, 1.5f);
                break;
            case BURST:
                rect(c, 2.5f, 9.5f, 14.5f, 19f, 1f);
                poly(c, 6f, 9f, 6f, 6.5f, 18f, 6.5f, 18f, 15.5f, 15f, 15.5f);
                poly(c, 9.5f, 6f, 9.5f, 3.5f, 21.5f, 3.5f, 21.5f, 12.5f, 18.5f, 12.5f);
                break;
            case TIMER:
                c.drawCircle(7f, 13f, 5.2f, line);
                poly(c, 7f, 10.3f, 7f, 13f, 9f, 14f);
                c.drawLine(5.5f, 5f, 8.5f, 5f, line);
                text(c, tag, tag.length() > 1 ? 19.6f : 18f, 12.5f, 11f);
                break;
            case METER_MULTI:
                rect(c, 2.5f, 5f, 21.5f, 19f, 1.5f);
                c.drawCircle(12f, 12f, 1.6f, solid);
                r.set(7f, 7f, 17f, 17f);
                c.drawArc(r, 125f, 110f, false, line);
                c.drawArc(r, -55f, 110f, false, line);
                break;
            case METER_SPOT:
                rect(c, 2.5f, 5f, 21.5f, 19f, 1.5f);
                c.drawCircle(12f, 12f, 2f, solid);
                break;
            case METER_CENTER:
                rect(c, 2.5f, 5f, 21.5f, 19f, 1.5f);
                r.set(6.5f, 8f, 17.5f, 16f);
                c.drawOval(r, line);
                break;
            case AF_POINT:
                corners(c, 2.5f, 4.5f, 21.5f, 19.5f, 3.5f);
                rect(c, 9f, 9f, 15f, 15f, 0.5f);
                break;
            case AF_WHOLE:
                corners(c, 2.5f, 4.5f, 21.5f, 19.5f, 3.5f);
                for (int x = 8; x <= 16; x += 4) {
                    for (int y = 9; y <= 15; y += 3) {
                        c.drawRect(x - 1f, y - 0.9f, x + 1f, y + 0.9f, solid);
                    }
                }
                break;
            case AF_FACE:
                corners(c, 2.5f, 4.5f, 21.5f, 19.5f, 3.5f);
                c.drawCircle(12f, 10f, 2.6f, line);
                r.set(7.2f, 14f, 16.8f, 22f);
                c.drawArc(r, 180f, 180f, false, line);
                break;
            case SUN:
                c.drawCircle(12f, 12f, 4f, line);
                for (int i = 0; i < 8; i++) {
                    float cos = (float) Math.cos(i * Math.PI / 4);
                    float sin = (float) Math.sin(i * Math.PI / 4);
                    c.drawLine(12f + 6.8f * cos, 12f + 6.8f * sin, 12f + 9.4f * cos, 12f + 9.4f * sin, line);
                }
                break;
            case CLOUD:
                p.rewind();
                p.moveTo(6.5f, 18f);
                p.cubicTo(1f, 18f, 1.5f, 11f, 6.5f, 11.5f);
                p.cubicTo(7f, 4.5f, 16.5f, 4.5f, 17f, 10.5f);
                p.cubicTo(23f, 10f, 23f, 18f, 17.5f, 18f);
                p.close();
                c.drawPath(p, line);
                break;
            case BULB:
                r.set(6.5f, 3f, 17.5f, 14f);
                c.drawArc(r, 125f, 290f, false, line);
                poly(c, 9f, 13.3f, 9.2f, 17f, 14.8f, 17f, 15f, 13.3f);
                c.drawLine(9.8f, 20f, 14.2f, 20f, line);
                break;
            case TUBE: {
                // the letter of the tube takes the right side
                float x1 = tagged ? 14f : 21f;
                rect(c, 2f, 9.5f, x1, 14.5f, 1.5f);
                for (int i = 0; i < 3; i++) {
                    float x = 4f + i * (x1 - 6f) / 2f;
                    c.drawLine(x, 6.5f, x, 4f, line);
                    c.drawLine(x, 17.5f, x, 20f, line);
                }
                if (tagged) {
                    text(c, tag, 19.8f, 12f, tag.length() > 1 ? 8f : 11f);
                }
                break;
            }
            case FLASH:
                bolt(c, tagged ? -4f : 0f);
                if (tagged) {
                    text(c, tag, 18f, 12f, 11f);
                }
                break;
            case FLASH_OFF:
                bolt(c, 0f);
                c.drawLine(4f, 4f, 20f, 20f, line);
                break;
            case TOUCH:
            case TOUCH_OFF:
            case TOUCH_POINT:
            case TOUCH_SHOT:
                rect(c, 2f, 3.5f, 22f, 16f, 1.5f);
                finger(c);
                if (icon == TOUCH_OFF) {
                    c.drawLine(3f, 22f, 21f, 2f, line);
                } else if (icon == TOUCH_POINT) {
                    corners(c, 8.2f, 5.6f, 15.8f, 12.6f, 1.6f);
                } else if (icon == TOUCH_SHOT) {
                    c.drawCircle(17.5f, 8f, 2f, solid);
                }
                break;
            case PHOTO:
            case PHOTO_OFF:
                rect(c, 2.5f, 4.5f, 21.5f, 19.5f, 1.5f);
                c.drawCircle(7.6f, 9f, 1.6f, solid);
                p.rewind();
                p.moveTo(4.5f, 17.5f);
                p.lineTo(9f, 12.5f);
                p.lineTo(11.5f, 15f);
                p.lineTo(15f, 9.8f);
                p.lineTo(19.5f, 17.5f);
                p.close();
                c.drawPath(p, solid);
                if (icon == PHOTO_OFF) {
                    c.drawLine(3f, 22f, 21f, 2f, line);
                }
                break;
            case CARD:
                card(c, 6f);
                break;
            case PHONE_CARD:
                rect(c, 2f, 3f, 10f, 20.5f, 1.6f);
                c.drawLine(5f, 17.8f, 7f, 17.8f, line);
                card(c, 12.5f);
                break;
            case CAMERA:
                p.rewind();
                p.moveTo(3.8f, 19.5f);
                p.quadTo(2.3f, 19.5f, 2.3f, 18f);
                p.lineTo(2.3f, 8.5f);
                p.quadTo(2.3f, 7f, 3.8f, 7f);
                p.lineTo(7.2f, 7f);
                p.lineTo(9f, 4.3f);
                p.lineTo(15f, 4.3f);
                p.lineTo(16.8f, 7f);
                p.lineTo(20.2f, 7f);
                p.quadTo(21.7f, 7f, 21.7f, 8.5f);
                p.lineTo(21.7f, 18f);
                p.quadTo(21.7f, 19.5f, 20.2f, 19.5f);
                p.close();
                c.drawPath(p, line);
                c.drawCircle(12f, 13f, 3.7f, line);
                break;
            case MAGNIFIER:
                c.drawCircle(10.2f, 10.2f, 7f, line);
                c.drawLine(15.4f, 15.4f, 21f, 21f, line);
                c.drawLine(7.2f, 10.2f, 13.2f, 10.2f, line);
                c.drawLine(10.2f, 7.2f, 10.2f, 13.2f, line);
                break;
            case PEAKING:
            case PEAKING_OFF:
                // the outline of what a photo shows, in a focus frame
                corners(c, 2.5f, 4f, 21.5f, 20f, 3.5f);
                poly(c, 5.5f, 16.5f, 9.6f, 9.6f, 12.2f, 13.4f, 14.4f, 10.8f, 18.5f, 16.5f, 5.5f, 16.5f);
                if (icon == PEAKING_OFF) {
                    c.drawLine(3f, 22f, 21f, 2f, line);
                }
                break;
            default:
                break;
        }
    }

    /** A memory card, 10 units wide. */
    private static void card(Canvas c, float x) {
        p.rewind();
        p.moveTo(x, 20.5f);
        p.lineTo(x, 7f);
        p.lineTo(x + 3.2f, 3.5f);
        p.lineTo(x + 9.8f, 3.5f);
        p.lineTo(x + 9.8f, 20.5f);
        p.close();
        c.drawPath(p, line);
        for (int i = 0; i < 3; i++) {
            c.drawLine(x + 3.6f + i * 2.1f, 6.3f, x + 3.6f + i * 2.1f, 9f, line);
        }
    }

    private static void finger(Canvas c) {
        p.rewind();
        p.moveTo(10.5f, 21.5f);
        p.lineTo(10.5f, 9.6f);
        p.cubicTo(10.5f, 7.6f, 13.5f, 7.6f, 13.5f, 9.6f);
        p.lineTo(13.5f, 14.5f);
        p.lineTo(17.5f, 15.8f);
        p.lineTo(17f, 21.5f);
        p.close();
        c.drawPath(p, solid);
    }

    private static void bolt(Canvas c, float dx) {
        p.rewind();
        p.moveTo(14f + dx, 2f);
        p.lineTo(6.5f + dx, 13.5f);
        p.lineTo(11.5f + dx, 13.5f);
        p.lineTo(9.5f + dx, 22f);
        p.lineTo(17.5f + dx, 10f);
        p.lineTo(12.3f + dx, 10f);
        p.close();
        c.drawPath(p, solid);
    }

    private static void rect(Canvas c, float l, float t, float ri, float b, float rad) {
        r.set(l, t, ri, b);
        c.drawRoundRect(r, rad, rad, line);
    }

    private static void poly(Canvas c, float... v) {
        p.rewind();
        p.moveTo(v[0], v[1]);
        for (int i = 2; i < v.length; i += 2) {
            p.lineTo(v[i], v[i + 1]);
        }
        c.drawPath(p, line);
    }

    private static void corners(Canvas c, float l, float t, float ri, float b, float s) {
        poly(c, l, t + s, l, t, l + s, t);
        poly(c, ri - s, t, ri, t, ri, t + s);
        poly(c, ri, b - s, ri, b, ri - s, b);
        poly(c, l + s, b, l, b, l, b - s);
    }

    private static void text(Canvas c, String s, float x, float cy, float size) {
        label.setTextSize(size);
        c.drawText(s, x, cy - (label.ascent() + label.descent()) / 2f, label);
    }
}
