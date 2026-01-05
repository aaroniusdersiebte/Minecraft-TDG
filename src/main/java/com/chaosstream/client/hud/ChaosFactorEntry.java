package com.chaosstream.client.hud;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;

import java.util.Random;

/**
 * Daten-Klasse für einen Eintrag in der Chaos Shopping List
 * Unterstützt Terminal-Decrypt-Animation und Rolling-Animation für volatile Faktoren
 */
@Environment(EnvType.CLIENT)
public class ChaosFactorEntry {
    public final String factorName;
    public final String factorValue;
    public final long addedTime;     // System.currentTimeMillis() für Animation

    // Mutable Felder für Rolling-Animation
    private int points;
    private String diceSymbol;       // null wenn kein Würfel, oder "+", "-", "x2", "x0.5"
    private boolean isRolling;       // true während Würfel-Animation
    private boolean isHighlighted;   // true wenn diese Zeile aktiv ist (fokussiert)

    // Decrypt-Animation State
    private long revealStartTime;    // Wann das Reveal begonnen hat
    private boolean isDecrypting;    // true während der Decrypt-Animation

    // Animation Settings
    private static final long DECRYPT_DURATION_MS = 800;  // Zeit zum "Entschlüsseln" eines Textes
    private static final long ROLL_DURATION_MS = 2000;    // 2 Sekunden Würfel-Animation

    // Würfel-Animation Symbole
    private static final String[] DICE_SYMBOLS = {"+", "-", "×", "%"};

    // Zufällige Zeichen für Decrypt-Effekt
    private static final String GLITCH_CHARS = "!@#$%^&*(){}[]|\\/<>?0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final Random random = new Random();

    /**
     * Konstruktor für normale Einträge (mit Decrypt-Animation)
     */
    public ChaosFactorEntry(String factorName, String factorValue, int points, String diceSymbol) {
        this.factorName = factorName;
        this.factorValue = factorValue;
        this.points = points;
        this.diceSymbol = diceSymbol;
        this.addedTime = System.currentTimeMillis();
        this.revealStartTime = System.currentTimeMillis();
        this.isRolling = false;
        this.isDecrypting = true;  // Startet mit Decrypt-Animation
        this.isHighlighted = false;
    }

    /**
     * Konstruktor für Rolling-Einträge (Würfel-Animation)
     */
    public ChaosFactorEntry(String factorName, String factorValue, int basePoints, boolean rolling) {
        this.factorName = factorName;
        this.factorValue = factorValue;
        this.points = basePoints;
        this.diceSymbol = null;
        this.addedTime = System.currentTimeMillis();
        this.revealStartTime = System.currentTimeMillis();
        this.isRolling = rolling;
        this.isDecrypting = true;   // Startet mit Decrypt-Animation für Name/Value
        this.isHighlighted = rolling;  // Rolling-Einträge sind automatisch highlighted
    }

    /**
     * Setzt das finale Ergebnis nach dem Würfeln
     * Startet neue Decrypt-Animation für das Ergebnis
     */
    public void setResult(int finalPoints, String finalDiceSymbol) {
        this.points = finalPoints;
        this.diceSymbol = finalDiceSymbol;
        this.isRolling = false;
        this.isHighlighted = false;
        // Starte Decrypt-Animation für das neue Ergebnis
        this.revealStartTime = System.currentTimeMillis();
        this.isDecrypting = true;
    }

    /**
     * Gibt den verschlüsselten/entschlüsselten Faktor-Namen zurück
     */
    public String getDecryptedName() {
        if (!isDecrypting) {
            return factorName;
        }
        return decryptText(factorName);
    }

    /**
     * Gibt den verschlüsselten/entschlüsselten Faktor-Wert zurück
     */
    public String getDecryptedValue() {
        if (!isDecrypting) {
            return factorValue;
        }
        return decryptText(factorValue);
    }

    /**
     * Gibt die verschlüsselten/entschlüsselten Punkte als String zurück
     */
    public String getDecryptedPoints() {
        if (isRolling) {
            return "???";  // Unbekannt während Rolling
        }

        String pointsStr = getPointsString();
        if (!isDecrypting) {
            return pointsStr;
        }
        return decryptText(pointsStr);
    }

