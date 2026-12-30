package com.chaosstream.speech;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpeechFilterTest {
    private static SpeechFilter.Result check(String text) {
        return SpeechFilter.check(text, 40, SpeechManager.defaultBlockedWords());
    }

    @Test
    void laesstHarmlosenTextDurch() {
        assertEquals("Hallo Dorf, alles klar?", check("  Hallo   Dorf, alles klar?  ").text());
        assertTrue(check("Heiler, weniger Klasse!").ok()); // darf kein Sperrwort treffen
    }

    @Test
    void sperrtWoerterAuchVerschleiert() {
        for (String text : new String[] {"fuck", "FuUuck you", "f.u.c.k", "f u c k", "H1tler", "kys", "bring dich um",
            "fu.ck", "f.uck", "fu ck", "fùck", "ｆｕｃｋ", "fu\u0441k"}) {
            assertEquals("blocked_word", check(text).reason(), text);
        }
    }

    @Test
    void sperrtLinksUndLeeres() {
        assertEquals("link", check("guck https://x.y").reason());
        assertEquals("link", check("mein-shop . com").reason());
        assertEquals("link", check("t.me/x").reason());
        assertEquals("link", check("youtu.be/abc").reason());
        assertEquals("empty", check("§c§l   ").reason());
    }

    @Test
    void kuerztUndEntferntFarbcodes() {
        assertEquals("rot", check("§crot").text());
        String longText = check("abcde ".repeat(20)).text();
        assertTrue(longText.length() <= 40 && longText.endsWith("…"), longText);
    }
}
