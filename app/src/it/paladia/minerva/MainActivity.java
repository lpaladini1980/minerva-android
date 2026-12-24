package it.paladia.minerva;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.method.LinkMovementMethod;
import android.text.style.URLSpan;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import it.paladia.minerva.core.Argo;
import it.paladia.minerva.core.Cards;
import it.paladia.minerva.core.Http;
import it.paladia.minerva.core.Links;

/**
 * Minerva: one dashboard per child (swipe or tap the name), pull down to refresh. No AI: it
 * shows the register, and books and cancels ricevimenti in two taps plus a confirmation (lpaladini1980/paladia#743).
 * Only known Argo calls (Argo.KNOWN_CALLS). School data lives only in memory, never on disk.
 * UI built in code, no XML layouts, no AndroidX (the app is built without Gradle).
 */
public class MainActivity extends Activity {
    private static final int[] COLORS = {0xFF00897B, 0xFFEF6C00, 0xFF5E35B1, 0xFF1E88E5};
    private static final long STALE_MS = 10 * 60 * 1000;

    /** In-memory data for the whole process: survives the activity being recreated, never written to disk. */
    static final class Data {
        static List<Argo.Profile> profiles = new ArrayList<>();
        static Map<String, Map<String, Object>> dashboards = new HashMap<>();
        static Map<String, Map<String, Object>> ricevimenti = new HashMap<>();
        static long loadedAt;
        static int selected;
    }

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private LinearLayout tabs;
    private LinearLayout content;
    private ScrollView scroll;
    private TextView status;
    private boolean loading;

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private static GradientDrawable rounded(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius);
        return g;
    }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    /** Makes the web links of a row tappable (#598); they open in the browser. Argo's own links stay plain (Links). */
    private TextView linked(TextView t, String s) {
        List<Links.Link> links = Links.find(s);
        if (links.isEmpty()) return t;  // only rows with a link take the touches: swipes keep working elsewhere
        SpannableString span = new SpannableString(s);
        for (Links.Link l : links) span.setSpan(new URLSpan(l.url), l.start, l.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        t.setText(span);
        t.setLinkTextColor(color());
        t.setMovementMethod(LinkMovementMethod.getInstance());
        return t;
    }

    private int color() {
        return COLORS[Math.max(0, Data.selected) % COLORS.length];
    }

    /** Dark clock and icons in the status bar: the app's background is light (Android 15+ draws edge to edge). */
    static void darkStatusIcons(Activity a) {
        WindowInsetsController c = a.getWindow().getInsetsController();
        if (c != null) c.setSystemBarsAppearance(WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFFF2F4F5);
        root.setFitsSystemWindows(true);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(12), dp(10), dp(8), dp(6));
        HorizontalScrollView tabScroll = new HorizontalScrollView(this);
        tabScroll.setHorizontalScrollBarEnabled(false);
        tabs = new LinearLayout(this);
        tabScroll.addView(tabs);
        header.addView(tabScroll, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        Button refresh = new Button(this);
        refresh.setText("↻");
        refresh.setOnClickListener(v -> load(true));
        header.addView(refresh, new LinearLayout.LayoutParams(dp(48), dp(48)));
        Button settings = new Button(this);
        settings.setText("⚙");
        settings.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        header.addView(settings, new LinearLayout.LayoutParams(dp(48), dp(48)));
        root.addView(header);

        status = text("", 13, 0xFF607D8B, false);
        status.setPadding(dp(16), 0, dp(16), dp(4));
        root.addView(status);

        scroll = new ScrollView(this);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(12), dp(4), dp(12), dp(12));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        attachGestures();

        setContentView(root);
        darkStatusIcons(this);  // after setContentView: the insets controller needs the window decor
    }

    @Override
    protected void onResume() {
        super.onResume();
        Settings s = Settings.load(this);
        if (!s.complete()) {
            startActivity(new Intent(this, SettingsActivity.class));
            return;
        }
        render();
        load(System.currentTimeMillis() - Data.loadedAt > STALE_MS);
    }

    @Override
    protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }

    // --- loading ----------------------------------------------------------------------------------------------------

    private void load(boolean force) {
        if (loading || (!force && !Data.profiles.isEmpty())) return;
        Settings s = Settings.load(this);
        if (!s.complete()) return;
        loading = true;
        status.setText("Aggiorno dal registro…");
        worker.execute(() -> {
            try {
                Argo argo = new Argo(s.school, s.username, s.password, Http.DEFAULT);
                List<Argo.Profile> profiles = argo.login();
                profiles.sort(Comparator.comparing(Argo.Profile::displayName));
                Map<String, Map<String, Object>> dashboards = new HashMap<>();
                Map<String, Map<String, Object>> ricevimenti = new HashMap<>();
                for (Argo.Profile p : profiles) {
                    Map<String, Object> dash = argo.dashboard(p);
                    dashboards.put(p.token, dash);
                    try {
                        Object pk = dash.get("pk");
                        ricevimenti.put(p.token, argo.ricevimenti(p, pk == null ? "" : pk.toString()));
                    } catch (Exception ignored) {
                        // the colloqui are a bonus: a failure here must not hide the register
                    }
                }
                runOnUiThread(() -> {
                    Data.profiles = profiles;
                    Data.dashboards = dashboards;
                    Data.ricevimenti = ricevimenti;
                    Data.loadedAt = System.currentTimeMillis();
                    if (Data.selected >= profiles.size()) Data.selected = 0;
                    loading = false;
                    render();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    loading = false;
                    status.setText("Registro non raggiungibile: " + e.getMessage());
                });
            }
        });
    }

    // --- dashboard --------------------------------------------------------------------------------------------------

    private void render() {
        tabs.removeAllViews();
        for (int i = 0; i < Data.profiles.size(); i++) {
            final int index = i;
            TextView tab = text(Data.profiles.get(i).displayName(), 18, Color.WHITE, true);
            boolean on = i == Data.selected;
            int c = COLORS[i % COLORS.length];
            tab.setTextColor(on ? Color.WHITE : c);
            tab.setBackground(rounded(on ? c : 0x00000000, dp(20)));
            tab.setPadding(dp(16), dp(8), dp(16), dp(8));
            tab.setOnClickListener(v -> select(index));
            tabs.addView(tab);
        }
        content.removeAllViews();
        if (Data.profiles.isEmpty()) {
            if (!loading) status.setText("Tira giù o premi ↻ per caricare il registro.");
            return;
        }
        Argo.Profile p = Data.profiles.get(Data.selected);
        if (!loading) status.setText("Aggiornato alle " + new java.text.SimpleDateFormat("HH:mm", java.util.Locale.ITALIAN)
                .format(new java.util.Date(Data.loadedAt)));
        List<Cards.Card> cards = Cards.build(Data.dashboards.get(p.token), LocalDate.now());
        for (int i = 0; i < cards.size(); i++) {
            View card = cardView(cards.get(i));
            if (cards.get(i).title.startsWith("Da firmare")) addSignAll((LinearLayout) card, p);
            content.addView(card);
            if (i == 0) {
                View meetings = meetingsView(p);
                if (meetings != null) content.addView(meetings);
            }
        }
        scroll.scrollTo(0, 0);
    }

    private void select(int index) {
        if (Data.profiles.isEmpty()) return;
        Data.selected = (index + Data.profiles.size()) % Data.profiles.size();
        render();
    }

    private View cardView(Cards.Card card) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(rounded(Color.WHITE, dp(14)));
        box.setPadding(dp(14), dp(12), dp(14), dp(10));
        box.setElevation(dp(1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(6), 0, dp(6));
        box.setLayoutParams(lp);

        box.addView(text(card.title, 17, color(), true));
        if (card.rows.isEmpty()) {
            TextView none = text(card.empty, 15, 0xFF90A4AE, false);
            none.setPadding(0, dp(6), 0, dp(2));
            box.addView(none);
        }
        for (Cards.Row r : card.rows) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(r.alert ? dp(8) : 0, dp(8), 0, dp(2));
            if (r.alert) row.setBackground(rounded(0x14E53935, dp(8)));
            StringBuilder head = new StringBuilder();
            if (!r.day.isEmpty()) head.append(r.day);
            if (!r.label.isEmpty()) head.append(head.length() > 0 ? " · " : "").append(r.label);
            if (head.length() > 0) row.addView(text(head.toString(), 13, r.alert ? 0xFFC62828 : 0xFF546E7A, true));
            row.addView(linked(text(r.main, 15, 0xFF263238, false), r.main));
            if (!r.detail.isEmpty()) row.addView(linked(text(r.detail, 13, 0xFF78909C, false), r.detail));
            box.addView(row);
        }
        return box;
    }

    // --- ricevimenti (#743): booked ones with «Annulla», «Prenota un colloquio», a confirmation before every write ----

    /** The card of the ricevimenti: each booking with «Annulla», then «Prenota un colloquio» (null without data). */
    private View meetingsView(Argo.Profile p) {
        Map<String, Object> data = Data.ricevimenti.get(p.token);
        if (data == null) return null;
        LocalDate today = LocalDate.now();
        List<Cards.Meeting> mine = Cards.bookings(data, today);
        List<Cards.Meeting> free = Cards.freeSlots(data, today);
        if (mine.isEmpty() && free.isEmpty()) return null;
        LinearLayout box = (LinearLayout) cardView(new Cards.Card("Colloqui", "Nessun colloquio prenotato."));
        if (!mine.isEmpty()) box.removeViewAt(1);
        for (Cards.Meeting m : mine) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(8), 0, dp(2));
            TextView what = text(m.describe(), 15, 0xFF263238, false);
            row.addView(what, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            Button cancel = new Button(this);
            cancel.setText("Annulla");
            cancel.setOnClickListener(v -> confirm("Annullare il colloquio?", m.describe(), "Annulla il colloquio",
                    () -> write(p, argo -> argo.cancel(argo.sameProfile(p), m.pk), "Colloquio annullato.")));
            row.addView(cancel);
            box.addView(row);
        }
        Map<String, Object> parent = Cards.parent(data);
        if (!free.isEmpty() && parent != null) {
            Button book = new Button(this);
            book.setText("Prenota un colloquio");
            book.setOnClickListener(v -> pickSlot(p, free, parent));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, dp(8), 0, 0);
            box.addView(book, lp);
        }
        return box;
    }

    /** «Firma tutte (N)» at the top of the card «Da firmare», under its title: one confirmation, then every «presa
     *  visione» of this child. */
    private void addSignAll(LinearLayout box, Argo.Profile p) {
        Map<String, Object> dash = Data.dashboards.get(p.token);
        List<Cards.Unread> unread = Cards.unread(dash);
        if (unread.isEmpty()) return;
        Object pk = dash.get("pk");
        String scheda = pk == null ? "" : pk.toString();
        Button all = new Button(this);
        all.setText("Firma tutte le prese visione (" + unread.size() + ")");
        all.setOnClickListener(v -> confirm("Firmare " + unread.size() + " prese visione?",
                "Per " + p.displayName() + ". Le adesioni (gite, pagamenti, consensi) restano da confermare una per una in DidUp.",
                "Firma tutte", () -> write(p, argo -> {
                    Argo.Profile fresh = argo.sameProfile(p);
                    for (Cards.Unread n : unread) {
                        if (!n.attachment.isEmpty()) argo.downloadAttachment(fresh, scheda, n.attachment);
                        argo.acknowledge(fresh, scheda, n.pk);
                    }
                }, unread.size() + " prese visione firmate.")));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(8), 0, dp(4));
        box.addView(all, 1, lp);
    }

    /** One tap on a free slot, then the confirmation that names it. */
    private void pickSlot(Argo.Profile p, List<Cards.Meeting> free, Map<String, Object> parent) {
        String[] items = new String[free.size()];
        for (int i = 0; i < items.length; i++) {
            Cards.Meeting m = free.get(i);
            items[i] = m.describe() + (m.max > 0 ? " · liberi " + (m.max - m.taken) : "");
        }
        new AlertDialog.Builder(this).setTitle("Prenota per " + p.displayName()).setItems(items, (d, i) -> {
            Cards.Meeting m = free.get(i);
            confirm("Prenotare il colloquio?", m.describe() + "\nPer " + p.displayName(), "Prenota",
                    () -> write(p, argo -> argo.book(argo.sameProfile(p), m.pk, parent), "Colloquio prenotato."));
        }).setNegativeButton("Chiudi", null).show();
    }

    private void confirm(String title, String message, String yes, Runnable action) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(message)
                .setPositiveButton(yes, (d, w) -> action.run()).setNegativeButton("No", null).show();
    }

    interface Write {
        void run(Argo argo) throws Exception;
    }

    /** A write on Argo with a fresh login (the tokens in memory may be old), then the register is read again. */
    private void write(Argo.Profile p, Write action, String done) {
        Settings s = Settings.load(this);
        status.setText("Invio al registro…");
        worker.execute(() -> {
            try {
                Argo argo = new Argo(s.school, s.username, s.password, Http.DEFAULT);
                argo.login();
                action.run(argo);
                runOnUiThread(() -> {
                    status.setText(done);
                    load(true);
                });
            } catch (Exception e) {
                runOnUiThread(() -> new AlertDialog.Builder(this).setTitle("Non riuscito").setMessage(e.getMessage())
                        .setPositiveButton("OK", null).show());
            }
        });
    }

    /** Swipe left or right to change daughter; pull down from the top to refresh. */
    private void attachGestures() {
        GestureDetector swipe = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                if (a == null || b == null) return false;
                float dx = b.getX() - a.getX(), dy = b.getY() - a.getY();
                if (Math.abs(dx) > dp(80) && Math.abs(dx) > 2 * Math.abs(dy)) {
                    select(Data.selected + (dx < 0 ? 1 : -1));
                    return true;
                }
                return false;
            }
        });
        final float[] downY = {-1};
        scroll.setOnTouchListener((v, e) -> {
            swipe.onTouchEvent(e);
            if (e.getAction() == MotionEvent.ACTION_DOWN) downY[0] = scroll.getScrollY() == 0 ? e.getY() : -1;
            if (e.getAction() == MotionEvent.ACTION_UP && downY[0] >= 0 && e.getY() - downY[0] > dp(120) && scroll.getScrollY() == 0) {
                load(true);
            }
            return false;
        });
    }
}
