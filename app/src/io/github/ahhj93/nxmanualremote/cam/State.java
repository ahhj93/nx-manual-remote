package io.github.ahhj93.nxmanualremote.cam;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.w3c.dom.Element;

/** What the camera says about itself. Filled by the network threads, read by the screen. */
public final class State {
    private static final class Option {
        List<String> values = Collections.emptyList();
        String current = "";
        /** Values of other settings with which this one is not available. */
        Map<String, List<String>> disabled = Collections.emptyMap();
    }

    private final Map<Setting, Option> options = new EnumMap<Setting, Option>(Setting.class);
    /** Ratio of each photo size, and black bars {left, top} of the live view for each ratio. */
    private final Map<String, String> ratios = new HashMap<String, String>();
    private final Map<String, int[]> bars = new HashMap<String, int[]>();

    /**
     * What the camera chooses itself and may not be true any more. An NX3000 in Auto gives a
     * speed and an aperture measured before it opened its live view, and never others.
     */
    private final Set<Setting> doubtful = EnumSet.noneOf(Setting.class);
    /** The mode of the last answer that named everything. */
    private String modeRead = "";

    private String highUrl = "";
    private String lowUrl = "";
    private int shots = -1;
    private int movieSeconds = -1;
    private char rotation = 'D';
    private boolean manualFocus;
    /** The camera told that no flash is on it. Many never tell. */
    private boolean flashOff;
    /** What the camera shows for its flash on its own screen, or "". */
    private String flashShown = "";
    private int minZoom, maxZoom, zoom;
    private String version = "";

    State() {
        for (Setting s : Setting.values()) {
            options.put(s, new Option());
        }
    }

    // ---------------------------------------------------------------- for the screen

    public synchronized List<String> values(Setting s) {
        return options.get(s).values;
    }

    /** "" when it is not known. */
    public synchronized String current(Setting s) {
        // it may keep the value that was chosen, but does not use it
        return s == Setting.FLASH && noFlash() ? "Off" : options.get(s).current;
    }

    /**
     * Whether there is no flash to choose for. A camera that says so but still shows a flash
     * has one of its own.
     */
    public synchronized boolean noFlash() {
        return flashOff && (flashShown.length() == 0 || flashShown.equalsIgnoreCase("Off"));
    }

    synchronized boolean flashOff() {
        return flashOff;
    }

    /** Whether the camera offers a choice now. */
    public synchronized boolean available(Setting s) {
        Option o = options.get(s);
        if (o.values.size() < 2 || s == Setting.FLASH && noFlash()) {
            return false;
        }
        for (Map.Entry<String, List<String>> rule : o.disabled.entrySet()) {
            String now = other(rule.getKey());
            for (String v : rule.getValue()) {
                if (v.equalsIgnoreCase(now)) {
                    return false;
                }
            }
        }
        return byHand(s);
    }

    /** The lists of the speeds and the apertures are also sent when the camera chooses them. */
    private boolean byHand(Setting s) {
        String mode = current(Setting.MODE).toUpperCase(Locale.ENGLISH);
        if (mode.length() == 1) {
            switch (s) {
                case SHUTTER: return mode.equals("M") || mode.equals("S");
                case APERTURE: return mode.equals("M") || mode.equals("A");
                case EV: return !mode.equals("M");
                default: return true;
            }
        }
        return s != Setting.SHUTTER && s != Setting.APERTURE || mode.length() == 0;
    }

    /** Whether current() is what the camera uses now. */
    public synchronized boolean known(Setting s) {
        return options.get(s).current.length() > 0 && !doubtful.contains(s);
    }

    private boolean chosen(Setting s) {
        return options.get(s).current.length() > 0 && !byHand(s);
    }

    /** After an answer that names everything. */
    private void doubt(String modeBefore, String shutter, String aperture) {
        String mode = current(Setting.MODE);
        boolean moved = !shutter.equals(current(Setting.SHUTTER)) || !aperture.equals(current(Setting.APERTURE));
        if (mode.equals(modeBefore)) {
            if (moved) {
                doubtful.clear();
            }
            return;
        }
        doubtful.clear();
        // at the start it has not seen anything yet
        if (modeBefore.length() == 0 || mode.length() > 1) {
            otherMode();
        }
    }

    /** What the camera chooses from now on is not known yet. */
    private void otherMode() {
        doubtful.clear();
        for (Setting s : new Setting[] {Setting.SHUTTER, Setting.APERTURE}) {
            if (chosen(s)) {
                doubtful.add(s);
            }
        }
    }

