package io.github.ahhj93.nxmanualremote;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.os.Bundle;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The photos received, one at a time. Two fingers or a double tap to look closer. */
public final class Viewer extends Activity {
    /** Which photo to show. Without it, the last one. */
    static final String ID = "id";
    private static final String INDEX = "index";

    private List<Store.Item> items;
    private int index;
    private Pages pages;
    private TextView name;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        items = Store.list(this);
        long id = getIntent().getLongExtra(ID, -1);
        for (int i = items.size() - 1; i >= 0; i--) {
            if (items.get(i).movie) {
                items.remove(i);
            }
        }
        for (int i = 0; i < items.size(); i++) {
            index = items.get(i).id == id ? i : index;
        }
        index = state == null ? index : state.getInt(INDEX);
        index = Math.min(index, items.size() - 1);
        if (index < 0) {
            finish();
            return;
        }
        pages = new Pages(this);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BLACK);
        root.addView(pages);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(0xA0000000);
        bar.setPadding(Ui.px(this, 16), 0, Ui.px(this, 4), 0);
        name = Ui.text(this, "", 15, Ui.WHITE, Ui.MEDIUM);
        name.setSingleLine();
        bar.addView(name, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        bar.addView(action(Ui.tr("Partager", "Share"), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                share();
            }
        }));
        bar.addView(action(Ui.tr("Supprimer", "Delete"), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                delete();
            }
        }));
        root.addView(bar, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, Ui.px(this, 52), Gravity.BOTTOM));
        setContentView(root);
        title();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt(INDEX, index);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (pages != null) {
            pages.loader.shutdownNow();
        }
    }

    private View action(String s, View.OnClickListener l) {
        TextView t = Ui.text(this, s, 15, Ui.ORANGE, Ui.MEDIUM);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.px(this, 12), 0, Ui.px(this, 12), 0);
        t.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT));
        t.setOnClickListener(l);
        return t;
    }

    private void title() {
        name.setText(index + 1 + "/" + items.size() + "   " + items.get(index).name);
    }

    private void share() {
        Intent i = new Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, items.get(index).uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(i, Ui.tr("Partager la photo", "Share the photo")));
    }

    private void delete() {
        final Store.Item item = items.get(index);
        new AlertDialog.Builder(this).setMessage(Ui.tr("Supprimer cette photo du téléphone ? Celle de la carte de l'appareil photo reste.",
                "Delete this photo from the phone? The one on the card of the camera stays."))
                .setPositiveButton(Ui.tr("Supprimer", "Delete"), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (!Store.delete(Viewer.this, item)) {
                            Toast.makeText(Viewer.this, Ui.tr("Android a refusé", "Android refused"), Toast.LENGTH_SHORT).show();
                            return;
                        }
                        items.remove(item);
                        if (items.isEmpty()) {
                            finish();
                            return;
                        }
                        index = Math.min(index, items.size() - 1);
                        pages.show();
                        title();
                    }
                }).setNegativeButton(Ui.tr("Annuler", "Cancel"), null).show();
    }

    /** The photo, and its neighbours while a finger pushes it aside. */
    private final class Pages extends View {
        private static final float MAX = 6f;
        private final Map<Long, Bitmap> loaded = new HashMap<Long, Bitmap>();
        private final ExecutorService loader = Executors.newSingleThreadExecutor();
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final Matrix m = new Matrix();
        private final GestureDetector touch;
        private final ScaleGestureDetector pinch;
        /** Enlargement, then the place of the photo from the middle of the screen. */
        private float zoom = 1, dx, dy;
        private float slide;
        private ValueAnimator anim;

        Pages(Context c) {
            super(c);
            touch = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
                @Override
                public boolean onDown(MotionEvent e) {
                    return true;
                }

                @Override
                public boolean onScroll(MotionEvent a, MotionEvent b, float x, float y) {
                    if (zoom > 1.01f) {
                        dx -= x;
                        dy -= y;
                        limit();
                    } else if (!pinch.isInProgress()) {
                        slide -= index == 0 && slide - x > 0 || index == items.size() - 1 && slide - x < 0 ? x / 3 : x;
                    }
                    invalidate();
                    return true;
                }

                @Override
                public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                    if (zoom <= 1.01f && Math.abs(vx) > 600 && Math.abs(vx) > Math.abs(vy)) {
                        go(vx > 0 ? -1 : 1);
                        return true;
                    }
                    return false;
                }

                @Override
                public boolean onDoubleTap(MotionEvent e) {
                    float to = zoom > 1.01f ? 1 : 3;
                    scale(to / zoom, e.getX(), e.getY());
                    return true;
                }
            });
            pinch = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override
                public boolean onScale(ScaleGestureDetector g) {
                    if (slide == 0) {
                        scale(g.getScaleFactor(), g.getFocusX(), g.getFocusY());
                    }
                    return true;
                }
            });
        }

        private void scale(float by, float x, float y) {
            float now = Math.max(1, Math.min(MAX, zoom * by));
            by = now / zoom;
            zoom = now;
            dx = (dx - (x - getWidth() / 2f)) * by + x - getWidth() / 2f;
            dy = (dy - (y - getHeight() / 2f)) * by + y - getHeight() / 2f;
            limit();
            invalidate();
        }

        /** The photo does not leave the screen. */
        private void limit() {
            Bitmap b = loaded.get(items.get(index).id);
            if (b == null) {
                return;
            }
            float k = fit(b) * zoom;
            float mx = Math.max(0, (b.getWidth() * k - getWidth()) / 2);
            float my = Math.max(0, (b.getHeight() * k - getHeight()) / 2);
            dx = Math.max(-mx, Math.min(mx, dx));
            dy = Math.max(-my, Math.min(my, dy));
        }

        private float fit(Bitmap b) {
            return Math.min(getWidth() / (float) b.getWidth(), getHeight() / (float) b.getHeight());
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (anim != null) {
                return true;
            }
            pinch.onTouchEvent(e);
            touch.onTouchEvent(e);
            int a = e.getActionMasked();
            if ((a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) && slide != 0 && anim == null) {
                go(slide > getWidth() / 3f ? -1 : slide < -getWidth() / 3f ? 1 : 0);
            }
            return true;
        }

        private void go(int by) {
            final int to = Math.max(0, Math.min(items.size() - 1, index + by));
            final float end = (index - to) * getWidth();
            anim = ValueAnimator.ofFloat(slide, end);
            anim.setDuration(220);
            anim.setInterpolator(new DecelerateInterpolator());
            anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator v) {
                    slide = ((Float) v.getAnimatedValue()).floatValue();
                    if (v.getAnimatedFraction() >= 1 && anim != null) {
                        anim = null;
                        index = to;
                        show();
                        title();
                    }
                    invalidate();
                }
            });
            anim.start();
        }

        void show() {
            zoom = 1;
            dx = 0;
            dy = 0;
            slide = 0;
            // the current one and its neighbours stay in memory
            Map<Long, Bitmap> keep = new HashMap<Long, Bitmap>();
            for (int i = Math.max(0, index - 1); i <= Math.min(items.size() - 1, index + 1); i++) {
                Bitmap b = loaded.get(items.get(i).id);
                if (b != null) {
                    keep.put(items.get(i).id, b);
                }
            }
            loaded.clear();
            loaded.putAll(keep);
            for (int i : new int[] {index, index + 1, index - 1}) {
                if (i >= 0 && i < items.size() && !loaded.containsKey(items.get(i).id)) {
                    load(items.get(i));
                }
            }
            invalidate();
        }

        private void load(final Store.Item item) {
            // twice the screen: enough to judge the focus
            final int side = 2 * Math.min(getWidth(), getHeight());
            if (side == 0) {
                return;
            }
            loader.execute(new Runnable() {
                @Override
                public void run() {
                    final Bitmap b = Store.load(getContext().getApplicationContext(), item, side, side * 2 / 3, true);
                    post(new Runnable() {
                        @Override
                        public void run() {
                            if (b != null) {
                                loaded.put(item.id, b);
                                invalidate();
                            }
                        }
                    });
                }
            });
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            show();
        }

        @Override
        protected void onDraw(Canvas c) {
            for (int i = index - 1; i <= index + 1; i++) {
                float at = slide + (i - index) * getWidth();
                if (i < 0 || i >= items.size() || Math.abs(at) >= getWidth()) {
                    continue;
                }
                Bitmap b = loaded.get(items.get(i).id);
                if (b == null) {
                    continue;
                }
                float k = fit(b) * (i == index ? zoom : 1);
                m.setScale(k, k);
                m.postTranslate(getWidth() / 2f - b.getWidth() * k / 2 + at + (i == index ? dx : 0), getHeight() / 2f - b.getHeight() * k / 2 + (i == index ? dy : 0));
                c.drawBitmap(b, m, paint);
            }
        }
    }
}
