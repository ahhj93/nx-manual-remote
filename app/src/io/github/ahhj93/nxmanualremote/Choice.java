package io.github.ahhj93.nxmanualremote;

import io.github.ahhj93.nxmanualremote.cam.Peaks;
import io.github.ahhj93.nxmanualremote.cam.Setting;
import java.util.Locale;

/**
 * How a value sent by the camera is shown: a drawing or a short text in its tile, and
 * its name. A value that is not known here keeps the words of the camera.
 */
final class Choice {
    /** One of Glyph, or NONE when text is shown instead. */
    final int icon;
    /** Beside the drawing, may be empty. */
    final String tag;
    /** One or two lines. */
    final String text;
    final String name;

    private Choice(int icon, String tag, String text, String name) {
        this.icon = icon;
        this.tag = tag;
        this.text = text;
        this.name = name;
    }

    static Choice icon(int icon, String name) {
        return new Choice(icon, "", "", name);
    }

    private static Choice icon(int icon, String tag, String name) {
        return new Choice(icon, tag, "", name);
    }

    private static Choice text(String text, String name) {
        return new Choice(Glyph.NONE, "", text, name);
    }

    /** How much the focus peaking shows: 0 is off. */
    static Choice peaking(int level) {
        boolean fr = Ui.french();
        switch (level) {
            case 0: return icon(Glyph.PEAKING_OFF, fr ? "Désactivé" : "Off");
            case Peaks.LOW: return text(fr ? "Faible" : "Low", fr ? "Seulement le plus net" : "Only the sharpest");
            case Peaks.NORMAL: return text("Normal", "Normal");
            default: return text(fr ? "Fort" : "High", fr ? "Aussi ce qui l'est un peu moins" : "Also a little less sharp");
        }
    }

    /** By how much the live view is enlarged: 1 is not at all. */
    static Choice magnifier(float zoom) {
        String name = Ui.tr("Loupe", "Magnify");
        return zoom == 1 ? icon(Glyph.MAGNIFIER, name) : text(times(zoom), name);
    }

    static String times(float zoom) {
        int tenths = Math.round(zoom * 10);
        return "×" + tenths / 10 + (tenths % 10 == 0 ? "" : (Ui.french() ? "," : ".") + tenths % 10);
    }

    static Choice of(Setting setting, String raw) {
        boolean fr = Ui.french();
        String v = raw == null ? "" : raw.trim();
        // "Center-Weighted", "CENTERWEIGHTED" and "Fluorescent_NW" are written in several ways
        String k = v.toUpperCase(Locale.ENGLISH).replaceAll("[^A-Z0-9]", "");
        Choice c = null;
        switch (setting) {
            case WB: c = white(k, fr); break;
            case METERING: c = metering(k, fr); break;
            case DRIVE: c = drive(k, fr); break;
            case FLASH: c = flash(k, fr); break;
            case AREA: c = area(k, fr); break;
            case TOUCH: c = touch(k, fr); break;
            case QUALITY: c = quality(k, fr); break;
            case SIZE: c = size(v); break;
            case MOVIE: c = movie(v, k, fr); break;
            case STREAM: c = stream(k); break;
            case STORAGE: c = storage(k, fr); break;
            default: break;
        }
        if (c != null) {
            return c;
        }
        String words = v.replace('_', ' ');
        return text(words.length() == 0 ? "–" : words.replaceFirst(" ", "\n"), words);
    }

