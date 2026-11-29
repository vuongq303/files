package dev.kingdomsofmc.fabric.territory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

final class AccessBook {
    static final int MAX_GRANTS = 4_096;
    static final int MAX_PROPOSALS = 128;
    private static final int GRANTS_PER_REALM = 512;
    private static final int PROPOSALS_PER_REALM = 64;

    private record Key(UUID realm, UUID site, UUID holder) {
        Key(AccessGrant grant) { this(grant.realmId(), grant.territoryId(), grant.holder()); }
    }

    private final Map<UUID, AccessGrant> grants = new LinkedHashMap<>();
    private final Map<Key, AccessGrant> indexed = new HashMap<>();
    private final Map<UUID, AccessProposal> proposals = new LinkedHashMap<>();

    AccessGrant grant(UUID id) { return grants.get(id); }
    AccessProposal proposal(UUID id) { return proposals.get(id); }
    List<AccessGrant> snapshotGrants() { return List.copyOf(grants.values()); }
    List<AccessProposal> snapshotProposals() { return List.copyOf(proposals.values()); }

    void load(List<AccessGrant> saved, List<AccessProposal> pending) {
        for (AccessGrant grant : saved) {
            if (indexed.containsKey(new Key(grant))) throw new IllegalArgumentException("Duplicate access scope for this visitor.");
            put(grant);
        }
        pending.forEach(proposal -> proposals.put(proposal.id(), proposal));
    }

    List<AccessGrant> grants(UUID realm, long now) {
        return grants.values().stream().filter(grant -> grant.realmId().equals(realm) && grant.active(now)).toList();
    }

    List<AccessProposal> proposals(UUID realm, long now) {
        return proposals.values().stream().filter(proposal -> proposal.realmId().equals(realm) && proposal.active(now)).toList();
    }

    AccessGrant active(UUID realm, UUID site, UUID holder, long now) {
        var general = indexed.get(new Key(realm, null, holder));
        if (site == null || general != null && general.permanent()) return general != null && general.active(now) ? general : null;
        var local = indexed.get(new Key(realm, site, holder));
        if (local != null && local.active(now)) return local;
        return general != null && general.active(now) ? general : null;
    }

    List<AccessGrant> issue(UUID actor, UUID realm, UUID site, List<UUID> holders, long expiry) {
        if (expiry != 0 && holders.stream().map(holder -> indexed.get(new Key(realm, site, holder)))
                .anyMatch(old -> old != null && old.permanent())) {
            throw new IllegalStateException("Revoke the permanent grant before changing it to temporary access.");
        }
        long additional = holders.stream().filter(holder -> !indexed.containsKey(new Key(realm, site, holder))).count();
        long existing = grants.values().stream().filter(grant -> grant.realmId().equals(realm)).count();
        if (additional + grants.size() > MAX_GRANTS || additional + existing > GRANTS_PER_REALM) {
            throw new IllegalStateException("The visitor access limit has been reached.");
        }
        List<AccessGrant> created = new ArrayList<>(holders.size());
        for (UUID holder : holders) {
            var old = indexed.get(new Key(realm, site, holder));
            var grant = new AccessGrant(old == null ? UUID.randomUUID() : old.id(), realm, site, holder, actor, expiry);
            created.add(grant);
            put(grant);
        }
        return List.copyOf(created);
    }

    void submit(AccessProposal proposal) {
        var realm = proposal.realmId();
        var existing = proposals.values().stream().filter(entry -> entry.realmId().equals(realm)).toList();
        if (proposals.size() >= MAX_PROPOSALS || existing.size() >= PROPOSALS_PER_REALM) {
            throw new IllegalStateException("Too many pending access proposals.");
        }
        if (existing.stream().anyMatch(entry -> Objects.equals(entry.territoryId(), proposal.territoryId())
                && entry.holders().equals(proposal.holders()))) {
            throw new IllegalStateException("There is already an access proposal for these visitors and area.");
        }
        proposals.put(proposal.id(), proposal);
    }

    List<AccessGrant> expired(long now) {
        return grants.values().stream().filter(grant -> !grant.active(now)).toList();
    }

    List<AccessProposal> expiredProposals(long now) {
        return proposals.values().stream().filter(proposal -> !proposal.active(now)).toList();
    }

    void remove(AccessGrant grant) {
        grants.remove(grant.id());
        indexed.remove(new Key(grant));
    }

    void remove(AccessProposal proposal) { proposals.remove(proposal.id()); }

    void removeTerritory(UUID territory) {
        grants.values().stream().filter(grant -> territory.equals(grant.territoryId())).toList().forEach(this::remove);
        proposals.values().removeIf(proposal -> territory.equals(proposal.territoryId()));
    }

    void removeRealm(UUID realm) {
        grants.values().stream().filter(grant -> realm.equals(grant.realmId())).toList().forEach(this::remove);
        proposals.values().removeIf(proposal -> realm.equals(proposal.realmId()));
    }

    void withdraw(UUID realm, UUID person) {
        grants.values().stream().filter(grant -> realm.equals(grant.realmId()) && person.equals(grant.holder()))
                .toList().forEach(this::remove);
        proposals.values().removeIf(proposal -> realm.equals(proposal.realmId())
                && (person.equals(proposal.proposer()) || proposal.holders().contains(person)));
    }

    private void put(AccessGrant grant) {
        grants.put(grant.id(), grant);
        indexed.put(new Key(grant), grant);
    }
}