    private String other(String name) {
        if (name.equals("AFMode")) {
            return manualFocus ? "MF" : "AF";
        }
        for (Setting s : Setting.values()) {
            if (s.block.equals(name) || s.block.equals(name + "Value")) {
                return options.get(s).current;
            }
        }
        return "";
    }

    /** For a setting that only this app knows. */
    synchronized void offer(Setting s, List<String> values) {
        Option o = options.get(s);
        o.values = Collections.unmodifiableList(new ArrayList<String>(values));
        o.current = values.get(0);
    }

    /** The cameras of 2012 do not send whole photos in this mode. They also give no version. */
    synchronized boolean onlySmallPhotos() {
        String digits = version.replaceAll("[^0-9.]", "");
        return digits.length() == 0 || digits.startsWith("0");
    }

    /** Photos left on the card, or -1. */
    public synchronized int shots() {
        return shots;
    }

    /** Seconds of movie left on the card, or -1. */
    public synchronized int movieSeconds() {
        return movieSeconds;
    }

    /** D: level, L and R: on its side, U: upside down. */
    public synchronized char rotation() {
        return rotation;
    }

    public synchronized boolean manualFocus() {
        return manualFocus;
    }

    public synchronized boolean powerZoom() {
        return maxZoom > minZoom;
    }

    public synchronized String version() {
        return version;
    }

    /**
     * Black bars {left, top} of the live view, for an image of 640x480. The photo fills
     * the rest.
     */
    public synchronized int[] bars() {
        String ratio = ratios.get(current(Setting.SIZE));
        int[] b = ratio == null ? null : bars.get(ratio);
        return b == null ? new int[] {0, 0} : b.clone();
    }

    synchronized String streamUrl() {
        boolean low = current(Setting.STREAM).equalsIgnoreCase("low") && lowUrl.length() > 0;
        return low ? lowUrl : highUrl;
    }

    // --------------------------------------------------------------- for the network

    /** The answer to GetInfomation or SetDialMode: replaces everything it names. */
    synchronized void read(Element answer, String model) {
        Element info = Xml.name(answer).equals("GETINFORMATIONRESULT") ? answer : first(answer, "GETINFORMATIONRESULT");
        Element urls = first(answer, "StreamUrl");
        if (urls != null) {
            String high = Xml.text(urls, "QualityHighUrl");
            highUrl = high.length() > 0 ? high : Xml.text(urls);
            lowUrl = Xml.text(urls, "QualityLowUrl");
        }
        for (Element e : Xml.all(answer, "GETIPRESULT")) {
            // the cameras of 2012
            if (highUrl.length() == 0 && Xml.text(e).startsWith("http")) {
                highUrl = Xml.text(e);
            }
        }
        if (info == null) {
            return;
        }
        String mode = modeRead;
        String shutter = current(Setting.SHUTTER);
        String aperture = current(Setting.APERTURE);
        for (Setting s : Setting.values()) {
            Element block = Xml.child(info, s.block);
            if (block != null) {
                options.put(s, option(s, block));
            }
        }
        modeRead = current(Setting.MODE);
        doubt(mode, shutter, aperture);
        version = Xml.text(info, "Version");
        shots = number(Xml.text(info, "AVAILSHOTS"), shots);
        movieSeconds = number(Xml.text(info, "RemainRecTime"), movieSeconds);
        String focus = Xml.text(info, "DefaultFocusState");
        if (focus.length() > 0) {
            manualFocus = focus.equalsIgnoreCase("mf");
        }
        put("RVF_FLASH_STROBE_STATUS", Xml.text(info, "FlashStrobeStatus"));
        Element display = Xml.child(info, "FlashDisplay");
        flashShown = display == null ? "" : Xml.text(display, "CurrentFlashDisplay");
        turn(Xml.text(info, "ROTATION"), model);
        Element z = Xml.child(info, "ZoomInfo");
        if (z != null) {
            minZoom = number(Xml.text(z, "MinZoom"), 0);
            maxZoom = number(Xml.text(z, "MaxZoom"), 0);
            zoom = number(Xml.text(z, "DefaultZoom"), 0);
        }
        Element offsets = Xml.child(info, "RatioOffset");
        if (offsets != null) {
            for (Element e : Xml.children(offsets)) {
                if (Xml.text(e, "Ratio").length() > 0) {
                    bars.put(Xml.text(e, "Ratio"), new int[] {number(Xml.text(e, "Width"), 0), number(Xml.text(e, "Height"), 0)});
                }
            }
        }
    }

