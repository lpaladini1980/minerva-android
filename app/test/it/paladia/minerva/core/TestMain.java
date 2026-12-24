package it.paladia.minerva.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tests of the app's core on a plain JVM (no JUnit: the app is built without Gradle). Run with ./test.sh.
 * The fixtures (fixtures/) are shared with the Python client: both clients must give the same report.
 */
public final class TestMain {
    static int failures = 0;
    static int checks = 0;
    static Path fixtures;

    static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            failures++;
            System.out.println("FAIL: " + what);
        }
    }

    static void equal(Object expected, Object actual, String what) {
        check(expected == null ? actual == null : expected.equals(actual), what + ": expected <" + expected + "> got <" + actual + ">");
    }

    static String fixture(String name) throws IOException {
        return new String(Files.readAllBytes(fixtures.resolve(name)), StandardCharsets.UTF_8);
    }

    public static void main(String[] args) throws Exception {
        fixtures = Paths.get(args.length > 0 ? args[0] : "fixtures");
        testJson();
        testExpectedReport();
        testDefaultRanges();
        testHelpers();
        testKnownCalls();
        testLogin();
        testCompletedLogin();
        testCards();
        testMarks();
        testSubjectAverages();
        testRealShapedNote();
        testColloqui();
        testMeetingGroups();
        testBookAndCancel();
        testAcknowledge();
        testLinks();
        testColors();
        testMessages();
        System.out.println(checks + " checks, " + failures + " failures");
        if (failures > 0) System.exit(1);
    }

    static void testJson() {
        Map<String, Object> m = Json.obj(Json.parse("{\"a\": [1, 2.5, \"x\\n\\u00e8\"], \"b\": {\"c\": null, \"d\": true}}"));
        equal(Arrays.asList(1.0, 2.5, "x\nè"), m.get("a"), "json array");
        check(Json.obj(m, "b").containsKey("c") && Json.obj(m, "b").get("c") == null, "json null");
        equal(Boolean.TRUE, Json.obj(m, "b").get("d"), "json bool");
        equal("\"a\\\"b\\n\"", Json.quote("a\"b\n"), "json quote");
        boolean failed = false;
        try {
            Json.parse("{\"a\": }");
        } catch (IllegalArgumentException e) {
            failed = true;
        }
        check(failed, "json rejects bad input");
    }

    static void testExpectedReport() throws IOException {
        Map<String, Object> dashboard = Argo.unwrapDashboard(Json.parse(fixture("dashboard.json")));
        Map<String, Object> expected = Json.obj(Json.parse(fixture("expected_report.json")));
        LocalDate from = LocalDate.parse(Json.str(expected, "from")), to = LocalDate.parse(Json.str(expected, "to"));
        LocalDate today = LocalDate.parse(Json.str(expected, "today"));
        Map<String, Object> sections = Json.obj(expected, "sections");
        for (String section : Report.SECTIONS) {
            List<Object> want = Json.list(sections, section);
            List<Report.Item> got = Report.build(dashboard, section, new Report.Range(from, to), today);
            equal(want.size(), got.size(), section + " count");
            for (int i = 0; i < Math.min(want.size(), got.size()); i++) {
                Map<String, Object> w = Json.obj(want.get(i));
                Report.Item g = got.get(i);
                equal(Json.str(w, "day"), g.day, section + "[" + i + "].day");
                equal(Json.str(w, "section"), g.section, section + "[" + i + "].section");
                equal(Json.str(w, "subject"), g.subject, section + "[" + i + "].subject");
                equal(Json.str(w, "text"), g.text, section + "[" + i + "].text");
            }
        }
    }

    static void testDefaultRanges() {
        Map<String, Report.Range> monday = Report.defaultRanges(LocalDate.of(2026, 10, 5));
        equal(LocalDate.of(2026, 10, 11), monday.get("homework").end, "homework range on Monday");
        equal(LocalDate.of(2026, 9, 29), monday.get("grades").start, "grades range");
        equal(LocalDate.of(2026, 10, 18), Report.defaultRanges(LocalDate.of(2026, 10, 9)).get("homework").end, "homework range on Friday");
    }

    static void testHelpers() {
        equal("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", Argo.pkceChallenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"), "PKCE RFC 7636");
        equal("a b c", Report.collapse("  a\n b  c  "), "collapse whitespace");
        equal("CH1", Argo.queryParam("https://x/y?a=1&login_challenge=CH1", "login_challenge"), "query param");
        Argo.Profile p = new Argo.Profile("t", "c", new LinkedHashMap<>());
        p.firstName = "BIANCA MARIA";
        equal("Bianca Maria", p.displayName(), "display name");
    }

    static void testColloqui() throws IOException {
        Map<String, Object> data = Json.obj(Json.obj(Json.parse(fixture("ricevimenti.json"))), "data");
        LocalDate today = LocalDate.of(2026, 10, 5);
        equal(0, Cards.bookings(null, today).size(), "no ricevimenti, no bookings");
        equal(0, Cards.bookings(data, LocalDate.of(2026, 10, 20)).size(), "past bookings dropped");
        List<Cards.Meeting> mine = Cards.bookings(data, today);
        equal(1, mine.size(), "one booking: the one with flgAnnullato is left out");
        equal("PREN1", mine.get(0).pk, "booking keeps its pk, to cancel it");
        equal("mer 14/10 · Anna Rossi · 15:00-17:00 · Sede", mine.get(0).describe(), "confirmation names the meeting");
        List<Cards.Meeting> free = Cards.freeSlots(data, today);
        equal(1, free.size(), "free slots: not mine, not full");
        equal("SLOT2", free.get(0).pk, "free slot pk");
        equal("Luca Bianchi", free.get(0).teacher, "free slot teacher");
        equal(0, Cards.freeSlots(data, LocalDate.of(2026, 10, 15)).size(), "booking window closed");
        equal(0, Cards.freeSlots(data, LocalDate.of(2026, 9, 20)).size(), "booking window not open yet");
        equal("G1", Json.str(Cards.parent(data), "pk"), "the parent who books");
    }

    /** «Presa visione» sends DidUp's body with presaVisione S to the captured call. */
    static void testAcknowledge() throws IOException {
        List<String[]> sent = new ArrayList<>();
        Argo argo = new Argo("s", "u", "p", (m, u, h, b) -> {
            sent.add(new String[]{u, new String(b, StandardCharsets.UTF_8)});
            return new Http.Response(200, new LinkedHashMap<>(),
                    "{\"success\":true,\"msg\":\"\",\"data\":{\"success\":true,\"message\":\"ok\"},\"value\":0}".getBytes(StandardCharsets.UTF_8));
        });
        argo.acknowledge(new Argo.Profile("t", "c", new LinkedHashMap<>()), "SCHEDA1", "MSG1");
        equal(Argo.API_BASE + "famiglia/presavisioneadesione", sent.get(0)[0], "acknowledge call");
        Map<String, Object> body = Json.obj(Json.parse(sent.get(0)[1]));
        equal("MSG1", Json.str(body, "prgMessaggio"), "acknowledge message");
        equal("S", Json.str(body, "presaVisione"), "acknowledge flag");
        equal("SCHEDA1", Json.str(body, "pkScheda"), "acknowledge scheda");

        List<String> urls = new ArrayList<>();
        Argo files = new Argo("s", "u", "p", (m, u, h, b) -> {
            urls.add(m + " " + u);
            String answer = u.endsWith("downloadallegatobacheca") ? "{\"success\":true,\"url\":\"https://files.example/a.pdf\"}" : "%PDF";
            return new Http.Response(200, new LinkedHashMap<>(), answer.getBytes(StandardCharsets.UTF_8));
        });
        files.downloadAttachment(new Argo.Profile("t", "c", new LinkedHashMap<>()), "SCHEDA1", "ATT1");
        equal(Arrays.asList("POST " + Argo.API_BASE + "famiglia/downloadallegatobacheca", "GET https://files.example/a.pdf"), urls,
                "attachment: Argo's call, then the file");
    }

    /** Booking and cancelling send DidUp's bodies to the two write calls, and a refusal from Argo is an error. */
    static void testBookAndCancel() throws IOException {
        Map<String, Object> data = Json.obj(Json.obj(Json.parse(fixture("ricevimenti.json"))), "data");
        List<String[]> sent = new ArrayList<>();
        String[] answer = {"{\"success\":true,\"data\":{\"success\":true,\"message\":\"ok\",\"value\":0},\"value\":0}"};
        Argo argo = new Argo("s", "u", "p", (m, u, h, b) -> {
            sent.add(new String[]{m, u, b == null ? "" : new String(b, StandardCharsets.UTF_8)});
            return new Http.Response(200, new LinkedHashMap<>(), answer[0].getBytes(StandardCharsets.UTF_8));
        });
        Argo.Profile p = new Argo.Profile("t", "c", new LinkedHashMap<>());
        argo.book(p, "SLOT2", Cards.parent(data));
        equal(Argo.API_BASE + "ricevimento/aggiungi", sent.get(0)[1], "book call");
        Map<String, Object> body = Json.obj(Json.parse(sent.get(0)[2]));
        equal("SLOT2", Json.str(body, "pkDisponibilita"), "book slot");
        equal("G1", Json.str(body, "pkMittente"), "book parent");
        equal("parent@example.org", Json.str(body, "email"), "book email");
        equal("0000000000", Json.str(body, "telefono"), "book phone");
        argo.cancel(p, "PREN1");
        equal(Argo.API_BASE + "ricevimento/eliminaprenotazione", sent.get(1)[1], "cancel call");
        equal("PREN1", Json.str(Json.obj(Json.parse(sent.get(1)[2])), "pkPrenotazione"), "cancel booking pk");
        answer[0] = "{\"success\":true,\"data\":{\"success\":false,\"message\":\"Posti esauriti\",\"value\":1},\"value\":1}";
        String error = "";
        try {
            argo.book(p, "SLOT2", Cards.parent(data));
        } catch (IOException e) {
            error = e.getMessage();
        }
        equal("Prenotazione non riuscita: Posti esauriti", error, "Argo's refusal is shown");
    }

    static void testKnownCalls() {
        equal(new java.util.HashSet<>(Arrays.asList("POST login", "GET profilo", "POST dashboard/dashboard",
                "POST ricevimento/load", "POST ricevimento/aggiungi", "POST ricevimento/eliminaprenotazione", "POST famiglia/presavisioneadesione", "POST famiglia/downloadallegatobacheca")), Argo.KNOWN_CALLS,
                "allowlist");
        List<String> sent = new ArrayList<>();
        Argo argo = new Argo("s", "u", "p", (m, u, h, b) -> {
            sent.add(u);
            return new Http.Response(200, new LinkedHashMap<>(), new byte[0]);
        });
        for (String[] call : new String[][]{{"POST", "presavisionebachecanuova"}, {"POST", "adesione"}, {"POST", "rimuoviprofilo"},
                {"POST", "downloadallegatobacheca"}, {"GET", "login"}, {"POST", "profilo"}}) {
            boolean refused = false;
            try {
                argo.api(call[0], call[1], null, null);
            } catch (IOException e) {
                refused = e.getMessage().startsWith("Refused");
            }
            check(refused, "refused " + call[0] + " " + call[1]);
        }
        check(sent.isEmpty(), "nothing sent for refused calls");
    }

    static String joined(List<Cards.Row> rows) {
        List<String> t = new ArrayList<>();
        for (Cards.Row r : rows) t.add(r.main);
        return String.join("|", t);
    }

    static void testCards() throws IOException {
        // Same fixture plus a task due today: it must show up in neither «Oggi» nor the agenda.
        String withToday = fixture("dashboard.json").replace("\"dataConsegna\": \"2026-10-07\"}",
                "\"dataConsegna\": \"2026-10-07\"}, {\"compito\": \"Ripassare le formule\", \"dataConsegna\": \"2026-10-05\"}");
        Map<String, Object> d = Argo.unwrapDashboard(Json.parse(withToday));
        LocalDate monday = LocalDate.of(2026, 10, 5);
        equal(1, Cards.unread(d).size(), "only the unread notice is signed");
        equal("MSG1", Cards.unread(d).get(0).pk, "unread notice pk");
        equal("ATT1", Cards.unread(d).get(0).attachment, "its first attachment, downloaded before signing");
        equal("2026-10-10", Cards.noticeDeadline(new Report.Item("2026-10-01", "notices", "X", "Avviso (deadline 2026-10-10)")), "deadline parsed");
        equal("", Cards.noticeDeadline(new Report.Item("2026-10-01", "notices", "X", "Avviso senza scadenza")), "no deadline");
        equal("Prof.ssa Bianchi Anna", Cards.teacherName("(Prof.ssa BIANCHI ANNA)"), "teacher names are title-cased without brackets");

        Cards.Today today = Cards.today(d, monday);
        equal("Domani, martedì 6", today.title, "Oggi title");
        equal("domani", today.when, "Oggi: tomorrow");
        equal(1, today.toSignTotal, "one notice to sign");
        check(today.consent, "the notice to sign is also an adesione");
        Cards.Row sign = today.toSign.get(0);
        equal("Uscita didattica al museo - Dirigente", sign.main, "to sign text");
        equal("entro sab 10/10 · presa visione · adesione", sign.detail, "to sign tags");
        check(sign.alert, "to sign is an alert");
        equal(2, today.attention.size(), "absence to justify and note, read-only; a justified one stays out even with daGiustificare (#753)");
        equal(Cards.NOTE, today.attention.get(0).label, "note first");
        equal("Interrogazione di storia|Leggere il capitolo 3", joined(today.tomorrow), "tomorrow: tests first, then homework");
        equal("Interrogazione · 09:00-10:00", today.tomorrow.get(0).chip, "test chip with its hours");
        equal("Prof. Neri Paolo", today.tomorrow.get(0).detail, "test teacher");
        equal("Italiano", today.tomorrow.get(1).label, "tomorrow subject");
        equal("Prof.ssa Bianchi Anna · assegnati lun 5/10", today.tomorrow.get(1).detail, "tomorrow detail");

        Cards.Today friday = Cards.today(new LinkedHashMap<>(), LocalDate.of(2026, 10, 9));
        equal("Lunedì 12", friday.title, "Friday looks at Monday");
        equal("lunedì", friday.when, "Oggi: Monday");
        equal(0, friday.toSignTotal + friday.attention.size() + friday.tomorrow.size(), "an empty register has nothing to do");

        List<Cards.AgendaDay> agenda = Cards.agenda(d, monday);
        equal(3, agenda.size(), "agenda days from tomorrow");
        equal("Domani, martedì 6", agenda.get(0).title, "agenda first day");
        equal("Interrogazione di storia|Leggere il capitolo 3", joined(agenda.get(0).rows), "agenda: tests before homework");
        equal("Mercoledì 7", agenda.get(1).title, "agenda second day");
        equal("Esercizi 4-10 pag. 120", agenda.get(1).rows.get(0).main, "agenda homework");
        equal("Venerdì 9", agenda.get(2).title, "agenda third day");
        equal("Verifica", agenda.get(2).rows.get(0).chip, "agenda test without hours");
        equal(0, Cards.agenda(new LinkedHashMap<>(), monday).size(), "empty agenda");

        Cards.Grades grades = Cards.grades(d, monday);
        equal("7,25", grades.average, "general average");
        equal(3, grades.rows.size(), "grades of the last 30 days");
        Cards.Row newest = grades.rows.get(0);
        equal("6½", newest.value, "newest grade first");
        equal("Storia", newest.label, "grade subject");
        equal("Voto", newest.main, "grade without a test name");
        equal("Prof. Neri Paolo", newest.detail, "grade teacher");
        equal("Studiare le date", newest.comment, "grade comment");
        equal("Verifica frazioni", grades.rows.get(1).main, "grade test name");
        equal("", Cards.grades(new LinkedHashMap<>(), monday).average, "no average without grades");

        List<Cards.Row> absences = Cards.absences(d, monday);
        equal(3, absences.size(), "absences and notes");
        equal(Cards.NOTE, absences.get(0).label, "note first");
        equal("Assenza; da giustificare", absences.get(1).detail, "absence to justify");
        check(absences.get(1).alert && !absences.get(2).alert, "only the absence to justify is an alert");

        List<Cards.Row> notices = Cards.notices(d, monday);
        equal(3, notices.size(), "every notice of the year");
        equal("Uscita didattica al museo - Dirigente", notices.get(0).main, "notice with the soonest deadline first");
        check(Cards.hasConsent(notices) && !Cards.hasConsent(notices.subList(1, 3)), "adesione detected");
    }

    static void testMeetingGroups() {
        Cards.Meeting b2 = new Cards.Meeting("B2", "2026-10-21T00:00:00", "Bianchi Luca", "10:00-10:10", "", 0, 2);
        Cards.Meeting b1 = new Cards.Meeting("B1", "2026-10-14T00:00:00", "Bianchi Luca", "10:00-10:10", "", 0, 2);
        Cards.Meeting a1 = new Cards.Meeting("A1", "2026-10-30T00:00:00", "Alberti Sara", "11:00-11:10", "", 0, 2);
        Map<String, List<Cards.Meeting>> groups = Cards.byTeacher(Arrays.asList(b2, a1, b1));
        equal("[Alberti Sara, Bianchi Luca]", groups.keySet().toString(), "teachers in alphabetical order");
        equal("B1", groups.get("Bianchi Luca").get(0).pk, "a teacher's slots by date");
        equal("mer 14/10, 10:00-10:10", b1.when(), "slot line");
        equal("Bianchi Luca", b1.who(), "slot teacher without a place");
        equal(2, groups.get("Bianchi Luca").size(), "a teacher's slots stay together");
    }

    static void testCompletedLogin() throws IOException {
        String page = "https://www.portaleargo.it/auth/sso/consent/?consent_challenge=TEST";
        String next = Argo.OAUTH_AUTH_URL + "?consent_verifier=TEST&state=S";
        String html = "<a href=\"" + next.replace("&", "&amp;") + "\" data-auth-app-redirect>Continue</a>";
        equal(next, Argo.completedLoginRedirect(page, html), "HTML continuation decodes escaped query parameters");
        equal(next, Argo.completedLoginRedirect(page, "<a data-auth-app-redirect='' href='" + next + "'>Continue</a>"),
                "HTML continuation supports attribute order and single quotes");
        equal(null, Argo.completedLoginRedirect("https://evil.test/auth/sso/consent/", html), "reject untrusted source");
        for (String target : Arrays.asList("https://evil.test/oauth2/auth", "http://auth.portaleargo.it/oauth2/auth",
                "https://auth.portaleargo.it/other", "javascript:alert(1)", "https://auth.portaleargo.it@evil.test/oauth2/auth")) {
            equal(null, Argo.completedLoginRedirect(page, "<a data-auth-app-redirect href='" + target + "'>Continue</a>"),
                    "reject untrusted continuation");
        }
        equal(null, Argo.completedLoginRedirect(page, "<a href='" + next + "'>Continue</a>"), "require continuation marker");
        equal(null, Argo.completedLoginRedirect(page, "<html>Login failed</html>"), "missing link fails closed");

        List<String> cookies = new ArrayList<>();
        int[] calls = {0};
        Http.Transport fake = (method, url, headers, body) -> {
            int step = calls[0]++;
            Map<String, List<String>> h = new LinkedHashMap<>();
            cookies.add(headers.getOrDefault("cookie", "-"));
            if (step == 0) {
                h.put("location", List.of("https://www.portaleargo.it/auth/sso/login?login_challenge=CH"));
                h.put("set-cookie", List.of("a=1; Path=/"));
            } else if (step == 1) h.put("location", List.of(Argo.OAUTH_AUTH_URL + "?login_verifier=TEST"));
            else if (step == 2) {
                h.put("location", List.of(page));
                h.put("set-cookie", List.of("b=2; HttpOnly"));
            } else if (step == 3) {
                equal(page, url, "visit completed-login page");
                return new Http.Response(200, h, html.getBytes(StandardCharsets.UTF_8));
            } else if (step == 4) {
                equal(next, url, "follow HTML continuation");
                h.put("location", List.of(Argo.REDIRECT_URI + "?code=CODE42"));
            } else throw new IOException("Unexpected request");
            return new Http.Response(302, h, new byte[0]);
        };
        equal("CODE42", new Argo("SC00001", "parent.example", "fake", fake).authorizationCode("verifier"),
                "OAuth completes through HTML page");
        equal(5, calls[0], "no extra OAuth requests");
        equal("-", cookies.get(3), "no cookies on consent hop, as before");
        equal("a=1; b=2", cookies.get(4), "preserve cookies on final OAuth hop");
    }

    /** The whole login against a fake Argo: OAuth chain, app login, two profiles (one disabled is skipped), dashboard. */
    static void testLogin() throws IOException {
        List<String[]> calls = new ArrayList<>();
        Map<String, Map<String, String>> apiHeaders = new LinkedHashMap<>();
        Map<String, String> apiBodies = new LinkedHashMap<>();
        Http.Transport fake = (method, url, headers, body) -> {
            if (url.startsWith(Argo.API_BASE)) {
                apiHeaders.put(method + " " + url.substring(Argo.API_BASE.length()), headers);
                apiBodies.put(method + " " + url.substring(Argo.API_BASE.length()), body == null ? null : new String(body, StandardCharsets.UTF_8));
            }
            calls.add(new String[]{method, url, headers == null ? "" : headers.getOrDefault("cookie", "-"),
                    headers == null ? "" : headers.getOrDefault("x-auth-token", "")});
            Map<String, List<String>> h = new LinkedHashMap<>();
            String json = null;
            if (url.startsWith(Argo.OAUTH_AUTH_URL)) {
                h.put("location", List.of("https://www.portaleargo.it/auth/sso/login?login_challenge=CH1"));
                h.put("set-cookie", List.of("a=1; Path=/"));
            } else if (url.equals(Argo.SSO_LOGIN_URL)) {
                String form = new String(body, StandardCharsets.UTF_8);
                if (form.contains("password=s3cret%26%3D")) h.put("location", List.of("https://auth.portaleargo.it/hop1"));
            } else if (url.endsWith("/hop1")) {
                h.put("location", List.of("https://auth.portaleargo.it/hop2"));
                h.put("set-cookie", List.of("b=2; HttpOnly"));
            } else if (url.endsWith("/hop2")) h.put("location", List.of("https://auth.portaleargo.it/hop3"));
            else if (url.endsWith("/hop3")) h.put("location", List.of("it.argosoft.didup.famiglia.new://login-callback?code=CODE42&state=x"));
            else if (url.equals(Argo.OAUTH_TOKEN_URL)) json = "{\"access_token\":\"AT\",\"expires_in\":3600}";
            else if (url.equals(Argo.API_BASE + "login")) json = fixture("login.json");
            else if (url.equals(Argo.API_BASE + "profilo")) json = fixture(headers.get("x-auth-token").equals("token-alice") ? "profilo_alice.json" : "profilo_bianca.json");
            else if (url.equals(Argo.API_BASE + "dashboard/dashboard")) json = fixture("dashboard.json");
            int status = h.containsKey("location") ? 302 : json != null ? 200 : 404;
            return new Http.Response(status, h, json == null ? new byte[0] : json.getBytes(StandardCharsets.UTF_8));
        };
        Argo argo = new Argo("SC00001", "parent.example", "s3cret&=", fake);
        List<Argo.Profile> profiles = argo.login();
        equal(2, profiles.size(), "enabled profiles");
        equal("ALICE", profiles.get(0).firstName, "first student");
        equal("ROSSI BIANCA MARIA", profiles.get(1).fullName, "second student");
        for (String[] c : calls) check(!c[1].contains("appfamiglia") && !c[1].contains("itunes.apple.com"), "no legacy or third-party call: " + c[1]);
        equal("https://didattica.portaleargo.it/famiglia/api/", Argo.API_BASE, "Famiglia API host");
        equal("{}", apiBodies.get("POST login"), "login body is empty");
        Map<String, String> loginHeaders = apiHeaders.get("POST login");
        equal("Bearer AT", loginHeaders.get("authorization"), "bearer token");
        equal("WEB", loginHeaders.get("os-type"), "os-type header");
        equal(Argo.API_VERSION, loginHeaders.get("argo-client-version"), "client version header");
        equal("application/json", loginHeaders.get("content-type"), "content type with a body");
        check(!loginHeaders.containsKey("x-auth-token"), "no profile token on login");
        check(!apiHeaders.get("GET profilo").containsKey("content-type"), "no content type without a body");
        equal("SC00001", apiHeaders.get("GET profilo").get("x-cod-min"), "profile school code");
        Map<String, String> cookies = new LinkedHashMap<>();
        for (String[] c : calls) if (c[1].contains("/hop")) cookies.put(c[1].substring(c[1].lastIndexOf('/') + 1), c[2]);
        equal("a=1", cookies.get("hop1"), "cookies on hop 1");
        equal("-", cookies.get("hop2"), "no cookies on hop 2");
        equal("a=1; b=2", cookies.get("hop3"), "cookies on hop 3");
        Map<String, Object> d = argo.dashboard(profiles.get(1));
        equal(7.25, d.get("mediaGenerale"), "dashboard unwrapped");
        equal("token-bianca", calls.get(calls.size() - 1)[3], "dashboard uses the profile token");
        Map<String, Object> dashboardBody = Json.obj(Json.parse(apiBodies.get("POST dashboard/dashboard")));
        equal("2026-09-01 00:00:00.000", Json.str(dashboardBody, "dataultimoaggiornamento"), "dashboard since the school year start");
        equal("{\"votiGiornalieri\":true}", Json.str(dashboardBody, "opzioni"), "dashboard options of the profile");

        boolean failed = false;
        try {
            new Argo("SC00001", "parent.example", "wrong", fake).login();
        } catch (Argo.ArgoException e) {
            failed = e.getMessage().startsWith("SSO login failed");
        }
        check(failed, "wrong password fails");
    }

    static void testLinks() {
        List<Links.Link> l = Links.find("Esercizi su https://classroom.example.com/c/abc123. Poi www.esempio.it/scheda, fine");
        equal(2, l.size(), "two links");
        equal("https://classroom.example.com/c/abc123", l.get(0).url, "trailing full stop left out");
        equal("https://classroom.example.com/c/abc123".length(), l.get(0).end - l.get(0).start, "link span");
        equal("https://www.esempio.it/scheda", l.get(1).url, "www link gets https");
        equal(0, Links.find("Studiare pag. 12-15, es. 3 e 4").size(), "no link in plain text");
        equal(0, Links.find("Allegato: https://www.portaleargo.it/famiglia/api/x?id=1").size(), "Argo links stay plain");
        equal(0, Links.find("vedi HTTPS://didattica.PortaleArgo.it/a").size(), "Argo hosts in any case");
        equal("https://it.wikipedia.org/wiki/Prato_(Italia)", Links.find("(vedi https://it.wikipedia.org/wiki/Prato_(Italia))").get(0).url,
                "closing bracket of the link kept, of the sentence dropped");
        equal(0, Links.find(null).size(), "null text");
    }

    static void testColors() {
        for (boolean dark : new boolean[]{false, true}) {
            String mode = dark ? " dark" : " light";
            Colors.Palette p = Colors.fixedPalette(dark);
            for (int bg : new int[]{p.surface, p.container, p.containerHigh}) {
                atLeast(p.onSurface, bg, "text on surface" + mode);
                atLeast(p.onSurfaceVariant, bg, "detail text on surface" + mode);
            }
            atLeast(p.onErrorContainer, p.errorContainer, "text on error container" + mode);
            for (int child = 0; child < 4; child++) {
                Colors.Accent a = Colors.fixedAccent(child, dark);
                String who = " of child " + child + mode;
                atLeast(a.onAccent, a.accent, "label on accent" + who);
                atLeast(a.onContainer, a.container, "text on accent container" + who);
                atLeast(a.accent, p.container, "accent text on card" + who);
                atLeast(a.accent, p.surface, "accent text on window" + who);
            }
        }
        equal(21.0, Math.round(Colors.contrast(0xFF000000, 0xFFFFFFFF) * 10) / 10.0, "black on white");
        equal(0f, Colors.hue(0xFFFF0000), "hue of red");
        equal(120f, Colors.hue(0xFF00FF00), "hue of green");
        check(Colors.tellApart(0xFF006A60, 0xFF8B5000), "teal and orange tell apart");
        check(!Colors.tellApart(0xFF006A60, 0xFF00695C), "two teals look alike");
        check(!Colors.tellApart(0xFF808080, 0xFF8B5000), "a grey wallpaper colour gives the fixed pair");
        check(!Colors.tellApart(0xFFFF0000, 0xFFFF0060), "red and crimson are under 40 degrees");
        check(Colors.tellApart(0xFFFF0050, 0xFF00C8FF), "red and cyan tell apart");
        check(!Colors.tellApart(0xFFFF2000, 0xFFFF0028), "hue gap wraps around 360");
    }

    static void atLeast(int fg, int bg, String what) {
        double got = Colors.contrast(fg, bg);
        check(got >= 4.5, "contrast of " + what + ": " + got);
    }

    static void testMarks() {
        equal(7.25, Marks.parse("7+"), "plus is a quarter up");
        equal(6.75, Marks.parse("7-"), "minus is a quarter down");
        equal(6.5, Marks.parse("6½"), "half sign");
        equal(6.5, Marks.parse("6 1/2"), "half with a fraction");
        equal(6.5, Marks.parse("6/7"), "between two marks");
        equal(7.5, Marks.parse("7,5"), "decimal comma");
        equal(8.0, Marks.parse(" 8 "), "plain mark");
        check(Marks.parse("ottimo") == null, "a judgment is not a number");
        check(Marks.parse("") == null, "an empty mark is not a number");
        check(Marks.parse("11") == null, "above ten is not a mark");
    }

    static void testSubjectAverages() throws IOException {
        Cards.Grades grades = Cards.grades(Argo.unwrapDashboard(Json.parse(fixture("dashboard.json"))), LocalDate.of(2026, 10, 5));
        equal(2, grades.subjects.size(), "one entry per subject");
        equal("Storia", grades.subjects.get(0).subject, "subject of the newest grade first");
        equal("Prof. Neri Paolo", grades.subjects.get(0).teacher, "teacher of the subject");
        equal("6,5", grades.subjects.get(0).average, "mean of one grade");
        equal("8,5", grades.subjects.get(1).average, "mean of two grades");
        equal(2, grades.subjects.get(1).count, "count of grades");
        Cards.Grades later = Cards.grades(Argo.unwrapDashboard(Json.parse(fixture("dashboard.json"))), LocalDate.of(2026, 12, 20));
        equal(3, later.rows.size(), "the list shows every grade of the school year (#754)");
        equal("8,5", later.subjects.get(1).average, "the mean still counts every grade of the school year (#754)");
        equal(LocalDate.of(2026, 9, 1), Cards.schoolYearStart(LocalDate.of(2027, 2, 1)), "school year starts on 1 September");
        Cards.yearStartMonth = 9;
        Cards.yearStartDay = 15;
        equal(LocalDate.of(2025, 9, 15), Cards.schoolYearStart(LocalDate.of(2026, 9, 10)), "before the set start: last year's start");
        equal(LocalDate.of(2026, 9, 15), Cards.schoolYearStart(LocalDate.of(2026, 9, 15)), "on the set start: this year's");
        Cards.yearStartMonth = 9;
        Cards.yearStartDay = 1;
        List<Cards.Row> primary = new java.util.ArrayList<>();
        primary.add(new Cards.Row("lun 5/10", "Italiano", "Voto", "Maestra Gialli Rita", false, "", "ottimo", ""));
        primary.add(new Cards.Row("lun 5/10", "Italiano", "Voto", "Maestra Gialli Rita", false, "", "buono", ""));
        Cards.SubjectAverage onlyJudgments = Cards.subjectAverages(primary).get(0);
        equal("", onlyJudgments.average, "judgments only: no mean");
        equal(0, onlyJudgments.count, "judgments only: nothing counted");
        primary.add(new Cards.Row("lun 5/10", "Italiano", "Voto", "Maestra Gialli Rita", false, "", "7+", ""));
        primary.add(new Cards.Row("lun 5/10", "Italiano", "Voto", "Maestra Gialli Rita", false, "", "6/7", ""));
        Cards.SubjectAverage mixed = Cards.subjectAverages(primary).get(0);
        equal("6,9", mixed.average, "judgments listed but not averaged");
        equal(2, mixed.count, "only numbers counted");
    }

    static void testRealShapedNote() throws IOException {
        // Shaped like a real item: data and datGiorno empty, the date in datNota, the text in desNota (lpaladini1980/paladia#755).
        String shaped = fixture("dashboard.json").replace("{\"data\": \"2026-09-30\", \"docente\": \"(Prof.ssa GIALLI SARA)\", \"descrizione\": \"Disturba durante la lezione\"}",
                "{\"data\": \"\", \"datGiorno\": \"\", \"datNota\": \"2026-10-02\", \"oraNota\": \"10:15\", \"datEvento\": \"2026-10-02\","
                + " \"docente\": \"(Prof.ssa GIALLI SARA)\", \"desNota\": \"Chiacchiera durante la lezione\", \"descrizione\": \"\"}");
        Map<String, Object> d = Argo.unwrapDashboard(Json.parse(shaped));
        LocalDate monday = LocalDate.of(2026, 10, 5);
        List<Cards.Row> rows = Cards.absences(d, monday);
        equal(Cards.NOTE, rows.get(0).label, "note listed in Assenze e note");
        equal("Chiacchiera durante la lezione (10:15)", rows.get(0).main, "note text from desNota with the time");
        equal("ven 2/10", rows.get(0).day, "note date from datNota");
        equal(Cards.NOTE, Cards.today(d, monday).attention.get(0).label, "note shown in Oggi");
    }

    static void testMessages() {
        equal("Non riesco a raggiungere DidUp: controlla la connessione.", Messages.reason(new java.net.UnknownHostException("host")), "no network");
        equal("DidUp non accetta utente o password.", Messages.reason(new Argo.ArgoException("SSO login failed: wrong credentials (HTTP 200)")), "wrong password");
        equal("DidUp non risponde in questo momento.", Messages.reason(new Argo.ArgoException("GET profilo: HTTP 503")), "server error");
        equal("DidUp ha rifiutato la richiesta.", Messages.reason(new Argo.ArgoException("Prenotazione non riuscita: posti esauriti")), "refused write");
        equal("DidUp ha risposto in un modo che Minerva non conosce. Riprova più tardi.", Messages.reason(new IllegalStateException("x")), "unknown answer");
        check(!Messages.reason(new Argo.ArgoException("secret-token-123 HTTP 200")).contains("secret"), "exception text never shown");
    }
}
