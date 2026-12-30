package com.chaosstream.recap;

import com.google.gson.Gson;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * MO8: Baut aus dem Recap-Stand die HTML-Seite und den Discord-Text (reine Funktionen).
 * Namen sind Zuschauereingaben und werden je Ziel entschärft.
 */
public final class RecapRenderer {
    public static final int DISCORD_LIMIT = 2000;
    private static final int NAME_LIMIT = 40;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    private RecapRenderer() {}

    static final class Mvp {
        String name;
        int nights;
        int kills;
    }

    static final class Dead {
        String name;
        int count;
        boolean permanent;
    }

    /** Abschnitt der Seite; dieselben Daten zeichnet das Skript auf das Canvas. */
    private record Section(String heading, int[] weights, List<String> header, List<List<String>> rows) {}

    private record Page(String title, String sub, List<Section> sections) {}

    /** MVPs: Anzahl MVP-Nächte, dann Kills. */
    static List<Mvp> mvps(RecapState state) {
        Map<String, Mvp> byName = new LinkedHashMap<>();
        for (RecapState.Night night : state.nights) {
            if (night.mvpName == null) continue;
            Mvp mvp = byName.computeIfAbsent(night.mvpName.toLowerCase(Locale.ROOT), k -> new Mvp());
            mvp.name = clean(night.mvpName);
            mvp.nights++;
            mvp.kills += night.mvpKills;
        }
        List<Mvp> list = new ArrayList<>(byName.values());
        list.sort(Comparator.<Mvp>comparingInt(m -> m.nights).thenComparingInt(m -> m.kills).reversed());
        return list;
    }

    /** Gefallene je Name, häufigste zuerst. */
    static List<Dead> dead(RecapState state) {
        Map<String, Dead> byName = new LinkedHashMap<>();
        for (RecapState.Fallen f : state.fallen) {
            if (f.name == null) continue;
            Dead d = byName.computeIfAbsent(f.name.toLowerCase(Locale.ROOT), k -> new Dead());
            d.name = clean(f.name);
            d.count++;
            d.permanent |= f.permanent;
        }
        List<Dead> list = new ArrayList<>(byName.values());
        list.sort(Comparator.<Dead>comparingInt(d -> d.count).reversed());
        return list;
    }

    private static String summary(RecapState state) {
        long survived = state.nights.stream().filter(n -> n.survived).count();
        int kills = state.nights.stream().mapToInt(n -> n.kills).sum();
        long minutes = Math.max(0, state.lastActivity - state.startedAt) / 60_000;
        return "Dauer " + minutes / 60 + " h " + minutes % 60 + " min · Nächte überstanden " + survived
            + " · verloren " + (state.nights.size() - survived) + " · Kills " + kills
            + " · Gefallene " + state.fallen.size() + " · Wiederbelebt " + state.revives;
    }

    private static String title(RecapState state) {
        return "Stream-Recap " + DATE.format(Instant.ofEpochMilli(state.startedAt).atZone(ZoneId.systemDefault()));
    }

    private static String seasonText(RecapState.Season s) {
        return "Saison " + s.number + (s.won ? " gewonnen" : " verloren") + " (" + s.nights + " Nächte)";
    }

    private static String mvpText(RecapState.Night n) {
        return n.mvpName == null ? "-" : clean(n.mvpName) + " (" + n.mvpKills + ")";
    }

    // ===== HTML =====

    private static List<Section> sections(RecapState state) {
        List<Section> sections = new ArrayList<>();

        List<List<String>> nights = new ArrayList<>();
        for (RecapState.Night n : state.nights) {
            nights.add(List.of(String.valueOf(n.night), n.survived ? "überstanden" : "verloren",
                String.valueOf(n.kills), mvpText(n), String.valueOf(n.deaths),
                n.chaosStart + " → " + n.chaosEnd, n.coreHp + "/" + n.coreMax));
        }
        if (!nights.isEmpty()) {
            sections.add(new Section("Nächte", new int[]{6, 12, 7, 24, 9, 12, 11},
                List.of("Nacht", "Ergebnis", "Kills", "MVP", "Gefallen", "Chaos", "Kern"), nights));
        }

        List<List<String>> mvps = new ArrayList<>();
        for (Mvp m : mvps(state)) {
            mvps.add(List.of(m.name, String.valueOf(m.nights), String.valueOf(m.kills)));
        }
        if (!mvps.isEmpty()) {
            sections.add(new Section("Top-MVPs", new int[]{3, 1, 1},
                List.of("Name", "MVP-Nächte", "Kills"), mvps));
        }

        List<List<String>> dead = new ArrayList<>();
        for (Dead d : dead(state)) {
            dead.add(List.of((d.permanent ? "† " : "") + d.name, "×" + d.count));
        }
        if (!dead.isEmpty()) {
            sections.add(new Section("Gefallene († = endgültig)", new int[]{4, 1},
                List.of("Name", "Tode"), dead));
        }

        List<List<String>> seasons = new ArrayList<>();
        for (RecapState.Season s : state.seasonResults) {
            List<String> defenders = s.defenders == null ? List.of() : s.defenders;
            seasons.add(List.of(seasonText(s), ""));
            for (String defender : defenders) seasons.add(List.of("", clean(defender, 80)));
        }
        if (!seasons.isEmpty()) {
            sections.add(new Section("Saison", new int[]{1, 1}, List.of("Ergebnis", "Verteidiger"), seasons));
        }
        return sections;
    }

