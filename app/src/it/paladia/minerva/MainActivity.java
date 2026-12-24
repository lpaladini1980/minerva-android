package it.paladia.minerva;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.method.LinkMovementMethod;
import android.text.style.URLSpan;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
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
import it.paladia.minerva.core.Colors;
import it.paladia.minerva.core.Http;
import it.paladia.minerva.core.Links;
import it.paladia.minerva.core.Messages;
import it.paladia.minerva.ui.Ui;
import it.paladia.minerva.ui.Ui.Type;

/**
 * Minerva: one dashboard per child (swipe or tap the name), pull down to refresh. No AI: it
 * shows the register, and signs, books and cancels in a few taps plus a confirmation (lpaladini1980/paladia#743).
 * Only known Argo calls (Argo.KNOWN_CALLS). School data lives only in memory, never on disk.
 * UI built in code, no XML layouts, no AndroidX (the app is built without Gradle).
 */
public class MainActivity extends Activity {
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
    private Ui ui;
    private LinearLayout tabs;
    private LinearLayout content;
    private ScrollView scroll;
    private TextView status;
    private boolean loading;

    private Colors.Accent accent() {
        return ui.theme.accent(Math.max(0, Data.selected));
    }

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

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new Ui(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ui.theme.palette.surface);
        Ui.padBySystemBars(root);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(ui.dp(Ui.S3), ui.dp(Ui.S2), ui.dp(Ui.S2), 0);
        HorizontalScrollView tabScroll = new HorizontalScrollView(this);
        tabScroll.setHorizontalScrollBarEnabled(false);
        tabs = new LinearLayout(this);
        tabScroll.addView(tabs);
        header.addView(tabScroll, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        header.addView(ui.iconButton("ic_refresh", "Aggiorna", v -> load(true)), new LinearLayout.LayoutParams(ui.dp(Ui.TARGET), ui.dp(Ui.TARGET)));
        header.addView(ui.iconButton("ic_settings", "Impostazioni", v -> startActivity(new Intent(this, SettingsActivity.class))),
                new LinearLayout.LayoutParams(ui.dp(Ui.TARGET), ui.dp(Ui.TARGET)));
        root.addView(header);

        status = ui.text("", Type.DETAIL, ui.theme.palette.onSurfaceVariant);
        status.setPadding(ui.dp(Ui.S4), ui.dp(Ui.S1), ui.dp(Ui.S4), ui.dp(Ui.S1));
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        root.addView(status);

        scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(ui.dp(Ui.S4), ui.dp(Ui.S1), ui.dp(Ui.S4), ui.dp(Ui.S6));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        attachGestures();

        setContentView(root);
        ui.systemBarIcons(this);  // after setContentView: the insets controller needs the window decor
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
                    status.setText("Non riesco ad aggiornare. " + Messages.reason(e));
                });
            }
        });
    }

    // --- dashboard --------------------------------------------------------------------------------------------------

    private void showUpdated() {
        status.setText("Aggiornato alle " + new java.text.SimpleDateFormat("HH:mm", java.util.Locale.ITALIAN)
                .format(new java.util.Date(Data.loadedAt)));
    }

    private void render() {
        tabs.removeAllViews();
        for (int i = 0; i < Data.profiles.size(); i++) {
            final int index = i;
            boolean on = i == Data.selected;
            Colors.Accent a = ui.theme.accent(i);
            TextView tab = on ? ui.filled(Data.profiles.get(i).displayName(), a, Ui.TARGET, v -> select(index))
                    : ui.quiet(Data.profiles.get(i).displayName(), a, v -> select(index));
            tab.setSelected(on);
            tabs.addView(tab);
        }
        content.removeAllViews();
        if (Data.profiles.isEmpty()) {
            if (!loading) status.setText("Tira giù o premi Aggiorna per caricare il registro.");
            return;
        }
        Argo.Profile p = Data.profiles.get(Data.selected);
        if (!loading) showUpdated();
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
        Colors.Accent a = accent();
        Colors.Palette p = ui.theme.palette;
        LinearLayout box = ui.card();
        TextView title = ui.text(card.title, Type.CARD_TITLE, a.accent);
        title.setAccessibilityHeading(true);
        box.addView(title);
        if (card.rows.isEmpty()) {
            TextView none = ui.text(card.empty, Type.BODY, p.onSurfaceVariant);
            none.setPadding(0, ui.dp(Ui.S2), 0, ui.dp(Ui.S1));
            box.addView(none);
        }
        for (Cards.Row r : card.rows) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            int pad = ui.dp(Ui.S3);
            row.setPadding(r.alert ? pad : 0, pad, r.alert ? pad : 0, r.alert ? pad : ui.dp(Ui.S1));
            if (r.alert) row.setBackground(ui.rounded(a.container, Ui.R_ROW));
            int main = r.alert ? a.onContainer : p.onSurface;
            int quiet = r.alert ? a.onContainer : p.onSurfaceVariant;
            StringBuilder head = new StringBuilder();
            if (!r.day.isEmpty()) head.append(r.day);
            if (!r.label.isEmpty()) head.append(head.length() > 0 ? " · " : "").append(r.label);
            if (head.length() > 0) row.addView(ui.text(head.toString(), Type.ROW_TITLE, quiet));
            row.addView(linked(ui.text(r.main, Type.BODY, main), r.main, a.accent));
            if (!r.detail.isEmpty()) row.addView(linked(ui.text(r.detail, Type.DETAIL, quiet), r.detail, a.accent));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = ui.dp(Ui.S1);
            box.addView(row, lp);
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
            row.setPadding(0, ui.dp(Ui.S2), 0, 0);
            TextView what = ui.text(m.describe(), Type.BODY, ui.theme.palette.onSurface);
            row.addView(what, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            TextView cancel = ui.danger("Annulla", v -> confirm("Annullare il colloquio?", "Per " + p.displayName() + "\n" + m.describe(),
                    "Annulla il colloquio", "Tieni il colloquio",
                    () -> write(p, argo -> argo.cancel(argo.sameProfile(p), m.pk), "Colloquio annullato.", "Annullamento non riuscito")));
            row.addView(cancel);
            box.addView(row);
        }
        Map<String, Object> parent = Cards.parent(data);
        if (!free.isEmpty() && parent != null) {
            TextView book = ui.tonal("Prenota un colloquio", accent(), v -> pickSlot(p, free, parent));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = ui.dp(Ui.S3);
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
        TextView all = ui.filled("Firma tutte le prese visione (" + unread.size() + ")", accent(), 56,
                v -> confirm("Firmare " + unread.size() + " prese visione?",
                        "Per " + p.displayName() + ". Le adesioni (gite, pagamenti, consensi) restano da confermare una per una in DidUp.",
                        "Firma " + unread.size(), "Non firmare", () -> write(p, argo -> {
                            Argo.Profile fresh = argo.sameProfile(p);
                            for (Cards.Unread n : unread) {
                                if (!n.attachment.isEmpty()) argo.downloadAttachment(fresh, scheda, n.attachment);
                                argo.acknowledge(fresh, scheda, n.pk);
                            }
                        }, unread.size() + " prese visione firmate.", "Firma non riuscita")));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, ui.dp(Ui.S3), 0, ui.dp(Ui.S1));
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
            confirm("Prenotare il colloquio?", "Per " + p.displayName() + "\n" + m.describe(), "Prenota", "Non prenotare",
                    () -> write(p, argo -> argo.book(argo.sameProfile(p), m.pk, parent), "Colloquio prenotato.", "Prenotazione non riuscita"));
        }).setNegativeButton("Chiudi", null).show();
    }

    private void confirm(String title, String message, String yes, String no, Runnable action) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(message)
                .setPositiveButton(yes, (d, w) -> action.run()).setNegativeButton(no, null).show();
    }

    interface Write {
        void run(Argo argo) throws Exception;
    }

    /** A write on Argo with a fresh login (the tokens in memory may be old), then the register is read again. */
    private void write(Argo.Profile p, Write action, String done, String failed) {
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
                runOnUiThread(() -> {
                    showUpdated();
                    new AlertDialog.Builder(this).setTitle(failed)
                            .setMessage(Messages.reason(e) + "\nControlla nel registro com'è la situazione prima di riprovare.")
                            .setPositiveButton("Ho capito", null).show();
                });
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
                if (Math.abs(dx) > ui.dp(80) && Math.abs(dx) > 2 * Math.abs(dy)) {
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
            if (e.getAction() == MotionEvent.ACTION_UP && downY[0] >= 0 && e.getY() - downY[0] > ui.dp(120) && scroll.getScrollY() == 0) {
                load(true);
            }
            return false;
        });
    }
}
