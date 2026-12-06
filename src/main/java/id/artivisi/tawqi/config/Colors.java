package id.artivisi.tawqi.config;

import java.util.Locale;

/**
 * sRGB colour arithmetic for the branding checks. Mixes match CSS
 * {@code color-mix(in srgb, ...)} in tawqi.css, so a colour checked here is the colour shown.
 */
public final class Colors {

    /** tawqi.css: --ink-900, the header band. */
    static final double HEADER_BAND_PRIMARY_SHARE = 0.55;
    /** tawqi.css: --brass-light, accent text and lines on the header band. */
    static final double HEADER_ACCENT_SHARE = 0.65;

    private Colors() {
    }

    public static boolean isHex(String color) {
        return color != null && color.matches("#[0-9a-fA-F]{6}");
    }

    /** {@code share} of {@code a}, the rest {@code b}. */
    public static String mix(String a, String b, double share) {
        int[] x = rgb(a);
        int[] y = rgb(b);
        int[] out = new int[3];
        for (int i = 0; i < 3; i++) {
            out[i] = (int) Math.round(x[i] * share + y[i] * (1 - share));
        }
        return String.format(Locale.ROOT, "#%02x%02x%02x", out[0], out[1], out[2]);
    }

    public static String headerBand(String primary) {
        return mix(primary, "#000000", HEADER_BAND_PRIMARY_SHARE);
    }

    public static String headerAccent(String accent) {
        return mix(accent, "#ffffff", HEADER_ACCENT_SHARE);
    }

    /** WCAG 2 contrast ratio, 1 to 21. */
    public static double contrast(String a, String b) {
        double la = luminance(a);
        double lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static double luminance(String color) {
        int[] c = rgb(color);
        double[] l = new double[3];
        for (int i = 0; i < 3; i++) {
            double v = c[i] / 255.0;
            l[i] = v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * l[0] + 0.7152 * l[1] + 0.0722 * l[2];
    }

    private static int[] rgb(String color) {
        if (!isHex(color)) {
            throw new IllegalArgumentException("Not a #rrggbb colour: " + color);
        }
        return new int[] {
                Integer.parseInt(color.substring(1, 3), 16),
                Integer.parseInt(color.substring(3, 5), 16),
                Integer.parseInt(color.substring(5, 7), 16)};
    }
}
