package io.github.ahhj93.nxmanualremote;

import android.graphics.Bitmap;
import android.os.Handler;
import android.view.SurfaceView;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/** The image that the live view shows, small. Android can tell since version 7. */
final class Glimpse {
    interface Listener {
        /** pixels: null when the phone does not tell. */
        void glimpse(int[] pixels, int width, int height);
    }

    private static final int WIDTH = 160, HEIGHT = 120;
    /** The touch waits for the answer. */
    private static final int PATIENCE_MS = 250;

    private Glimpse() {
    }

    /** The listener is called once, on the thread of main. */
    static void take(SurfaceView from, Handler main, final Listener listener) {
        final Bitmap to = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888);
        final boolean[] told = {false};
        final Runnable late = new Runnable() {
            @Override
            public void run() {
                if (!told[0]) {
                    told[0] = true;
                    Journal.d("aim: no answer");
                    listener.glimpse(null, 0, 0);
                }
            }
        };
        try {
            // unknown to the version of Android this app is compiled with
            Class<?> copy = Class.forName("android.view.PixelCopy");
            Class<?> type = Class.forName("android.view.PixelCopy$OnPixelCopyFinishedListener");
            Object done = Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, new InvocationHandler() {
                @Override
                public Object invoke(Object proxy, Method m, Object[] given) {
                    if (m.getDeclaringClass() == Object.class) {
                        return m.getName().equals("equals") ? (Object) (proxy == given[0]) : m.getName().equals("hashCode") ? (Object) 1 : "glimpse";
                    }
                    if (!told[0]) {
                        told[0] = true;
                        int result = (Integer) given[0];
                        if (result == 0) {
                            int[] pixels = new int[WIDTH * HEIGHT];
                            to.getPixels(pixels, 0, WIDTH, 0, 0, WIDTH, HEIGHT);
                            listener.glimpse(pixels, WIDTH, HEIGHT);
                        } else {
                            Journal.d("aim: error " + result);
                            listener.glimpse(null, 0, 0);
                        }
                    }
                    return null;
                }
            });
            copy.getMethod("request", SurfaceView.class, Bitmap.class, type, Handler.class).invoke(null, from, to, done, main);
            main.postDelayed(late, PATIENCE_MS);
        } catch (Exception e) {
            if (!(e instanceof ClassNotFoundException)) {
                Journal.d("aim: " + (e.getCause() == null ? e : e.getCause()));
            }
            told[0] = true;
            listener.glimpse(null, 0, 0);
        }
    }
}
