package io.github.ahhj93.nxmanualremote.cam;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * Where the phone was for each photo it took, so that the photos can be copied from the card
 * days later. The camera uses a name again after a while, so its date must fit too.
 */
public final class Places {
    private static final long KEPT_MS = 60L * 24 * 3600000;
    private static final int MOST = 3000;
    /** A position found that long after a photo still counts for it. */
    static final long LATE_MS = 180000;
    /** The clock of the camera compared with the one of the phone, from one photo to another. */
    private static final long DRIFT_MS = 120000;
    /** Before that is known: both may be set to another time zone. */
    private static final long ZONES_MS = 26L * 3600000;
    /** The photos of a burst have no name when they are taken. */
    private static final long BURST_MS = 15000;

    private static final class Shot {
        String name = "";
        /** By the phone. */
        long time;
        /** By the camera, or "". */
        String date = "";
        /** null: not known yet. */
        Position position;
    }

    private final File file;
    private final List<Shot> shots = new ArrayList<Shot>();

    /** file: where they are kept. */
    public Places(File file) {
        this.file = file;
        try {
            BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(file), "UTF-8"));
            try {
                for (String line = in.readLine(); line != null; line = in.readLine()) {
                    read(line);
                }
            } finally {
                in.close();
            }
        } catch (IOException e) {
            Log.d("places: none yet");
        }
    }

    private void read(String line) {
        String[] v = line.split("\t", -1);
        try {
            Shot s = new Shot();
            s.name = v[0];
            s.time = Long.parseLong(v[1]);
            s.date = v[2];
            s.position = new Position(Double.parseDouble(v[3]), Double.parseDouble(v[4]), Double.parseDouble(v[5]), Double.parseDouble(v[6]), Long.parseLong(v[7]));
            shots.add(s);
        } catch (RuntimeException e) {
            Log.d("places: a line is not complete");
        }
    }

    /** A photo was taken now. name: "SAM_8842.SRW", or "" for a burst. position: null when it is not known yet. */
    public synchronized void taken(String name, long now, Position position) {
        Shot s = new Shot();
        s.name = base(name);
        s.time = now;
        s.position = position;
        for (Iterator<Shot> i = shots.iterator(); i.hasNext();) {
            Shot old = i.next();
            if (old.time < now - KEPT_MS || old.position == null && old.time < now - LATE_MS || shots.size() > MOST && old == shots.get(0)) {
                i.remove();
            }
        }
        shots.add(s);
        write();
    }

    /** The photo was sent to the phone: its date tells about the clock of the camera. */
    public synchronized void dated(String name, String date) {
        Shot s = last(base(name));
        if (s != null && date.length() > 0) {
            s.date = date;
            write();
        }
    }

    /** For the photos that were taken just before the position was known. */
    public synchronized void found(Position position, long now) {
        boolean some = false;
        for (Shot s : shots) {
            if (s.position == null && now - s.time < LATE_MS) {
                s.position = position;
                some = true;
            }
        }
        if (some) {
            write();
        }
    }

    /** Of a photo of the card, or null. date: as the photo says it. */
    public synchronized Position of(String name, String date) {
        long at = time(date);
        if (at == 0) {
            return null;
        }
        String base = base(name);
        long clock = Long.MAX_VALUE;
        for (Shot s : shots) {
            if (s.name.equals(base) && s.date.equals(date)) {
                return s.position;
            }
            clock = s.date.length() > 0 ? time(s.date) - s.time : clock;
        }
        boolean known = clock != Long.MAX_VALUE;
        Shot best = null;
        long least = Long.MAX_VALUE;
        for (Shot s : shots) {
            long gap = Math.abs(at - s.time - (known ? clock : 0));
            long most = s.name.length() == 0 ? (known ? BURST_MS : -1) : !s.name.equals(base) || s.date.length() > 0 ? -1 : known ? DRIFT_MS : ZONES_MS;
            if (gap <= most && gap < least) {
                best = s;
                least = gap;
            }
        }
        return best == null ? null : best.position;
    }

    private Shot last(String base) {
        for (int i = shots.size() - 1; i >= 0 && i >= shots.size() - 5; i--) {
            if (shots.get(i).name.equals(base)) {
                return shots.get(i);
            }
        }
        return null;
    }

    /** "SAM_8842" for the photo, its RAW file and its small copy. */
    static String base(String name) {
        return name.toUpperCase(Locale.ENGLISH).replaceAll("(_SMALL)?(\\.[A-Z0-9]+)?(_SM)?$", "");
    }

    private static long time(String date) {
        try {
            return date.length() == 0 ? 0 : new SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.ENGLISH).parse(date).getTime();
        } catch (ParseException e) {
            return 0;
        }
    }

    private void write() {
        StringBuilder b = new StringBuilder();
        for (Shot s : shots) {
            Position p = s.position;
            if (p != null) {
                b.append(s.name).append('\t').append(s.time).append('\t').append(s.date).append('\t').append(p.latitude).append('\t').append(p.longitude)
                        .append('\t').append(p.altitude).append('\t').append(p.error).append('\t').append(p.time).append('\n');
            }
        }
        File part = new File(file.getPath() + ".part");
        try {
            Writer out = new OutputStreamWriter(new FileOutputStream(part), "UTF-8");
            try {
                out.write(b.toString());
            } finally {
                out.close();
            }
            if (!part.renameTo(file)) {
                Log.d("places: not kept");
            }
        } catch (IOException e) {
            Log.d("places: not kept, " + e.getMessage());
        }
    }
}
