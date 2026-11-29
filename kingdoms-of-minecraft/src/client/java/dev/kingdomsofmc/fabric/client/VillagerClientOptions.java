package dev.kingdomsofmc.fabric.client;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.LoggerFactory;

record VillagerClientOptions(boolean replaceVanillaModel, boolean independentArms, boolean enableGender,
                             boolean biomeAppearance, boolean enableProfessionVariants, boolean enableMilitary) {
    private static final VillagerClientOptions DEFAULTS = new VillagerClientOptions(true, true, true, true, true, true);

    static VillagerClientOptions load(Path path) {
        try {
            if (Files.notExists(path)) {
                Files.createDirectories(path.getParent());
                var gson = new GsonBuilder().setPrettyPrinting().create();
                Files.writeString(path, gson.toJson(DEFAULTS) + System.lineSeparator(), StandardOpenOption.CREATE_NEW);
                return DEFAULTS;
            }
            try (var reader = Files.newBufferedReader(path)) {
                var json = JsonParser.parseReader(reader).getAsJsonObject();
                return new VillagerClientOptions(enabled(json, "replaceVanillaModel"), enabled(json, "independentArms"),
                        enabled(json, "enableGender"), enabled(json, json.has("biomeAppearance") ? "biomeAppearance" : "enableBiomeVariants"),
                        enabled(json, "enableProfessionVariants"), enabled(json, "enableMilitary"));
            }
        } catch (IOException | RuntimeException exception) {
            LoggerFactory.getLogger("kingdomsofmc").warn("Could not read {}. Using default client appearances.",
                    path, exception);
            return DEFAULTS;
        }
    }

    private static boolean enabled(JsonObject json, String key) {
        if (!json.has(key)) {
            return true;
        }
        var value = json.getAsJsonPrimitive(key);
        if (!value.isBoolean()) {
            throw new IllegalArgumentException(key + " must be true or false");
        }
        return value.getAsBoolean();
    }
}
