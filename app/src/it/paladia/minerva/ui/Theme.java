package it.paladia.minerva.ui;

import android.content.Context;
import android.content.res.Configuration;

import it.paladia.minerva.core.Colors;

/**
 * The colours of the screen in the current light or dark mode. Neutral roles and the first children's colours come
 * from the wallpaper (Android 12+ dynamic colour: primary for the first child, tertiary for the second, secondary for
 * the third); a plain wallpaper, or two wallpaper colours too close to tell apart, gives the fixed palette.
 */
public final class Theme {
    public final boolean dark;
    public final Colors.Palette palette;
    private final Colors.Accent[] accents = new Colors.Accent[4];

    private Theme(boolean dark, Colors.Palette palette) {
        this.dark = dark;
        this.palette = palette;
    }

    public static Theme of(Context c) {
        boolean dark = (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        boolean wallpaper = Colors.tellApart(tone(c, 1, 600), tone(c, 3, 600));
        Theme t = new Theme(dark, wallpaper ? wallpaperPalette(c, dark) : Colors.fixedPalette(dark));
        for (int i = 0; i < t.accents.length; i++) t.accents[i] = wallpaper && i < 3 ? wallpaperAccent(c, i, dark) : Colors.fixedAccent(i, dark);
        return t;
    }

    /** The colours of the child at this position in the list (sorted by name). */
    public Colors.Accent accent(int child) {
        return accents[Math.floorMod(child, accents.length)];
    }

    /** Tonal palette colour of the wallpaper: family 1 primary, 2 secondary, 3 tertiary (API 31). */
    private static int tone(Context c, int family, int tone) {
        return c.getColor(c.getResources().getIdentifier("system_accent" + family + "_" + tone, "color", "android"));
    }

    private static int neutral(Context c, int family, int tone) {
        return c.getColor(c.getResources().getIdentifier("system_neutral" + family + "_" + tone, "color", "android"));
    }

    private static Colors.Palette wallpaperPalette(Context c, boolean dark) {
        Colors.Palette fixed = Colors.fixedPalette(dark);
        return dark
                ? new Colors.Palette(neutral(c, 1, 900), neutral(c, 1, 800), neutral(c, 2, 800), neutral(c, 1, 100),
                        neutral(c, 2, 200), neutral(c, 2, 700), fixed.errorContainer, fixed.onErrorContainer)
                : new Colors.Palette(neutral(c, 1, 50), neutral(c, 1, 10), neutral(c, 2, 50), neutral(c, 1, 900),
                        neutral(c, 2, 700), neutral(c, 2, 200), fixed.errorContainer, fixed.onErrorContainer);
    }

    /** Child 0 takes the primary family, 1 the tertiary, 2 the secondary. */
    private static Colors.Accent wallpaperAccent(Context c, int child, boolean dark) {
        int family = child == 0 ? 1 : child == 1 ? 3 : 2;
        return dark
                ? new Colors.Accent(tone(c, family, 200), tone(c, family, 800), tone(c, family, 700), tone(c, family, 100))
                : new Colors.Accent(tone(c, family, 600), tone(c, family, 0), tone(c, family, 100), tone(c, family, 900));
    }
}
