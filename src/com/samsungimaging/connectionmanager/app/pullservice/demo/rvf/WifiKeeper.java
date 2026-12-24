package com.samsungimaging.connectionmanager.app.pullservice.demo.rvf;

import android.annotation.TargetApi;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.net.NetworkRequest;
import android.os.Build;
import android.util.Log;

/**
 * Keeps the app on the camera's Wi-Fi.
 *
 * The camera's network has no internet access. Since Android 5 the phone may then
 * send the app's traffic over mobile data, or drop the Wi-Fi after a few seconds.
 * Asking for a Wi-Fi network keeps it up, and binding the process to it makes
 * every socket (Java and native) use it.
 */
final class WifiKeeper {
    private static Object callback;

    private WifiKeeper() {
    }

    static synchronized void start(Context context) {
        if (Build.VERSION.SDK_INT < 21 || callback != null) {
            return;
        }
        callback = Lollipop.start(context.getApplicationContext());
    }

    static synchronized void stop(Context context) {
        if (callback != null) {
            Lollipop.stop(context.getApplicationContext(), callback);
            callback = null;
        }
    }

    /** In a class of its own so that Android 4 never loads the API 21 types. */
    @TargetApi(21)
    private static final class Lollipop {

        static Object start(Context c) {
            final ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            ConnectivityManager.NetworkCallback cb = new ConnectivityManager.NetworkCallback() {
                private Network bound;

                @Override
                public void onAvailable(Network n) {
                    NetworkInfo info = cm.getNetworkInfo(n);
                    boolean ok = bind(cm, n);
                    bound = n;
                    Log.i(Journal.TAG, "wifi available " + n + " info=" + info + " bound=" + ok);
                }

                @Override
                public void onLosing(Network n, int ms) {
                    Log.w(Journal.TAG, "wifi losing " + n + " in " + ms + " ms");
                }

                @Override
                public void onLost(Network n) {
                    Log.w(Journal.TAG, "wifi lost " + n);
                    if (n.equals(bound)) {
                        bound = null;
                        bind(cm, null);
                    }
                }

                @Override
                public void onCapabilitiesChanged(Network n, NetworkCapabilities caps) {
                    Log.i(Journal.TAG, "wifi capabilities " + n + " " + caps);
                }
            };
            // No internet capability asked for: the camera does not have it.
            NetworkRequest wifi = new NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build();
            try {
                cm.requestNetwork(wifi, cb);
                Log.i(Journal.TAG, "wifi requested");
            } catch (RuntimeException e) {
                // Android 6.0 refuses requestNetwork to normal apps: watch and bind only
                Log.w(Journal.TAG, "requestNetwork refused", e);
                try {
                    cm.registerNetworkCallback(wifi, cb);
                } catch (RuntimeException e2) {
                    Log.e(Journal.TAG, "no network callback", e2);
                    return null;
                }
            }
            return cb;
        }

        static void stop(Context c, Object cb) {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            try {
                cm.unregisterNetworkCallback((ConnectivityManager.NetworkCallback) cb);
                bind(cm, null);
                Log.i(Journal.TAG, "wifi released");
            } catch (RuntimeException e) {
                Log.w(Journal.TAG, "wifi release", e);
            }
        }

        @SuppressWarnings("deprecation")
        private static boolean bind(ConnectivityManager cm, Network n) {
            try {
                if (Build.VERSION.SDK_INT >= 23) {
                    return cm.bindProcessToNetwork(n);
                }
                return ConnectivityManager.setProcessDefaultNetwork(n);
            } catch (RuntimeException e) {
                Log.w(Journal.TAG, "bind", e);
                return false;
            }
        }
    }
}
