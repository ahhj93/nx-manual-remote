package io.github.ahhj93.nxmanualremote;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.util.StateSet;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;
import java.util.Locale;
import java.util.Random;

/** Colours, languages, options and small views shared by the screens. */
final class Ui {
    static final int BLACK = 0xFF000000;
    static final int PAGE = 0xFF0E0E10;
    static final int TILE = 0xFF1B1B1E;
    static final int LINE = 0xFF4C4C52;
    static final int WHITE = 0xFFF4F4F4;
    static final int GREY = 0xFF9C9CA3;
    static final int DIM = 0xFF62626A;
    static final int ORANGE = 0xFFF08A1D;
    static final int RED = 0xFFE5322D;
    static final int GREEN = 0xFF43C463;
    static final int PRESSED = 0xFF3A2610;

    static final Typeface BOLD = Typeface.create("sans-serif-condensed", Typeface.BOLD);
    static final Typeface REGULAR = Typeface.create("sans-serif-condensed", Typeface.NORMAL);
    static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    // options
    static final String REVIEW = "review", GRID = "grid", VOLUME = "volume", DECODER = "live decoder", PLAIN = "live plain", PEAKING = "peaking", PLACE = "place";
    /** Not kept: the viewfinder always starts with the whole image. */
    static final String MAGNIFIER = "magnifier";

    private Ui() {
    }

    static boolean french() {
        return "fr".equals(Locale.getDefault().getLanguage());
    }

    static String tr(String french, String english) {
        return french() ? french : english;
    }

    static int px(Context c, float dp) {
        return Math.round(dp * c.getResources().getDisplayMetrics().density);
    }

    static String version(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    /** Tells apart two versions of the same name, made for a test. */
    static int build(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode;
        } catch (PackageManager.NameNotFoundException e) {
            return 0;
        }
    }

    // ----------------------------------------------------------------------- options

    static SharedPreferences options(Context c) {
        return c.getSharedPreferences("options", Context.MODE_PRIVATE);
    }

    static boolean on(Context c, String option) {
        return options(c).getBoolean(option, !option.equals(GRID) && !option.equals(PLACE));
    }

    static void turn(Context c, String option, boolean on) {
        options(c).edit().putBoolean(option, on).apply();
    }

    /**
     * The camera remembers the phones it was told to allow by an address. This one is made
     * up once, so the real one of the phone is never needed.
     */
    static String id(Context c) {
        String id = options(c).getString("id", "");
        if (id.length() == 0) {
            Random r = new Random();
            StringBuilder s = new StringBuilder("02");
            for (int i = 0; i < 5; i++) {
                s.append(String.format(Locale.ENGLISH, ":%02x", r.nextInt(256)));
            }
            id = s.toString();
            options(c).edit().putString("id", id).commit();
        }
        return id;
    }

    // ------------------------------------------------------------------------- views

    static TextView text(Context c, String s, float sp, int color, Typeface face) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(face);
        return t;
    }

    static TextView button(Context c, String s, boolean main) {
        TextView t = text(c, s, 16, main ? BLACK : WHITE, MEDIUM);
        t.setGravity(Gravity.CENTER);
        t.setPadding(px(c, 18), 0, px(c, 18), 0);
        t.setMinHeight(px(c, 48));
        t.setBackground(new Tile(c.getResources().getDisplayMetrics().density, main ? ORANGE : TILE, main ? 0 : LINE, main ? 0xFFFFB05C : PRESSED));
        t.setClickable(true);
        t.setFocusable(true);
        return t;
    }

    static void show(View v, boolean on) {
        int now = on ? View.VISIBLE : View.GONE;
        if (v.getVisibility() != now) {
            v.setVisibility(now);
        }
    }

    /** Rounded rectangle, with a frame unless line is 0. */
    static final class Tile extends Drawable {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final float d;
        private final int fill, line, pressed;

        Tile(float density, int fill, int line, int pressed) {
            this.d = density;
            this.fill = fill;
            this.line = line;
            this.pressed = pressed;
        }

        @Override
        public void draw(Canvas c) {
            boolean down = StateSet.stateSetMatches(new int[] {android.R.attr.state_pressed}, getState());
            boolean focused = StateSet.stateSetMatches(new int[] {android.R.attr.state_focused}, getState());
            r.set(getBounds());
            r.inset(d * 0.5f, d * 0.5f);
            p.setStyle(Paint.Style.FILL);
            p.setColor(down ? pressed : fill);
            c.drawRoundRect(r, 6 * d, 6 * d, p);
            if (line != 0 || focused) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth((focused ? 2 : 1) * d);
                p.setColor(down || focused ? (line == 0 ? WHITE : ORANGE) : line);
                c.drawRoundRect(r, 6 * d, 6 * d, p);
            }
        }

        @Override
        public boolean isStateful() {
            return true;
        }

        @Override
        protected boolean onStateChange(int[] state) {
            invalidateSelf();
            return true;
        }

        @Override
        public boolean getPadding(Rect padding) {
            return false;
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter f) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
