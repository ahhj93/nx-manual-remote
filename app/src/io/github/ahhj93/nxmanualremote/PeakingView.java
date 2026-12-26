package io.github.ahhj93.nxmanualremote;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import java.nio.ByteBuffer;

/** The contours in focus, in red over the live image and under the settings. */
final class PeakingView extends View {
    private static final int COLOR = 0xFFFF2A2A;
    /** The black bars of the stream make a sharp line at the edge of the photo. */
    private static final int EDGE = 4;

    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Matrix matrix = new Matrix();
    private final Matrix enlarged = new Matrix();
    private final RectF stream = new RectF(), photo = new RectF();
    private Bitmap mask;
    private int degrees;
    private boolean some;

    PeakingView(Context c) {
        super(c);
        paint.setColor(COLOR);
    }

    /** As FinderView.Host. */
    void place(RectF stream, RectF photo, Matrix enlarged, int degrees) {
        this.stream.set(stream);
        this.photo.set(photo);
        this.enlarged.set(enlarged);
        if (degrees != this.degrees) {
            some = false; // the live image starts again too
        }
        this.degrees = degrees;
        invalidate();
    }

    /** A mask of Peaking, one byte per pixel. */
    void show(byte[] peaks, int width, int height) {
        if (mask == null || mask.getWidth() != width || mask.getHeight() != height) {
            mask = Bitmap.createBitmap(width, height, Bitmap.Config.ALPHA_8);
        }
        mask.copyPixelsFromBuffer(ByteBuffer.wrap(peaks));
        some = true;
        invalidate();
    }

    void clear() {
        if (some) {
            some = false;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        if (!some || stream.isEmpty()) {
            return;
        }
        boolean turned = degrees % 180 != 0;
        float w = mask.getWidth();
        float h = mask.getHeight();
        float kx = stream.width() / (turned ? h : w);
        float ky = stream.height() / (turned ? w : h);
        matrix.setTranslate(-w / 2, -h / 2);
        matrix.postRotate(degrees);
        matrix.postScale(kx, ky);
        matrix.postTranslate(stream.centerX(), stream.centerY());
        c.save();
        c.clipRect(photo);
        c.concat(enlarged);
        c.clipRect(photo.left + EDGE * kx, photo.top + EDGE * ky, photo.right - EDGE * kx, photo.bottom - EDGE * ky);
        c.drawBitmap(mask, matrix, paint);
        c.restore();
    }
}
