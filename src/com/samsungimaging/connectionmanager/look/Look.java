package com.samsungimaging.connectionmanager.look;

import android.app.ActionBar;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.Configuration;
import android.database.DataSetObserver;
import android.graphics.Rect;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.format.DateUtils;
import android.text.method.TransformationMethod;
import android.text.style.ForegroundColorSpan;
import android.util.Log;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import com.samsungimaging.connectionmanager.R;
import com.samsungimaging.connectionmanager.app.cm.common.CMUtil;
import com.samsungimaging.connectionmanager.app.pullservice.RemoteViewFinder;
import com.samsungimaging.connectionmanager.app.pullservice.demo.rvf.LiveShutter;
import com.samsungimaging.connectionmanager.gallery.GalleryFragment;
import java.util.Calendar;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the layouts of res/ cannot do alone. Every method is called by one line that
 * tools/patch.py adds to the original code. It only changes how things look: when it
 * fails, the screen stays as the app left it.
 */
public final class Look {

    private static final String TAG = "NXMR";
    private static final int GREY = 0xFFA9A9B0;
    private static final Pattern DAY = Pattern.compile("(\\d{4})-(\\d{2})-(\\d{2})\\s*\\((\\d+)\\)");
    private static final Pattern CAMERA = Pattern.compile("\"?AP_SSC_([^_]+)_(?:\\d+-)?([^\"]*)\"?");
    private static final Pattern NUMBER = Pattern.compile("\\s*(\\d+).*");

    private Look() {
    }

    // ------------------------------------------------------------------- helpers

    private static int id(Context c, String name, String type) {
        return c.getResources().getIdentifier(name, type, c.getPackageName());
    }

    private static View find(Activity a, String name) {
        return a.findViewById(id(a, name, "id"));
    }

    private static int dp(Context c, int v) {
        return Math.round(c.getResources().getDisplayMetrics().density * v);
    }

    private static boolean french() {
        return "fr".equals(Locale.getDefault().getLanguage());
    }

    private static boolean english() {
        return "en".equals(Locale.getDefault().getLanguage());
    }

    private static void failed(String where, RuntimeException e) {
        Log.w(TAG, "look: " + where, e);
    }

    // ------------------------------------------------------------------- screens

    /** Instead of setTheme() in every screen: only the viewfinder keeps the original theme. */
    public static void theme(Activity a, int original) {
        if (a instanceof LiveShutter || a instanceof RemoteViewFinder) {
            a.setTheme(original);
        }
    }

    /** The status of the home screen was written: the button is only useful without a camera. */
    public static void home(Activity a) {
        try {
            View hint = find(a, "nx_hint");
            View button = a.findViewById(android.R.id.button1);
            if (hint != null && button != null) {
                int v = button.isEnabled() ? View.VISIBLE : View.GONE;
                hint.setVisibility(v);
                button.setVisibility(v);
            }
            turn(a);
        } catch (RuntimeException e) {
            failed("home", e);
        }
    }

    /** The status card: button under the text, or beside it when the screen is wide. */
    public static void turn(Activity a) {
        try {
            LinearLayout card = (LinearLayout) find(a, "nx_status");
            View state = find(a, "nx_state");
            View button = a.findViewById(android.R.id.button1);
            if (card == null || state == null || button == null) {
                return;
            }
            boolean wide = a.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
            int all = ViewGroup.LayoutParams.MATCH_PARENT;
            int own = ViewGroup.LayoutParams.WRAP_CONTENT;
            card.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
            int side = dp(a, 20);
            int top = dp(a, wide ? 10 : 20);
            card.setPadding(side, top, side, top);
            state.setLayoutParams(wide ? new LinearLayout.LayoutParams(0, own, 1f)
                    : new LinearLayout.LayoutParams(all, own));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(wide ? own : all, own);
            if (wide) {
                p.leftMargin = side;
            } else {
                p.topMargin = dp(a, 18);
            }
            button.setLayoutParams(p);
        } catch (RuntimeException e) {
            failed("turn", e);
        }
    }

    /**
     * Opened from the viewfinder, the gallery has a "MobileLink" button, and the app reads
     * that text to know where to go: only what is drawn changes.
     */
    public static void gallery(Activity a) {
        try {
            TextView button = (TextView) a.findViewById(android.R.id.button1);
            if (a.getString(R.string.mobile_link).contentEquals(button.getText())) {
                button.setContentDescription(a.getString(R.string.camera_file_view));
                button.setTransformationMethod(new TransformationMethod() {
                    @Override
                    public CharSequence getTransformation(CharSequence text, View v) {
                        return v.getContentDescription();
                    }

                    @Override
                    public void onFocusChanged(View v, CharSequence text, boolean focused, int direction, Rect from) {
                    }
                });
            }
        } catch (RuntimeException e) {
            failed("gallery", e);
        }
    }

    // -------------------------------------------------------------------- photos

    /** The grid, the selection or one photo: the last two take the whole screen. */
    public static void state(GalleryFragment gallery) {
        try {
            Activity a = gallery.getActivity();
            View top = find(a, "nx_top");
            if (top != null) {
                top.setVisibility(gallery.getState() == GalleryFragment.State.NORMAL ? View.VISIBLE : View.GONE);
            }
            ActionBar bar = a.getActionBar();
            if (bar != null) {
                bar.setDisplayShowTitleEnabled(gallery.getState() != GalleryFragment.State.MULTI_SELECT);
            }
        } catch (RuntimeException e) {
            failed("state", e);
        }
    }