    public static String html(RecapState state) {
        Page page = new Page(title(state), summary(state), sections(state));
        StringBuilder body = new StringBuilder();
        for (Section s : page.sections()) {
            body.append("<h2>").append(escapeHtml(s.heading())).append("</h2>\n<table><tr>");
            for (String h : s.header()) body.append("<th>").append(escapeHtml(h)).append("</th>");
            body.append("</tr>\n");
            for (List<String> row : s.rows()) {
                body.append("<tr>");
                for (String cell : row) body.append("<td>").append(escapeHtml(cell)).append("</td>");
                body.append("</tr>\n");
            }
            body.append("</table>\n");
        }
        // Gson maskiert < > & standardmäßig als \\u003c usw. -> kein Ausbruch aus <script>
        String data = new Gson().toJson(page);
        return TEMPLATE
            .replace("%TITLE%", escapeHtml(page.title()))
            .replace("%SUB%", escapeHtml(page.sub()))
            .replace("%BODY%", body)
            .replace("%DATA%", data);
    }

    // ===== Discord =====

    public static String discord(RecapState state) {
        String text = "";
        for (int limit : new int[]{40, 25, 15, 10, 5, 3, 1, 0}) {
            text = discord(state, limit);
            if (text.length() <= DISCORD_LIMIT) return text;
        }
        return text.substring(0, DISCORD_LIMIT);
    }

    private static String discord(RecapState state, int limit) {
        StringBuilder out = new StringBuilder();
        out.append("**").append(title(state)).append("**\n").append(summary(state)).append('\n');

        List<String> lines = new ArrayList<>();
        for (RecapState.Season s : state.seasonResults) {
            lines.add((s.won ? "🏆 " : "💀 ") + seasonText(s));
        }
        list(out, "Saison", lines, limit);

        lines = new ArrayList<>();
        for (RecapState.Night n : state.nights) {
            lines.add("Nacht " + n.night + (n.survived ? "" : " (verloren)") + ": " + n.kills + " Kills, MVP "
                + (n.mvpName == null ? "-" : escapeMarkdown(n.mvpName) + " (" + n.mvpKills + ")")
                + ", " + n.deaths + " gefallen");
        }
        list(out, "Nächte", lines, limit);

        lines = new ArrayList<>();
        for (Mvp m : mvps(state)) {
            lines.add(escapeMarkdown(m.name) + " – " + m.nights + "× MVP, " + m.kills + " Kills");
        }
        list(out, "Top-MVPs", lines, Math.min(limit, 5));

        lines = new ArrayList<>();
        for (Dead d : dead(state)) {
            lines.add((d.permanent ? "† " : "") + escapeMarkdown(d.name) + " ×" + d.count);
        }
        list(out, "Gefallene", lines, limit);
        return out.toString();
    }

    private static void list(StringBuilder out, String heading, List<String> lines, int limit) {
        if (lines.isEmpty()) return;
        out.append("\n__").append(heading).append("__\n");
        int shown = Math.min(limit, lines.size());
        for (int i = 0; i < shown; i++) out.append(lines.get(i)).append('\n');
        if (shown < lines.size()) out.append("… und ").append(lines.size() - shown).append(" weitere\n");
    }

    // ===== Entschärfen =====

    private static String clean(String raw) {
        return clean(raw, NAME_LIMIT);
    }

    private static String clean(String raw, int max) {
        String s = raw.replaceAll("§.", "").replace("§", "").replaceAll("[\\p{Cntrl}\\u2028\\u2029]", " ");
        return s.length() > max ? s.substring(0, max) + "…" : s;
    }

