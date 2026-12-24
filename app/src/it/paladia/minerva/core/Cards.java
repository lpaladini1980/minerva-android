package it.paladia.minerva.core;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The dashboard of one student as cards: Tomorrow, Tests and oral exams, This week, Grades,
 * To sign, Absences and notes. Empty cards are left out, except Tomorrow. Built on Report, so the filters are the
 * Python client's; the texts here are the Italian ones the family reads in the app.
 */
public final class Cards {
    public static final class Row {
        public final String day;     // "lun 5/10"
        public final String label;   // subject, teacher, category
        public final String main;
        public final String detail;  // may be empty
        public final boolean alert;  // needs a parent: to sign, to justify, a disciplinary note

        Row(String day, String label, String main, String detail, boolean alert) {
            this.day = day;
            this.label = label;
            this.main = main;
            this.detail = detail;
            this.alert = alert;
        }
    }

    public static final class Card {
        public final String title;
        public final String empty;   // shown when there are no rows
        public final List<Row> rows = new ArrayList<>();

        public Card(String title, String empty) {
            this.title = title;
            this.empty = empty;
        }
    }

    private static final String[] DAYS = {"lun", "mar", "mer", "gio", "ven", "sab", "dom"};
    private static final String[] DAY_NAMES = {"lunedì", "martedì", "mercoledì", "giovedì", "venerdì", "sabato", "domenica"};
    private static final Pattern ASSIGNED = Pattern.compile("^(.*?)(?: - (.+?))?(?: \\(assigned (\\d{4}-\\d{2}-\\d{2})\\))?$");
    private static final Pattern HOURS = Pattern.compile(" \\[(\\d{2}:\\d{2})-(\\d{2}:\\d{2})\\]$");

    private Cards() {
    }

    public static String day(String iso) {
        LocalDate d = LocalDate.parse(iso);
        return DAYS[d.getDayOfWeek().getValue() - 1] + " " + d.getDayOfMonth() + "/" + d.getMonthValue();
    }

    /** The next day with lessons: Friday and Saturday look at Monday. */
    public static LocalDate nextSchoolDay(LocalDate today) {
        LocalDate next = today.plusDays(1);
        while (next.getDayOfWeek() == DayOfWeek.SATURDAY || next.getDayOfWeek() == DayOfWeek.SUNDAY) next = next.plusDays(1);
        return next;
    }

