package dev.kingdomsofmc.fabric.territory;

import java.util.Objects;
import java.util.UUID;

public record Territory(UUID id, UUID realmId, String name, TerritoryBounds bounds, TerritoryStatus status,
                        boolean legacy, boolean capital) {
    public Territory {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(realmId, "realmId");
        Objects.requireNonNull(bounds, "bounds");
        Objects.requireNonNull(status, "status");
        name = requireName(name);
    }

    static String requireName(String name) {
        String cleaned = Objects.requireNonNull(name, "name").strip();
        if (cleaned.isEmpty() || cleaned.codePointCount(0, cleaned.length()) > 48
                || cleaned.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Use a territory name of 1–48 printable characters.");
        }
        return cleaned;
    }
}