    private static Choice white(String k, boolean fr) {
        if (k.equals("AUTO") || k.equals("AWB")) {
            return text("AWB", fr ? "Automatique" : "Auto");
        } else if (k.equals("DAYLIGHT")) {
            return icon(Glyph.SUN, fr ? "Lumière du jour" : "Daylight");
        } else if (k.equals("CLOUDY")) {
            return icon(Glyph.CLOUD, fr ? "Nuageux" : "Cloudy");
        } else if (k.equals("FLUORESCENTW")) {
            return icon(Glyph.TUBE, "W", fr ? "Fluorescent blanc" : "Fluorescent white");
        } else if (k.equals("FLUORESCENTN") || k.equals("FLUORESCENTNW")) {
            return icon(Glyph.TUBE, "N", fr ? "Fluorescent neutre" : "Fluorescent neutral");
        } else if (k.equals("FLUORESCENTD")) {
            return icon(Glyph.TUBE, "D", fr ? "Fluorescent jour" : "Fluorescent daylight");
        } else if (k.equals("TUNGSTEN")) {
            return icon(Glyph.BULB, fr ? "Tungstène" : "Tungsten");
        } else if (k.equals("FLASHWB")) {
            return icon(Glyph.FLASH, "Flash");
        } else if (k.equals("CUSTOM")) {
            return text(fr ? "PERSO" : "CUSTOM", fr ? "Personnalisée" : "Custom");
        } else if (k.equals("COLORTEMP") || k.equals("K")) {
            return text("K", fr ? "Température de couleur" : "Colour temperature");
        }
        return null;
    }

    private static Choice metering(String k, boolean fr) {
        if (k.equals("MULTI")) {
            return icon(Glyph.METER_MULTI, fr ? "Multizone" : "Multi");
        } else if (k.equals("CENTERWEIGHTED")) {
            return icon(Glyph.METER_CENTER, fr ? "Centrale pondérée" : "Center-weighted");
        } else if (k.equals("SPOT")) {
            return icon(Glyph.METER_SPOT, "Spot");
        }
        return null;
    }

    private static Choice drive(String k, boolean fr) {
        if (k.equals("SINGLE")) {
            return icon(Glyph.SINGLE, fr ? "Vue par vue" : "Single");
        } else if (k.equals("CONTINUOUS")) {
            return icon(Glyph.BURST, fr ? "Rafale" : "Continuous");
        } else if (k.equals("TIMERDOUBLE")) {
            return icon(Glyph.TIMER, "x2", fr ? "Retardateur double" : "Double timer");
        } else if (k.startsWith("TIMER") && k.endsWith("SEC") && k.length() > 8) {
            String s = k.substring(5, k.length() - 3);
            return icon(Glyph.TIMER, s, (fr ? "Retardateur " : "Timer ") + s + " s");
        }
        return null;
    }

    private static Choice flash(String k, boolean fr) {
        if (k.equals("OFF") || k.length() == 0) {
            return icon(Glyph.FLASH_OFF, fr ? "Désactivé" : "Off");
        } else if (k.equals("AUTO")) {
            return icon(Glyph.FLASH, "A", fr ? "Automatique" : "Auto");
        } else if (k.equals("FILLIN")) {
            return icon(Glyph.FLASH, fr ? "Forcé" : "Fill-in");
        } else if (k.equals("FILLINRED") || k.equals("FILLINREDEYE")) {
            return icon(Glyph.FLASH, "R", fr ? "Forcé, anti yeux rouges" : "Fill-in, red-eye reduction");
        } else if (k.equals("1STCURTAIN")) {
            return icon(Glyph.FLASH, "1", fr ? "Premier rideau" : "1st curtain");
        } else if (k.equals("2NDCURTAIN")) {
            return icon(Glyph.FLASH, "2", fr ? "Second rideau" : "2nd curtain");
        }
        return null;
    }

    private static Choice area(String k, boolean fr) {
        if (k.equals("SELECTIONAF")) {
            return icon(Glyph.AF_POINT, fr ? "Un collimateur" : "Selection AF");
        } else if (k.equals("MULTIAF")) {
            return icon(Glyph.AF_WHOLE, fr ? "Toute l'image" : "Multi AF");
        } else if (k.startsWith("FACE")) {
            return icon(Glyph.AF_FACE, fr ? "Visages" : "Face detection AF");
        }
        return null;
    }