    /** The settings are for the home screen, not for a selection or a photo. */
    public static void menu(GalleryFragment gallery, Menu menu) {
        try {
            MenuItem settings = menu.findItem(R.id.menu_menu);
            if (gallery != null && settings != null && gallery.getState() != GalleryFragment.State.NORMAL) {
                settings.setVisible(false);
            }
        } catch (RuntimeException e) {
            failed("menu", e);
        }
    }

    /** "2026-12-24 (5)" becomes "Today  5" or "24 December  5". */
    public static void day(TextView v) {
        try {
            Matcher m = DAY.matcher(v.getText());
            if (!m.matches()) {
                return;
            }
            Calendar now = Calendar.getInstance();
            Calendar day = Calendar.getInstance();
            day.clear();
            day.set(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)) - 1, Integer.parseInt(m.group(3)), 12, 0);
            boolean year = day.get(Calendar.YEAR) == now.get(Calendar.YEAR);
            String name = null;
            if (french() || english()) {
                if (sameDay(day, now)) {
                    name = french() ? "Aujourd'hui" : "Today";
                } else {
                    now.add(Calendar.DAY_OF_YEAR, -1);
                    if (sameDay(day, now)) {
                        name = french() ? "Hier" : "Yesterday";
                    }
                }
            }
            if (name == null) {
                name = DateUtils.formatDateTime(v.getContext(), day.getTimeInMillis(), DateUtils.FORMAT_SHOW_DATE
                        | (year ? DateUtils.FORMAT_NO_YEAR : DateUtils.FORMAT_SHOW_YEAR));
            }
            SpannableStringBuilder s = new SpannableStringBuilder(name).append("  ").append(m.group(4));
            s.setSpan(new ForegroundColorSpan(GREY), name.length(), s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            v.setText(s);
        } catch (RuntimeException e) {
            failed("day", e);
        }
    }

    private static boolean sameDay(Calendar a, Calendar b) {
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
    }

    /** The number of photos chosen on the camera goes on the copy button. */
    public static void copy(Activity a) {
        try {
            TextView count = (TextView) a.findViewById(R.id.ml_texttitle);
            Button copy = (Button) a.findViewById(R.id.ml_copy_btn);
            Matcher m = NUMBER.matcher(count.getText());
            int n = m.matches() ? Integer.parseInt(m.group(1)) : 0;
            String label = a.getString(R.string.ml_copy);
            if (n == 0) {
                count.setText("");
            } else if (french() || english()) {
                label += " " + n + (n == 1 ? " photo" : " photos");
                count.setText(french() ? n + (n == 1 ? " photo choisie" : " photos choisies") : n + " selected");
            } else {
                label += " (" + n + ")";
            }
            copy.setText(label);
        } catch (RuntimeException e) {
            failed("copy", e);
        }
    }

    /** The connection guide has two OK buttons: the one of its layout does nothing. */
    public static void guide(TextView text) {
        try {
            ((View) text.getParent()).findViewById(id(text.getContext(), "button_area", "id")).setVisibility(View.GONE);
        } catch (RuntimeException e) {
            failed("guide", e);
        }
    }

    // ------------------------------------------------------------------- cameras

    /** "AP_SSC_NX3000_0-3C:F9:55" becomes "NX3000"; another name stays as it is. */
    public static CharSequence camera(CharSequence ssid) {
        Matcher m = ssid == null ? null : CAMERA.matcher(ssid);
        return m != null && m.matches() ? m.group(1) : ssid;
    }

    /** One camera in a list: its model, then what is known about it. */
    public static void row(View row) {
        try {
            Context c = row.getContext();
            TextView title = (TextView) row.findViewById(R.id.title);
            TextView more = (TextView) row.findViewById(id(c, "nx_known", "id"));
            View button = row.findViewById(R.id.button);
            String ssid = title.getText().toString();
            Matcher m = CAMERA.matcher(ssid);
            boolean known = m.matches();
            String text = known ? m.group(2) : "";
            if (known) {
                title.setText(m.group(1));
            }
            if (!title.isEnabled()) {
                text = french() ? "Non compatible" : "Not supported";
            } else if (button.isSelected()) {
                text = french() ? "Connexion…" : "Connecting…";
            } else if (CMUtil.isManagedSSID(c, ssid)) {
                text = (french() ? "Déjà utilisé" : "Used before") + (known ? " · " + text : "");
            }
            more.setText(text);
            more.setVisibility(text.length() == 0 ? View.GONE : View.VISIBLE);
        } catch (RuntimeException e) {
            failed("row", e);
        }
    }

    /** The search for a camera: a panel at the bottom of the screen. */
    public static void sheet(Dialog d) {
        try {
            final Context c = d.getContext();
            Window w = d.getWindow();
            w.setBackgroundDrawableResource(id(c, "nx_sheet", "drawable"));
            w.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setWindowAnimations(id(c, "Nx.Slide", "style"));
            final TextView title = (TextView) d.findViewById(id(c, "nx_found", "id"));
            ViewGroup sheet = (ViewGroup) title.getParent();
            final ListAdapter list = ((ListView) sheet.findViewById(R.id.list_view)).getAdapter();
            if (title.getTag() == null) {
                title.setTag(list);
                list.registerDataSetObserver(new DataSetObserver() {
                    @Override
                    public void onChanged() {
                        found(title, list);
                    }
                });
            }
            found(title, list);
        } catch (RuntimeException e) {
            failed("sheet", e);
        }
    }

    private static void found(TextView title, ListAdapter list) {
        Context c = title.getContext();
        title.setText(id(c, list.isEmpty() ? "nx_search" : "nx_found", "string"));
    }

    /** A short message shown with the panel: at the top, not over its buttons. */
    public static void show(Toast t) {
        try {
            t.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL, 0, dp(t.getView().getContext(), 72));
        } catch (RuntimeException e) {
            failed("toast", e);
        }
        t.show();
    }
}
