package io.github.ahhj93.nxmanualremote;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.media.ThumbnailUtils;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The first screen: the camera, then the photos received. */
public final class Home extends Activity implements Link.Watcher {
    private static final int CONNECT = 1, PHOTOS = 2, JOURNAL = 3, PLACE = 4;

    private Link link;
    private LinearLayout panel;
    private ListView list;
    private Rows rows;
    private Thumbs thumbs;
    private boolean resumed, byHand;
    private Link.Step shown;
    private long photos = -1;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        link = Link.get(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.addView(bar(), new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(56)));

        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(px(16), px(16), px(16), px(16));
        panel.setBackground(new Ui.Tile(getResources().getDisplayMetrics().density, Ui.TILE, 0, Ui.TILE));
        FrameLayout header = new FrameLayout(this);
        header.setPadding(px(12), px(4), px(12), px(8));
        header.addView(panel);

        TextView footer = Ui.text(this, "NX Manual Remote " + Ui.version(this) + "\n" + Ui.tr("Projet libre, sans lien avec Samsung.",
                "Free project, not affiliated with Samsung."), 12, Ui.DIM, Ui.REGULAR);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(px(12), px(24), px(12), px(24));

        thumbs = new Thumbs(new Thumbs.Source() {
            @Override
            public Bitmap load(Object key, int side) {
                Bitmap large = Store.load(getApplicationContext(), (Store.Item) key, side, side, true);
                return large == null ? null : ThumbnailUtils.extractThumbnail(large, side, side);
            }
        });
        list = DayGrid.list(this);
        list.addHeaderView(header, null, false);
        list.addFooterView(footer, null, false);
        rows = new Rows();
        list.setAdapter(rows);
        root.addView(list, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);
        link.watch(this, true);
        update();
    }

    private int px(float dp) {
        return Ui.px(this, dp);
    }

    private View bar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(px(16), 0, px(4), 0);
        TextView title = Ui.text(this, "NX Manual Remote", 21, Ui.WHITE, Ui.BOLD);
        bar.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        TextView options = Ui.text(this, Ui.tr("Options", "Options"), 15, Ui.ORANGE, Ui.MEDIUM);
        options.setGravity(Gravity.CENTER);
        options.setPadding(px(12), 0, px(12), 0);
        options.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                options();
            }
        });
        bar.addView(options, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT));
        return bar;
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        rows.load();
        if (byHand) {
            byHand = false;
            link.connect();
        }
        update();
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        link.watch(this, false);
        thumbs.close();
        if (isFinishing() && link.step() != Link.Step.READY) {
            link.quit();
        }
    }

    // --------------------------------------------------------------------- the camera

    @Override
    public void link() {
        update();
    }

    private void update() {
        Link.Step step = link.step();
        if (step == Link.Step.READY && shown != step && resumed) {
            shown = step;
            startActivity(new Intent(this, link.camera() != null ? Finder.class : Transfer.class));
        } else if (step != Link.Step.READY) {
            shown = step;
        }
        if (photos != link.photos()) {
            photos = link.photos();
            rows.load();
        }
        panel.removeAllViews();
        String name = link.spot() == null ? Ui.tr("l'appareil photo", "the camera") : link.spot().name();
        if (link.expected().length() > 0 && (step == Link.Step.SEARCHING || step == Link.Step.JOINING || step == Link.Step.CONTACT)) {
            title(Ui.tr("Reconnexion à ", "Reconnecting to ") + link.expected() + "…", true);
            body(Ui.tr("Il a coupé la liaison. S'il ne revient pas, relance « Remote Viewfinder » dessus : l'app se reconnecte toute seule.",
                    "It closed the link. If it does not come back, start “Remote Viewfinder” on it again: the app connects by itself."));
            cancel();
            return;
        }
        switch (step) {
            case SEARCHING:
                title(Ui.tr("Recherche de l'appareil photo…", "Looking for the camera…"), true);
                body(howTo());
                if (Wifi.PANEL) {
                    button(Ui.tr("L'appareil affiche un mot de passe", "The camera shows a password"), false, new Runnable() {
                        @Override
                        public void run() {
                            password(null);
                        }
                    });
                }
                cancel();
                break;
            case CHOOSING:
                title(Ui.tr("Quel appareil photo ?", "Which camera?"), false);
                for (final Wifi.Spot s : link.spots()) {
                    button(s.name() + "   " + s.ssid.substring(s.ssid.lastIndexOf('-') + 1), true, new Runnable() {
                        @Override
                        public void run() {
                            if (s.secured) {
                                password(s);
                            } else {
                                link.choose(s, null);
                            }
                        }
                    });
                }
                cancel();
                break;
            case JOINING:
                title(Ui.tr("Connexion au Wi-Fi de ", "Joining the Wi-Fi of ") + name + "…", true);
                cancel();
                break;
            case CONTACT:
                title(Ui.tr("Contact avec ", "Contacting ") + name + "…", true);
                cancel();
                break;
            case PERMISSION:
                title(Ui.tr("Accepte sur l'appareil photo", "Accept on the camera"), true);
                body(Ui.tr("Son écran demande s'il faut autoriser ce téléphone.", "Its screen asks whether to allow this phone."));
                cancel();
                break;
            case CHANGING:
                title(link.restarting() ? Ui.tr("Pas d'image, relance du viseur…", "No image, starting the viewfinder again…")
                        : link.camera() != null ? Ui.tr("Ouverture des photos de la carte…", "Opening the photos on the card…")
                        : Ui.tr("Ouverture du viseur…", "Opening the viewfinder…"), true);
                cancel();
                break;
            case READY:
                title(link.name() + Ui.tr(" est relié", " is connected"), false);
                button(link.camera() != null ? Ui.tr("Ouvrir le viseur", "Open the viewfinder") : Ui.tr("Copier des photos", "Copy photos"), true, new Runnable() {
                    @Override
                    public void run() {
                        startActivity(new Intent(Home.this, link.camera() != null ? Finder.class : Transfer.class));
                    }
                });
                if (link.switches()) {
                    button(link.camera() != null ? Ui.tr("Copier des photos", "Copy photos") : Ui.tr("Ouvrir le viseur", "Open the viewfinder"), false, new Runnable() {
                        @Override
                        public void run() {
                            link.change();
                        }
                    });
                }
                button(Ui.tr("Déconnecter", "Disconnect"), false, new Runnable() {
                    @Override
                    public void run() {
                        link.quit();
                    }
                });
                break;
            default:
                idle();
                break;
        }
    }

    private static String howTo() {
        return Ui.tr("Sur l'appareil photo, ouvre le Wi-Fi, puis :\n•  « Remote Viewfinder » pour le piloter\n•  « MobileLink » pour copier ses photos",
                "On the camera, open the Wi-Fi menu, then:\n•  “Remote Viewfinder” to control it\n•  “MobileLink” to copy its photos");
    }

    private void idle() {
        boolean problem = link.message().length() > 0;
        title(problem ? Ui.tr("Pas de liaison", "Not connected") : Ui.tr("Relier l'appareil photo", "Connect the camera"), false);
        body(problem ? link.message() : howTo());
        final Runnable connect = new Runnable() {
            @Override
            public void run() {
                connect();
            }
        };
        final Runnable hand = new Runnable() {
            @Override
            public void run() {
                byHand = true;
                open(new Intent(Settings.ACTION_WIFI_SETTINGS));
            }
        };
        String retry = Ui.tr("Réessayer", "Try again");
        String choose = Ui.tr("Choisir le Wi-Fi à la main", "Choose the Wi-Fi by hand");
        switch (link.help()) {
            case RETRY:
                button(retry, true, connect);
                button(choose, false, hand);
                break;
            case WIFI:
                button(Ui.tr("Allumer le Wi-Fi", "Turn on the Wi-Fi"), true, hand);
                break;
            case LOCATION:
                button(Ui.tr("Activer la localisation", "Turn on the location"), true, new Runnable() {
                    @Override
                    public void run() {
                        byHand = true;
                        open(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
                    }
                });
                button(choose, false, hand);
                break;
            case ALLOW:
                button(Ui.tr("Autoriser", "Allow"), true, new Runnable() {
                    @Override
                    public void run() {
                        allow();
                    }
                });
                button(choose, false, hand);
                break;
            case PASSWORD:
                button(Ui.tr("Saisir le mot de passe", "Enter the password"), true, new Runnable() {
                    @Override
                    public void run() {
                        password(link.spot());
                    }
                });
                break;
            default:
                button(Ui.tr("Connecter", "Connect"), true, connect);
                break;
        }
    }

    private void open(Intent i) {
        try {
            startActivity(i);
        } catch (RuntimeException e) {
            Journal.d("settings: " + e);
            byHand = false;
        }
    }

    private void title(String s, boolean busy) {
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        if (busy) {
            ProgressBar p = new ProgressBar(this);
            p.setIndeterminateTintList(ColorStateList.valueOf(Ui.ORANGE));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(22), px(22));
            lp.rightMargin = px(12);
            line.addView(p, lp);
        }
        line.addView(Ui.text(this, s, 19, Ui.WHITE, Ui.MEDIUM));
        panel.addView(line);
    }

    private void body(String s) {
        TextView t = Ui.text(this, s, 15, Ui.GREY, android.graphics.Typeface.DEFAULT);
        t.setPadding(0, px(6), 0, 0);
        panel.addView(t);
    }

    private void button(String s, boolean main, final Runnable action) {
        TextView b = Ui.button(this, s, main);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                action.run();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = px(panel.getChildCount() < 3 ? 14 : 8);
        panel.addView(b, lp);
    }

    private void cancel() {
        button(Ui.tr("Annuler", "Cancel"), false, new Runnable() {
            @Override
            public void run() {
                link.quit();
            }
        });
    }

    private void password(final Wifi.Spot spot) {
        final EditText field = new EditText(this);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        field.setSingleLine();
        String known = spot == null ? null : link.passwords(spot);
        if (known != null) {
            field.setText(known);
        }
        FrameLayout box = new FrameLayout(this);
        box.setPadding(px(20), px(8), px(20), 0);
        box.addView(field);
        new AlertDialog.Builder(this).setTitle(Ui.tr("Mot de passe affiché par l'appareil photo", "Password shown by the camera")).setView(box)
                .setPositiveButton(Ui.tr("Connecter", "Connect"), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String s = field.getText().toString().trim();
                        if (s.length() < 8) {
                            toast(Ui.tr("Il faut au moins 8 caractères", "At least 8 characters are needed"));
                        } else if (spot == null) {
                            link.ask(s);
                        } else {
                            link.choose(spot, s);
                        }
                    }
                }).setNegativeButton(Ui.tr("Annuler", "Cancel"), null).show();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    // -------------------------------------------------------------------- permissions

    private boolean has(String permission) {
        return Build.VERSION.SDK_INT < 23 || checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private void connect() {
        if (Store.needsPermission() && (!has(Manifest.permission.ACCESS_FINE_LOCATION) || !has(Manifest.permission.WRITE_EXTERNAL_STORAGE))) {
            requestPermissions(new String[] {Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.WRITE_EXTERNAL_STORAGE}, CONNECT);
        } else {
            link.connect();
        }
    }

    /** After a refusal, Android may not ask again: only its settings can change it. */
    private void allow() {
        if (Build.VERSION.SDK_INT >= 23 && !has(Manifest.permission.ACCESS_FINE_LOCATION)
                && !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)) {
            byHand = true;
            open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
        } else {
            connect();
        }
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        if (request == CONNECT) {
            link.connect(); // even without: the phone may already be on the network of the camera
        } else if (request == JOURNAL) {
            journal();
        } else if (request == PLACE) {
            place(true);
        }
        rows.load();
    }

    // ------------------------------------------------------------------------ options

    private void options() {
        final String[] keys = {Ui.REVIEW, Ui.GRID, Ui.VOLUME, Ui.PLACE};
        String[] names = {Ui.tr("Montrer la photo après la prise", "Show the photo after it is taken"), Ui.tr("Grille des tiers", "Rule of thirds grid"),
            Ui.tr("Touches de volume = déclencheur", "Volume keys = release button"),
            Ui.tr("Position GPS dans les photos", "GPS position in the photos")};
        boolean[] on = {Ui.on(this, keys[0]), Ui.on(this, keys[1]), Ui.on(this, keys[2]), Ui.on(this, keys[3])};
        new AlertDialog.Builder(this).setTitle("Options").setMultiChoiceItems(names, on, new DialogInterface.OnMultiChoiceClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which, boolean checked) {
                Ui.turn(Home.this, keys[which], checked);
                if (keys[which].equals(Ui.PLACE)) {
                    if (checked && !Locator.allowed(Home.this)) {
                        dialog.dismiss(); // the answer can be no
                    }
                    place(false);
                }
            }
        }).setPositiveButton(Ui.tr("Fermer", "Close"), null).setNeutralButton(Ui.tr("Partager le journal", "Share the journal"), new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface dialog, int which) {
                if (Store.needsPermission() && !has(Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
                    requestPermissions(new String[] {Manifest.permission.WRITE_EXTERNAL_STORAGE}, JOURNAL);
                } else {
                    journal();
                }
            }
        }).show();
    }

    /** The option was changed. asked: Android just asked for the permission. */
    private void place(boolean asked) {
        if (Ui.on(this, Ui.PLACE) && !Locator.allowed(this)) {
            if (!asked) {
                // since Android 12 the second one alone is refused
                requestPermissions(new String[] {Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION}, PLACE);
                return;
            }
            Ui.turn(this, Ui.PLACE, false);
            toast(Ui.tr("Sans l'accès à la position précise, elle ne peut pas aller dans les photos.",
                    "Without the permission for the precise location, it cannot be in the photos."));
        } else if (Ui.on(this, Ui.PLACE) && !link.locator().on()) {
            new AlertDialog.Builder(this).setMessage(Ui.tr("La localisation du téléphone est éteinte.", "The location of the phone is off."))
                    .setNegativeButton(Ui.tr("Fermer", "Close"), null).setPositiveButton(Ui.tr("Activer", "Turn on"), new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            open(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
                        }
                    }).show();
        }
        link.locate();
    }

    private void journal() {
        final Context c = getApplicationContext();
        new Thread("journal") {
            @Override
            public void run() {
                final Uri uri = Journal.save(c);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (uri == null) {
                            toast(Ui.tr("Le journal n'a pas pu être écrit", "The journal could not be written"));
                            return;
                        }
                        toast(Ui.tr("Journal enregistré dans Téléchargements : ", "Journal saved in Downloads: ") + Journal.NAME);
                        try {
                            startActivity(Intent.createChooser(Journal.share(uri), Ui.tr("Partager le journal", "Share the journal")));
                        } catch (RuntimeException e) {
                            Journal.d("share: " + e);
                        }
                    }
                });
            }
        }.start();
    }

    // ------------------------------------------------------------------------- photos

    private final class Rows extends DayGrid {
        private List<Store.Item> items = Collections.emptyList();

        Rows() {
            super(Home.this);
        }

        void load() {
            new Thread("photos") {
                @Override
                public void run() {
                    final List<Store.Item> found = Store.list(getApplicationContext());
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            show(found);
                        }
                    });
                }
            }.start();
        }

        /** The same photo keeps the same object, and so its small image. */
        private void show(List<Store.Item> found) {
            Map<String, Store.Item> old = new HashMap<String, Store.Item>();
            for (Store.Item i : items) {
                old.put(i.movie + "/" + i.id, i);
            }
            for (int k = 0; k < found.size(); k++) {
                Store.Item same = old.get(found.get(k).movie + "/" + found.get(k).id);
                if (same != null) {
                    found.set(k, same);
                }
            }
            items = found;
            rebuild();
        }

        @Override
        int size() {
            return items.size();
        }

        @Override
        Date day(int i) {
            return new Date(items.get(i).time);
        }

        @Override
        void bind(Cell cell, int n) {
            Store.Item i = items.get(n);
            if (cell.key != i) {
                cell.key = i;
                cell.show(i, i.name, thumbs.get(i, cell, px(120)), i.movie);
            }
        }

        @Override
        void touched(int n) {
            Store.Item i = items.get(n);
            if (i.movie) {
                open(new Intent(Intent.ACTION_VIEW).setDataAndType(i.uri, "video/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            } else {
                startActivity(new Intent(Home.this, Viewer.class).putExtra(Viewer.ID, i.id));
            }
        }

        @Override
        String empty() {
            return Ui.tr("Tes photos arrivent ici : celles que tu copies, et celles que tu prends si la tuile Stockage est sur « Téléphone et appareil photo ».",
                    "Your photos arrive here: those you copy, and those you take when the Storage tile is on “Phone and camera”.");
        }
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        rows.rebuild();
    }
}
