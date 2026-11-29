package dev.kingdomsofmc.fabric.territory;

import java.util.Objects;
import java.util.UUID;

/** An authority-issued credential bound to the actual holder UUID. */
public record Badge(UUID id, UUID holder, UUID realmId, Rank rank, boolean active) {
    public Badge {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(holder, "holder");
        Objects.requireNonNull(realmId, "realmId");
        Objects.requireNonNull(rank, "rank");
    }
}
