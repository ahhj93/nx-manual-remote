package io.github.ahhj93.nxmanualremote;

import android.content.ContentResolver;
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
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** The photos received from the camera, in Pictures/NX Manual Remote. */
final class Store {
    static final String FOLDER = "NX Manual Remote";

    static final class Item {
        final long id;
        final Uri uri;
        final String name;
        /** Milliseconds. */
        final long time;
        final int rotation;

        Item(long id, String name, long time, int rotation) {
            this.id = id;
            this.uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id);
            this.name = name;
            this.time = time;
            this.rotation = rotation;
        }
    }

    private Store() {
    }

    /** Before Android 10 the folders of the phone need a permission. */
    static boolean needsPermission() {
        return Build.VERSION.SDK_INT >= 23 && Build.VERSION.SDK_INT < 29;
    }

    static Uri save(Context c, String name, byte[] jpeg) throws IOException {
        return write(c, Environment.DIRECTORY_PICTURES, FOLDER, name, "image/jpeg", jpeg, MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
    }

    static Uri download(Context c, String name, String type, byte[] data) throws IOException {
        return write(c, Environment.DIRECTORY_DOWNLOADS, "", name, type, data,
                Build.VERSION.SDK_INT >= 29 ? Uri.parse("content://media/external/downloads") : null);
    }

    private static Uri write(Context c, String place, String folder, String name, String type, byte[] data, Uri table) throws IOException {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentResolver r = c.getContentResolver();
            ContentValues v = new ContentValues();
            v.put("_display_name", name);
            v.put("mime_type", type);
            v.put("relative_path", folder.length() == 0 ? place : place + "/" + folder);
            v.put("is_pending", 1);
            Uri uri = r.insert(table, v);
            if (uri == null) {
                throw new IOException("no place for " + name);
            }
            try {
                OutputStream out = r.openOutputStream(uri);
                if (out == null) {
                    throw new IOException("no file for " + name);
                }
                try {
                    out.write(data);
                } finally {
                    out.close();
                }
                v.clear();
                v.put("is_pending", 0);
                r.update(uri, v, null, null);
                return uri;
            } catch (IOException e) {
                r.delete(uri, null, null);
                throw e;
            }
        }
        File dir = Environment.getExternalStoragePublicDirectory(place);
        dir = folder.length() == 0 ? dir : new File(dir, folder);
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("no folder " + dir);
        }
        File f = new File(dir, name);
        // the camera counts from 1 again after 9999, and the journal is written several times
        int dot = name.lastIndexOf('.');
        for (int i = 2; f.exists() && table != null; i++) {
            f = new File(dir, name.substring(0, dot) + "-" + i + name.substring(dot));
        }
        OutputStream out = new FileOutputStream(f);
        try {
            out.write(data);
        } finally {
            out.close();
        }
        return scan(c, f, type);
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
        boolean ten = Build.VERSION.SDK_INT >= 29;
        try {
            Cursor q = c.getContentResolver().query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    new String[] {"_id", "_display_name", "date_added", "orientation"}, ten ? "relative_path LIKE ?" : "_data LIKE ?",
                    new String[] {ten ? Environment.DIRECTORY_PICTURES + "/" + FOLDER + "%" : "%/" + FOLDER + "/%"}, "date_added DESC, _id DESC");
            if (q != null) {
                try {
                    while (q.moveToNext()) {
                        items.add(new Item(q.getLong(0), q.getString(1), q.getLong(2) * 1000, q.getInt(3)));
                    }
                } finally {
                    q.close();
                }
            }
        } catch (RuntimeException e) {
            Journal.d("photos: " + e); // no permission yet
        }
        return items;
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