    private Option option(Setting s, Element block) {
        Option o = new Option();
        List<String> values = new ArrayList<String>();
        if (s == Setting.SIZE) {
            for (Element e : Xml.children(block)) {
                if (Xml.name(e).equals("Resolution")) {
                    String size = Xml.text(e, "Width") + "x" + Xml.text(e, "Height");
                    values.add(size);
                    ratios.put(size, Xml.text(e, "Ratio"));
                }
            }
        } else {
            for (Element e : Xml.children(block)) {
                String n = Xml.name(e);
                if (n.equals("Supports") || n.equals("Quality")) {
                    for (Element v : Xml.children(e)) {
                        String t = Xml.name(v);
                        if (t.equals("S") || t.equals("Support") || t.equals("Option")) {
                            values.add(Xml.text(v));
                        }
                    }
                }
            }
        }
        o.values = Collections.unmodifiableList(values);
        for (Element e : Xml.children(block)) {
            // "Default", but also "Defaultflash"
            if (Xml.name(e).toUpperCase(Locale.ENGLISH).startsWith("DEFAULT")) {
                o.current = Xml.text(e);
            }
        }
        Element d = Xml.child(block, "Disable");
        if (d != null) {
            o.disabled = new HashMap<String, List<String>>();
            for (Element e : Xml.children(d)) {
                List<String> l = o.disabled.get(Xml.name(e));
                if (l == null) {
                    l = new ArrayList<String>();
                    o.disabled.put(Xml.name(e), l);
                }
                l.add(Xml.text(e));
            }
        }
        return o;
    }

    private static Element first(Element e, String name) {
        List<Element> all = Xml.all(e, name);
        return all.isEmpty() ? null : all.get(0);
    }

    synchronized void set(Setting s, String value) {
        boolean other = s == Setting.MODE && !value.equals(options.get(s).current);
        options.get(s).current = value;
        if (other) {
            otherMode();
        }
    }

    /** One value of an answer or of an event. False when nothing is known about it. */
    synchronized boolean put(String name, String value) {
        if (value.length() == 0 || value.equals("NULL")) {
            return true;
        }
        for (Setting s : Setting.values()) {
            if (name.equals(s.variable) || name.equals(s.block) && s != Setting.SIZE) {
                set(s, value);
                if (chosen(s)) {
                    doubtful.clear();
                }
                return true;
            }
        }
        if (name.equals("RVF_APERTURE_LIST")) {
            // it depends on the zoom of the lens
            options.get(Setting.APERTURE).values = Arrays.asList(value.split("\\s*,\\s*"));
            return true;
        }
        if (name.equals("RVF_SHUTTER_SPEED_LIST")) {
            // the fastest ones are not there with a flash
            options.get(Setting.SHUTTER).values = Arrays.asList(value.split("\\s*,\\s*"));
            return true;
        }
        if (name.equals("AVAILSHOTS") || name.equals("RVF_REMAIN_SHOT_COUNT_VALUE")) {
            shots = number(value, shots);
        } else if (name.equals("RemainRecTime") || name.equals("RVF_REMAIN_REC_TIME_VALUE")) {
            movieSeconds = number(value, movieSeconds);
        } else if (name.equals("RVF_FOCUS_STATUS")) {
            manualFocus = value.equals("1");
        } else if (name.equals("RVF_FLASH_STROBE_STATUS")) {
            boolean off = value.equalsIgnoreCase("DETACHED");
            flashShown = off == flashOff ? flashShown : ""; // of the time before
            flashOff = off;
        } else if (name.equals("CurrentFlashDisplay")) {
            flashShown = value;
        } else if (name.equals("RVF_ROTATION_STATUS")) {
            turn(value);
        } else if (name.equals("CURRENTZOOM") || name.equals("RVF_CURRENT_ZOOM_VALUE")) {
            zoom = number(value, zoom);
        } else {
            return false;
        }
        return true;
    }

    /** A number at the start of the session. The recent models only announce a letter, later. */
    private void turn(String value, String model) {
        int n = number(value, -1);
        if (n < 0) {
            turn(value);
        } else if (model.startsWith("WB850")) {
            rotation = n == 1 ? 'R' : n == 2 ? 'U' : n == 3 ? 'L' : 'D';
        } else if (!version.startsWith("CSC")) {
            rotation = n == 2 ? 'L' : n == 3 ? 'U' : n == 4 ? 'R' : 'D';
        }
    }

    private void turn(String value) {
        if (value.length() > 0 && "DULR".indexOf(value.charAt(value.length() - 1)) >= 0) {
            rotation = value.charAt(value.length() - 1);
        }
    }

    private static int number(String s, int otherwise) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return otherwise;
        }
    }
}
