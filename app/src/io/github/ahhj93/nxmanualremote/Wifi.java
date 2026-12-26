package io.github.ahhj93.nxmanualremote;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.DhcpInfo;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.RouteInfo;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PatternMatcher;
import android.os.SystemClock;
import android.provider.Settings;
import io.github.ahhj93.nxmanualremote.cam.Contact;
import java.io.IOException;
import java.net.Inet4Address;
import java.util.ArrayList;
import java.util.List;

/**
 * Finds the network of the camera, joins it, and keeps the app on it: there is no
 * internet behind it, so the phone would rather use another one.
 *
 * Before Android 10 the app looks for the network and joins it. Since then only the phone
 * may do it, with a panel of its own. Main thread only, except where it is said.
 */
@SuppressWarnings("deprecation")
final class Wifi {
    static final String PREFIX = "AP_SSC_";
    static final int OFF = 1, NO_PERMISSION = 2, LOCATION_OFF = 3, NOTHING = 4, PASSWORD = 5, NOT_JOINED = 6;
    private static final int SCAN_MS = 4000, SEARCH_MS = 24000, JOIN_MS = 25000;
    /** The phone also lists the networks that are gone, for a while. */
    private static final int FRESH_MS = 12000;
    /** How many times it may go back to its usual network instead of joining the camera. */
    private static final int TRIES = 3;

    interface Listener {
        void found(List<Spot> spots);

        /** It was not there any more, and is looked for again. */
        void searching();

        /** The camera answers there. phone: our address on its network. */
        void joined(String camera, String phone);

        void lost();

        void problem(int what);
    }

    static final class Spot {
        final String ssid;
        final boolean secured;

        Spot(String ssid, boolean secured) {
            this.ssid = ssid;
            this.secured = secured;
        }

        /** "AP_SSC_NX3000_0-AB:CD:EF" is an NX3000. */
        String name() {
            String s = ssid.startsWith(PREFIX) ? ssid.substring(PREFIX.length()) : ssid;
            int cut = s.indexOf('_');
            cut = cut < 0 ? s.indexOf('-') : cut;
            return cut > 0 ? s.substring(0, cut) : s;
        }
    }

    /** The first cameras do not write AP_SSC_ before their name. */
    static boolean isCamera(String ssid) {
        return ssid.startsWith(PREFIX) || ssid.matches("(NX|WB|ST|DV|EX|MV)\\d{1,4}[A-Z]?[_-].*");
    }

    /** Since Android 10 the phone looks for the camera itself. */
    static final boolean PANEL = Build.VERSION.SDK_INT >= 29;

    private final Context c;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ConnectivityManager cm;
    private final WifiManager wm;

    private ConnectivityManager.NetworkCallback watching;
    private Network bound;
    /** Changes when everything starts again: old answers do not count. */
    private int round;
    private boolean sought, scanning;
    private int tries, scans;
    private Spot joining;
    /** Our own entry in the list of networks of the phone, before Android 10. */
    private int added = -1;
    private boolean moved;
    private WifiManager.WifiLock awake;
    private WifiManager.MulticastLock hearing;

    Wifi(Context c, Listener listener) {
        this.c = c.getApplicationContext();
        this.listener = listener;
        cm = (ConnectivityManager) this.c.getSystemService(Context.CONNECTIVITY_SERVICE);
        wm = (WifiManager) this.c.getSystemService(Context.WIFI_SERVICE);
    }

    // ------------------------------------------------------------------------ search

