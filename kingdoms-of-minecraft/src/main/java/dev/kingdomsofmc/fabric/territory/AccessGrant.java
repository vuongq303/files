package dev.kingdomsofmc.fabric.territory;

import java.util.Objects;
import java.util.UUID;

/** Guard recognition of one entity identity, optionally limited to a territory. */
public record AccessGrant(UUID id, UUID realmId, UUID territoryId, UUID holder, UUID issuer, long expiresAtMillis) {
    public AccessGrant {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(realmId, "realmId");
        Objects.requireNonNull(holder, "holder");
        Objects.requireNonNull(issuer, "issuer");
        if (expiresAtMillis < 0) throw new IllegalArgumentException("Invalid access expiration.");
    }

    public boolean permanent() { return expiresAtMillis == 0; }

    boolean active(long now) { return permanent() || expiresAtMillis > now; }
}
