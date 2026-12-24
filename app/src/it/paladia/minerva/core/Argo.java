package it.paladia.minerva.core;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Client for the Argo DidUp Famiglia API (unofficial, reverse-engineered): OAuth2 + PKCE following the SSO redirects
 * by hand, then on didattica.portaleargo.it the app login keeping every student profile, GET profilo for the name and
 * the start of the school year, POST dashboard/dashboard per profile.
 *
 * KNOWN CALLS ONLY: api() refuses anything outside KNOWN_CALLS before a byte is sent. Writes are allowed
 * (lpaladini1980/paladia#742, the PO lifted the read-only rule on 2026-12-24), but a call enters the set only once it
 * is captured from the official app, written down and tested; the app asks for a confirmation before every write.
 */
public final class Argo {
    public static final String API_BASE = "https://didattica.portaleargo.it/famiglia/api/";
    public static final String OAUTH_AUTH_URL = "https://auth.portaleargo.it/oauth2/auth";
    public static final String OAUTH_TOKEN_URL = "https://auth.portaleargo.it/oauth2/token";
    public static final String SSO_LOGIN_URL = "https://www.portaleargo.it/auth/sso/login";
    static final String CLIENT_ID = "72fd6dea-d0ab-4bb9-8eaa-3ac24c84886c";
    static final String REDIRECT_URI = "it.argosoft.didup.famiglia.new://login-callback";
    static final String SCOPES = "openid offline profile user.roles argo";
    static final String API_VERSION = "4.1.0";
    static final String FIRST_UPDATE = "2000-01-01 00:00:00.000";
    public static final Set<String> KNOWN_CALLS = new HashSet<>(Arrays.asList("POST login", "GET profilo", "POST dashboard/dashboard", "POST ricevimento/load",
            "POST ricevimento/aggiungi", "POST ricevimento/eliminaprenotazione", "POST famiglia/presavisioneadesione",
            "POST famiglia/downloadallegatobacheca"));

    private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    public static final class ArgoException extends IOException {
        public ArgoException(String message) {
            super(message);
        }
    }

    /** One student reachable from the account. */
    public static final class Profile {
        public final String token;
        public final String codMin;
        public final Map<String, Object> options;
        public String firstName = "";
        public String lastName = "";
        public String fullName = "";
        public String since = FIRST_UPDATE;

        Profile(String token, String codMin, Map<String, Object> options) {
            this.token = token;
            this.codMin = codMin;
            this.options = options;
        }

        /** "Alice" for "ROSSI ALICE": the first name with a capital initial, for the screen. */
        public String displayName() {
            String n = firstName.isEmpty() ? fullName : firstName;
            StringBuilder b = new StringBuilder();
            for (String w : n.toLowerCase(Locale.ITALIAN).split(" ")) {
                if (w.isEmpty()) continue;
                if (b.length() > 0) b.append(' ');
                b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
            }
            return b.toString();
        }
    }

    private final String school;
    private final String username;
    private final String password;
    private final Http.Transport http;
    String accessToken;
    private List<Profile> profiles = new ArrayList<>();   // of the last login, for sameProfile()

    public Argo(String school, String username, String password, Http.Transport http) {
        this.school = school;
        this.username = username;
        this.password = password;
        this.http = http;
    }

    // --- helpers ----------------------------------------------------------------------------------------------------

    static String randomString(int length) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < length; i++) b.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        return b.toString();
    }

    static String pkceChallenge(String verifier) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static String enc(String v) {
        try {
            return URLEncoder.encode(v, "UTF-8").replace("+", "%20");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    static String queryParam(String url, String name) {
        int q = url.indexOf('?');
        if (q < 0) return null;
        for (String pair : url.substring(q + 1).split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0 && pair.substring(0, eq).equals(name)) {
                try {
                    return URLDecoder.decode(pair.substring(eq + 1), "UTF-8");
                } catch (java.io.UnsupportedEncodingException e) {
                    throw new IllegalStateException(e);
                }
            }
        }
        return null;
    }

    static List<String> cookiePairs(Http.Response r) {
        List<String> pairs = new ArrayList<>();
        for (String v : r.all("set-cookie")) {
            String pair = v.split(";", 2)[0].trim();
            if (!pair.isEmpty()) pairs.add(pair);
        }
        return pairs;
    }

    static String form(String... kv) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < kv.length; i += 2) {
            if (b.length() > 0) b.append('&');
            b.append(enc(kv[i])).append('=').append(enc(kv[i + 1]));
        }
        return b.toString();
    }

    // --- OAuth ------------------------------------------------------------------------------------------------------

    public List<Profile> login() throws IOException {
        String verifier = randomString(43);
        String code = authorizationCode(verifier);
        exchangeCode(code, verifier);
        List<Profile> profiles = appLogin();
        for (Profile p : profiles) loadStudent(p);
        this.profiles = profiles;
        return profiles;
    }

    String authorizationUrl(String verifier) {
        return OAUTH_AUTH_URL + "?redirect_uri=" + enc(REDIRECT_URI) + "&client_id=" + CLIENT_ID + "&response_type=code&prompt=login"
                + "&state=" + randomString(22) + "&nonce=" + randomString(22) + "&scope=" + enc(SCOPES)
                + "&code_challenge=" + pkceChallenge(verifier) + "&code_challenge_method=S256";
    }

    String authorizationCode(String verifier) throws IOException {
        List<String> cookies = new ArrayList<>();
        Http.Response start = http.request("GET", authorizationUrl(verifier), new LinkedHashMap<>(), null);
        cookies.addAll(cookiePairs(start));
        String location = start.header("location");
        String challenge = location == null ? null : queryParam(location, "login_challenge");
        if (challenge == null) throw new ArgoException("OAuth start: no login_challenge (HTTP " + start.status + ")");

        Map<String, String> formHeaders = new LinkedHashMap<>();
        formHeaders.put("content-type", "application/x-www-form-urlencoded");
        String body = form("challenge", challenge, "client_id", CLIENT_ID, "prefill", "false", "famiglia_customer_code", school,
                "username", username, "password", password, "login", "true");
        Http.Response sso = http.request("POST", SSO_LOGIN_URL, formHeaders, body.getBytes(StandardCharsets.UTF_8));
        String url = sso.header("location");
        if (url == null) throw new ArgoException("SSO login failed: wrong credentials or changed flow (HTTP " + sso.status + ")");

        // Post-login redirect chain: cookies only on the 1st and 3rd hop, as the app does.
        boolean[] withCookies = {true, false, true};
        for (int hop = 1; hop <= 3; hop++) {
            Map<String, String> headers = new LinkedHashMap<>();
            if (withCookies[hop - 1]) headers.put("cookie", String.join("; ", cookies));
            Http.Response r = http.request("GET", url, headers, null);
            if (hop == 1) cookies.addAll(cookiePairs(r));
            String next = r.header("location");
            if (next == null && r.status == 200) next = completedLoginRedirect(url, r.text());
            url = next;
            if (url == null) throw new ArgoException("OAuth redirect chain broken at hop " + hop + " (HTTP " + r.status + ")");
        }
        String code = queryParam(url, "code");
        if (code == null) throw new ArgoException("OAuth: no code in the final redirect");
        return code;
    }

    /** Argo's completed-login page now uses an HTML link instead of an HTTP redirect.
     * Follow only its marked continuation link to the known HTTPS OAuth endpoint; never execute scripts.
     */
    static String completedLoginRedirect(String pageUrl, String html) {
        try {
            URI page = URI.create(pageUrl);
            if (!"https".equals(page.getScheme()) || !"www.portaleargo.it".equals(page.getRawAuthority())
                    || !("/auth/sso/consent/".equals(page.getPath()) || "/auth/sso/consent".equals(page.getPath()))) return null;
            Matcher anchors = Pattern.compile("<a\\b[^>]*>", Pattern.CASE_INSENSITIVE).matcher(html);
            Pattern marker = Pattern.compile("\\sdata-auth-app-redirect(?=\\s|=|/?>)", Pattern.CASE_INSENSITIVE);
            Pattern href = Pattern.compile("\\shref\\s*=\\s*(['\"])(.*?)\\1", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
            while (anchors.find()) {
                String anchor = anchors.group();
                if (!marker.matcher(anchor).find()) continue;
                Matcher link = href.matcher(anchor);
                if (!link.find()) continue;
                URI target = page.resolve(link.group(2).replace("&amp;", "&").replace("&#38;", "&").replace("&#x26;", "&"));
                if ("https".equals(target.getScheme()) && "auth.portaleargo.it".equals(target.getRawAuthority())
                        && "/oauth2/auth".equals(target.getPath())) return target.toString();
            }
        } catch (IllegalArgumentException ignored) {
            // Invalid HTML links fail through the usual OAuth error, without leaking tokens in URLs.
        }
        return null;
    }

    void exchangeCode(String code, String verifier) throws IOException {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("content-type", "application/x-www-form-urlencoded");
        String body = form("code", code, "grant_type", "authorization_code", "redirect_uri", REDIRECT_URI, "code_verifier", verifier,
                "client_id", CLIENT_ID);
        Map<String, Object> data = Json.obj(Json.parse(http.request("POST", OAUTH_TOKEN_URL, headers, body.getBytes(StandardCharsets.UTF_8)).text()));
        if (data.containsKey("error") || Json.str(data, "access_token").isEmpty()) {
            throw new ArgoException("OAuth token: " + (data.containsKey("error") ? data.get("error") : "no access_token"));
        }
        accessToken = Json.str(data, "access_token");
    }

    // --- app API ----------------------------------------------------------------------------------------------------

    Map<String, String> headers(Profile profile) {
        Map<String, String> h = new LinkedHashMap<>();
        h.put("accept", "application/json");
        h.put("argo-client-version", API_VERSION);
        h.put("os-type", "WEB");
        h.put("authorization", "Bearer " + accessToken);
        if (profile != null) {
            h.put("x-auth-token", profile.token);
            h.put("x-cod-min", profile.codMin);
        }
        return h;
    }

    public Object api(String method, String path, Profile profile, String jsonBody) throws IOException {
        if (!KNOWN_CALLS.contains(method + " " + path)) throw new ArgoException("Refused " + method + " " + path + ": not a known Argo call");
        byte[] body = jsonBody == null ? null : jsonBody.getBytes(StandardCharsets.UTF_8);
        Map<String, String> headers = headers(profile);
        if (body != null) headers.put("content-type", "application/json");
        Http.Response r = http.request(method, API_BASE + path, headers, body);
        if (r.status >= 400) throw new ArgoException(method + " " + path + ": HTTP " + r.status);
        Object data = r.body.length == 0 ? null : Json.parse(r.text());
        if (data instanceof Map && Boolean.FALSE.equals(Json.obj(data).get("success"))) {
            String msg = Json.str(Json.obj(data), "msg");
            throw new ArgoException(method + " " + path + ": " + (msg.isEmpty() ? "request failed" : msg));
        }
        return data;
    }

    List<Profile> appLogin() throws IOException {
        List<Object> entries = Json.list(Json.obj(api("POST", "login", null, "{}")), "data");
        if (entries.isEmpty()) throw new ArgoException("App login: no profile returned");
        List<Profile> profiles = new ArrayList<>();
        for (Object e : entries) {
            Map<String, Object> entry = Json.obj(e);
            if (Boolean.TRUE.equals(entry.get("profiloDisabilitato"))) continue;
            Map<String, Object> options = new LinkedHashMap<>();
            for (Object o : Json.list(entry, "opzioni")) {
                Map<String, Object> opt = Json.obj(o);
                if (opt.containsKey("chiave")) options.put(Json.str(opt, "chiave"), opt.get("valore"));
            }
            profiles.add(new Profile(Json.str(entry, "token"), Json.str(entry, "codMin"), options));
        }
        return profiles;
    }

    void loadStudent(Profile p) throws IOException {
        Map<String, Object> data = Json.obj(Json.obj(api("GET", "profilo", p, null)), "data");
        String yearStart = Json.str(Json.obj(data, "anno"), "dataInizio");
        if (yearStart.length() >= 10) p.since = yearStart.substring(0, 10) + " 00:00:00.000";
        Map<String, Object> student = Json.obj(data, "alunno");
        p.firstName = Json.str(student, "nome");
        p.lastName = Json.str(student, "cognome");
        String full = Json.str(student, "nominativo");
        p.fullName = full.isEmpty() ? (p.lastName + " " + p.firstName).trim() : full;
    }

    public Map<String, Object> dashboard(Profile p) throws IOException {
        StringBuilder options = new StringBuilder("{");
        for (Map.Entry<String, Object> o : p.options.entrySet()) {
            if (options.length() > 1) options.append(',');
            options.append(Json.quote(o.getKey())).append(':').append(o.getValue() == null ? "null" : o.getValue().toString());
        }
        options.append('}');
        String body = "{\"dataultimoaggiornamento\":" + Json.quote(p.since) + ",\"opzioni\":" + Json.quote(options.toString()) + "}";
        return unwrapDashboard(api("POST", "dashboard/dashboard", p, body));
    }

    /** The ricevimenti (parent-teacher meetings): slots and the family's bookings (a read).
     *  Needs the dashboard pk (pkScheda); returns the inner "data" object. */
    public Map<String, Object> ricevimenti(Profile p, String pkScheda) throws IOException {
        String body = "{\"pkScheda\":" + Json.quote(pkScheda) + "}";
        return Json.obj(Json.obj(api("POST", "ricevimento/load", p, body)), "data");
    }

    /** Books a ricevimento slot (a write, lpaladini1980/paladia#743): the slot's pk and the parent's pk, phone and email
     *  as ricevimento/load gives them in genitoreOAlunno, the body DidUp sends. Throws when Argo says no. */
    public void book(Profile p, String pkDisponibilita, Map<String, Object> parent) throws IOException {
        String body = "{\"pkDisponibilita\":" + Json.quote(pkDisponibilita) + ",\"pkMittente\":" + Json.quote(Json.str(parent, "pk"))
                + ",\"telefono\":" + Json.quote(Json.str(parent, "telefono")) + ",\"email\":" + Json.quote(Json.str(parent, "desEMail")) + "}";
        written("Prenotazione", api("POST", "ricevimento/aggiungi", p, body));
    }

    /** Cancels a booked ricevimento (a write, lpaladini1980/paladia#743) by the booking's pk. Throws when Argo says no. */
    public void cancel(Profile p, String pkPrenotazione) throws IOException {
        written("Annullamento", api("POST", "ricevimento/eliminaprenotazione", p, "{\"pkPrenotazione\":" + Json.quote(pkPrenotazione) + "}"));
    }

    /** Signs a notice for reading, «presa visione» (a write, lpaladini1980/paladia#746): the body DidUp sends, captured
     *  2026-12-24 with presaVisione "S". prgMessaggio is the notice's pk in the dashboard's bacheca, pkScheda the
     *  dashboard's pk. Consents (adesioni) are not sent: their value is not captured yet. */
    public void acknowledge(Profile p, String pkScheda, String prgMessaggio) throws IOException {
        String body = "{\"prgMessaggio\":" + Json.quote(prgMessaggio) + ",\"presaVisione\":\"S\",\"pkScheda\":" + Json.quote(pkScheda) + "}";
        written("Presa visione", api("POST", "famiglia/presavisioneadesione", p, body));
    }

    /** Downloads one attachment of a notice and throws the bytes away: Argo refuses a «presa visione» until at least
     *  one attachment was downloaded («è necessario scaricare almeno un allegato», 2026-12-24). The call DidUp sends,
     *  {uid, pkScheda}, answers {success, url}; the file is then fetched over HTTPS, kept only in memory and dropped. */
    public void downloadAttachment(Profile p, String pkScheda, String uid) throws IOException {
        Map<String, Object> m = Json.obj(api("POST", "famiglia/downloadallegatobacheca", p,
                "{\"uid\":" + Json.quote(uid) + ",\"pkScheda\":" + Json.quote(pkScheda) + "}"));
        String url = Json.str(m, "url");
        if (!url.startsWith("https://")) throw new ArgoException("Allegato: indirizzo non valido");
        Http.Response r = http.request("GET", url, new LinkedHashMap<>(), null);
        if (r.status >= 400) throw new ArgoException("Allegato: HTTP " + r.status);
    }

    /** After a fresh login, the profile of the same child as `old` (same school code and name); throws when gone. */
    public Profile sameProfile(Profile old) throws ArgoException {
        for (Profile p : profiles) if (p.codMin.equals(old.codMin) && p.displayName().equals(old.displayName())) return p;
        throw new ArgoException("Profilo di " + old.displayName() + " non trovato dopo il login");
    }

    /** A write answers {success, data: {success, message, value}}: both must be true, else Argo's message is the error. */
    static void written(String what, Object answer) throws ArgoException {
        Map<String, Object> m = Json.obj(answer);
        Map<String, Object> d = Json.obj(m, "data");
        if (Boolean.TRUE.equals(m.get("success")) && !Boolean.FALSE.equals(d.get("success"))) return;
        String msg = Json.str(d, "message");
        if (msg.isEmpty()) msg = Json.str(m, "message");
        throw new ArgoException(what + " non riuscita" + (msg.isEmpty() ? "" : ": " + msg));
    }

    /** Argo wraps the dashboard as {"data": {"dati": [{...}]}}. */
    static Map<String, Object> unwrapDashboard(Object data) {
        Map<String, Object> m = Json.obj(data);
        Object content = m.containsKey("data") ? m.get("data") : m;
        Map<String, Object> c = Json.obj(content);
        if (c.containsKey("dati")) {
            List<Object> items = Json.list(c, "dati");
            return items.isEmpty() ? new LinkedHashMap<>() : Json.obj(items.get(0));
        }
        return c;
    }
}