    /** Goes to the camera when the phone already is on its network, otherwise looks for it. */
    void start() {
        stop();
        final int now = ++round;
        sought = false;
        tries = 0;
        if (!wm.isWifiEnabled()) {
            if (PANEL || !wm.setWifiEnabled(true)) {
                listener.problem(OFF);
                return;
            }
            Journal.d("wifi: turned on");
        }
        watch(null);
        // the network of the camera first, when the phone chose it already
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (now == round && bound == null) {
                    seek();
                }
            }
        }, 1500);
    }

    /** How well the phone hears the camera, for the journal. */
    void signal() {
        WifiInfo info = bound == null ? null : wm.getConnectionInfo();
        if (info != null) {
            Journal.d("wifi: " + info.getRssi() + " dBm, " + info.getLinkSpeed() + " Mbit/s");
        }
    }

    /**
     * The camera closed its network, which the phone only notices after 4 to 15 s. Until then
     * it would not look for it. False when the phone does not let the app choose.
     */
    boolean leave() {
        if (PANEL) {
            return false;
        }
        moved |= bound != null;
        stop();
        return true;
    }

    /** Greets the camera again when the phone still is on its network. */
    boolean again() {
        if (bound == null) {
            return false;
        }
        check(bound, 0);
        return true;
    }

    private void seek() {
        if (sought) {
            return;
        }
        sought = true;
        if (PANEL) {
            ask(null);
        } else {
            search();
        }
    }

    private void search() {
        if (Build.VERSION.SDK_INT >= 23) {
            if (!allowed(c)) {
                listener.problem(NO_PERMISSION);
                return;
            }
            if (Settings.Secure.getInt(c.getContentResolver(), Settings.Secure.LOCATION_MODE, 1) == 0) {
                listener.problem(LOCATION_OFF);
                return;
            }
        }
        scanning = true;
        c.registerReceiver(results, new IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION));
        c.registerReceiver(refused, new IntentFilter(WifiManager.SUPPLICANT_STATE_CHANGED_ACTION));
        scan();
    }

    private void scan() {
        final int now = round;
        final int turn = ++tries;
        scans = 0;
        main.post(new Runnable() {
            @Override
            public void run() {
                if (now != round || turn != tries || !scanning || joining != null || bound != null) {
                    return;
                }
                if (scans++ * SCAN_MS >= SEARCH_MS) {
                    listener.problem(NOTHING);
                    return;
                }
                Journal.d("wifi: scan " + wm.startScan());
                read();
                main.postDelayed(this, SCAN_MS);
            }
        });
    }

    static boolean allowed(Context c) {
        return Build.VERSION.SDK_INT < 23
                || c.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    private final BroadcastReceiver results = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            read();
        }
    };

    private void read() {
        if (joining != null || bound != null) {
            return;
        }
        List<Spot> spots = new ArrayList<Spot>();
        List<ScanResult> all;
        try {
            all = wm.getScanResults();
        } catch (SecurityException e) {
            listener.problem(NO_PERMISSION);
            return;
        }
        for (ScanResult r : all) {
            // some phones do not write when they saw it: after a while, any answer is good
            boolean fresh = SystemClock.elapsedRealtime() - r.timestamp / 1000 < FRESH_MS;
            if (r.SSID != null && isCamera(r.SSID) && (fresh || scans > 3)) {
                boolean known = false;
                for (Spot s : spots) {
                    known |= s.ssid.equals(r.SSID);
                }
                if (!known) {
                    spots.add(new Spot(r.SSID, r.capabilities != null && (r.capabilities.contains("WPA") || r.capabilities.contains("WEP"))));
                }
            }
        }
        if (!spots.isEmpty()) {
            listener.found(spots);
        }
    }

    // -------------------------------------------------------------------------- join

    /** Before Android 10. password: null for an open network. */
    void join(Spot spot, String password) {
        joining = spot;
        Journal.d("wifi: join " + spot.ssid + (password == null ? "" : ", with a password"));
        String quoted = "\"" + spot.ssid + "\"";
        WifiConfiguration mine = null;
        List<WifiConfiguration> known = wm.getConfiguredNetworks();
        if (known != null) {
            for (WifiConfiguration w : known) {
                if (quoted.equals(w.SSID)) {
                    mine = w;
                }
            }
        }
        int id = -1;
        if (mine == null || password != null) {
            WifiConfiguration w = new WifiConfiguration();
            w.SSID = quoted;
            if (password == null) {
                w.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE);
            } else {
                w.preSharedKey = "\"" + password + "\"";
            }
            if (mine != null) {
                w.networkId = mine.networkId;
                id = wm.updateNetwork(w);
            } else {
                id = wm.addNetwork(w);
                added = id;
            }
        }
        if (id < 0 && mine != null) {
            id = mine.networkId; // the phone knew it, and only its settings may change it
        }
        boolean ok = id >= 0 && wm.disconnect() & wm.enableNetwork(id, true) & wm.reconnect();
        moved = true;
        Journal.d("wifi: network " + id + (mine == null ? ", new" : ", known") + ", " + ok);
        if (!ok) {
            joining = null;
            listener.problem(NOT_JOINED);
            return;
        }
        final int now = round;
        final int turn = tries;
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (now == round && turn == tries && bound == null && joining != null) {
                    notJoined();
                }
            }
        }, JOIN_MS);
    }

    /** Looks for the camera again, or gives up. */
    private void notJoined() {
        joining = null;
        if (tries < TRIES && scanning) {
            Journal.d("wifi: not joined, looking again");
            listener.searching();
            scan();
        } else {
            listener.problem(NOT_JOINED);
        }
    }

    private final BroadcastReceiver refused = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent i) {
            if (joining != null && joining.secured && i.getIntExtra(WifiManager.EXTRA_SUPPLICANT_ERROR, 0) == WifiManager.ERROR_AUTHENTICATING) {
                joining = null;
                listener.problem(PASSWORD);
            }
        }
    };

    /** Since Android 10: the phone shows the cameras it finds. */
    void ask(String password) {
        unwatch();
        try {
            // unknown to the version of Android this app is compiled with
            Class<?> type = Class.forName("android.net.wifi.WifiNetworkSpecifier$Builder");
            Object b = type.newInstance();
            type.getMethod("setSsidPattern", PatternMatcher.class).invoke(b, new PatternMatcher(PREFIX, PatternMatcher.PATTERN_PREFIX));
            if (password != null) {
                type.getMethod("setWpa2Passphrase", String.class).invoke(b, password);
            }
            watch(type.getMethod("build").invoke(b));
        } catch (Exception e) {
            Journal.e("wifi panel", e);
            listener.problem(NOT_JOINED);
        }
    }

    // ------------------------------------------------------------------------- watch

    /** wanted: a WifiNetworkSpecifier, or null for the Wi-Fi the phone is on. */
    private void watch(final Object wanted) {
        final int now = round;
        ConnectivityManager.NetworkCallback cb = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(final Network n) {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (now == round && bound == null) {
                            check(n, 0);
                        }
                    }
                });
            }

            @Override
            public void onLost(final Network n) {
                Journal.d("wifi: lost " + n);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (now == round && n.equals(bound)) {
                            bind(null);
                            listener.lost();
                        }
                    }
                });
            }

            /** Since Android 8: nothing was chosen in the panel. */
            @SuppressWarnings("unused")
            public void onUnavailable() {
                Journal.d("wifi: nothing chosen");
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (now == round && bound == null) {
                            listener.problem(NOTHING);
                        }
                    }
                });
            }
        };
        NetworkRequest.Builder b = new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI);
        try {
            if (wanted != null) {
                b.removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
                NetworkRequest.Builder.class.getMethod("setNetworkSpecifier", Class.forName("android.net.NetworkSpecifier")).invoke(b, wanted);
            }
            cm.requestNetwork(b.build(), cb);
            watching = cb;
        } catch (Exception e) {
            // Android 6.0 does not let an app ask: it can still watch
            Journal.d("wifi: " + e);
            if (wanted == null) {
                cm.registerNetworkCallback(b.build(), cb);
                watching = cb;
            } else {
                listener.problem(NOT_JOINED);
            }
        }
    }

    private void unwatch() {
        if (watching != null) {
            try {
                cm.unregisterNetworkCallback(watching);
            } catch (IllegalArgumentException e) {
                Journal.d("wifi: " + e);
            }
            watching = null;
        }
    }

    /** Is the camera there? */
    private void check(final Network n, final int turn) {
        LinkProperties lp = cm.getLinkProperties(n);
        String phone = "", camera = "";
        if (lp != null) {
            for (LinkAddress a : lp.getLinkAddresses()) {
                if (a.getAddress() instanceof Inet4Address) {
                    phone = a.getAddress().getHostAddress();
                }
            }
            for (RouteInfo r : lp.getRoutes()) {
                if (r.isDefaultRoute() && r.getGateway() instanceof Inet4Address && !r.getGateway().isAnyLocalAddress()) {
                    camera = r.getGateway().getHostAddress();
                }
            }
        }
        if (camera.length() == 0) {
            DhcpInfo d = wm.getDhcpInfo();
            if (d != null && d.gateway != 0) {
                camera = (d.gateway & 255) + "." + (d.gateway >> 8 & 255) + "." + (d.gateway >> 16 & 255) + "." + (d.gateway >> 24 & 255);
            } else if (phone.length() > 0) {
                camera = phone.substring(0, phone.lastIndexOf('.')) + ".1";
            }
        }
        WifiInfo info = wm.getConnectionInfo();
        String ssid = info == null || info.getSSID() == null ? "" : info.getSSID().replace("\"", "");
        boolean named = !PANEL && isCamera(ssid);
        boolean other = !PANEL && ssid.length() > 0 && !ssid.contains("unknown ssid") && !isCamera(ssid);
        if (turn == 0 || !other) {
            Journal.d("wifi: on " + n + (other ? ", another network" : ", " + ssid + ", " + phone + " to " + camera));
        }
        final int now = round;
        if (other && joining != null && turn == 8) {
            notJoined(); // the phone went back to its usual network: the one of the camera is gone
            return;
        }
        if ((phone.length() == 0 || other && joining != null) && turn < 20) {
            main.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (now == round && bound == null) {
                        check(n, turn + 1);
                    }
                }
            }, 300);
            return;
        }
        if (phone.length() == 0 || other) {
            return;
        }
        bind(n);
        final String to = camera;
        final String from = phone;
        // a network without a name may be the one of the house: see whether a camera answers there
        final boolean sure = named || PANEL && sought || phone.matches("192\\.168\\.10[2-7]\\..*");
        final int turns = joining != null ? 8 : 1;
        if (sure) {
            joining = null;
            listener.joined(to, from);
            return;
        }
        new Thread("contact") {
            @Override
            public void run() {
                boolean ok = false;
                // the camera may still be starting its mode
                for (int i = 0; i < turns && !ok && now == round; i++) {
                    try {
                        Contact.probe(to);
                        ok = true;
                    } catch (IOException e) {
                        Journal.d("wifi: " + to + ", " + e.getMessage());
                        try {
                            sleep(500);
                        } catch (InterruptedException x) {
                            return;
                        }
                    }
                }
                final boolean there = ok;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (now != round || !n.equals(bound)) {
                            return;
                        }
                        if (there) {
                            joining = null;
                            listener.joined(to, from);
                        } else {
                            bind(null);
                            if (joining != null || PANEL && sought) {
                                joining = null;
                                listener.problem(NOT_JOINED);
                            } else {
                                seek();
                            }
                        }
                    }
                });
            }
        }.start();
    }

    private void bind(Network n) {
        bound = n;
        try {
            boolean ok = Build.VERSION.SDK_INT >= 23 ? cm.bindProcessToNetwork(n) : ConnectivityManager.setProcessDefaultNetwork(n);
            Journal.d("wifi: app on " + n + ", " + ok);
        } catch (RuntimeException e) {
            Journal.d("wifi: " + e);
        }
    }

    /** Without this the phone lets its Wi-Fi sleep between packets, which delays the live view. */
    void stayAwake(boolean on) {
        try {
            if (awake == null && on) {
                int lowLatency = 4; // WIFI_MODE_FULL_LOW_LATENCY, since Android 10
                awake = wm.createWifiLock(PANEL ? lowLatency : WifiManager.WIFI_MODE_FULL_HIGH_PERF, Journal.TAG);
                awake.setReferenceCounted(false);
            }
            if (hearing == null && on) {
                // the older cameras tell this way that they were turned
                hearing = wm.createMulticastLock(Journal.TAG);
                hearing.setReferenceCounted(false);
            }
            if (hearing != null && on != hearing.isHeld()) {
                if (on) {
                    hearing.acquire();
                } else {
                    hearing.release();
                }
            }
            if (awake != null && on != awake.isHeld()) {
                if (on) {
                    awake.acquire();
                } else {
                    awake.release();
                }
            }
        } catch (RuntimeException e) {
            Journal.d("wifi lock: " + e);
        }
    }

    // -------------------------------------------------------------------------- stop

    /** Lets go of the network of the camera, and gives the phone its own back. */
    void stop() {
        round++;
        joining = null;
        if (scanning) {
            scanning = false;
            c.unregisterReceiver(results);
            c.unregisterReceiver(refused);
        }
        stayAwake(false);
        unwatch();
        if (bound != null) {
            bind(null);
        }
        if (!moved) {
            return;
        }
        moved = false;
        if (added >= 0) {
            wm.removeNetwork(added);
            added = -1;
        }
        // joining a network turned the others off
        List<WifiConfiguration> known = wm.getConfiguredNetworks();
        if (known != null) {
            for (WifiConfiguration w : known) {
                if (w.SSID == null || !isCamera(w.SSID.replace("\"", ""))) {
                    wm.enableNetwork(w.networkId, false);
                }
            }
        }
        wm.disconnect();
        wm.reconnect();
        Journal.d("wifi: back to the networks of the phone");
    }
}
