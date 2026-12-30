package com.chaosstream.npc;

import com.chaosstream.config.BalanceConfig;
import net.minecraft.item.Item;
import net.minecraft.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * MG10: 4 Rollen (Kämpfer, Sammler, Handwerker, Heiler) mit je 2 Spezialisierungen ab Level 10.
 *
 * <p>Ein NPC hat genau einen Wert: die Basisrolle oder eine ihrer Spezialisierungen.
 * Commands nehmen nur Basisrollen ({@link #parseRole}); Spezialisierungen vergibt allein
 * {@code !spec} bzw. die Übernahme alter Spielstände ({@link #fromSave}).</p>
 */
public enum NPCClass {
    FIGHTER(Role.FIGHTER, "Kämpfer", "§c", 6.0f, () -> Items.IRON_SWORD),
    GUARDIAN(Role.FIGHTER, "Wächter", "§9", 5.0f, () -> Items.SHIELD),
    BERSERKER(Role.FIGHTER, "Berserker", "§4", 9.0f, () -> Items.IRON_AXE),

    GATHERER(Role.GATHERER, "Sammler", "§a", 4.0f, () -> Items.IRON_PICKAXE),
    MINER(Role.GATHERER, "Bergmann", "§7", 4.0f, () -> Items.DIAMOND_PICKAXE),
    FARMER(Role.GATHERER, "Bauer", "§2", 4.0f, () -> Items.IRON_HOE),

    CRAFTER(Role.CRAFTER, "Handwerker", "§e", 3.0f, () -> Items.IRON_SHOVEL),
    SMITH(Role.CRAFTER, "Schmied", "§8", 3.0f, () -> Items.ANVIL),
    BUILDER(Role.CRAFTER, "Baumeister", "§6", 3.0f, () -> Items.BRICKS),

    HEALER(Role.HEALER, "Heiler", "§d", 2.0f, () -> Items.GOLDEN_APPLE),
    MEDIC(Role.HEALER, "Sanitäter", "§f", 2.0f, () -> Items.ENCHANTED_GOLDEN_APPLE),
    ALCHEMIST(Role.HEALER, "Alchemist", "§5", 2.0f, () -> Items.BREWING_STAND);

    /** Die 4 Grundrollen. */
    public enum Role { FIGHTER, GATHERER, CRAFTER, HEALER }

    /** Ab diesem Level darf spezialisiert werden. */
    public static final int SPEC_LEVEL = 10;

    private final Role role;
    private final String displayName;
    private final String colorCode;
    private final float meleeDamage;
    /** Lazy: {@code Items} erst beim Zugriff laden, sonst braucht der Balancing-Simulator das Bootstrap. */
    private final Supplier<Item> handItem;

    NPCClass(Role role, String displayName, String colorCode, float meleeDamage, Supplier<Item> handItem) {
        this.role = role;
        this.displayName = displayName;
        this.colorCode = colorCode;
        this.meleeDamage = meleeDamage;
        this.handItem = handItem;
    }

    public Role getRole() {
        return role;
    }

    /** @return Basisklasse der Rolle (bei Basisklassen: sie selbst) */
    public NPCClass baseClass() {
        return valueOf(role.name());
    }

    public boolean isSpecialization() {
        return this != baseClass();
    }

    /** @return die 4 Basisklassen */
    public static List<NPCClass> baseClasses() {
        List<NPCClass> result = new ArrayList<>();
        for (Role role : Role.values()) result.add(valueOf(role.name()));
        return result;
    }

    /** @return die 2 Spezialisierungen der Rolle, Reihenfolge = {@code !spec 1/2} */
    public List<NPCClass> specializations() {
        List<NPCClass> result = new ArrayList<>();
        for (NPCClass c : values()) {
            if (c.role == role && c.isSpecialization()) result.add(c);
        }
        return result;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getColorCode() {
        return colorCode;
    }

    public double getBaseHP() {
        return BalanceConfig.get().getDouble("classes." + toCommandString() + ".base_hp");
    }

    public float getMeleeDamage() {
        return meleeDamage;
    }

    public Item getHandItem() {
        return handItem.get();
    }

    /** Sammelt diese Klasse Rohstoffe? (Mengen: {@code classes.<id>.output}) */
    public boolean isCollector() {
        return role == Role.GATHERER;
    }

    /** Kämpft nachts: Kämpfer und Sammler. */
    public boolean fightsAtNight() {
        return role == Role.FIGHTER || role == Role.GATHERER;
    }

    /** Lädt Türme nach: Handwerker und Schmied. */
    public boolean reloadsTowers() {
        return this == CRAFTER || this == SMITH;
    }

    /** Repariert Kern und Mauern: Handwerker und Baumeister. */
    public boolean repairs() {
        return this == CRAFTER || this == BUILDER;
    }

    public boolean heals() {
        return role == Role.HEALER;
    }

    /**
     * Klasse aus einem Command ({@code !spawn}, {@code !class}, Arbeitsplatz): immer die Basisrolle.
     * Alte Klassennamen und Spezialisierungsnamen werden auf ihre Rolle abgebildet.
     *
     * @return Basisklasse oder null bei unbekanntem Namen
     */
    public static NPCClass parseRole(String str) {
        NPCClass exact = parse(str);
        return exact == null ? null : exact.baseClass();
    }

    /**
     * Klassenname inklusive deutscher und alter Aliase; bei alten Namen die passende Spezialisierung.
     *
     * @return Klasse oder null bei unbekanntem Namen
     */
    public static NPCClass parse(String str) {
        if (str == null) return null;
        return switch (str.trim().toLowerCase(java.util.Locale.ROOT)) {
            case "kämpfer", "kaempfer", "warrior" -> FIGHTER;
            case "wächter", "waechter" -> GUARDIAN;
            case "sammler" -> GATHERER;
            case "bergmann", "stone_miner", "iron_miner", "gold_miner", "wood_collector" -> MINER;
            case "bauer", "mushroom_collector", "cook" -> FARMER;
            case "handwerker" -> CRAFTER;
            case "schmied", "blacksmith" -> SMITH;
            case "baumeister", "blaster", "bastler" -> BUILDER;
            case "heiler" -> HEALER;
            case "sanitäter", "sanitaeter" -> MEDIC;
            default -> {
                for (NPCClass c : values()) {
                    if (c.name().equalsIgnoreCase(str.trim())) yield c;
                }
                yield null;
            }
        };
    }

    /**
     * Klasse aus einem Spielstand. Stände vor MG10 (ohne {@code class_version}) werden auf die Rolle
     * abgebildet, ab Level 10 gleich mit passender Spezialisierung.
     *
     * @param version {@code class_version} des Eintrags, 0 = alter Stand
     */
    public static NPCClass fromSave(String name, int version, int level) {
        if (version >= 2) return valueOf(name);
        // "HEALER" und "BUILDER" hießen alt wie neu, meinten aber Sanitäter bzw. Baumeister
        NPCClass old = switch (name) {
            case "HEALER" -> MEDIC;
            case "BUILDER" -> BUILDER;
            default -> parse(name);
        };
        if (old == null) throw new IllegalArgumentException("Unbekannte NPC-Klasse: " + name);
        return level >= SPEC_LEVEL ? old : old.baseClass();
    }

    /**
     * Gibt lowercase String zurück (für JSON-Commands), z.B. MINER → "miner"
     */
    public String toCommandString() {
        return this.name().toLowerCase(java.util.Locale.ROOT);
    }
}
