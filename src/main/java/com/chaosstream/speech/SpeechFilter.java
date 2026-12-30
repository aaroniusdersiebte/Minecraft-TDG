package com.chaosstream.speech;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * MZ14: Filter für !say. Erlaubt kurzen Klartext; Links, Sperrwörter (auch mit Leetspeak,
 * Trennzeichen oder gedehnten Buchstaben) und Steuer-/§-Codes kommen nicht durch.
 */
public final class SpeechFilter {
    private static final Pattern LINK = Pattern.compile(
        "(?i)(https?:|www\\.|\\b[a-z0-9-]{2,}\\s*(\\.|\\(dot\\)|\\[dot\\])\\s*(com|de|net|org|tv|gg|io|ly|me|ru|xyz)\\b)");

    /** @param text bereinigter Text, null wenn abgelehnt
     *  @param reason Grund-Code bei Ablehnung */
    public record Result(String text, String reason) {
        public boolean ok() {
            return reason == null;
        }
    }

    private SpeechFilter() {
    }

    public static Result check(String raw, int maxLength, List<String> blockedWords) {
        if (raw == null) return new Result(null, "empty");
        String text = raw.replaceAll("§.?", "")
            .replaceAll("[\\p{Cc}\\p{Cf}\\p{Co}\\p{Cn}]", " ")
            .replaceAll("\\s+", " ")
            .replaceAll("(.)\\1{3,}", "$1$1$1")
            .trim();
        if (text.isEmpty()) return new Result(null, "empty");
        if (LINK.matcher(text).find()) return new Result(null, "link");

        // Zweimal prüfen: je Wort und zusammengezogen, falls jemand "b ö s" schreibt
        String words = " " + normalize(text) + " ";
        String spelled = words.replaceAll("(?<= \\S) (?=\\S )", "");
        for (String blocked : blockedWords) {
            String needle = normalize(blocked);
            if (needle.isEmpty()) continue;
            Pattern pattern = stretched(needle);
            if (pattern.matcher(words).find() || pattern.matcher(spelled).find()) {
                return new Result(null, "blocked_word");
            }
        }

        if (text.length() > maxLength) text = text.substring(0, maxLength - 1).trim() + "…";
        return new Result(text, null);
    }

    /**
     * Sperrwort als Muster: jeder Buchstabe darf gedehnt sein, Doppelbuchstaben bleiben Pflicht
     * (sonst träfe ein Wort mit "gg" auch "weniger"). Bis 3 Zeichen nur als ganzes Wort.
     */
    private static Pattern stretched(String needle) {
        StringBuilder regex = new StringBuilder();
        for (int i = 0, end; i < needle.length(); i = end) {
            char c = needle.charAt(i);
            for (end = i + 1; end < needle.length() && needle.charAt(end) == c; end++) {
                // Lauf gleicher Zeichen zählen
            }
            regex.append(c == ' ' ? " *" : Pattern.quote(String.valueOf(c)) + "{" + (end - i) + ",}");
        }
        return Pattern.compile(needle.length() <= 3 ? "(?<= )" + regex + "(?= )" : regex.toString());
    }

    /** Kleinbuchstaben, Leetspeak aufgelöst, nur Buchstaben und einzelne Leerzeichen. */
    private static String normalize(String text) {
        String lower = text.toLowerCase(Locale.ROOT)
            .replace('0', 'o').replace('1', 'i').replace('3', 'e').replace('4', 'a')
            .replace('5', 's').replace('7', 't').replace('@', 'a').replace('$', 's')
            .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss");
        return lower.replaceAll("[^\\p{L} ]+", " ")
            .replaceAll(" +", " ")
            .trim();
    }
}