    private static Choice touch(String k, boolean fr) {
        if (k.equals("OFF")) {
            return icon(Glyph.TOUCH_OFF, fr ? "Désactivé" : "Off");
        } else if (k.equals("TOUCHAF")) {
            return icon(Glyph.TOUCH, fr ? "Mise au point au doigt" : "Touch AF");
        } else if (k.equals("AFPOINT")) {
            return icon(Glyph.TOUCH_POINT, fr ? "Placer le collimateur" : "AF point");
        } else if (k.equals("ONETOUCHSHOT")) {
            return icon(Glyph.TOUCH_SHOT, fr ? "Photo au doigt" : "One touch shot");
        }
        return null;
    }

    private static Choice quality(String k, boolean fr) {
        if (k.equals("SUPERFINE")) {
            return text("JPG\nSF", fr ? "JPEG super fine" : "JPEG super fine");
        } else if (k.equals("FINE")) {
            return text("JPG\nF", "JPEG fine");
        } else if (k.equals("NORMAL")) {
            return text("JPG\nN", fr ? "JPEG normale" : "JPEG normal");
        } else if (k.equals("RAW")) {
            return text("RAW", "RAW");
        } else if (k.startsWith("RAW")) {
            return text("RAW\n+J", "RAW + JPEG");
        }
        return null;
    }

    /** "5472x3648" */
    private static Choice size(String v) {
        int[] s = numbers(v);
        if (s == null) {
            return null;
        }
        float m = Math.round(s[0] / 1000f * s[1] / 100f) / 10f;
        String mp = (m == Math.round(m) ? String.valueOf(Math.round(m)) : String.format(Locale.ENGLISH, "%.1f", m)) + "M";
        String ratio = ratio(s[0] / (float) s[1]);
        return text(ratio.length() == 0 ? mp : mp + "\n" + ratio,
                mp + (ratio.length() == 0 ? "" : "  " + ratio) + "  " + s[0] + "×" + s[1]);
    }

    private static String ratio(float r) {
        String[] names = {"3:2", "16:9", "1:1", "4:3"};
        float[] values = {1.5f, 16f / 9f, 1f, 4f / 3f};
        for (int i = 0; i < names.length; i++) {
            if (Math.abs(r - values[i]) < 0.03f) {
                return names[i];
            }
        }
        return "";
    }

    /** "1920x1080 (25p)" */
    private static Choice movie(String v, String k, boolean fr) {
        if (k.equals("FORSHARING")) {
            return text("WEB", fr ? "Pour le partage" : "For sharing");
        }
        int[] s = numbers(v);
        if (s == null) {
            return null;
        }
        int open = v.indexOf('(');
        int close = v.indexOf(')');
        String rate = open >= 0 && close > open ? v.substring(open + 1, close) : "";
        return text(s[1] + (rate.length() == 0 ? "" : "\n" + rate), s[0] + "×" + s[1] + (rate.length() == 0 ? "" : "  " + rate));
    }

    private static Choice stream(String k) {
        if (k.equals("HIGH") || k.equals("VGA")) {
            return text("LV\n640", "640×480");
        } else if (k.equals("LOW") || k.equals("QVGA")) {
            return text("LV\n320", "320×240");
        }
        return null;
    }

    private static Choice storage(String k, boolean fr) {
        if (k.equals("CAMERA")) {
            return icon(Glyph.CARD, fr ? "Appareil photo" : "Camera");
        } else if (k.equals("SMARTPHONECAMERA")) {
            return icon(Glyph.PHONE_CARD, fr ? "Téléphone et appareil photo" : "Phone and camera");
        }
        return null;
    }

    private static int[] numbers(String v) {
        int x = v.indexOf('x');
        int end = v.indexOf(' ');
        try {
            int w = Integer.parseInt(v.substring(0, Math.max(0, x)));
            int h = Integer.parseInt(v.substring(x + 1, end < 0 ? v.length() : end));
            return w > 0 && h > 0 ? new int[] {w, h} : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
