package com.chaosstream;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Registry + Persistenz für Wachtürme, analog TowerManager. Wachtürme boosten Cannon-Türme
 * radius-basiert (RANGE_BUFF_RADIUS/CANNON_RANGE_BONUS, siehe TowerAttackLogic) statt selbst
 * anzugreifen, und teilen sich den globalen Turm-Slot-Pool mit den echten Türmen.
 */
public class WatchtowerManager {
    private static final String SAVE_FILE = "watchtower-data.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static final double RANGE_BUFF_RADIUS = 12.0;
    public static final double CANNON_RANGE_BONUS = 6.0;

    private final List<Watchtower> watchtowers = new ArrayList<>();

    public WatchtowerManager() {
        load();
    }

    public void addWatchtower(Watchtower watchtower) {
        watchtowers.add(watchtower);
        save();
        ChaosMod.LOGGER.info("Watchtower added at {}", watchtower.getPosition());
    }

    public boolean removeWatchtower(UUID id) {
        Watchtower watchtower = watchtowers.stream()
                .filter(w -> w.getId().equals(id))
                .findFirst()
                .orElse(null);
        if (watchtower != null) {
            watchtowers.remove(watchtower);
            save();
            ChaosMod.LOGGER.info("Watchtower removed: {}", id);
            return true;
        }
        return false;
    }

    public Watchtower getWatchtowerAt(BlockPos pos) {
        return watchtowers.stream()
                .filter(w -> w.getPosition().equals(pos))
                .findFirst()
                .orElse(null);
    }

    public List<Watchtower> getAll() {
        return new ArrayList<>(watchtowers);
    }

    public int getCount() {
        return watchtowers.size();
    }

    /**
     * Gibt es einen Wachturm innerhalb RANGE_BUFF_RADIUS von towerPos? (flach, nicht
     * stapelbar - mehrere Wachtürme in Reichweite geben keinen zusätzlichen Bonus.)
     */
    public boolean isWithinBuffRadius(BlockPos towerPos) {
        double radiusSq = RANGE_BUFF_RADIUS * RANGE_BUFF_RADIUS;
        for (Watchtower watchtower : watchtowers) {
            if (watchtower.getPosition().getSquaredDistance(towerPos) <= radiusSq) {
                return true;
            }
        }
        return false;
    }

    /**
     * Nächster Wachturm innerhalb maxRangeSq, oder null. Für Belagerungs-Mob-Targeting.
     */
    public Watchtower findNearest(Vec3d fromPos, double maxRangeSq) {
        Watchtower best = null;
        double bestDistSq = maxRangeSq;

        for (Watchtower watchtower : watchtowers) {
            double distSq = fromPos.squaredDistanceTo(Vec3d.ofCenter(watchtower.getPosition()));
            if (distSq < bestDistSq) {
                bestDistSq = distSq;
                best = watchtower;
            }
        }
        return best;
    }

    public void save() {
        try {
            File file = com.chaosstream.util.DataFiles.world(SAVE_FILE);
            JsonObject root = new JsonObject();
            JsonArray array = new JsonArray();

            for (Watchtower watchtower : watchtowers) {
                array.add(watchtower.toJson());
            }
            root.add("watchtowers", array);

            try (java.io.Writer writer = com.chaosstream.util.DataFiles.atomicWriter(file)) {
                GSON.toJson(root, writer);
                ChaosMod.LOGGER.debug("Watchtower data saved ({} watchtowers)", watchtowers.size());
            }
        } catch (IOException e) {
            ChaosMod.LOGGER.error("Failed to save watchtower data", e);
        }
    }

    private void load() {
        try {
            File file = com.chaosstream.util.DataFiles.world(SAVE_FILE);
            if (!file.exists()) {
                ChaosMod.LOGGER.info("No watchtower data file found, starting fresh");
                return;
            }

            try (java.io.Reader reader = com.chaosstream.util.DataFiles.reader(file)) {
                JsonObject root = GSON.fromJson(reader, JsonObject.class);
                if (root != null && root.has("watchtowers")) {
                    JsonArray array = root.getAsJsonArray("watchtowers");
                    watchtowers.clear();

                    for (int i = 0; i < array.size(); i++) {
                        JsonObject json = array.get(i).getAsJsonObject();
                        Watchtower watchtower = Watchtower.fromJson(json);
                        if (watchtower != null) {
                            watchtowers.add(watchtower);
                        }
                    }

                    ChaosMod.LOGGER.info("Watchtower data loaded - {} watchtowers", watchtowers.size());
                }
            }
        } catch (Exception e) {
            ChaosMod.LOGGER.error("Failed to load watchtower data", e);
        }
    }
}
