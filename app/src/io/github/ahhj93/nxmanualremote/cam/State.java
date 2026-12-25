package io.github.ahhj93.nxmanualremote.cam;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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

    private String highUrl = "";
    private String lowUrl = "";
    private int shots = -1;
    private int movieSeconds = -1;
    private char rotation = 'D';
    private boolean manualFocus;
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
        return options.get(s).current;
    }

    /** Whether the camera offers a choice now. */
    public synchronized boolean available(Setting s) {
        Option o = options.get(s);
        if (o.values.size() < 2) {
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
        // the lists of the speeds and the apertures are also sent when the camera chooses them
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
    synchronized void read(Element answer) {
        Element info = Xml.name(answer).equals("GETINFORMATIONRESULT") ? answer : first(answer, "GETINFORMATIONRESULT");
        Element urls = first(answer, "StreamUrl");
        if (urls != null) {
            String high = Xml.text(urls, "QualityHighUrl");
            highUrl = high.length() > 0 ? high : Xml.text(urls);
            lowUrl = Xml.text(urls, "QualityLowUrl");
        }
        if (info == null) {
            return;
        }
        for (Setting s : Setting.values()) {
            Element block = Xml.child(info, s.block);
            if (block != null) {
                options.put(s, option(s, block));
            }
        }
        version = Xml.text(info, "Version");
        shots = number(Xml.text(info, "AVAILSHOTS"), shots);
        movieSeconds = number(Xml.text(info, "RemainRecTime"), movieSeconds);
        String focus = Xml.text(info, "DefaultFocusState");
        if (focus.length() > 0) {
            manualFocus = focus.equalsIgnoreCase("mf");
        }
        turn(Xml.text(info, "ROTATION"));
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
        o.current = Xml.text(block, "Default");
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
        options.get(s).current = value;
    }

    /** One value of an answer or of an event. False when nothing is known about it. */
    synchronized boolean put(String name, String value) {
        if (value.length() == 0 || value.equals("NULL")) {
            return true;
        }
        for (Setting s : Setting.values()) {
            if (name.equals(s.variable) || name.equals(s.block) && s != Setting.SIZE) {
                options.get(s).current = value;
                return true;
            }
        }
        if (name.equals("AVAILSHOTS") || name.equals("RVF_REMAIN_SHOT_COUNT_VALUE")) {
            shots = number(value, shots);
        } else if (name.equals("RemainRecTime") || name.equals("RVF_REMAIN_REC_TIME_VALUE")) {
            movieSeconds = number(value, movieSeconds);
        } else if (name.equals("RVF_ROTATION_STATUS")) {
            turn(value);
        } else if (name.equals("CURRENTZOOM") || name.equals("RVF_CURRENT_ZOOM_VALUE")) {
            zoom = number(value, zoom);
        } else {
            return false;
        }
        return true;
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