    static String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("\"", "&quot;").replace("'", "&#39;");
    }

    /** Markdown maskieren; {@code @} und Links mit einem unsichtbaren Zeichen entschärfen. */
    static String escapeMarkdown(String s) {
        return clean(s).replaceAll("([\\\\*_~`|>#\\[\\]()<-])", "\\\\$1")
            .replace("@", "@\u200B")
            .replace("://", ":\u200B//");
    }

    private static final String TEMPLATE = """
        <!DOCTYPE html>
        <html lang="de">
        <head>
        <meta charset="UTF-8">
        <meta name="viewport" content="width=device-width, initial-scale=1.0">
        <title>%TITLE%</title>
        <style>
        body { font-family: 'Segoe UI', Tahoma, Geneva, Verdana, sans-serif; background: #0d0d18; color: #fff; margin: 0; padding: 24px; }
        main { max-width: 900px; margin: auto; background: linear-gradient(135deg, #000, #14142a); border: 2px solid rgba(255,215,0,.6); border-radius: 15px; padding: 24px; }
        h1 { color: #FFD700; margin: 0 0 4px; }
        h2 { color: #FFD700; font-size: 18px; margin: 24px 0 8px; }
        table { width: 100%; border-collapse: collapse; }
        th, td { text-align: left; padding: 6px 8px; border-bottom: 1px solid rgba(255,255,255,.1); }
        th { color: #aaa; font-weight: normal; }
        button { margin-top: 20px; padding: 10px 18px; font-size: 16px; border: 0; border-radius: 8px; background: #FFD700; color: #000; cursor: pointer; }
        </style>
        </head>
        <body>
        <main>
        <h1>%TITLE%</h1>
        <p>%SUB%</p>
        %BODY%
        <button id="png">Als PNG speichern</button>
        </main>
        <script>
        const data = %DATA%;
        const MAX_ROWS = 40, W = 900, PAD = 24, ROW = 26;
        function fit(g, text, width) {
          if (g.measureText(text).width <= width) return text;
          while (text && g.measureText(text + '…').width > width) text = text.slice(0, -1);
          return text + '…';
        }
        function draw(g, paint) {
          let y = PAD;
          const put = (text, x, color, font, width) => {
            g.font = font; g.fillStyle = color;
            if (paint) g.fillText(fit(g, text, width), x, y);
          };
          y += 28; put(data.title, PAD, '#FFD700', 'bold 28px Segoe UI, sans-serif', W - 2 * PAD);
          y += 28;
          const words = data.sub.split(' · ');
          let line = '';
          g.font = '16px Segoe UI, sans-serif';
          for (const word of words) {
            const next = line ? line + ' · ' + word : word;
            if (line && g.measureText(next).width > W - 2 * PAD) {
              put(line, PAD, '#ffffff', '16px Segoe UI, sans-serif', W - 2 * PAD);
              y += 22; line = word;
            } else line = next;
          }
          put(line, PAD, '#ffffff', '16px Segoe UI, sans-serif', W - 2 * PAD);
          for (const s of data.sections) {
            y += 42; put(s.heading, PAD, '#FFD700', 'bold 19px Segoe UI, sans-serif', W - 2 * PAD);
            const total = s.weights.reduce((a, b) => a + b, 0);
            const cells = (row, color) => {
              y += ROW;
              let x = PAD;
              row.forEach((cell, i) => {
                const width = (W - 2 * PAD) * s.weights[i] / total;
                put(cell, x, color, '15px Segoe UI, sans-serif', width - 8);
                x += width;
              });
            };
            cells(s.header, '#aaaaaa');
            s.rows.slice(0, MAX_ROWS).forEach(row => cells(row, '#ffffff'));
            if (s.rows.length > MAX_ROWS) {
              y += ROW; put('… und ' + (s.rows.length - MAX_ROWS) + ' weitere', PAD, '#aaaaaa', '15px Segoe UI, sans-serif', W);
            }
          }
          return y + PAD;
        }
        document.getElementById('png').onclick = () => {
          const canvas = document.createElement('canvas');
          canvas.width = W;
          canvas.height = draw(canvas.getContext('2d'), false);
          const g = canvas.getContext('2d');
          g.fillStyle = '#0d0d18';
          g.fillRect(0, 0, canvas.width, canvas.height);
          draw(g, true);
          canvas.toBlob(blob => {
            const a = document.createElement('a');
            a.href = URL.createObjectURL(blob);
            a.download = 'stream-recap.png';
            a.click();
            setTimeout(() => URL.revokeObjectURL(a.href), 1000);
          });
        };
        </script>
        </body>
        </html>
        """;
}
