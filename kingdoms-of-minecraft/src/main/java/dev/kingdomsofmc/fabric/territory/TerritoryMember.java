package dev.kingdomsofmc.fabric.territory;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

public record TerritoryMember(UUID holder, UUID realmId, Rank rank, boolean military, Badge badge,
                              Set<Grant> grants) {
    public record Grant(Permission permission, UUID scope) {
        public Grant { Objects.requireNonNull(permission, "permission"); }
    }

    public TerritoryMember {
        Objects.requireNonNull(holder, "holder");
        Objects.requireNonNull(realmId, "realmId");
        Objects.requireNonNull(rank, "rank");
        Objects.requireNonNull(badge, "badge");
        grants = grants.stream().filter(grant -> grant.permission() != Permission.MANAGE_DIPLOMACY)
                .collect(Collectors.toUnmodifiableSet());
        if (!badge.holder().equals(holder) || !badge.realmId().equals(realmId) || badge.rank() != rank
                || rank == Rank.RUBY || grants.size() > 48) {
            throw new IllegalArgumentException("Invalid member credentials.");
        }
    }
}
