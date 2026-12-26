package io.github.ahhj93.nxmanualremote;

import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import io.github.ahhj93.nxmanualremote.cam.Gps;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** The photos and movies received from the camera, in Pictures/NX Manual Remote. */
final class Store {
    static final String FOLDER = "NX Manual Remote";
    private static final Uri PHOTOS = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
    private static final Uri MOVIES = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;

    static final class Item {
        final long id;
        final Uri uri;
        final String name;
        /** Milliseconds. */
        final long time;
        final int rotation;
        final long size;
        final boolean movie;

        Item(long id, String name, long time, int rotation, long size, boolean movie) {
            this.id = id;
            this.uri = ContentUris.withAppendedId(movie ? MOVIES : PHOTOS, id);
            this.name = name == null ? "" : name;
            this.time = time;
            this.rotation = rotation;
            this.size = size;
            this.movie = movie;
        }
    }

    private Store() {
    }

    /** Before Android 10 the folders of the phone need a permission. */
    static boolean needsPermission() {
        return Build.VERSION.SDK_INT >= 23 && Build.VERSION.SDK_INT < 29;
    }

    static Uri save(Context c, String name, byte[] jpeg) throws IOException {
        return write(new Sink(c, Environment.DIRECTORY_PICTURES, FOLDER, name, "image/jpeg"), jpeg);
    }

    static Uri download(Context c, String name, String type, byte[] data) throws IOException {
        return write(new Sink(c, Environment.DIRECTORY_DOWNLOADS, "", name, type), data);
    }

    /** For a photo or a movie of any size. */
    static Sink create(Context c, String name, String type) throws IOException {
        return new Sink(c, Environment.DIRECTORY_PICTURES, FOLDER, name, type);
    }

    private static Uri write(Sink s, byte[] data) throws IOException {
        try {
            s.out.write(data);
            return s.done();
        } catch (IOException e) {
            s.cancel();
            throw e;
        }
    }

    /** A file being written: nobody sees it before it is complete. */
    static final class Sink {
        final OutputStream out;
        private final Context c;
        private final String type;
        /** Since Android 10. */
        private final Uri uri;
        /** Before. */
        private final File part, file;

        private Sink(Context c, String place, String folder, String name, String type) throws IOException {
            this.c = c;
            this.type = type;
            if (Build.VERSION.SDK_INT >= 29) {
                part = null;
                file = null;
                ContentValues v = new ContentValues();
                v.put("_display_name", name);
                v.put("mime_type", type);
                v.put("relative_path", folder.length() == 0 ? place : place + "/" + folder);
                v.put("is_pending", 1);
                uri = c.getContentResolver().insert(type.startsWith("image/") ? PHOTOS : type.startsWith("video/") ? MOVIES
                        : Uri.parse("content://media/external/downloads"), v);
                if (uri == null) {
                    throw new IOException("no place for " + name);
                }
                OutputStream o = c.getContentResolver().openOutputStream(uri);
                if (o == null) {
                    throw new IOException("no file for " + name);
                }
                out = o;
                return;
            }
            uri = null;
            File dir = Environment.getExternalStoragePublicDirectory(place);
            dir = folder.length() == 0 ? dir : new File(dir, folder);
            if (!dir.isDirectory() && !dir.mkdirs()) {
                throw new IOException("no folder " + dir);
            }
            File f = new File(dir, name);
            // the camera counts from 1 again after 9999, and the journal is written several times
            int dot = name.lastIndexOf('.');
            for (int i = 2; f.exists() && folder.length() > 0; i++) {
                f = new File(dir, name.substring(0, dot) + "-" + i + name.substring(dot));
            }
            file = f;
            part = new File(dir, "." + f.getName() + ".part");
            out = new FileOutputStream(part);
        }

        Uri done() throws IOException {
            out.close();
            if (uri != null) {
                ContentValues v = new ContentValues();
                v.put("is_pending", 0);
                c.getContentResolver().update(uri, v, null, null);
                return uri;
            }
            if (file.exists() && !file.delete() || !part.renameTo(file)) {
                throw new IOException("could not name " + file);
            }
            return scan(c, file, type);
        }

        void cancel() {
            try {
                out.close();
            } catch (IOException e) {
                Journal.d("cancel: " + e);
            }
            if (uri != null) {
                c.getContentResolver().delete(uri, null, null);
            } else if (!part.delete()) {
                Journal.d("cancel: " + part.getName() + " stays");
            }
        }
    }

