package dev.kingdomsofmc.fabric.territory;

import dev.kingdomsofmc.core.Kingdoms;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Proposed access for one visitor or a bounded snapshot of an army's soldiers. */
public record AccessProposal(UUID id, UUID realmId, UUID territoryId, UUID proposer, List<UUID> holders,
                             int durationSeconds, long submittedAtMillis) {
    public static final int MAX_DURATION_SECONDS = 604_800;
    private static final long REVIEW_WINDOW_MILLIS = 7 * 24 * 60 * 60 * 1_000L;

    public AccessProposal {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(realmId, "realmId");
        Objects.requireNonNull(proposer, "proposer");
        holders = List.copyOf(holders);
        if (holders.isEmpty() || holders.size() > Kingdoms.MAX_CITIZENS || new HashSet<>(holders).size() != holders.size()
                || durationSeconds < 0 || durationSeconds > MAX_DURATION_SECONDS || submittedAtMillis < 0) {
            throw new IllegalArgumentException("Invalid access proposal.");
        }
    }

    public boolean permanent() { return durationSeconds == 0; }

    boolean active(long now) { return now - submittedAtMillis < REVIEW_WINDOW_MILLIS; }
}
