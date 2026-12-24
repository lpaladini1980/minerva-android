package it.paladia.minerva.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Web links in the register's text (homework, reminders), so the app can make them tappable (lpaladini1980/paladia#598).
 * Links to Argo's own hosts are left out: opening one (an attachment download) could count as an acknowledgement,
 * which the app does only as a known call with a confirmation (lpaladini1980/paladia#742).
 */
public final class Links {
    private Links() {
    }

    /** One link: its position in the text and the address to open. */
    public static final class Link {
        public final int start;
        public final int end;
        public final String url;

        Link(int start, int end, String url) {
            this.start = start;
            this.end = end;
            this.url = url;
        }

        @Override
        public String toString() {
            return start + "-" + end + " " + url;
        }
    }

    private static final Pattern URL = Pattern.compile("(?i)\\b(?:https?://|www\\.)[^\\s<>\"]+");
    /** Punctuation that ends a sentence, not the link: «vedi https://x.it/a.» */
    private static final String TRAILING = ".,;:!?)]}'»\"";

    public static List<Link> find(String text) {
        List<Link> out = new ArrayList<>();
        if (text == null) return out;
        Matcher m = URL.matcher(text);
        while (m.find()) {
            int end = m.end();
            while (end > m.start() && TRAILING.indexOf(text.charAt(end - 1)) >= 0) {
                if (text.charAt(end - 1) == ')' && count(text, m.start(), end, '(') >= count(text, m.start(), end, ')')) break;
                end--;
            }
            String shown = text.substring(m.start(), end);
            String url = shown.toLowerCase(Locale.ROOT).startsWith("www.") ? "https://" + shown : shown;
            if (!isArgo(url)) out.add(new Link(m.start(), end, url));
        }
        return out;
    }

    private static int count(String text, int from, int to, char c) {
        int n = 0;
        for (int i = from; i < to; i++) if (text.charAt(i) == c) n++;
        return n;
    }

    static boolean isArgo(String url) {
        String rest = url.replaceFirst("(?i)^https?://", "");
        int cut = rest.length();
        for (char c : new char[] {'/', '?', '#', ':'}) {
            int i = rest.indexOf(c);
            if (i >= 0 && i < cut) cut = i;
        }
        String host = rest.substring(0, cut).toLowerCase(Locale.ROOT);
        return host.equals("portaleargo.it") || host.endsWith(".portaleargo.it")
                || host.equals("argosoft.it") || host.endsWith(".argosoft.it");
    }
}
