package io.github.ahhj93.nxmanualremote;

import android.content.Context;
import android.graphics.Canvas;
import android.view.MotionEvent;
import android.view.View;
import io.github.ahhj93.nxmanualremote.screen.Viewfinder;

/** The shared viewfinder on the screen of Android: everything over and around the live image. */
final class FinderView extends View {
    private final Paper paper = new Paper();
    private Viewfinder finder;

    FinderView(Context c) {
        super(c);
        setHapticFeedbackEnabled(true);
    }

    void show(Viewfinder f) {
        finder = f;
        size();
    }

    private void size() {
        if (finder != null && getWidth() > 0) {
            finder.size(getWidth(), getHeight(), getResources().getDisplayMetrics().density);
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        size();
    }

    @Override
    protected void onDraw(Canvas c) {
        if (finder != null) {
            finder.draw(paper.on(c));
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        Viewfinder.Touch what;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                what = Viewfinder.Touch.DOWN;
                break;
            case MotionEvent.ACTION_MOVE:
                what = Viewfinder.Touch.MOVE;
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                what = Viewfinder.Touch.MORE;
                break;
            case MotionEvent.ACTION_POINTER_UP:
                what = Viewfinder.Touch.LESS;
                break;
            case MotionEvent.ACTION_UP:
                what = Viewfinder.Touch.UP;
                break;
            case MotionEvent.ACTION_CANCEL:
                what = Viewfinder.Touch.CANCEL;
                break;
            default:
                return true;
        }
        // the finger that leaves is still counted by Android
        int gone = what == Viewfinder.Touch.LESS ? e.getActionIndex() : -1;
        float[] at = new float[2 * (e.getPointerCount() - (gone < 0 ? 0 : 1))];
        int n = 0;
        for (int i = 0; i < e.getPointerCount(); i++) {
            if (i != gone) {
                at[n++] = e.getX(i);
                at[n++] = e.getY(i);
            }
        }
        if (finder != null) {
            finder.touch(what, at);
        }
        return finder != null;
    }
}
