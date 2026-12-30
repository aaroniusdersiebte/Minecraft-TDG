package com.chaosstream;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * MP9: hält alle serverseitigen Manager eines Serverlaufs.
 *
 * <p>{@code ChaosMod} ersetzt den Kontext in SERVER_STARTING (frisch laden) und verwirft ihn in
 * SERVER_STOPPED. {@code getInstance()} der Manager ist nur noch eine Weiterleitung hierher.
 * Deshalb keine Manager-Referenz in statischen Feldern oder langlebigen Listenern merken,
 * sondern bei Bedarf neu holen.</p>
 */
public final class GameContext {
    private static volatile GameContext current = new GameContext();

    private final Map<Class<?>, Object> services = new ConcurrentHashMap<>();
    private final Set<Class<?>> creating = new HashSet<>(); // nur unter synchronized(this)

    private GameContext() {
    }

    /**
     * Liefert den Dienst des laufenden Kontexts und erzeugt ihn beim ersten Zugriff.
     *
     * @param type    Schlüssel
     * @param factory Erzeuger für den ersten Zugriff
     * @return genau eine Instanz je Kontext
     */
    public static <T> T get(Class<T> type, Supplier<? extends T> factory) {
        return current.resolve(type, factory);
    }

    /** Verwirft alle Manager; der nächste Zugriff lädt neu. */
    public static void reset() {
        current = new GameContext();
    }

    private <T> T resolve(Class<T> type, Supplier<? extends T> factory) {
        Object service = services.get(type);
        if (service == null) {
            synchronized (this) {
                service = services.get(type);
                if (service == null) {
                    if (!creating.add(type)) {
                        throw new IllegalStateException("Zyklische Abhängigkeit beim Erzeugen von " + type.getName());
                    }
                    try {
                        service = factory.get();
                        services.put(type, service);
                    } finally {
                        creating.remove(type);
                    }
                }
            }
        }
        return type.cast(service);
    }
}