    static String capitalize(String s) {
        String lower = s.toLowerCase(java.util.Locale.ITALIAN);
        return lower.isEmpty() ? lower : Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    static Row homeworkRow(Report.Item i, boolean withDay) {
        Matcher m = ASSIGNED.matcher(i.text);
        String task = i.text, detail = "";
        if (m.matches()) {
            task = m.group(1);
            List<String> parts = new ArrayList<>();
            if (m.group(2) != null) parts.add(m.group(2));
            if (m.group(3) != null) parts.add("assegnati " + day(m.group(3)));
            detail = String.join(" · ", parts);
        }
        return new Row(withDay ? day(i.day) : "", capitalize(i.subject), task, detail, false);
    }

    static Row reminderRow(Report.Item i) {
        Matcher m = HOURS.matcher(i.text);
        String main = i.text, detail = i.subject;
        if (m.find()) {
            main = i.text.substring(0, m.start());
            detail = "ore " + m.group(1) + "-" + m.group(2) + (i.subject.isEmpty() ? "" : " · " + i.subject);
        }
        return new Row(day(i.day), "", main, detail, false);
    }

    static Row gradeRow(Report.Item i) {
        // "<value> (<test>) - <teacher> [<comment>]"
        String text = i.text, comment = "";
        int bracket = text.lastIndexOf(" [");
        if (bracket > 0 && text.endsWith("]")) {
            comment = text.substring(bracket + 2, text.length() - 1);
            text = text.substring(0, bracket);
        }
        String teacher = "";
        int dash = text.indexOf(" - ");
        if (dash > 0) {
            teacher = text.substring(dash + 3);
            text = text.substring(0, dash);
        }
        String detail = teacher + (comment.isEmpty() ? "" : (teacher.isEmpty() ? "" : " · ") + comment);
        return new Row(day(i.day), capitalize(i.subject), text, detail, false);
    }

    static Row noticeRow(Report.Item i) {
        String text = i.text;
        boolean ack = text.contains(" [acknowledgement required]");
        boolean consent = text.contains(" [consent required]");
        text = text.replace(" [consent required]", "").replace(" [acknowledgement required]", "");
        List<String> tags = new ArrayList<>();
        Matcher deadline = Pattern.compile(" \\(deadline (\\d{4}-\\d{2}-\\d{2})\\)$").matcher(text);
        if (deadline.find()) {
            tags.add("entro " + day(deadline.group(1)));
            text = text.substring(0, deadline.start());
        }
        if (ack) tags.add("presa visione");
        if (consent) tags.add("adesione");
        return new Row(day(i.day), capitalize(i.subject), text, String.join(" · ", tags), ack || consent);
    }

    /** The deadline date (YYYY-MM-DD) of a notice, or "" when it has none. */
    static String noticeDeadline(Report.Item i) {
        Matcher m = Pattern.compile("\\(deadline (\\d{4}-\\d{2}-\\d{2})\\)").matcher(i.text);
        return m.find() ? m.group(1) : "";
    }

    static Row absenceRow(Report.Item i) {
        String kind = i.subject.equals("absence") ? "Assenza" : i.subject.equals("late entry") ? "Ingresso in ritardo"
                : i.subject.equals("early exit") ? "Uscita anticipata" : "Evento";
        boolean toJustify = i.text.contains("to justify");
        String detail = i.text.replace("to justify", "da giustificare").replace("justified", "giustificata");
        return new Row(day(i.day), "", kind, detail, toJustify);
    }

    /** The cards plus a "Colloqui prenotati" card from the ricevimenti (inserted after "Per domani"). */
    public static List<Card> build(Map<String, Object> dashboard, Map<String, Object> ricevimenti, LocalDate today) {
        List<Card> cards = build(dashboard, today);
        Card colloqui = colloquiCard(ricevimenti, today);
        if (!colloqui.rows.isEmpty()) cards.add(1, colloqui);
        return cards;
    }

    /** The family's booked colloqui as a card: day, teacher, time and place. Past ones are dropped. */
    public static Card colloquiCard(Map<String, Object> ricevimenti, LocalDate today) {
        Card card = new Card("Colloqui prenotati", "");
        if (ricevimenti == null) return card;
        for (Object o : Json.list(ricevimenti, "prenotazioni")) {
            Map<String, Object> pren = Json.obj(o);
            if (cancelled(pren)) continue;
            Map<String, Object> disp = Json.obj(pren, "disponibilita");
            Map<String, Object> doc = Json.obj(pren, "docente");
            String date = Json.str(disp, "datDisponibilita");
            if (date.isEmpty()) date = Json.str(pren, "datEvento");
            if (date.length() >= 10) {
                try {
                    if (LocalDate.parse(date.substring(0, 10)).isBefore(today)) continue;
                } catch (RuntimeException ignored) {
                    // keep it if the date cannot be parsed
                }
            }
            String teacher = titleWords(Json.str(doc, "desNome") + " " + Json.str(doc, "desCognome"));
            String start = oneOf(disp, "oraInizio", "ora_Inizio");
            String end = oneOf(disp, "oraFine", "ora_Fine");
            String time = start.isEmpty() ? "" : start + (end.isEmpty() ? "" : "-" + end);
            String place = Json.str(disp, "desLuogoRicevimento");
            String detail = time + (place.isEmpty() || time.isEmpty() ? place : " · " + place);
            card.rows.add(new Row(day(date), teacher, "Colloquio", detail, false));
        }
        return card;
    }

    /** A notice to sign: its pk and the pk of its first attachment ("" without one), which Argo wants downloaded first. */
    public static final class Unread {
        public final String pk, attachment;

        Unread(String pk, String attachment) {
            this.pk = pk;
            this.attachment = attachment;
        }
    }

    /** The notices waiting only for a «presa visione» (pvRichiesta and not yet isPresaVisione), the ones «Firma tutte»
     *  signs (lpaladini1980/paladia#746). Consents are left to DidUp. */
    public static List<Unread> unread(Map<String, Object> dashboard) {
        List<Unread> out = new ArrayList<>();
        if (dashboard == null) return out;
        for (Object o : Json.list(dashboard, "bacheca")) {
            Map<String, Object> n = Json.obj(o);
            String pk = Json.str(n, "pk");
            if (pk.isEmpty() || !Report.flag(n.get("pvRichiesta")) || Report.flag(n.get("isPresaVisione"))) continue;
            List<Object> files = Json.list(n, "listaAllegati");
            out.add(new Unread(pk, files.isEmpty() ? "" : Json.str(Json.obj(files.get(0)), "pk")));
        }
        return out;
    }

    /** A ricevimento: a booked one (pk = the booking's pk) or a free slot (pk = the slot's pk). */
    public static final class Meeting {
        public final String pk, date, teacher, time, place;
        public final int taken, max;

        Meeting(String pk, String date, String teacher, String time, String place, int taken, int max) {
            this.pk = pk;
            this.date = date;
            this.teacher = teacher;
            this.time = time;
            this.place = place;
            this.taken = taken;
            this.max = max;
        }

        /** "gio 7/1 · Anna Rossi · 10:00-11:00 · Sede": what the confirmation names. */
        public String describe() {
            StringBuilder b = new StringBuilder(date.length() >= 10 ? day(date.substring(0, 10)) : date);
            for (String part : new String[]{teacher, time, place}) if (!part.isEmpty()) b.append(" · ").append(part);
            return b.toString();
        }
    }

    /** The family's bookings from today on, by date, each with its booking pk (to cancel it). */
    public static List<Meeting> bookings(Map<String, Object> ricevimenti, LocalDate today) {
        List<Meeting> out = new ArrayList<>();
        if (ricevimenti == null) return out;
        for (Object o : Json.list(ricevimenti, "prenotazioni")) {
            Map<String, Object> pren = Json.obj(o);
            Map<String, Object> disp = Json.obj(pren, "disponibilita");
            String date = Json.str(disp, "datDisponibilita");
            if (date.isEmpty()) date = Json.str(pren, "datEvento");
            String pk = Json.str(Json.obj(pren, "prenotazione"), "pk");
            if (pk.isEmpty() || cancelled(pren) || before(date, today)) continue;
            out.add(new Meeting(pk, date, teacherOf(Json.obj(pren, "docente")), timeOf(disp), Json.str(disp, "desLuogoRicevimento"), 0, 0));
        }
        out.sort((a, b) -> a.date.compareTo(b.date));
        return out;
    }

    /** The slots the family can book now: active, from today on, with a free place, whose booking window is open,
     *  and not already booked by the family. By date, then teacher. */
    public static List<Meeting> freeSlots(Map<String, Object> ricevimenti, LocalDate today) {
        List<Meeting> out = new ArrayList<>();
        if (ricevimenti == null) return out;
        java.util.Set<String> mine = new java.util.HashSet<>();
        for (Object o : Json.list(ricevimenti, "prenotazioni"))
            if (!cancelled(Json.obj(o))) mine.add(Json.str(Json.obj(Json.obj(o), "disponibilita"), "pk"));
        Map<String, Object> byDay = Json.obj(ricevimenti, "disponibilita");
        for (Object day : byDay.values()) {
            for (Object o : Json.list(day)) {
                Map<String, Object> s = Json.obj(o);
                String pk = Json.str(s, "pk"), date = Json.str(s, "datDisponibilita");
                int taken = number(s.get("numPrenotazioni")), max = number(s.get("numMax"));
                if (pk.isEmpty() || mine.contains(pk) || before(date, today) || !"S".equals(Json.str(s, "flgAttivo"))) continue;
                if (max > 0 && taken >= max) continue;
                if (after(Json.str(s, "datInizioPrenotazione"), today) || before(Json.str(s, "datScadenza"), today)) continue;
                out.add(new Meeting(pk, date, teacherOf(Json.obj(s, "docente")), timeOf(s), Json.str(s, "desLuogoRicevimento"), taken, max));
            }
        }
        out.sort((a, b) -> a.date.equals(b.date) ? a.teacher.compareTo(b.teacher) : a.date.compareTo(b.date));
        return out;
    }

    /** The parent who books: the first of genitoreOAlunno, or null when Argo gave none. */
    public static Map<String, Object> parent(Map<String, Object> ricevimenti) {
        if (ricevimenti == null) return null;
        List<Object> people = Json.list(ricevimenti, "genitoreOAlunno");
        return people.isEmpty() ? null : Json.obj(people.get(0));
    }

    /** A cancelled booking: Argo keeps it in the list with "operazione": "I" and marks it in the booking itself with
     *  "flgAnnullato" (seen "E" after a cancellation in DidUp, 2026-12-24); a live booking has no such flag.
     *  "operazione": "D" counts as cancelled too. */
    private static boolean cancelled(Map<String, Object> pren) {
        String flag = Json.str(Json.obj(pren, "prenotazione"), "flgAnnullato");
        return "D".equals(Json.str(pren, "operazione")) || !(flag.isEmpty() || "N".equals(flag));
    }

    private static String teacherOf(Map<String, Object> doc) {
        return titleWords(Json.str(doc, "desNome") + " " + Json.str(doc, "desCognome"));
    }

    private static String timeOf(Map<String, Object> m) {
        String start = oneOf(m, "oraInizio", "ora_Inizio");
        String end = oneOf(m, "oraFine", "ora_Fine");
        return start.isEmpty() ? "" : start + (end.isEmpty() ? "" : "-" + end);
    }

    private static int number(Object o) {
        if (o instanceof Number) return ((Number) o).intValue();
        try {
            return o == null ? 0 : Integer.parseInt(o.toString().trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** An ISO date (first 10 characters) before `today`; false when it cannot be read. */
    private static boolean before(String date, LocalDate today) {
        LocalDate d = iso(date);
        return d != null && d.isBefore(today);
    }

    private static boolean after(String date, LocalDate today) {
        LocalDate d = iso(date);
        return d != null && d.isAfter(today);
    }

    private static LocalDate iso(String date) {
        if (date == null || date.length() < 10) return null;
        try {
            return LocalDate.parse(date.substring(0, 10));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Each word capitalised: "ROSSI ANNA" or "rossi anna" -> "Rossi Anna". */
    static String titleWords(String s) {
        StringBuilder b = new StringBuilder();
        for (String w : s.trim().toLowerCase(java.util.Locale.ITALIAN).split("\\s+")) {
            if (w.isEmpty()) continue;
            if (b.length() > 0) b.append(' ');
            b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        return b.toString();
    }

    private static String oneOf(Map<String, Object> m, String... keys) {
        for (String k : keys) {
            String v = Json.str(m, k);
            if (!v.isEmpty()) return v;
        }
        return "";
    }

    public static List<Card> build(Map<String, Object> dashboard, LocalDate today) {
        List<Card> cards = new ArrayList<>();
        LocalDate next = nextSchoolDay(today);
        Map<String, Report.Range> ranges = Report.defaultRanges(today);

        String when = next.equals(today.plusDays(1)) ? "domani" : DAY_NAMES[next.getDayOfWeek().getValue() - 1];
        Card tomorrow = new Card("Per " + when + " (" + day(next.toString()) + ")", "Niente da consegnare");
        for (Report.Item i : Report.build(dashboard, "homework", new Report.Range(next, next), today)) tomorrow.rows.add(homeworkRow(i, false));
        cards.add(tomorrow);

        Card tests = new Card("Verifiche e interrogazioni", "");
        for (Report.Item i : Report.build(dashboard, "reminders", ranges.get("reminders"), today)) tests.rows.add(reminderRow(i));
        cards.add(tests);

        Card week = new Card("Compiti dei prossimi giorni", "");
        for (Report.Item i : Report.build(dashboard, "homework", ranges.get("homework"), today)) {
            if (i.day.compareTo(next.toString()) > 0) week.rows.add(homeworkRow(i, true));
        }
        cards.add(week);

        Card grades = new Card("Voti", "");
        for (Report.Item i : Report.build(dashboard, "grades", new Report.Range(today.minusDays(30), today), today)) grades.rows.add(0, gradeRow(i));
        Object average = dashboard.get("mediaGenerale");
        if (average instanceof Double && !grades.rows.isEmpty()) {
            grades.rows.add(0, new Row("", "", "Media generale " + String.format(java.util.Locale.ITALIAN, "%.2f", (Double) average), "", false));
        }
        cards.add(grades);

        List<Report.Item> notices = Report.build(dashboard, "notices", new Report.Range(today.minusDays(365), today), today);
        // Soonest deadline first, then the rest newest first: the urgent adesioni rise to the top.
        notices.sort((a, b) -> {
            String da = noticeDeadline(a), db = noticeDeadline(b);
            if (!da.equals(db)) {
                if (da.isEmpty()) return 1;
                if (db.isEmpty()) return -1;
                return da.compareTo(db);
            }
            return b.day.compareTo(a.day);
        });
        List<Row> toSign = new ArrayList<>();
        for (Report.Item i : notices) {
            Row r = noticeRow(i);
            if (r.alert) toSign.add(r);
        }
        int total = toSign.size();
        Card sign = new Card(total > 0 ? "Da firmare (" + total + ")" : "Da firmare", "");
        int cap = 8;
        for (int k = 0; k < total && k < cap; k++) sign.rows.add(toSign.get(k));
        if (total > cap) sign.rows.add(new Row("", "", "…e altri " + (total - cap) + " da firmare in DidUp", "", false));
        cards.add(sign);

        Card absences = new Card("Assenze e note", "");
        Report.Range month = new Report.Range(today.minusDays(29), today);
        for (Report.Item i : Report.build(dashboard, "absences", month, today)) absences.rows.add(0, absenceRow(i));
        for (Report.Item i : Report.build(dashboard, "notes", month, today)) absences.rows.add(0, new Row(day(i.day), "Nota", i.text, i.subject, true));
        cards.add(absences);

        cards.removeIf(c -> c.rows.isEmpty() && c.empty.isEmpty());
        return cards;
    }
}
