package com.chaosstream.speech;

import com.chaosstream.GameContext;
import com.chaosstream.npc.NPCManager;
import com.chaosstream.npc.WorkerNPC;
import com.chaosstream.npc.entity.CustomWorkerEntity;
import com.chaosstream.safety.StreamSafetyConfig;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * MZ14: Sprechblasen über NPCs – kurze Sprüche zu Ereignissen und !say. Nur Server-Thread.
 * Die Blase selbst ist ein synchronisierter Text an der Entity (Client-Renderer).
 */
public final class SpeechManager {
    /** Ereignisse mit eigenen Sprüchen */
    public enum Line {
        COMBAT("Für das Dorf!", "Los geht's!", "Komm nur her!", "Nicht an mir vorbei!", "Feind gesichtet!"),
        RESCUE("Ich lebe wieder!", "Danke für die Rettung!", "Das war knapp!", "Zurück im Dienst!"),
        HEALED("Puh, danke!", "Das war knapp!", "Du rettest mich!", "Schon besser!"),
        LEVELUP("Level up!", "Ich werde stärker!", "Schaut mal her!", "Übung macht den Meister!"),
        DEATH("Rächt mich!", "Sagt dem Chat Tschüss …", "Ich komme wieder!", "Autsch …");

        private final String[] quotes;

        Line(String... quotes) {
            this.quotes = quotes;
        }
    }

    /** Anzeigedauer in Ticks: Sprüche 3 s, !say 6 s */
    private static final int EVENT_TICKS = 60;
    private static final int SAY_TICKS = 120;
    /** Kampf-/Heil-Sprüche je NPC höchstens alle 30 s, sonst redet in Wellen jeder dauernd */
    private static final long QUIET_MS = 30_000;
    private static final Random RANDOM = new Random();

    private final Map<UUID, Long> lastChatter = new HashMap<>();
    private final Map<String, Long> lastSay = new HashMap<>();

    private SpeechManager() {
    }

    public static SpeechManager getInstance() {
        return GameContext.get(SpeechManager.class, SpeechManager::new);
    }

    /** Ereignis-Spruch. Level-Up, Tod und Rettung kommen immer, der Rest ist gedrosselt. */
    public void event(CustomWorkerEntity entity, Line line) {
        if (entity == null) return;
        if (line == Line.COMBAT || line == Line.HEALED) {
            // !say nicht überschreiben
            if (entity.isSpeaking()) return;
            long now = System.currentTimeMillis();
            Long last = lastChatter.get(entity.getUuid());
            if (last != null && now - last < QUIET_MS) return;
            lastChatter.put(entity.getUuid(), now);
        }
        entity.say(line.quotes[RANDOM.nextInt(line.quotes.length)], EVENT_TICKS);
    }

    /** @param reason null = gesagt, sonst Grund-Code; {@code message} ist der Chat-Text */
    public record SayResult(String reason, String message) {
    }

    /** !say eines Zuschauers: Filter und Cooldown je Zuschauer. */
    public SayResult say(String viewer, String raw) {
        StreamSafetyConfig cfg = StreamSafetyConfig.get();
        if (!cfg.sayEnabled) return new SayResult("disabled", "!say ist gerade ausgeschaltet.");

        NPCManager npcs = NPCManager.getInstance();
        WorkerNPC worker = npcs.getWorkerByViewerName(viewer);
        CustomWorkerEntity entity = worker == null ? null : npcs.getEntityByWorkerUUID(worker.getUuid());
        if (entity == null || !entity.isAlive()) {
            return new SayResult("no_npc", "Dein NPC ist gerade nicht im Dorf.");
        }

        SpeechFilter.Result filtered = SpeechFilter.check(raw, cfg.sayMaxLength, cfg.sayBlockedWords);
        if (!filtered.ok()) {
            return new SayResult(filtered.reason(), switch (filtered.reason()) {
                case "link" -> "Links sind bei !say nicht erlaubt.";
                case "blocked_word" -> "Das sagt dein NPC lieber nicht.";
                default -> "Bitte !say <Text>.";
            });
        }

        String key = viewer.toLowerCase(Locale.ROOT);
        long now = System.currentTimeMillis();
        long wait = lastSay.getOrDefault(key, 0L) + cfg.sayCooldownSeconds * 1000L - now;
        if (wait > 0) {
            return new SayResult("cooldown", "Noch " + (wait + 999) / 1000 + " s bis zum nächsten !say.");
        }
        lastSay.put(key, now);
        entity.say(filtered.text(), SAY_TICKS);
        // Text nicht zurückgeben: sonst wiederholt der Bot im Chat alles, was durchrutscht
        return new SayResult(null, "Dein NPC hat gesprochen.");
    }

    /** Standard-Sperrliste; wird in chaos-safety.json (say_blocked_words) angepasst. */
    public static List<String> defaultBlockedWords() {
        return List.of("nigger", "nigga", "neger", "kanake", "schwuchtel", "faggot", "retard", "hurensohn",
            "fotze", "wichser", "schlampe", "nutte", "fick", "fuck", "bitch", "cunt", "hitler", "sieg heil",
            "nazi", "vergewaltig", "kys", "bring dich um");
    }
}
