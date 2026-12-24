package it.paladia.minerva.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.method.LinkMovementMethod;
import android.text.style.URLSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

import it.paladia.minerva.core.Cards;
import it.paladia.minerva.core.Colors;
import it.paladia.minerva.core.Links;
import it.paladia.minerva.ui.Ui.Type;

/** The composed pieces of the screens: cards, grouped rows, grade rows, the choice between a few options, the bottom bar. */
public final class Parts {
    private static final int GAP = 2, TILE = 56;

    private final Context context;
    private final Ui ui;

    public Parts(Context context, Ui ui) {
        this.context = context;
        this.ui = ui;
    }

    public LinearLayout.LayoutParams wide(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = ui.dp(topDp);
        return lp;
    }

    /** A title of a screen or a day: read out as a heading. */
    public TextView heading(String s, Type type, int color) {
        TextView t = ui.text(s, type, color);
        t.setAccessibilityHeading(true);
        t.setPadding(ui.dp(Ui.S1), ui.dp(Ui.S3), 0, ui.dp(Ui.S1));
        return t;
    }

    public TextView muted(String s) {
        TextView t = ui.text(s, Type.BODY, ui.theme.palette.onSurfaceVariant);
        t.setPadding(ui.dp(Ui.S1), ui.dp(Ui.S2), ui.dp(Ui.S1), ui.dp(Ui.S2));
        return t;
    }

    /** A card with a title in the child's colour, or tight and without a title when it only holds rows. */
    public LinearLayout card(String title, Colors.Accent a) {
        LinearLayout box = ui.card();
        if (title == null) {
            box.setPadding(ui.dp(Ui.S2), ui.dp(Ui.S2), ui.dp(Ui.S2), ui.dp(Ui.S2));
            return box;
        }
        box.addView(heading(title, Type.CARD_TITLE, a.accent));
        return box;
    }

    // --- rows -------------------------------------------------------------------------------------------------------

