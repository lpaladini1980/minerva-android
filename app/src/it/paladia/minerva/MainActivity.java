package it.paladia.minerva;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.os.Bundle;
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
import java.util.function.Consumer;

import it.paladia.minerva.core.Argo;
import it.paladia.minerva.core.Cards;
import it.paladia.minerva.core.Colors;
import it.paladia.minerva.core.Http;
import it.paladia.minerva.core.Messages;
import it.paladia.minerva.ui.Parts;
import it.paladia.minerva.ui.Ui;
import it.paladia.minerva.ui.Ui.Type;

/**
 * Minerva: one register per child (swipe or tap the name), five destinations in the bottom bar, pull down to refresh.
 * No AI: it shows the register, and signs, books and cancels in a few taps plus a confirmation (lpaladini1980/paladia#743,
 * #746). Only known Argo calls (Argo.KNOWN_CALLS). School data lives only in memory, never on disk.
 * UI built in code, no XML layouts, no AndroidX (the app is built without Gradle).
 */
public class MainActivity extends Activity {
    private static final long STALE_MS = 10 * 60 * 1000;
    private static final String DIDUP = "it.argosoft.didup.famiglia.new";
    private static final String[] SECTIONS = {"Oggi", "Agenda", "Voti", "Bacheca", "Colloqui"};
    private static final String[] ICONS = {"ic_today", "ic_agenda", "ic_grades", "ic_board", "ic_meetings"};
    private static final int TODAY = 0, AGENDA = 1, GRADES = 2, BOARD = 3, MEETINGS = 4;

    /** In-memory data for the whole process: survives the activity being recreated, never written to disk. */
    static final class Data {
        static List<Argo.Profile> profiles = new ArrayList<>();
        static Map<String, Map<String, Object>> dashboards = new HashMap<>();
        static Map<String, Map<String, Object>> ricevimenti = new HashMap<>();
        static long loadedAt;
        static int selected;
        static int section = TODAY;
        static boolean absencesTab;   // «Voti»: the second tab, «Assenze e note»
        static boolean allNotices;    // «Bacheca»: «Tutte» instead of «Da firmare»
    }

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private Ui ui;
    private Parts parts;
    private LinearLayout band;
    private LinearLayout tabs;
    private LinearLayout content;
    private LinearLayout bottomBar;
    private ScrollView scroll;
    private TextView status;
    private boolean loading;

    private Colors.Accent accent() {
        return ui.theme.accent(Math.max(0, Data.selected));
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new Ui(this);
        parts = new Parts(this, ui);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ui.theme.palette.surface);

        band = new LinearLayout(this);
        band.setOrientation(LinearLayout.VERTICAL);
        band.setPadding(ui.dp(Ui.S3), ui.dp(Ui.S2), ui.dp(Ui.S2), ui.dp(Ui.S2));
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        HorizontalScrollView tabScroll = new HorizontalScrollView(this);
        tabScroll.setHorizontalScrollBarEnabled(false);
        tabs = new LinearLayout(this);
        tabScroll.addView(tabs);
        header.addView(tabScroll, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        header.addView(ui.iconButton("ic_refresh", "Aggiorna", v -> load(true)), new LinearLayout.LayoutParams(ui.dp(Ui.TARGET), ui.dp(Ui.TARGET)));
        header.addView(ui.iconButton("ic_settings", "Impostazioni", v -> startActivity(new Intent(this, SettingsActivity.class))),
                new LinearLayout.LayoutParams(ui.dp(Ui.TARGET), ui.dp(Ui.TARGET)));
        band.addView(header);
        status = ui.text("", Type.DETAIL, ui.theme.palette.onSurface);
        status.setPadding(0, 0, ui.dp(Ui.S2), 0);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        band.addView(status);
        root.addView(band);

        scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(ui.dp(Ui.S3), ui.dp(Ui.S1), ui.dp(Ui.S3), ui.dp(Ui.S8));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        attachGestures();

        bottomBar = new LinearLayout(this);
        bottomBar.setBackgroundColor(ui.theme.palette.container);
        root.addView(bottomBar);
        Ui.padBySystemBars(root, band, bottomBar);

        setContentView(root);
        ui.systemBarIcons(this);  // after setContentView: the insets controller needs the window decor
    }

