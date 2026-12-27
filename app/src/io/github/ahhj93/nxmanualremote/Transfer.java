package io.github.ahhj93.nxmanualremote;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import io.github.ahhj93.nxmanualremote.cam.Album;
import io.github.ahhj93.nxmanualremote.screen.Glyph;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** The photos on the card of the camera, to be copied. Or those it sends by itself. */
public final class Transfer extends Activity implements Link.Watcher, Link.Photos, Copier.Watcher {
    private Link link;
    private Album album;
    private Copier copier;
    private Thumbs thumbs;
    private ListView list;
    private Grid grid;
    private TextView title, all, status, body, button;
    private View fresh;
    private ProgressBar bar;

    private final List<Album.Item> items = new ArrayList<Album.Item>();
    private final Map<Album.Item, Date> days = new IdentityHashMap<Album.Item, Date>();
    private final Set<Album.Item> picked = Collections.newSetFromMap(new IdentityHashMap<Album.Item, Boolean>());
    private Set<String> marks = new HashSet<String>();
    private boolean complete;
    /** The camera goes to its viewfinder: the link is not to be ended here. */
    private boolean leaving;
    /** How far the copier was when this screen last looked. */
    private int results;
    private final SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd", Locale.ENGLISH);

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        link = Link.get(this);
        copier = link.copier();
        album = link.album();
        if (link.step() != Link.Step.READY || album == null && link.push() == null) {
            finish();
            return;
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(px(16), 0, px(4), 0);
        title = Ui.text(this, link.name(), 21, Ui.WHITE, Ui.BOLD);
        title.setSingleLine();
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        top.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        fresh = action(top, Ui.tr("Nouvelles", "New ones"), new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pick(false);
            }
        });
        all = action(top, "", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pick(true);
            }
        });
        if (link.switches()) {
            View finder = new FinderButton();
            finder.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    finder();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(small() ? 44 : 84), px(34));
            lp.leftMargin = px(4);
            lp.rightMargin = px(8);
            top.addView(finder, lp);
        }
        root.addView(top, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(56)));

        body = Ui.text(this, "", 15, Ui.GREY, Typeface.DEFAULT);
        body.setPadding(px(16), 0, px(16), px(4));
        root.addView(body);

        grid = new Grid();
        list = DayGrid.list(this);
        list.setAdapter(grid);
        root.addView(list, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setPadding(px(16), px(10), px(16), px(12));
        bottom.setBackgroundColor(Ui.TILE);
        status = Ui.text(this, "", 15, Ui.WHITE, Typeface.DEFAULT);
        bottom.addView(status);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        LayerDrawable d = new LayerDrawable(new Drawable[] {new ColorDrawable(Ui.LINE),
            new ClipDrawable(new ColorDrawable(Ui.ORANGE), Gravity.START, ClipDrawable.HORIZONTAL)});
        d.setId(0, android.R.id.background);
        d.setId(1, android.R.id.progress);
        bar.setProgressDrawable(d);
        LinearLayout.LayoutParams thin = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(4));
        thin.topMargin = px(8);
        bottom.addView(bar, thin);
        button = Ui.button(this, "", true);
        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                press();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = px(10);
        bottom.addView(button, lp);
        root.addView(bottom);
        setContentView(root);

        if (album != null) {
            thumbs = new Thumbs(new Thumbs.Source() {
                @Override
                public Bitmap load(Object key, int side) {
                    return small((Album.Item) key, side);
                }
            });
        }
        results = copier.results();
        link.watch(this, true);
        copier.watch(this);
        marks();
        link.photos(this);
        copying();
        String notice = link.notice();
        if (notice.length() > 0) {
            say(notice, true);
        }
    }

    private TextView action(LinearLayout to, String s, View.OnClickListener l) {
        TextView t = Ui.text(this, s, 15, Ui.ORANGE, Ui.MEDIUM);
        t.setGravity(Gravity.CENTER);
        t.setPadding(px(12), 0, px(12), 0);
        t.setOnClickListener(l);
        to.addView(t, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT));
        return t;
    }

    private int px(float dp) {
        return Ui.px(this, dp);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (thumbs != null || link.push() != null) {
            link.here(this, true);
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        link.here(this, false);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        link.watch(this, false);
        link.forget(this);
        copier.forget(this);
        if (thumbs != null) {
            thumbs.close();
        }
        if (isFinishing() && !leaving && link.step() == Link.Step.READY && (album != null || link.push() != null)) {
            copier.stop();
            link.quit();
        }
    }

    private long backAt;

    @Override
    public void onBackPressed() {
        long now = System.currentTimeMillis();
        if (copier.running() && now - backAt > 2500) {
            backAt = now;
            say(Ui.tr("Encore une fois pour arrêter la copie", "Once more to stop copying"), false);
            return;
        }
        super.onBackPressed();
    }

    /** The camera goes to its viewfinder, as with the button of its own menu. */
    private void finder() {
        long now = System.currentTimeMillis();
        if (copier.running() && now - backAt > 2500) {
            backAt = now;
            say(Ui.tr("Encore une fois pour arrêter la copie", "Once more to stop copying"), false);
            return;
        }
        leaving = true;
        thumbs.close();
        link.change();
    }

    private void say(String s, boolean slowly) {
        Toast.makeText(this, s, slowly ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT).show();
    }

    private boolean small() {
        return getResources().getConfiguration().smallestScreenWidthDp < 350;
    }

    /** A drawing and a word, like the button that leads here. */
    private final class FinderButton extends View {
        private final Paper paper = new Paper();
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        FinderButton() {
            super(Transfer.this);
            setBackground(new Ui.Tile(getResources().getDisplayMetrics().density, Ui.TILE, Ui.LINE, Ui.PRESSED));
            setContentDescription(Ui.tr("Viseur", "Viewfinder"));
            setClickable(true);
            setFocusable(true);
            p.setTypeface(Ui.REGULAR);
            p.setColor(Ui.WHITE);
        }

        @Override
        protected void onDraw(Canvas c) {
            float d = getResources().getDisplayMetrics().density;
            float cy = getHeight() / 2f;
            Glyph.draw(paper.on(c), Glyph.CAMERA, "", small() ? getWidth() / 2f : 19 * d, cy, 19 * d, Ui.WHITE);
            if (!small()) {
                p.setTextSize(15 * d);
                c.drawText(Ui.tr("Viseur", "Live"), 34 * d, cy - (p.ascent() + p.descent()) / 2, p);
            }
        }
    }

    // ------------------------------------------------------------------------- the list

    @Override
    public void link() {
        if (link.step() != Link.Step.READY) {
            finish();
        }
    }

    /** The photos found on the card, each time there are more. */
    @Override
    public void photos(List<Album.Item> more, boolean end) {
        for (Album.Item i : more) {
            Date d = null;
            try {
                d = i.date.length() >= 10 ? iso.parse(i.date.substring(0, 10)) : null;
            } catch (java.text.ParseException e) {
                Journal.d("date: " + i.date);
            }
            days.put(i, d);
        }
        items.addAll(more);
        Collections.sort(items, new Comparator<Album.Item>() {
            @Override
            public int compare(Album.Item a, Album.Item b) {
                int c = b.date.compareTo(a.date);
                return c != 0 ? c : b.name.compareTo(a.name);
            }
        });
        complete |= end;
        grid.rebuild();
        copying();
    }

    /** Which ones are on the phone already. */
    private void marks() {
        new Thread("marks") {
            @Override
            public void run() {
                final Set<String> found = Store.marks(getApplicationContext());
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        marks = found;
                        grid.refresh(list);
                        copying();
                    }
                });
            }
        }.start();
    }

    private boolean here(Album.Item i) {
        return marks.contains(Store.mark(i.name, i.size));
    }

    private Bitmap small(Album.Item i, int side) {
        try {
            byte[] d = album.thumbnail(i);
            if (d == null) {
                return null;
            }
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(d, 0, d.length, o);
            o = Store.reduced(o.outWidth, o.outHeight, side, side);
            o.inPreferredConfig = Bitmap.Config.RGB_565;
            return BitmapFactory.decodeByteArray(d, 0, d.length, o);
        } catch (IOException e) {
            Journal.d("small image of " + i.name + ": " + e.getMessage());
        } catch (RuntimeException e) {
            Journal.e("small image of " + i.name, e);
        }
        return null;
    }

    private final class Grid extends DayGrid {
        Grid() {
            super(Transfer.this);
        }

        @Override
        int size() {
            return items.size();
        }

        @Override
        Date day(int i) {
            return days.get(items.get(i));
        }

        @Override
        void bind(Cell cell, int n) {
            Album.Item i = items.get(n);
            if (cell.key != i) {
                cell.key = i;
                cell.show(i, i.name, thumbs.get(i, cell, px(120)), i.movie());
            }
            cell.mark(picked.contains(i), here(i));
        }

        @Override
        void touched(int n) {
            Album.Item i = items.get(n);
            if (copier.running()) {
                return;
            }
            if (!picked.remove(i)) {
                picked.add(i);
            }
            refresh(list);
            copying();
        }

        @Override
        String empty() {
            return "";
        }
    }

    /** all: everything, or nothing when everything was. Otherwise what is not on the phone yet. */
    private void pick(boolean every) {
        if (copier.running()) {
            return;
        }
        boolean clear = every && picked.size() == items.size();
        picked.clear();
        for (Album.Item i : items) {
            if (!clear && (every || !here(i))) {
                picked.add(i);
            }
        }
        grid.refresh(list);
        copying();
    }

    // ------------------------------------------------------------------------- the copy

    private void press() {
        if (copier.running() && copier.total() > 0) {
            copier.stop();
        } else if (link.push() != null) {
            startActivity(new Intent(this, Home.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
            finish();
        } else if (!picked.isEmpty()) {
            List<Album.Item> chosen = new ArrayList<Album.Item>();
            // the oldest first, so that the phone sorts them as the camera did
            for (int i = items.size() - 1; i >= 0; i--) {
                if (picked.contains(items.get(i))) {
                    chosen.add(items.get(i));
                }
            }
            copier.copy(album, chosen);
        }
    }

    private static String files(int n) {
        return n + (n > 1 ? Ui.tr(" fichiers", " files") : Ui.tr(" fichier", " file"));
    }

    private static String megabytes(long b) {
        return b < 0 ? "" : b >= 1000000000L ? String.format(Locale.getDefault(), Ui.tr("%.1f Go", "%.1f GB"), b / 1e9)
                : Math.max(1, Math.round(b / 1e6)) + Ui.tr(" Mo", " MB");
    }

    /** Everything that is written on this screen. */
    @Override
    public void copying() {
        boolean running = copier.running();
        if (thumbs != null) {
            thumbs.pause(running);
        }
        if (results != copier.results()) {
            results = copier.results();
            if (copier.failed() == 0) {
                picked.clear();
            }
            marks();
        }
        boolean push = link.push() != null;
        Ui.show(fresh, !push && !running && !items.isEmpty());
        Ui.show(all, !push && !running && !items.isEmpty());
        all.setText(picked.size() == items.size() ? Ui.tr("Aucune", "None") : Ui.tr("Toutes", "All"));
        Ui.show(bar, running);
        bar.setProgress(Math.round(copier.progress() * 1000));
        String now = copier.total() > 0 ? copier.done() + copier.failed() + 1 + Ui.tr(" sur ", " of ") + copier.total() + "   " + copier.name() : copier.name();
        if (push) {
            body.setText(copier.over() ? Ui.tr("L'appareil photo a tout envoyé.", "The camera sent everything.")
                    : Ui.tr("Choisis les photos sur l'écran de l'appareil photo, puis envoie-les.", "Choose the photos on the screen of the camera, then send them."));
            status.setText(running ? now : copier.done() == 0 ? Ui.tr("En attente de l'appareil photo…", "Waiting for the camera…")
                    : files(copier.done()) + Ui.tr(" sur le téléphone", " on the phone"));
            Ui.show(button, !running && copier.done() > 0);
            button.setText(Ui.tr("Voir les photos", "See the photos"));
            return;
        }
        int left = 0;
        long bytes = 0;
        for (Album.Item i : items) {
            left += here(i) ? 0 : 1;
        }
        for (Album.Item i : picked) {
            bytes += Math.max(0, i.size);
        }
        body.setText(!complete ? Ui.tr("Lecture de la carte… ", "Reading the card… ") + (items.isEmpty() ? "" : files(items.size()))
                : items.isEmpty() ? Ui.tr("La carte est vide, ou l'appareil photo ne partage rien.", "The card is empty, or the camera shares nothing.")
                : files(items.size()) + (left == items.size() ? "" : left == 0 ? Ui.tr(", tous déjà copiés", ", all copied already")
                : ", " + left + Ui.tr(left > 1 ? " pas encore copiés" : " pas encore copié", " not copied yet")));
        if (running) {
            status.setText(now);
            button.setText(Ui.tr("Arrêter", "Stop"));
            Ui.show(button, true);
        } else if (!picked.isEmpty()) {
            Ui.show(status, copier.failed() > 0);
            status.setText(files(copier.failed()) + Ui.tr(" en échec, à réessayer", " failed, try again"));
            button.setText(Ui.tr("Copier ", "Copy ") + files(picked.size()) + (bytes > 0 ? "  (" + megabytes(bytes) + ")" : ""));
            Ui.show(button, true);
            return;
        } else {
            Ui.show(button, false);
            status.setText(copier.total() > 0 && copier.done() > 0
                    ? files(copier.done()) + Ui.tr(" dans Images/NX Manual Remote", " in Pictures/NX Manual Remote")
                    : Ui.tr("Touche les photos à copier.", "Tap the photos to copy."));
        }
        Ui.show(status, true);
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        grid.rebuild();
    }
}
