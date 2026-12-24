package it.paladia.minerva.ui;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.util.TypedValue;

import it.paladia.minerva.core.Colors;

/** Type, shape and spacing tokens, and the small factories that draw every widget (no AndroidX, no Material library). */
public final class Ui {
    /** M3 type scale: size and line height in sp, weight 100-900. */
    public enum Type {
        HERO(32, 40, 500), SCREEN(24, 32, 400), CARD_TITLE(22, 28, 500), ROW_TITLE(16, 24, 700), BODY(16, 24, 400),
        DETAIL(14, 20, 400), LABEL(14, 20, 500), NAV(12, 16, 500), GRADE(28, 36, 500);

        final int size, line, weight;

        Type(int size, int line, int weight) {
            this.size = size;
            this.line = line;
            this.weight = weight;
        }
    }

    // spacing, dp (4 dp grid)
    public static final int S1 = 4, S2 = 8, S3 = 12, S4 = 16, S5 = 20, S6 = 24, S8 = 32;
    // shape, dp
    public static final int R_CARD = 28, R_GROUP_OUTER = 20, R_GROUP_INNER = 4, R_TILE = 16;
    public static final int TARGET = 48;

    private final Context context;
    public final Theme theme;

    public Ui(Context context) {
        this.context = context;
        this.theme = Theme.of(context);
    }

    public int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, context.getResources().getDisplayMetrics());
    }

    public TextView text(String s, Type type, int color) {
        TextView t = new TextView(context);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, type.size);
        t.setLineHeight((int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, type.line, context.getResources().getDisplayMetrics()));
        t.setTypeface(Typeface.create(Typeface.DEFAULT, type.weight, false));
        return t;
    }

    public GradientDrawable rounded(int color, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    /** A card: tone on the window, no shadow. */
    public LinearLayout card() {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(rounded(theme.palette.container, R_CARD));
        box.setPadding(dp(S5), dp(S5), dp(S5), dp(S4));
        box.setElevation(0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(S3 / 2f), 0, dp(S3 / 2f));
        box.setLayoutParams(lp);
        return box;
    }

    // --- buttons: TextView, so no all caps and no default minimum size -----------------------------------------------

    /** Main action in the child's colour. */
    public TextView filled(String label, Colors.Accent a, int heightDp, View.OnClickListener click) {
        return button(label, a.accent, a.onAccent, heightDp, click);
    }

    /** Secondary action in the child's soft colour. */
    public TextView tonal(String label, Colors.Accent a, View.OnClickListener click) {
        return button(label, a.container, a.onContainer, TARGET, click);
    }

    /** Quiet action: the child's colour on the background. */
    public TextView quiet(String label, Colors.Accent a, View.OnClickListener click) {
        return button(label, 0, a.accent, TARGET, click);
    }

    /** A choice among a few (child, tab, filter): filled in the child's colour when selected, the text colour otherwise. */
    public TextView pill(String label, boolean selected, Colors.Accent a, int idleText, View.OnClickListener click) {
        TextView t = button(label, selected ? a.accent : 0, selected ? a.onAccent : idleText, TARGET, click);
        t.setSelected(selected);
        return t;
    }

    /** Undo or cancel something already done. */
    public TextView danger(String label, View.OnClickListener click) {
        return button(label, theme.palette.errorContainer, theme.palette.onErrorContainer, TARGET, click);
    }

    private TextView button(String label, int fill, int textColor, int heightDp, View.OnClickListener click) {
        TextView b = text(label, Type.LABEL, textColor);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(heightDp));
        b.setMinWidth(dp(TARGET));
        b.setPadding(dp(S5), dp(S2), dp(S5), dp(S2));
        b.setBackground(touchable(fill, 100));
        b.setClickable(true);
        b.setFocusable(true);
        b.setOnClickListener(click);
        b.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Button.class.getName());
            }
        });
        return b;
    }

    /** Round icon button of 48 dp with a spoken name. */
    public ImageView iconButton(String drawable, String description, View.OnClickListener click) {
        ImageView v = new ImageView(context);
        // by name: the app is built without an R class
        v.setImageResource(context.getResources().getIdentifier(drawable, "drawable", context.getPackageName()));
        v.setImageTintList(ColorStateList.valueOf(theme.palette.onSurface));
        v.setPadding(dp(S3), dp(S3), dp(S3), dp(S3));
        v.setBackground(touchable(0, 100));
        v.setClickable(true);
        v.setFocusable(true);
        v.setContentDescription(description);
        v.setOnClickListener(click);
        return v;
    }

    /** Fill, a ripple in the text colour and a 3 dp ring when focused (keyboard, switch access). */
    private StateListDrawable touchable(int fill, float radiusDp) {
        StateListDrawable states = new StateListDrawable();
        GradientDrawable ring = rounded(0, radiusDp);
        ring.setStroke(dp(3), theme.palette.onSurface);
        states.addState(new int[]{android.R.attr.state_focused}, new LayerDrawable(new android.graphics.drawable.Drawable[]{ripple(fill, radiusDp), ring}));
        states.addState(new int[0], ripple(fill, radiusDp));
        return states;
    }

    /** A shape that shows a ripple when pressed (a row that can be tapped). */
    public RippleDrawable pressable(GradientDrawable shape) {
        int pressed = (theme.palette.onSurface & 0x00FFFFFF) | 0x1A000000;
        return new RippleDrawable(ColorStateList.valueOf(pressed), shape, shape);
    }

    public RippleDrawable ripple(int fill, float radiusDp) {
        int pressed = (theme.palette.onSurface & 0x00FFFFFF) | 0x1A000000;
        return new RippleDrawable(ColorStateList.valueOf(pressed), fill == 0 ? null : rounded(fill, radiusDp), rounded(0xFFFFFFFF, radiusDp));
    }

    // --- window ------------------------------------------------------------------------------------------------------

    /** Pads a screen by the status bar, the navigation bar, the cutout and the keyboard (edge to edge on Android 15+). */
    public static void padBySystemBars(View root) {
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            v.setPadding(i.left, i.top, i.right, i.bottom);
            return WindowInsets.CONSUMED;
        });
    }

    /** Edge to edge with a coloured top band and bottom bar: the band takes the status bar height, the bar the navigation bar. */
    public static void padBySystemBars(View root, View top, View bottom) {
        int topL = top.getPaddingLeft(), topT = top.getPaddingTop(), topR = top.getPaddingRight(), topB = top.getPaddingBottom();
        int botL = bottom.getPaddingLeft(), botT = bottom.getPaddingTop(), botR = bottom.getPaddingRight(), botB = bottom.getPaddingBottom();
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            top.setPadding(topL + i.left, topT + i.top, topR + i.right, topB);
            bottom.setPadding(botL + i.left, botT, botR + i.right, botB + i.bottom);
            return WindowInsets.CONSUMED;
        });
    }

    /** Dark icons on a light screen, light icons on a dark one. Call after setContentView. */
    public void systemBarIcons(Activity a) {
        WindowInsetsController c = a.getWindow().getInsetsController();
        if (c == null) return;
        int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        c.setSystemBarsAppearance(theme.dark ? 0 : light, light);
    }
}
