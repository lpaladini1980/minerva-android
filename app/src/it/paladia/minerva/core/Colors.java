package it.paladia.minerva.core;

/**
 * Colour tokens that do not need Android: the fixed palette (used on a plain wallpaper or when the two wallpaper
 * colours are too alike), the contrast ratio and the check that two accents can tell the children apart.
 * Values are ARGB ints. The UI (ui/Theme) resolves the same roles from the wallpaper when it can.
 */
public final class Colors {
    private static final float MIN_HUE_GAP = 40f;
    private static final float MIN_SATURATION = 0.15f;

    private Colors() {
    }

    /** Neutral roles of one theme. */
    public static final class Palette {
        public final int surface, container, containerHigh, onSurface, onSurfaceVariant, outlineVariant;
        public final int errorContainer, onErrorContainer;

        public Palette(int surface, int container, int containerHigh, int onSurface, int onSurfaceVariant,
                       int outlineVariant, int errorContainer, int onErrorContainer) {
            this.surface = surface;
            this.container = container;
            this.containerHigh = containerHigh;
            this.onSurface = onSurface;
            this.onSurfaceVariant = onSurfaceVariant;
            this.outlineVariant = outlineVariant;
            this.errorContainer = errorContainer;
            this.onErrorContainer = onErrorContainer;
        }
    }

    /** The colours of one child. */
    public static final class Accent {
        public final int accent, onAccent, container, onContainer;

        public Accent(int accent, int onAccent, int container, int onContainer) {
            this.accent = accent;
            this.onAccent = onAccent;
            this.container = container;
            this.onContainer = onContainer;
        }
    }

    public static Palette fixedPalette(boolean dark) {
        return dark
                ? new Palette(0xFF101413, 0xFF1C2120, 0xFF262B2A, 0xFFE0E3E2, 0xFFBEC9C6, 0xFF3F4947, 0xFF8C1D18, 0xFFF9DEDC)
                : new Palette(0xFFF1F4F3, 0xFFFBFDFC, 0xFFE8EEEC, 0xFF191C1C, 0xFF3F4947, 0xFFBEC9C6, 0xFFF9DEDC, 0xFF410E0B);
    }

    /** Teal, orange, violet, blue: the first two are the children's colours since 0.1. */
    public static Accent fixedAccent(int child, boolean dark) {
        switch (Math.floorMod(child, 4)) {
            case 0:
                return dark ? new Accent(0xFF82D5C8, 0xFF003731, 0xFF005048, 0xFF9EF2E4)
                        : new Accent(0xFF006A60, 0xFFFFFFFF, 0xFF9EF2E4, 0xFF00201C);
            case 1:
                return dark ? new Accent(0xFFFFB870, 0xFF4A2800, 0xFF693C00, 0xFFFFDCBE)
                        : new Accent(0xFF8B5000, 0xFFFFFFFF, 0xFFFFDCBE, 0xFF2C1600);
            case 2:
                return dark ? new Accent(0xFFD0BCFF, 0xFF381E72, 0xFF4F378B, 0xFFEADDFF)
                        : new Accent(0xFF6750A4, 0xFFFFFFFF, 0xFFEADDFF, 0xFF21005D);
            default:
                return dark ? new Accent(0xFF9ECAFF, 0xFF003258, 0xFF00497D, 0xFFD1E4FF)
                        : new Accent(0xFF0061A4, 0xFFFFFFFF, 0xFFD1E4FF, 0xFF001D36);
        }
    }

    /** WCAG contrast ratio between two opaque colours, 1 to 21. */
    public static double contrast(int a, int b) {
        double la = luminance(a), lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static double luminance(int c) {
        return 0.2126 * linear((c >> 16) & 0xFF) + 0.7152 * linear((c >> 8) & 0xFF) + 0.0722 * linear(c & 0xFF);
    }

    private static double linear(int channel) {
        double v = channel / 255.0;
        return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }

    /** Hue in degrees, 0 to 360. */
    static float hue(int c) {
        float r = ((c >> 16) & 0xFF) / 255f, g = ((c >> 8) & 0xFF) / 255f, b = (c & 0xFF) / 255f;
        float max = Math.max(r, Math.max(g, b)), d = max - Math.min(r, Math.min(g, b));
        if (d == 0) return 0;
        float h = max == r ? ((g - b) / d) % 6 : max == g ? (b - r) / d + 2 : (r - g) / d + 4;
        return (h * 60 + 360) % 360;
    }

    static float saturation(int c) {
        float r = ((c >> 16) & 0xFF) / 255f, g = ((c >> 8) & 0xFF) / 255f, b = (c & 0xFF) / 255f;
        float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        return max == 0 ? 0 : (max - min) / max;
    }

    /** True when two wallpaper colours are colourful enough and far enough apart (hue gap of 40 degrees or more). */
    public static boolean tellApart(int first, int second) {
        if (saturation(first) < MIN_SATURATION || saturation(second) < MIN_SATURATION) return false;
        float gap = Math.abs(hue(first) - hue(second));
        return Math.min(gap, 360 - gap) >= MIN_HUE_GAP;
    }
}
