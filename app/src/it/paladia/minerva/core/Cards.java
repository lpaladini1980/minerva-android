package it.paladia.minerva.core;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The screens of the app as plain lists: Oggi, Agenda, Voti (grades, absences and notes), Bacheca, and the meetings of
 * Colloqui. Built on Report, so the filters are the Python client's; the texts here are the Italian ones the family
 * reads in the app (lpaladini1980/paladia#746).
 */
public final class Cards {
    public static final String NOTE = "Nota";
    private static final String CONSENT = "adesione";
    private static final int TO_SIGN_SHOWN = 3;

    /** One line of a list. Only the fields a screen needs are filled. */
    public static final class Row {
        public final String day;      // "lun 5/10"
        public final String label;    // subject, teacher, category
        public final String main;
        public final String detail;   // may be empty
        public final boolean alert;   // needs a parent: to sign, to justify, a disciplinary note
        public final String chip;     // "Verifica · 09:00-10:00" for a test, else empty
        public final String value;    // the grade, else empty
        public final String comment;  // the teacher's comment on a grade, else empty

        Row(String day, String label, String main, String detail, boolean alert) {
            this(day, label, main, detail, alert, "", "", "");
        }

        Row(String day, String label, String main, String detail, boolean alert, String chip, String value, String comment) {
            this.day = day;
            this.label = label;
            this.main = main;
            this.detail = detail;
            this.alert = alert;
            this.chip = chip;
            this.value = value;
            this.comment = comment;
        }
    }

    /** «Oggi»: what needs the parent and what comes on the next school day. Meetings come from bookings/freeSlots. */
    public static final class Today {
        public final String title;         // "Domani, venerdì 25"
        public final String when;          // "domani" or "lunedì": «Per domani»
        public final List<Row> toSign;     // the first notices to sign
        public final int toSignTotal;
        public final boolean consent;      // some of them are adesioni, which only DidUp can confirm
        public final List<Row> attention;  // absences to justify and disciplinary notes: read-only
        public final List<Row> tomorrow;   // tests first, then homework

        Today(String title, String when, List<Row> toSign, int toSignTotal, boolean consent, List<Row> attention, List<Row> tomorrow) {
            this.title = title;
            this.when = when;
            this.toSign = toSign;
            this.toSignTotal = toSignTotal;
            this.consent = consent;
            this.attention = attention;
            this.tomorrow = tomorrow;
        }
    }

    /** One day of the agenda: «Domani, venerdì 25», then its tests and homework. */
    public static final class AgendaDay {
        public final String title;
        public final List<Row> rows = new ArrayList<>();

        AgendaDay(String title) {
            this.title = title;
        }
    }

    /** The grades of one subject: «Matematica», its teachers, the mean ("7,4", or empty with judgments only), its count. */
    public static final class SubjectAverage {
        public final String subject;
        public final String teacher;
        public final String average;
        public final int count;  // the grades that make the mean

        SubjectAverage(String subject, String teacher, String average, int count) {
            this.subject = subject;
            this.teacher = teacher;
            this.average = average;
            this.count = count;
        }
    }

    /** The grades of the last 30 days, newest first, the general average ("7,25", or empty) and a mean per subject. */
    public static final class Grades {
        public final String average;
        public final List<Row> rows;
        public final List<SubjectAverage> subjects;

        Grades(String average, List<Row> rows, List<SubjectAverage> subjects) {
            this.average = average;
            this.rows = rows;
            this.subjects = subjects;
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

    /** "Domani, venerdì 25", or "Lunedì 28" for a day that is not tomorrow. */
    static String dayTitle(LocalDate d, LocalDate today) {
        String name = DAY_NAMES[d.getDayOfWeek().getValue() - 1];
        return d.equals(today.plusDays(1)) ? "Domani, " + name + " " + d.getDayOfMonth() : capitalize(name) + " " + d.getDayOfMonth();
    }

    /** Argo gives "(Prof.ssa BIANCHI ANNA)": "Prof.ssa Bianchi Anna". */
    static String teacherName(String s) {
        String t = s.trim();
        if (t.startsWith("(") && t.endsWith(")")) t = t.substring(1, t.length() - 1);
        return titleWords(t);
    }

    static Row homeworkRow(Report.Item i) {
        Matcher m = ASSIGNED.matcher(i.text);
        String task = i.text, detail = "";
        if (m.matches()) {
            task = m.group(1);
            List<String> parts = new ArrayList<>();
            if (m.group(2) != null) parts.add(teacherName(m.group(2)));
            if (m.group(3) != null) parts.add("assegnati " + day(m.group(3)));
            detail = String.join(" · ", parts);
        }
        return new Row("", capitalize(i.subject), task, detail, false);
    }

    /** A reminder is a test or an oral exam: the chip says which, and when. */
    static Row reminderRow(Report.Item i) {
        Matcher m = HOURS.matcher(i.text);
        String text = i.text, time = "";
        if (m.find()) {
            text = i.text.substring(0, m.start());
            time = m.group(1) + "-" + m.group(2);
        }
        String lower = text.toLowerCase(java.util.Locale.ITALIAN);
        String kind = lower.contains("interrogazione") ? "Interrogazione" : lower.contains("verifica") ? "Verifica" : "Promemoria";
        return new Row("", "", text, teacherName(i.subject), false, time.isEmpty() ? kind : kind + " · " + time, "", "");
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
        int dash = text.lastIndexOf(" - ");
        if (dash > 0) {
            teacher = text.substring(dash + 3);
            text = text.substring(0, dash);
        }
        String value = text, test = "";
        int open = text.indexOf(" (");
        if (open > 0 && text.endsWith(")")) {
            value = text.substring(0, open);
            test = text.substring(open + 2, text.length() - 1);
        }
        return new Row(day(i.day), capitalize(i.subject), test.isEmpty() ? "Voto" : test, teacherName(teacher), false, "", value, comment);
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
        if (consent) tags.add(CONSENT);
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

    // --- the screens ------------------------------------------------------------------------------------------------

    /** «Oggi»: the notices to sign, the absences to justify and notes, tomorrow's tests and homework. */
    public static Today today(Map<String, Object> dashboard, LocalDate today) {
        LocalDate next = nextSchoolDay(today);
        List<Row> alerts = new ArrayList<>();
        for (Row r : notices(dashboard, today)) if (r.alert) alerts.add(r);
        List<Row> attention = new ArrayList<>();
        for (Row r : absences(dashboard, today)) if (r.alert) attention.add(r);
        String when = next.equals(today.plusDays(1)) ? "domani" : DAY_NAMES[next.getDayOfWeek().getValue() - 1];
        return new Today(dayTitle(next, today), when, new ArrayList<>(alerts.subList(0, Math.min(alerts.size(), TO_SIGN_SHOWN))),
                alerts.size(), hasConsent(alerts), attention, dayRows(dashboard, next, today));
    }

    /** True when one of the rows is an adesione (gite, pagamenti, consensi), which only DidUp can confirm. */
    public static boolean hasConsent(List<Row> rows) {
        for (Row r : rows) if (r.detail.contains(CONSENT)) return true;
        return false;
    }

    /** The tests and oral exams of a day, then its homework. */
    private static List<Row> dayRows(Map<String, Object> dashboard, LocalDate day, LocalDate today) {
        Report.Range range = new Report.Range(day, day);
        List<Row> rows = new ArrayList<>();
        for (Report.Item i : Report.build(dashboard, "reminders", range, today)) rows.add(reminderRow(i));
        for (Report.Item i : Report.build(dashboard, "homework", range, today)) rows.add(homeworkRow(i));
        return rows;
    }

    /** «Agenda»: day by day from tomorrow, in the default ranges (reminders 30 days, homework to the end of the week). */
    public static List<AgendaDay> agenda(Map<String, Object> dashboard, LocalDate today) {
        Map<String, Report.Range> ranges = Report.defaultRanges(today);
        TreeMap<String, AgendaDay> days = new TreeMap<>();
        for (String section : new String[]{"reminders", "homework"}) {
            for (Report.Item i : Report.build(dashboard, section, ranges.get(section), today)) {
                if (i.day.compareTo(today.toString()) <= 0) continue;
                days.computeIfAbsent(i.day, d -> new AgendaDay(dayTitle(LocalDate.parse(d), today)))
                        .rows.add(section.equals("reminders") ? reminderRow(i) : homeworkRow(i));
            }
        }
        return new ArrayList<>(days.values());
    }

    /** «Voti»: every grade of the school year, newest first, and the subject averages over the same grades (PO, #754). */
    public static Grades grades(Map<String, Object> dashboard, LocalDate today) {
        List<Row> rows = new ArrayList<>();
        for (Report.Item i : Report.build(dashboard, "grades", new Report.Range(schoolYearStart(today), today), today)) rows.add(0, gradeRow(i));
        Object average = dashboard.get("mediaGenerale");
        String text = average instanceof Double && !rows.isEmpty() ? String.format(java.util.Locale.ITALIAN, "%.2f", (Double) average) : "";
        return new Grades(text, rows, subjectAverages(rows));
    }

    /** Start of the school year as month and day, from the settings (PO, lpaladini1980/paladia#754); 1 September by default. */
    public static int yearStartMonth = 9, yearStartDay = 1;

    /** The latest start of the school year on or before today. */
    static LocalDate schoolYearStart(LocalDate today) {
        LocalDate start = startIn(today.getYear());
        return today.isBefore(start) ? startIn(today.getYear() - 1) : start;
    }

    private static LocalDate startIn(int year) {
        java.time.YearMonth ym = java.time.YearMonth.of(year, yearStartMonth);
        return ym.atDay(Math.min(yearStartDay, ym.lengthOfMonth()));
    }

    /** One entry per subject, in the order of its newest grade. Judgments are listed in the rows, never in the mean. */
    static List<SubjectAverage> subjectAverages(List<Row> rows) {
        Map<String, List<Row>> bySubject = new LinkedHashMap<>();
        for (Row r : rows) bySubject.computeIfAbsent(r.label, k -> new ArrayList<>()).add(r);
        List<SubjectAverage> result = new ArrayList<>();
        for (Map.Entry<String, List<Row>> e : bySubject.entrySet()) {
            double sum = 0;
            int count = 0;
            List<String> teachers = new ArrayList<>();
            for (Row r : e.getValue()) {
                Double mark = Marks.parse(r.value);
                if (mark != null) {
                    sum += mark;
                    count++;
                }
                if (!r.detail.isEmpty() && !teachers.contains(r.detail)) teachers.add(r.detail);
            }
            String mean = count == 0 ? "" : String.format(java.util.Locale.ITALIAN, "%.1f", sum / count);
            result.add(new SubjectAverage(e.getKey(), String.join(", ", teachers), mean, count));
        }
        return result;
    }

    /** «Voti», second tab: the notes first, then the absences, late entries and early exits of the school year. */
    public static List<Row> absences(Map<String, Object> dashboard, LocalDate today) {
        List<Row> rows = new ArrayList<>();
        Report.Range month = new Report.Range(schoolYearStart(today), today);  // the whole school year (PO, #754)
        for (Report.Item i : Report.build(dashboard, "absences", month, today)) rows.add(0, absenceRow(i));
        for (Report.Item i : Report.build(dashboard, "notes", month, today)) rows.add(0, new Row(day(i.day), NOTE, i.text, teacherName(i.subject), true));
        return rows;
    }

    /** «Bacheca»: every notice of the year, the soonest deadline first, then the newest. */
    public static List<Row> notices(Map<String, Object> dashboard, LocalDate today) {
        List<Report.Item> notices = Report.build(dashboard, "notices", new Report.Range(today.minusDays(365), today), today);
        notices.sort((a, b) -> {
            String da = noticeDeadline(a), db = noticeDeadline(b);
            if (!da.equals(db)) {
                if (da.isEmpty()) return 1;
                if (db.isEmpty()) return -1;
                return da.compareTo(db);
            }
            return b.day.compareTo(a.day);
        });
        List<Row> rows = new ArrayList<>();
        for (Report.Item i : notices) rows.add(noticeRow(i));
        return rows;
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

        /** "gio 7/1, 10:00-11:00": the line of a slot or a booking. */
        public String when() {
            String d = date.length() >= 10 ? day(date.substring(0, 10)) : date;
            return time.isEmpty() ? d : d + ", " + time;
        }

        /** "Anna Rossi, Sede". */
        public String who() {
            return place.isEmpty() ? teacher : teacher + ", " + place;
        }
    }

    /** The free slots grouped by teacher (alphabetical), each teacher's slots by date. */
    public static Map<String, List<Meeting>> byTeacher(List<Meeting> slots) {
        Map<String, List<Meeting>> out = new TreeMap<>();
        for (Meeting m : slots) out.computeIfAbsent(m.teacher, t -> new ArrayList<>()).add(m);
        for (List<Meeting> list : out.values()) list.sort((a, b) -> a.date.compareTo(b.date));
        return out;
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
}
