package dev.kingdomsofmc.fabric.territory;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Time-limited, scoped access from a gate. A permit does not confer realm membership. */
public record VisitorPermit(UUID id, UUID holder, UUID realmId, UUID territoryId, UUID gateId, UUID issuer,
                            TerritoryBounds zone, Set<Permission> permissions, long expiresAtMillis) {
    public static final Set<Permission> ALLOWED = Set.of(Permission.ENTER, Permission.INTERACT, Permission.TRADE,
            Permission.BUILD, Permission.CONTAINER);

    public VisitorPermit {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(holder, "holder");
        Objects.requireNonNull(realmId, "realmId");
        Objects.requireNonNull(territoryId, "territoryId");
        Objects.requireNonNull(issuer, "issuer");
        Objects.requireNonNull(zone, "zone");
        permissions = Set.copyOf(permissions);
        if (!permissions.contains(Permission.ENTER) || !ALLOWED.containsAll(permissions) || expiresAtMillis < 0) {
            throw new IllegalArgumentException("Invalid visitor access.");
        }
    }
}