    /** Makes the web links of a row tappable (#598); they open in the browser. Argo's own links stay plain (Links). */
    private TextView linked(TextView t, String s, int linkColor) {
        List<Links.Link> links = Links.find(s);
        if (links.isEmpty()) return t;  // only rows with a link take the touches: swipes keep working elsewhere
        SpannableString span = new SpannableString(s);
        for (Links.Link l : links) span.setSpan(new URLSpan(l.url), l.start, l.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        t.setText(span);
        t.setLinkTextColor(linkColor);
        t.setMovementMethod(LinkMovementMethod.getInstance());
        return t;
    }

    private LinearLayout column() {
        LinearLayout c = new LinearLayout(context);
        c.setOrientation(LinearLayout.VERTICAL);
        return c;
    }

    private TextView chip(String s, Colors.Accent a) {
        TextView t = ui.text(s, Type.LABEL, a.onContainer);
        t.setBackground(ui.rounded(a.container, 100));
        t.setPadding(ui.dp(Ui.S3), ui.dp(Ui.S1), ui.dp(Ui.S3), ui.dp(Ui.S1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = ui.dp(Ui.S1);
        t.setLayoutParams(lp);
        return t;
    }

    /** The first line of a row: the subject or teacher, and the day at the end. */
    private View head(String label, String day, int titleColor, int dayColor) {
        LinearLayout line = new LinearLayout(context);
        line.setGravity(Gravity.CENTER_VERTICAL);
        if (!label.isEmpty()) line.addView(ui.text(label, Type.ROW_TITLE, titleColor), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (!day.isEmpty()) {
            TextView d = ui.text(day, label.isEmpty() ? Type.ROW_TITLE : Type.DETAIL, label.isEmpty() ? titleColor : dayColor);
            line.addView(d, new LinearLayout.LayoutParams(label.isEmpty() ? 0 : ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, label.isEmpty() ? 1 : 0));
        }
        return line;
    }

    /** The content of one row; notes are red, everything else follows the child's colour. */
    private View rowContent(Cards.Row r, Colors.Accent a, boolean note) {
        Colors.Palette p = ui.theme.palette;
        int main = note ? p.onErrorContainer : p.onSurface;
        int quiet = note ? p.onErrorContainer : p.onSurfaceVariant;
        LinearLayout row = column();
        if (!r.chip.isEmpty()) row.addView(chip(r.chip, a));
        if (!r.label.isEmpty() || !r.day.isEmpty()) row.addView(head(r.label, r.day, main, quiet));
        row.addView(linked(ui.text(r.main, Type.BODY, main), r.main, a.accent));
        if (!r.detail.isEmpty()) row.addView(linked(ui.text(r.detail, Type.DETAIL, quiet), r.detail, a.accent));
        return row;
    }

    /** A grade in a tile, the subject and day beside it, the teacher's comment under (tap to read it all). */
    private View gradeContent(Cards.Row r, Colors.Accent a) {
        Colors.Palette p = ui.theme.palette;
        LinearLayout row = new LinearLayout(context);
        TextView tile = ui.text(r.value, r.value.length() <= 3 ? Type.GRADE : Type.LABEL, a.onContainer);
        tile.setGravity(Gravity.CENTER);
        tile.setFontFeatureSettings("tnum");
        tile.setBackground(ui.rounded(a.container, Ui.R_TILE));
        tile.setContentDescription("Voto " + r.value);
        row.addView(tile, new LinearLayout.LayoutParams(ui.dp(TILE), ui.dp(TILE)));
        LinearLayout text = column();
        text.setPadding(ui.dp(Ui.S3), 0, 0, 0);
        text.addView(head(r.label, r.day, p.onSurface, p.onSurfaceVariant));
        text.addView(ui.text(r.main, Type.BODY, p.onSurface));
        if (!r.detail.isEmpty()) text.addView(ui.text(r.detail, Type.DETAIL, p.onSurfaceVariant));
        if (!r.comment.isEmpty()) text.addView(comment(r.comment));
        row.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return row;
    }

    private View comment(String s) {
        LinearLayout box = column();
        TextView c = ui.text(s, Type.DETAIL, ui.theme.palette.onSurface);
        c.setMaxLines(2);
        c.setEllipsize(TextUtils.TruncateAt.END);
        c.setPadding(0, ui.dp(Ui.S1), 0, 0);
        TextView more = ui.text("Mostra tutto", Type.DETAIL, ui.theme.palette.onSurfaceVariant);
        more.setVisibility(View.GONE);
        box.addView(c);
        box.addView(more);
        c.post(() -> {
            if (c.getLayout() != null && c.getLayout().getEllipsisCount(c.getLineCount() - 1) > 0) more.setVisibility(View.VISIBLE);
        });
        box.setOnClickListener(v -> {
            boolean open = c.getMaxLines() == Integer.MAX_VALUE;
            if (!open && more.getVisibility() != View.VISIBLE) return;  // nothing hidden
            c.setMaxLines(open ? 2 : Integer.MAX_VALUE);
            more.setText(open ? "Mostra tutto" : "Mostra meno");
        });
        return box;
    }

    /** One line per subject: subject and teacher on the left, the mean and the count of grades on the right. */
    public LinearLayout subjectAverages(List<Cards.SubjectAverage> subjects, Colors.Accent a) {
        Colors.Palette p = ui.theme.palette;
        LinearLayout box = column();
        for (Cards.SubjectAverage s : subjects) {
            LinearLayout row = new LinearLayout(context);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(ui.dp(Ui.S3), ui.dp(Ui.S2), ui.dp(Ui.S3), ui.dp(Ui.S2));
            row.setMinimumHeight(ui.dp(48));
            LinearLayout left = column();
            left.addView(ui.text(s.subject, Type.BODY, p.onSurface));
            if (!s.teacher.isEmpty()) left.addView(ui.text(s.teacher, Type.DETAIL, p.onSurfaceVariant));
            row.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            String count = s.count == 1 ? "1 voto" : s.count + " voti";
            LinearLayout right = column();
            right.setGravity(Gravity.END);
            String text = s.average.isEmpty() ? "Solo giudizi" : s.average;
            TextView mean = ui.text(text, s.average.isEmpty() ? Type.DETAIL : Type.LABEL, s.average.isEmpty() ? p.onSurfaceVariant : a.onContainer);
            mean.setFontFeatureSettings("tnum");
            if (!s.average.isEmpty()) {
                mean.setBackground(ui.rounded(a.container, 100));
                mean.setPadding(ui.dp(Ui.S3), ui.dp(Ui.S1), ui.dp(Ui.S3), ui.dp(Ui.S1));
                right.addView(mean);
                right.addView(ui.text(count, Type.DETAIL, p.onSurfaceVariant));
            } else {
                right.addView(mean);
            }
            row.addView(right);
            row.setContentDescription(s.subject + (s.teacher.isEmpty() ? "" : ", " + s.teacher)
                    + (s.average.isEmpty() ? ", solo giudizi" : ", media indicativa " + s.average + ", " + count));
            box.addView(row);
        }
        return box;
    }

    /** Rows of one list: each on its own tone, outer corners round, inner corners nearly square, a thin gap between. */
    public LinearLayout group(List<Cards.Row> rows, Colors.Accent a) {
        List<View> views = new ArrayList<>();
        List<Integer> fills = new ArrayList<>();
        for (Cards.Row r : rows) {
            boolean note = r.alert && Cards.NOTE.equals(r.label);
            views.add(!r.value.isEmpty() ? gradeContent(r, a) : rowContent(r, a, note));
            fills.add(note ? ui.theme.palette.errorContainer : ui.theme.palette.containerHigh);
        }
        return stack(views, fills);
    }

    private LinearLayout stack(List<View> views, List<Integer> fills) {
        LinearLayout box = column();
        float outer = ui.dp(Ui.R_GROUP_OUTER), inner = ui.dp(Ui.R_GROUP_INNER);
        for (int i = 0; i < views.size(); i++) {
            boolean first = i == 0, last = i == views.size() - 1;
            float top = first ? outer : inner, bottom = last ? outer : inner;
            GradientDrawable shape = new GradientDrawable();
            shape.setColor(fills.get(i));
            shape.setCornerRadii(new float[]{top, top, top, top, bottom, bottom, bottom, bottom});
            View v = views.get(i);
            v.setBackground(ui.pressable(shape));
            v.setMinimumHeight(ui.dp(TILE));
            v.setPadding(ui.dp(Ui.S4), ui.dp(Ui.S3), ui.dp(Ui.S4), ui.dp(Ui.S3));
            LinearLayout.LayoutParams lp = wide(first ? 0 : GAP);
            box.addView(v, lp);
        }
        return box;
    }

    /** A block of its own: rounded, on a tone apart from the card, with a gap above it, so it cannot melt into its neighbours. */
    public View tile(View v, int topDp) {
        v.setBackground(ui.pressable(ui.rounded(ui.theme.palette.containerHigh, Ui.R_GROUP_OUTER)));
        v.setMinimumHeight(ui.dp(TILE));
        v.setPadding(ui.dp(Ui.S4), ui.dp(Ui.S3), ui.dp(Ui.S4), ui.dp(Ui.S3));
        v.setLayoutParams(wide(topDp));
        return v;
    }

    /** One teacher: a card with the name on top and one tile per free slot. */
    public LinearLayout teacherCard(String teacher, List<View> slots) {
        LinearLayout box = ui.card();
        box.addView(heading(teacher, Type.ROW_TITLE, ui.theme.palette.onSurface));
        for (View slot : slots) box.addView(tile(slot, Ui.S2));
        return box;
    }

    /** A free slot: day and time on top, place and free seats under, a chevron at the end; tap to book. */
    public View slot(String first, String second, View.OnClickListener click) {
        Colors.Palette p = ui.theme.palette;
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout text = column();
        text.addView(ui.text(first, Type.BODY, p.onSurface));
        if (!second.isEmpty()) text.addView(ui.text(second, Type.DETAIL, p.onSurfaceVariant));
        row.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView chevron = ui.text("›", Type.CARD_TITLE, p.onSurfaceVariant);
        chevron.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(chevron);
        row.setContentDescription(first + (second.isEmpty() ? "" : ", " + second));
        row.setOnClickListener(click);
        row.setClickable(true);
        row.setFocusable(true);
        return row;
    }

    // --- choices ----------------------------------------------------------------------------------------------------

    /** A few options side by side (Voti / Assenze e note, Da firmare / Tutte): the selected one in the child's colour. */
    public LinearLayout choice(String[] labels, int selected, Colors.Accent a, IntConsumer on) {
        LinearLayout track = new LinearLayout(context);
        track.setBackground(ui.rounded(ui.theme.palette.containerHigh, 100));
        track.setPadding(ui.dp(Ui.S1), ui.dp(Ui.S1), ui.dp(Ui.S1), ui.dp(Ui.S1));
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            TextView pill = ui.pill(labels[i], i == selected, a, ui.theme.palette.onSurface, v -> on.accept(index));
            track.addView(pill, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
        return track;
    }

    /** The five destinations: an icon in a pill and a label, all always shown. */
    public void bottomBar(LinearLayout bar, String[] labels, String[] icons, int selected, Colors.Accent a, IntConsumer on) {
        bar.removeAllViews();
        Colors.Palette p = ui.theme.palette;
        for (int i = 0; i < labels.length; i++) {
            final int index = i;
            boolean on1 = i == selected;
            LinearLayout item = column();
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            item.setPadding(0, ui.dp(Ui.S2), 0, ui.dp(Ui.S2));
            FrameLayout indicator = new FrameLayout(context);
            if (on1) indicator.setBackground(ui.rounded(a.container, 100));
            ImageView icon = new ImageView(context);
            icon.setImageResource(context.getResources().getIdentifier(icons[i], "drawable", context.getPackageName()));
            icon.setImageTintList(ColorStateList.valueOf(on1 ? a.onContainer : p.onSurfaceVariant));
            icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            indicator.addView(icon, new FrameLayout.LayoutParams(ui.dp(24), ui.dp(24), Gravity.CENTER));
            LinearLayout.LayoutParams pill = new LinearLayout.LayoutParams(ui.dp(56), ui.dp(32));
            pill.gravity = Gravity.CENTER_HORIZONTAL;
            item.addView(indicator, pill);
            TextView label = ui.text(labels[i], Type.NAV, on1 ? p.onSurface : p.onSurfaceVariant);
            if (on1) label.setTypeface(Typeface.create(Typeface.DEFAULT, 700, false));
            label.setGravity(Gravity.CENTER_HORIZONTAL);
            label.setSingleLine();
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setPadding(ui.dp(Ui.S1), ui.dp(Ui.S1), ui.dp(Ui.S1), 0);
            item.addView(label, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            item.setBackground(ui.ripple(0, 0));
            item.setClickable(true);
            item.setFocusable(true);
            item.setSelected(on1);
            item.setContentDescription(labels[i] + ", scheda " + (i + 1) + " di " + labels.length);
            item.setOnClickListener(v -> on.accept(index));
            item.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override
                public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(host, info);
                    info.setSelected(host.isSelected());
                }
            });
            bar.addView(item, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        }
    }
}