    @Override
    protected void onResume() {
        super.onResume();
        Settings s = Settings.load(this);
        Cards.yearStartMonth = s.yearStartMonth;
        Cards.yearStartDay = s.yearStartDay;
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

    // --- screens ----------------------------------------------------------------------------------------------------

    private void showUpdated() {
        status.setText("Aggiornato alle " + new java.text.SimpleDateFormat("HH:mm", java.util.Locale.ITALIAN)
                .format(new java.util.Date(Data.loadedAt)));
    }

    private void render() {
        Colors.Accent a = accent();
        band.setBackgroundColor(a.container);
        status.setTextColor(a.onContainer);
        tabs.removeAllViews();
        for (int i = 0; i < Data.profiles.size(); i++) {
            final int index = i;
            tabs.addView(ui.pill(Data.profiles.get(i).displayName(), i == Data.selected, ui.theme.accent(i), a.onContainer, v -> select(index)));
        }
        parts.bottomBar(bottomBar, SECTIONS, ICONS, Data.section, a, index -> {
            Data.section = index;
            render();
        });
        content.removeAllViews();
        if (Data.profiles.isEmpty()) {
            if (!loading) status.setText("Tira giù o premi Aggiorna per caricare il registro.");
            return;
        }
        Argo.Profile p = Data.profiles.get(Data.selected);
        if (!loading) showUpdated();
        Map<String, Object> dash = Data.dashboards.get(p.token);
        LocalDate today = LocalDate.now();
        switch (Data.section) {
            case TODAY: showToday(p, dash, today); break;
            case AGENDA: showAgenda(dash, today); break;
            case GRADES: showGrades(dash, today); break;
            case BOARD: showBoard(p, dash, today); break;
            default: showMeetings(p); break;
        }
        scroll.scrollTo(0, 0);
    }

    private void select(int index) {
        if (Data.profiles.isEmpty()) return;
        Data.selected = (index + Data.profiles.size()) % Data.profiles.size();
        render();
    }

    private void go(int section) {
        Data.section = section;
        render();
    }

    private void addTitle(String title) {
        content.addView(parts.heading(title, Type.SCREEN, ui.theme.palette.onSurface));
    }

    /** «Oggi»: to sign, to justify and notes, tomorrow, meetings; nothing else. */
    private void showToday(Argo.Profile p, Map<String, Object> dash, LocalDate today) {
        Colors.Accent a = accent();
        Cards.Today t = Cards.today(dash, today);
        content.addView(parts.heading(t.title, Type.HERO, ui.theme.palette.onSurface));
        if (t.toSignTotal > 0) {
            LinearLayout box = parts.card("Da firmare", a);
            TextView all = signAllButton(p, dash);
            if (all != null) box.addView(all, parts.wide(Ui.S3));
            box.addView(parts.group(t.toSign, a), parts.wide(Ui.S3));
            if (t.toSignTotal > t.toSign.size()) {
                box.addView(ui.quiet("Vedi tutte in bacheca (" + t.toSignTotal + ")", a, v -> {
                    Data.allNotices = false;
                    go(BOARD);
                }), parts.wide(Ui.S2));
            }
            addDidUp(box, t.consent);
            content.addView(box);
        }
        if (!t.attention.isEmpty()) {
            LinearLayout box = parts.card("Da giustificare e note", a);
            box.addView(parts.group(t.attention, a), parts.wide(Ui.S3));
            content.addView(box);
        }
        LinearLayout tomorrow = parts.card("Per " + t.when, a);
        if (t.tomorrow.isEmpty()) tomorrow.addView(parts.muted("Niente per " + t.when + "."));
        else tomorrow.addView(parts.group(t.tomorrow, a), parts.wide(Ui.S3));
        content.addView(tomorrow);

        Map<String, Object> data = Data.ricevimenti.get(p.token);
        List<Cards.Meeting> mine = Cards.bookings(data, today);
        List<Cards.Meeting> free = Cards.freeSlots(data, today);
        Map<String, Object> parent = Cards.parent(data);
        boolean canBook = !free.isEmpty() && parent != null;
        if (!mine.isEmpty() || canBook) {
            LinearLayout box = parts.card("Colloqui", a);
            if (mine.isEmpty()) box.addView(parts.muted("Nessun colloquio prenotato."));
            for (Cards.Meeting m : mine) box.addView(parts.tile(bookingRow(p, m), Ui.S2));
            if (canBook) box.addView(ui.tonal("Prenota un colloquio", a, v -> pickSlot(p, free, parent)), parts.wide(Ui.S3));
            content.addView(box);
        }
        if (t.toSignTotal == 0 && t.attention.isEmpty() && mine.isEmpty()) {
            LinearLayout quiet = new LinearLayout(this);
            quiet.setOrientation(LinearLayout.VERTICAL);
            quiet.setPadding(ui.dp(Ui.S1), ui.dp(Ui.S6), ui.dp(Ui.S1), 0);
            quiet.addView(ui.text("Per oggi è tutto.", Type.CARD_TITLE, ui.theme.palette.onSurface));
            quiet.addView(ui.text("Niente da firmare e nessun colloquio prenotato.", Type.DETAIL, ui.theme.palette.onSurfaceVariant));
            quiet.addView(ui.quiet("Apri l'agenda", a, v -> go(AGENDA)));
            content.addView(quiet);
        }
    }

    private void showAgenda(Map<String, Object> dash, LocalDate today) {
        Colors.Accent a = accent();
        addTitle("Agenda");
        List<Cards.AgendaDay> days = Cards.agenda(dash, today);
        if (days.isEmpty()) content.addView(parts.muted("Nessuna verifica e nessun compito nei prossimi giorni."));
        for (Cards.AgendaDay day : days) {
            content.addView(parts.heading(day.title, Type.ROW_TITLE, ui.theme.palette.onSurface));
            LinearLayout box = parts.card(null, a);
            box.addView(parts.group(day.rows, a));
            content.addView(box);
        }
    }

    private void showGrades(Map<String, Object> dash, LocalDate today) {
        Colors.Accent a = accent();
        addTitle("Voti");
        content.addView(parts.choice(new String[]{"Voti", "Assenze e note"}, Data.absencesTab ? 1 : 0, a, i -> {
            Data.absencesTab = i == 1;
            render();
        }), parts.wide(Ui.S1));
        if (Data.absencesTab) {
            List<Cards.Row> rows = Cards.absences(dash, today);
            if (rows.isEmpty()) {
                content.addView(parts.muted("Nessuna assenza e nessuna nota da inizio anno scolastico."));
                return;
            }
            LinearLayout box = parts.card(null, a);
            box.addView(parts.group(rows, a));
            content.addView(box);
            return;
        }
        Cards.Grades grades = Cards.grades(dash, today);
        if (grades.rows.isEmpty()) {
            content.addView(parts.muted("Nessun voto da inizio anno scolastico."));
            return;
        }
        if (!grades.average.isEmpty()) content.addView(parts.muted("Media generale " + grades.average));
        content.addView(parts.heading("Media per materia", Type.ROW_TITLE, ui.theme.palette.onSurface));
        LinearLayout averages = parts.card(null, a);
        averages.addView(parts.subjectAverages(grades.subjects, a));
        content.addView(averages);
        content.addView(parts.muted("Media indicativa: la scuola può dare un peso diverso a scritti e orali."));
        content.addView(parts.heading("Tutti i voti", Type.ROW_TITLE, ui.theme.palette.onSurface));
        LinearLayout box = parts.card(null, a);
        box.addView(parts.group(grades.rows, a));
        content.addView(box);
    }

    private void showBoard(Argo.Profile p, Map<String, Object> dash, LocalDate today) {
        Colors.Accent a = accent();
        List<Cards.Row> all = Cards.notices(dash, today);
        List<Cards.Row> toSign = new ArrayList<>();
        for (Cards.Row r : all) if (r.alert) toSign.add(r);
        addTitle("Bacheca");
        content.addView(parts.choice(new String[]{"Da firmare (" + toSign.size() + ")", "Tutte"}, Data.allNotices ? 1 : 0, a, i -> {
            Data.allNotices = i == 1;
            render();
        }), parts.wide(Ui.S1));
        List<Cards.Row> shown = Data.allNotices ? all : toSign;
        if (!Data.allNotices) {
            TextView signAll = signAllButton(p, dash);
            if (signAll != null) content.addView(signAll, parts.wide(Ui.S3));
        }
        if (shown.isEmpty()) {
            content.addView(parts.muted(Data.allNotices ? "Nessun avviso." : "Niente da firmare."));
            return;
        }
        LinearLayout box = parts.card(null, a);
        box.addView(parts.group(shown, a));
        addDidUp(box, Cards.hasConsent(shown));
        content.addView(box, parts.wide(Ui.S3));
    }

    private void showMeetings(Argo.Profile p) {
        Colors.Accent a = accent();
        LocalDate today = LocalDate.now();
        Map<String, Object> data = Data.ricevimenti.get(p.token);
        List<Cards.Meeting> mine = Cards.bookings(data, today);
        List<Cards.Meeting> free = Cards.freeSlots(data, today);
        Map<String, Object> parent = Cards.parent(data);
        addTitle("Colloqui");
        if (mine.isEmpty()) content.addView(parts.muted("Nessun colloquio prenotato."));
        else {
            content.addView(parts.heading("Prenotati", Type.ROW_TITLE, ui.theme.palette.onSurface));
            for (Cards.Meeting m : mine) {
                LinearLayout card = parts.card(null, a);
                card.addView(parts.tile(bookingRow(p, m), 0));
                content.addView(card);
            }
        }
        if (free.isEmpty() || parent == null) {
            content.addView(parts.muted("Nessun posto libero: le prenotazioni non sono aperte."));
            return;
        }
        content.addView(parts.heading("Posti liberi", Type.ROW_TITLE, ui.theme.palette.onSurface));
        addFreeSlots(content, free, m -> confirmBooking(p, m, parent));
    }

    // --- DidUp ------------------------------------------------------------------------------------------------------

    /** Adesioni (gite, pagamenti, consensi) stay in DidUp: a button opens it, when it is installed. */
    private void addDidUp(LinearLayout box, boolean consent) {
        Intent didup = consent ? getPackageManager().getLaunchIntentForPackage(DIDUP) : null;
        if (didup == null) return;
        box.addView(ui.quiet("Apri DidUp per le adesioni", accent(), v -> startActivity(didup)), parts.wide(Ui.S2));
    }

    // --- ricevimenti (#743): booked ones with «Annulla», «Prenota un colloquio», a confirmation before every write ----

    /** One booking: day, time, teacher and place, with «Annulla» at the end. */
    private LinearLayout bookingRow(Argo.Profile p, Cards.Meeting m) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout what = new LinearLayout(this);
        what.setOrientation(LinearLayout.VERTICAL);
        what.addView(ui.text(m.when(), Type.BODY, ui.theme.palette.onSurface));
        what.addView(ui.text(m.who(), Type.DETAIL, ui.theme.palette.onSurfaceVariant));
        row.addView(what, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        row.addView(ui.danger("Annulla", v -> confirm("Annullare il colloquio?", "Per " + p.displayName() + "\n" + m.describe(),
                "Annulla il colloquio", "Tieni il colloquio",
                () -> write(p, argo -> argo.cancel(argo.sameProfile(p), m.pk), "Colloquio annullato.", "Annullamento non riuscito"))));
        return row;
    }

    /** The free slots: one card per teacher, one tile per slot; a tap hands the slot to «pick». */
    private void addFreeSlots(LinearLayout into, List<Cards.Meeting> free, Consumer<Cards.Meeting> pick) {
        for (Map.Entry<String, List<Cards.Meeting>> teacher : Cards.byTeacher(free).entrySet()) {
            List<View> slots = new ArrayList<>();
            for (Cards.Meeting m : teacher.getValue()) {
                int left = m.max - m.taken;
                String seats = m.max <= 0 ? "" : left == 1 ? "1 posto libero" : left + " posti liberi";
                String second = m.place.isEmpty() ? seats : seats.isEmpty() ? m.place : m.place + " · " + seats;
                slots.add(parts.slot(m.when(), second, v -> pick.accept(m)));
            }
            into.addView(parts.teacherCard(teacher.getKey(), slots));
        }
    }

    /** «Firma tutte (N)»: one confirmation, then every «presa visione» of this child; null when there is none. */
    private TextView signAllButton(Argo.Profile p, Map<String, Object> dash) {
        List<Cards.Unread> unread = Cards.unread(dash);
        if (unread.isEmpty()) return null;
        Object pk = dash.get("pk");
        String scheda = pk == null ? "" : pk.toString();
        return ui.filled("Firma tutte le prese visione (" + unread.size() + ")", accent(), 56,
                v -> confirm("Firmare " + unread.size() + " prese visione?",
                        "Per " + p.displayName() + ". Le adesioni (gite, pagamenti, consensi) restano da confermare una per una in DidUp.",
                        "Firma " + unread.size(), "Non firmare", () -> write(p, argo -> {
                            Argo.Profile fresh = argo.sameProfile(p);
                            for (Cards.Unread n : unread) {
                                if (!n.attachment.isEmpty()) argo.downloadAttachment(fresh, scheda, n.attachment);
                                argo.acknowledge(fresh, scheda, n.pk);
                            }
                        }, unread.size() + " prese visione firmate.", "Firma non riuscita")));
    }

    /** The free slots in a full-screen view, grouped by teacher like «Colloqui»; a tap closes it and asks to confirm. */
    private void pickSlot(Argo.Profile p, List<Cards.Meeting> free, Map<String, Object> parent) {
        Dialog dialog = new Dialog(this, android.R.style.Theme_Material_NoActionBar);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ui.theme.palette.surface);
        Ui.padBySystemBars(root);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(ui.dp(Ui.S4), 0, ui.dp(Ui.S4), ui.dp(Ui.S4));
        list.addView(parts.heading("Prenota per " + p.displayName(), Type.SCREEN, ui.theme.palette.onSurface));
        addFreeSlots(list, free, m -> {
            dialog.dismiss();
            confirmBooking(p, m, parent);
        });
        ScrollView scrolling = new ScrollView(this);
        scrolling.addView(list);
        root.addView(scrolling, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        LinearLayout.LayoutParams close = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        close.setMargins(ui.dp(Ui.S4), ui.dp(Ui.S2), ui.dp(Ui.S4), ui.dp(Ui.S2));
        root.addView(ui.quiet("Chiudi", accent(), v -> dialog.dismiss()), close);
        dialog.setContentView(root);
        dialog.show();
        dialog.getWindow().setLayout(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT);
    }

    private void confirmBooking(Argo.Profile p, Cards.Meeting m, Map<String, Object> parent) {
        confirm("Prenotare il colloquio?", "Per " + p.displayName() + "\n" + m.describe(), "Prenota", "Non prenotare",
                () -> write(p, argo -> argo.book(argo.sameProfile(p), m.pk, parent), "Colloquio prenotato.", "Prenotazione non riuscita"));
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