    /**
     * Wendet den Decrypt-Effekt auf einen Text an
     * Je mehr Zeit vergangen ist, desto mehr Zeichen werden enthüllt
     */
    private String decryptText(String original) {
        if (original == null || original.isEmpty()) {
            return original;
        }

        long elapsed = System.currentTimeMillis() - revealStartTime;
        float progress = Math.min(1.0f, (float) elapsed / DECRYPT_DURATION_MS);

        // Wenn fertig, setze isDecrypting auf false
        if (progress >= 1.0f) {
            isDecrypting = false;
            return original;
        }

        // Berechne wie viele Zeichen schon enthüllt sind
        int revealedChars = (int) (original.length() * progress);

        StringBuilder result = new StringBuilder();
        for (int i = 0; i < original.length(); i++) {
            char c = original.charAt(i);
            if (i < revealedChars) {
                // Bereits enthüllt
                result.append(c);
            } else if (Character.isWhitespace(c)) {
                // Leerzeichen bleiben
                result.append(c);
            } else {
                // Noch nicht enthüllt - zeige zufälliges Zeichen
                // Wechsle das Zeichen basierend auf Zeit für Flicker-Effekt
                int charIndex = (int) ((System.currentTimeMillis() / 50 + i) % GLITCH_CHARS.length());
                result.append(GLITCH_CHARS.charAt(charIndex));
            }
        }
        return result.toString();
    }

    /**
     * Gibt das aktuelle Würfel-Symbol zurück (animiert wenn rolling)
     */
    public String getCurrentDiceSymbol() {
        if (isRolling) {
            // Animiertes Symbol basierend auf Zeit - schneller Wechsel
            long elapsed = System.currentTimeMillis() - addedTime;
            int frame = (int) (elapsed / 80) % DICE_SYMBOLS.length;  // Wechselt alle 80ms
            return DICE_SYMBOLS[frame];
        }
        return diceSymbol;
    }

    /**
     * Prüft ob der Eintrag gerade würfelt
     */
    public boolean isRolling() {
        return isRolling;
    }

    /**
     * Prüft ob der Eintrag hervorgehoben ist (fokussiert)
     */
    public boolean isHighlighted() {
        return isHighlighted || isRolling;
    }

    /**
     * Setzt den Highlight-Status
     */
    public void setHighlighted(boolean highlighted) {
        this.isHighlighted = highlighted;
    }

    /**
     * Prüft ob der Eintrag noch decryptet wird
     */
    public boolean isDecrypting() {
        return isDecrypting;
    }

    /**
     * Prüft ob der Eintrag einen Würfel hat (oder würfelt)
     */
    public boolean hasDice() {
        return isRolling || (diceSymbol != null && !diceSymbol.isEmpty());
    }

    /**
     * Gibt die Punkte zurück
     */
    public int getPoints() {
        return points;
    }

    /**
     * Formatiert die Punkte als String mit Vorzeichen
     */
    public String getPointsString() {
        if (isRolling) {
            return "???";  // Unbekannt während Rolling
        }
        if (points >= 0) {
            return "+" + points;
        }
        return String.valueOf(points);
    }

    /**
     * Berechnet den Animations-Fortschritt (0.0 - 1.0)
     * @param animationDurationMs Dauer der Animation in Millisekunden
     */
    public float getAnimationProgress(long animationDurationMs) {
        long elapsed = System.currentTimeMillis() - addedTime;
        return Math.min(1.0f, (float) elapsed / animationDurationMs);
    }

    /**
     * Berechnet den Roll-Fortschritt (0.0 - 1.0)
     * Nach 2 Sekunden ist der Roll abgeschlossen
     */
    public float getRollProgress() {
        if (!isRolling) return 1.0f;
        long elapsed = System.currentTimeMillis() - addedTime;
        return Math.min(1.0f, (float) elapsed / ROLL_DURATION_MS);
    }
}