    /** Tells the phone about a new file, and gets the address other apps may read. */
    private static Uri scan(Context c, File f, String type) {
        final CountDownLatch done = new CountDownLatch(1);
        final Uri[] result = {null};
        MediaScannerConnection.scanFile(c, new String[] {f.getPath()}, new String[] {type}, new MediaScannerConnection.OnScanCompletedListener() {
            @Override
            public void onScanCompleted(String path, Uri uri) {
                result[0] = uri;
                done.countDown();
            }
        });
        try {
            done.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return result[0] == null ? Uri.fromFile(f) : result[0];
    }

    /** The newest first. */
    static List<Item> list(Context c) {
        List<Item> items = new ArrayList<Item>();
        list(c, items, false);
        list(c, items, true);
        Collections.sort(items, new Comparator<Item>() {
            @Override
            public int compare(Item a, Item b) {
                return a.time != b.time ? (a.time < b.time ? 1 : -1) : b.name.compareTo(a.name);
            }
        });
        return items;
    }

    private static void list(Context c, List<Item> items, boolean movies) {
        boolean ten = Build.VERSION.SDK_INT >= 29;
        try {
            Cursor q = c.getContentResolver().query(movies ? MOVIES : PHOTOS,
                    movies ? new String[] {"_id", "_display_name", "date_added", "_size"} : new String[] {"_id", "_display_name", "date_added", "_size", "orientation"},
                    ten ? "relative_path LIKE ?" : "_data LIKE ?",
                    new String[] {ten ? Environment.DIRECTORY_PICTURES + "/" + FOLDER + "%" : "%/" + FOLDER + "/%"}, null);
            if (q != null) {
                try {
                    while (q.moveToNext()) {
                        items.add(new Item(q.getLong(0), q.getString(1), q.getLong(2) * 1000, movies ? 0 : q.getInt(4), q.getLong(3), movies));
                    }
                } finally {
                    q.close();
                }
            }
        } catch (RuntimeException e) {
            Journal.d("photos: " + e); // no permission yet
        }
    }

    /** What tells that a file of the card is already here. */
    static Set<String> marks(Context c) {
        Set<String> marks = new HashSet<String>();
        for (Item i : list(c)) {
            marks.add(mark(i.name, i.size));
            marks.add(mark(i.name, i.size - Gps.ADDED)); // with a position
            marks.add(mark(i.name, -1)); // for a camera that does not give the sizes
        }
        return marks;
    }

    /** The copy can have another number at the end of its name. */
    static String mark(String name, long size) {
        return name.toUpperCase(Locale.ENGLISH).replaceAll("([-_ ]\\(?\\d\\)?)?\\.[A-Z0-9]+$", "") + "/" + size;
    }

    static boolean delete(Context c, Item item) {
        try {
            return c.getContentResolver().delete(item.uri, null, null) > 0;
        } catch (RuntimeException e) {
            Journal.d("delete: " + e);
            return false;
        }
    }

    /** The photo, upright, at least about as large as asked. */
    static Bitmap load(Context c, Item item, int w, int h, boolean opaque) {
        try {
            if (item.movie) {
                return MediaStore.Video.Thumbnails.getThumbnail(c.getContentResolver(), item.id, MediaStore.Video.Thumbnails.MINI_KIND, null);
            }
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            decode(c, item.uri, o);
            boolean turned = item.rotation % 180 != 0;
            o = reduced(turned ? o.outHeight : o.outWidth, turned ? o.outWidth : o.outHeight, w, h);
            if (opaque) {
                o.inPreferredConfig = Bitmap.Config.RGB_565;
            }
            return upright(decode(c, item.uri, o), item.rotation);
        } catch (IOException e) {
            Journal.d(item.name + ": " + e);
        } catch (RuntimeException e) {
            Journal.d(item.name + ": " + e);
        } catch (OutOfMemoryError e) {
            Journal.d(item.name + ": " + e);
        }
        return null;
    }

    private static Bitmap decode(Context c, Uri uri, BitmapFactory.Options o) throws IOException {
        InputStream in = c.getContentResolver().openInputStream(uri);
        if (in == null) {
            throw new IOException("no file");
        }
        try {
            return BitmapFactory.decodeStream(in, null, o);
        } finally {
            in.close();
        }
    }

    /** Reads a photo in half its size, and again, while it stays large enough. */
    static BitmapFactory.Options reduced(int width, int height, int w, int h) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = 1;
        while (width / (o.inSampleSize * 2) >= w && height / (o.inSampleSize * 2) >= h && o.inSampleSize < 64) {
            o.inSampleSize *= 2;
        }
        return o;
    }

    static Bitmap upright(Bitmap b, int rotation) {
        if (b == null || rotation == 0) {
            return b;
        }
        Matrix m = new Matrix();
        m.postRotate(rotation);
        return Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
    }
}
