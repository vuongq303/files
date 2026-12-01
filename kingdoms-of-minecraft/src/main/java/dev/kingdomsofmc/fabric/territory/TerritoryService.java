package dev.kingdomsofmc.fabric.territory;

import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.core.Kingdoms.Land;
import dev.kingdomsofmc.core.Kingdoms.Realm;
import dev.kingdomsofmc.simulation.NpcRoster;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.ChunkPos;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.LongSupplier;

/** Exact boundaries and UUID credentials. All world mutations belong to the server thread. */
public final class TerritoryService {
    static final int MAX_TERRITORIES = 512;
    static final int MAX_MEMBERS = 2_048;
    static final int MAX_PERMITS = 1_024;
    static final int MAX_ANIMALS = 2_048;
    static final int MAX_HISTORY = 512;
    private static final int MAX_MEMBERS_PER_REALM = 128;
    private static final int MAX_PERMITS_PER_REALM = 64;
    private static final int MAX_GENERATED_SIDE = 1_024;
    private static final int GLOBAL_AXIS_LIMIT = 30_000_000;
    private static final long TRANSFER_LIFETIME = Duration.ofMinutes(5).toMillis();

    public record Limits(int territoriesPerRealm, int sideLength, long totalArea) {
        public static final Limits DEFAULT = new Limits(24, 256, 262_144);
        public Limits {
            if (territoriesPerRealm < 1 || territoriesPerRealm > 64 || sideLength < 16 || sideLength > MAX_GENERATED_SIDE
                    || totalArea < 256 || totalArea > 4_194_304) {
                throw new IllegalArgumentException("Territory limits are out of range.");
            }
        }
    }

    public record NpcIdentity(UUID realmId, Rank rank) {
        public NpcIdentity {
            Objects.requireNonNull(realmId, "realmId");
            Objects.requireNonNull(rank, "rank");
        }
    }

    public record AuditEvent(long time, UUID realmId, UUID actor, String operation, String detail) {
        public AuditEvent {
            if (time < 0 || operation.length() > 64 || detail.length() > 256) {
                throw new IllegalArgumentException("Invalid territory audit event.");
            }
            Objects.requireNonNull(realmId, "realmId");
            Objects.requireNonNull(actor, "actor");
        }
    }

    public record TransferOffer(UUID id, UUID fromRealm, UUID nextRealm, UUID actor, UUID territoryId,
                                TerritoryBounds bounds, long expiresAtMillis) { }

    public enum AccessStatus { MEMBER, APPROVED, TEMPORARY, UNAUTHORIZED, ENEMY }

    public record Snapshot(List<Territory> territories, List<TerritoryMember> members, List<VisitorPermit> permits,
                           Map<UUID, RealmStyle> styles, Map<UUID, UUID> capitals, Map<UUID, UUID> animals,
                           List<AuditEvent> history, List<AccessGrant> accessGrants, List<AccessProposal> accessProposals) {
        public Snapshot {
            territories = List.copyOf(territories);
            members = List.copyOf(members);
            permits = List.copyOf(permits);
            styles = Map.copyOf(styles);
            capitals = Map.copyOf(capitals);
            animals = Map.copyOf(animals);
            history = List.copyOf(history);
            accessGrants = List.copyOf(accessGrants);
            accessProposals = List.copyOf(accessProposals);
            if (territories.size() > MAX_TERRITORIES || members.size() > MAX_MEMBERS || permits.size() > MAX_PERMITS
                    || styles.size() > Kingdoms.MAX_REALMS || capitals.size() > Kingdoms.MAX_REALMS
                    || animals.size() > MAX_ANIMALS || history.size() > MAX_HISTORY
                    || accessGrants.size() > AccessBook.MAX_GRANTS || accessProposals.size() > AccessBook.MAX_PROPOSALS) {
                throw new IllegalArgumentException("Territory snapshot exceeds storage limits.");
            }
            requireDistinct(territories.stream().map(Territory::id).toList());
            requireDistinct(members.stream().map(TerritoryMember::holder).toList());
            requireDistinct(members.stream().map(member -> member.badge().id()).toList());
            requireDistinct(permits.stream().map(VisitorPermit::id).toList());
            requireDistinct(accessGrants.stream().map(AccessGrant::id).toList());
            requireDistinct(accessProposals.stream().map(AccessProposal::id).toList());
        }

        public void save(Path file) throws IOException { TerritoryDisk.save(file, this); }

        private static void requireDistinct(List<UUID> ids) {
            if (new HashSet<>(ids).size() != ids.size()) throw new IllegalArgumentException("Duplicate saved credential or territory.");
        }
    }

    private final Kingdoms kingdoms;
    private final NpcRoster roster;
    private final LongSupplier clock;
    private Limits limits = Limits.DEFAULT;
    private Function<Entity, Optional<NpcIdentity>> npcIdentity = entity -> Optional.empty();
    private Function<UUID, Optional<NpcIdentity>> combatNpcIdentity = id -> Optional.empty();
    private Function<UUID, List<UUID>> nativeArmy = realm -> List.of();
    private BiPredicate<UUID, UUID> allies = (one, two) -> false;
    private final Map<UUID, Territory> records = new LinkedHashMap<>();
    private final Map<Identifier, Map<Long, ArrayList<Territory>>> exactIndex = new HashMap<>();
    private final Map<Identifier, Map<Long, Territory>> legacyIndex = new HashMap<>();
    private final Map<UUID, Territory> legacyRecords = new HashMap<>();
    private final Map<UUID, TerritoryMember> members = new LinkedHashMap<>();
    private final Map<UUID, VisitorPermit> permits = new LinkedHashMap<>();
    private final Map<UUID, Set<UUID>> permitsByHolder = new HashMap<>();
    private final AccessBook accessBook = new AccessBook();
    private final Map<UUID, RealmStyle> styles = new HashMap<>();
    private final Map<UUID, UUID> capitals = new HashMap<>();
    private final Map<UUID, UUID> animals = new HashMap<>();
    private final Map<UUID, TransferOffer> transferOffers = new HashMap<>();
    private final ArrayDeque<AuditEvent> history = new ArrayDeque<>();
    private long legacyVersion = -1;
    private long revision;
    private long nextAccessCleanup;

    public TerritoryService(Kingdoms kingdoms, NpcRoster roster) {
        this(kingdoms, roster, System::currentTimeMillis);
    }

    TerritoryService(Kingdoms kingdoms, NpcRoster roster, LongSupplier clock) {
        this.kingdoms = Objects.requireNonNull(kingdoms);
        this.roster = Objects.requireNonNull(roster);
        this.clock = Objects.requireNonNull(clock);
        kingdoms.protectAdditionalClaims(this::intersectsLegacyChunk);
    }

    public static TerritoryService load(Path file, Kingdoms kingdoms, NpcRoster roster) throws IOException {
        Snapshot snapshot = TerritoryDisk.load(file);
        if (snapshot == null) {
            TerritoryDisk.preserveLegacy(file);
            return new TerritoryService(kingdoms, roster);
        }
        try {
            return restore(snapshot, kingdoms, roster);
        } catch (IllegalArgumentException | IllegalStateException corrupt) {
            throw new IOException("Invalid saved territory data in " + file, corrupt);
        }
    }

    public static TerritoryService loadBackup(Path file, Kingdoms kingdoms, NpcRoster roster) throws IOException {
        try {
            return restore(TerritoryDisk.loadBackup(file), kingdoms, roster);
        } catch (IllegalArgumentException | IllegalStateException corrupt) {
            throw new IOException("Invalid saved territory backup for " + file, corrupt);
        }
    }

    private static TerritoryService restore(Snapshot snapshot, Kingdoms kingdoms, NpcRoster roster) {
        TerritoryService service = new TerritoryService(kingdoms, roster);
        try {
            for (var territory : snapshot.territories()) {
                if (territory.legacy()) throw new IllegalArgumentException("Legacy chunks must remain in realms.dat.");
                service.validateShape(territory.bounds(), MAX_GENERATED_SIDE);
                service.requireFree(territory.bounds(), null);
                service.insert(territory);
            }
            snapshot.members().forEach(member -> service.members.put(member.holder(), member));
            snapshot.permits().forEach(service::addPermit);
            service.styles.putAll(snapshot.styles());
            service.capitals.putAll(snapshot.capitals());
            service.animals.putAll(snapshot.animals());
            service.history.addAll(snapshot.history());
            service.accessBook.load(snapshot.accessGrants(), snapshot.accessProposals());
            return service;
        } catch (IllegalArgumentException | IllegalStateException failure) {
            kingdoms.protectAdditionalClaims(land -> false);
            throw failure;
        }
    }

    public void configure(Limits next) { limits = Objects.requireNonNull(next); }
    public long revision() { return revision; }

    public void setNpcIdentity(Function<Entity, Optional<NpcIdentity>> provider) {
        npcIdentity = Objects.requireNonNull(provider);
    }

    public void setCombatNpcIdentity(Function<UUID, Optional<NpcIdentity>> provider) {
        combatNpcIdentity = Objects.requireNonNull(provider);
    }

    public void setAllies(BiPredicate<UUID, UUID> alliedRealms) {
        allies = Objects.requireNonNull(alliedRealms);
    }

    public void setNativeArmy(Function<UUID, List<UUID>> militaryRoster) {
        nativeArmy = Objects.requireNonNull(militaryRoster);
    }

    public Snapshot snapshot() {
        return new Snapshot(new ArrayList<>(records.values()), new ArrayList<>(members.values()),
                new ArrayList<>(permits.values()), styles, capitals, animals, new ArrayList<>(history),
                accessBook.snapshotGrants(), accessBook.snapshotProposals());
    }

    public Optional<Territory> at(ServerLevel level, BlockPos position) {
        return at(level.dimension().identifier(), position);
    }

    public Optional<Territory> at(Identifier dimension, BlockPos position) {
        long chunk = ChunkPos.pack(position.getX() >> 4, position.getZ() >> 4);
        Map<Long, ArrayList<Territory>> exact = exactIndex.get(dimension);
        if (exact != null) {
            List<Territory> candidates = exact.get(chunk);
            if (candidates != null) {
                for (Territory entry : candidates) {
                    if (entry.bounds().contains(position)) return Optional.of(withCapital(entry));
                }
            }
        }
        refreshLegacy();
        Map<Long, Territory> old = legacyIndex.get(dimension);
        return old == null ? Optional.empty() : Optional.ofNullable(old.get(chunk)).map(this::withCapital);
    }

    public boolean intersectsLegacyChunk(Land land) {
        Map<Long, ArrayList<Territory>> exact = exactIndex.get(Identifier.parse(land.dimension()));
        return exact != null && exact.containsKey(ChunkPos.pack(land.x(), land.z()));
    }

    public Optional<Territory> territory(UUID id) {
        Territory exact = records.get(id);
        if (exact != null) return Optional.of(withCapital(exact));
        refreshLegacy();
        return Optional.ofNullable(legacyRecords.get(id)).map(this::withCapital);
    }

    public List<Territory> list(UUID realmId) {
        refreshLegacy();
        List<Territory> result = new ArrayList<>();
        for (Territory territory : records.values()) {
            if (realmId.equals(territory.realmId())) result.add(withCapital(territory));
        }
        for (Territory territory : legacyRecords.values()) {
            if (realmId.equals(territory.realmId())) result.add(withCapital(territory));
        }
        result.sort(Comparator.comparing(Territory::capital).reversed().thenComparing(Territory::name)
                .thenComparing(Territory::id));
        return List.copyOf(result);
    }

    public List<Territory> territories(UUID realmId) { return list(realmId); }

    public Optional<TerritoryMember> member(UUID holder) {
        return Optional.ofNullable(members.get(holder)).filter(this::validMember);
    }

    public List<TerritoryMember> members(UUID realmId) {
        return members.values().stream().filter(member -> member.realmId().equals(realmId) && validMember(member))
                .sorted(Comparator.comparing(TerritoryMember::rank).reversed().thenComparing(TerritoryMember::holder)).toList();
    }

    public RealmStyle style(UUID realmId) { return styles.getOrDefault(realmId, RealmStyle.DEFAULT); }

    public List<AuditEvent> history(UUID realmId) {
        return history.reversed().stream().filter(event -> event.realmId().equals(realmId)).toList();
    }

    public Optional<UUID> realmOf(UUID actor) {
        if (kingdoms.hasRealm(actor)) return Optional.of(actor);
        var citizen = kingdoms.citizenOwner(actor);
        if (citizen.isPresent()) {
            var credential = member(actor);
            if (credential.isPresent() && !credential.orElseThrow().badge().active()) return Optional.empty();
            return citizen;
        }
        var membership = member(actor);
        if (membership.isPresent()) {
            return membership.filter(entry -> entry.badge().active()).map(TerritoryMember::realmId);
        }
        UUID animalRealm = animals.get(actor);
        return kingdomExists(animalRealm) ? Optional.of(animalRealm) : Optional.empty();
    }

    public Optional<UUID> realmOf(Entity actor) {
        if (actor instanceof ServerPlayer) return realmOf(actor.getUUID());
        var assigned = npcIdentity.apply(actor).filter(identity -> kingdomExists(identity.realmId()));
        var credential = member(actor.getUUID());
        if (credential.isPresent() && !credential.orElseThrow().badge().active()) return Optional.empty();
        return assigned.map(NpcIdentity::realmId).or(() -> realmOf(actor.getUUID()));
    }

    /** Combat allegiance survives revocation of a badge's privileges until the member is expelled. */
    public UUID combatRealm(Entity actor) {
        UUID realm = affiliation(actor);
        return kingdomExists(realm) ? realm : null;
    }

    public UUID combatRealm(UUID holder) {
        return combatNpcIdentity.apply(holder).map(NpcIdentity::realmId).filter(this::kingdomExists)
                .orElseGet(() -> {
                    UUID realm = affiliation(holder);
                    return kingdomExists(realm) ? realm : null;
                });
    }

    public boolean shareCombatAlliance(UUID first, UUID second) {
        return first != null && second != null && (first.equals(second) || allies.test(first, second));
    }

    public boolean belongsTo(Entity actor, Territory territory) {
        Territory latest = current(territory);
        return latest != null && realmOf(actor).filter(latest.realmId()::equals).isPresent();
    }

    public boolean owns(ServerLevel level, BlockPos position, UUID realmId) {
        return at(level, position).filter(territory -> territory.realmId().equals(realmId)).isPresent();
    }

    public Optional<Badge> badge(UUID holder) {
        if (kingdoms.hasRealm(holder)) return Optional.of(inheritedBadge(holder, holder, Rank.RUBY));
        var membership = member(holder);
        if (membership.isPresent()) return membership.map(TerritoryMember::badge);
        return kingdoms.citizenOwner(holder).map(realm -> inheritedBadge(holder, realm,
                roster.find(holder).filter(profile -> profile.role().military()).isPresent() ? Rank.SILVER : Rank.COPPER));
    }

    public Optional<Badge> badge(Entity actor) {
        UUID holder = actor.getUUID();
        if (!(actor instanceof ServerPlayer)) {
            var assigned = npcIdentity.apply(actor).filter(identity -> kingdomExists(identity.realmId()));
            var membership = member(holder);
            if (membership.isPresent()) {
                var explicit = membership.orElseThrow().badge();
                if (assigned.isEmpty() || assigned.orElseThrow().rank() != Rank.RUBY) return Optional.of(explicit);
            }
            if (assigned.isPresent()) {
                var identity = assigned.orElseThrow();
                return Optional.of(inheritedBadge(holder, identity.realmId(), identity.rank()));
            }
        }
        return badge(holder);
    }

    public boolean authenticBadge(UUID holder, UUID badgeId, UUID realmId) {
        return badge(holder).filter(badge -> badge.active() && badge.id().equals(badgeId)
                && badge.realmId().equals(realmId)).isPresent();
    }

    public boolean mayRealm(UUID actor, UUID realmId, Permission permission) {
        return mayRealm(actor, realmId, permission, null);
    }

    public boolean mayRealm(UUID actor, UUID realmId, Permission permission, UUID scope) {
        if (!kingdomExists(realmId)) return false;
        if (realmId.equals(actor)) return true;
        TerritoryMember member = member(actor).orElse(null);
        if (member == null) {
            return permission.ordinary() && badge(actor).filter(credential -> credential.realmId().equals(realmId)
                    && credential.rank().isAtLeast(permission.minimumRank())).isPresent();
        }
        if (!member.realmId().equals(realmId) || !member.badge().active()
                || !member.rank().isAtLeast(permission.minimumRank())
                || permission.requiresMilitary() && !member.military()) return false;
        return permission.ordinary() || !requiresRealmCommandRank(member.rank(), permission, null)
                && member.grants().contains(new TerritoryMember.Grant(permission, null))
                || scope != null && member.grants().contains(new TerritoryMember.Grant(permission, scope));
    }

    private static boolean requiresRealmCommandRank(Rank rank, Permission permission, UUID scope) {
        return permission == Permission.COMMAND_ARMY && scope == null && !rank.isAtLeast(Rank.DIAMOND);
    }

    public boolean may(UUID actor, Territory territory, Permission permission) {
        return may(actor, territory, permission, null);
    }

    public boolean may(UUID actor, Territory territory, Permission permission, BlockPos position) {
        Territory latest = current(territory);
        if (latest == null || position != null && !latest.bounds().contains(position)) return false;
        if (mayRealm(actor, latest.realmId(), permission, latest.id())) return true;
        if (!VisitorPermit.ALLOWED.contains(permission) || position == null || !eligibleVisitor(actor)
                || enemy(latest.realmId(), actor)) return false;
        long time = now();
        if (permission == Permission.ENTER && accessBook.active(latest.realmId(), latest.id(), actor, time) != null) return true;
        return legacyPermit(actor, latest.realmId(), latest.id(), time, permission, latest, position);
    }

    public AccessStatus access(UUID realmId, Entity subject, UUID territoryId) {
        if (!kingdomExists(realmId) || !subject.isAlive() || subject.isSpectator()) return AccessStatus.UNAUTHORIZED;
        UUID holder = subject.getUUID();
        if (realmOf(subject).filter(realmId::equals).isPresent()) return AccessStatus.MEMBER;
        if (subject instanceof Enemy || atWar(realmId, affiliation(subject))) return AccessStatus.ENEMY;
        if (!eligibleVisitor(holder) || !(subject instanceof ServerPlayer || subject instanceof Villager
                || subject instanceof Animal || subject instanceof IronGolem)) return AccessStatus.UNAUTHORIZED;
        UUID otherRealm = realmOf(subject).orElse(null);
        if (otherRealm != null && allies.test(realmId, otherRealm)) return AccessStatus.APPROVED;
        if (territoryId != null && territory(territoryId).filter(site -> site.realmId().equals(realmId)).isEmpty()) {
            territoryId = null;
        }
        long time = now();
        var grant = accessBook.active(realmId, territoryId, holder, time);
        if (grant != null) return grant.permanent() ? AccessStatus.APPROVED : AccessStatus.TEMPORARY;
        return legacyPermit(holder, realmId, territoryId, time, Permission.ENTER, null, null)
                ? AccessStatus.TEMPORARY : AccessStatus.UNAUTHORIZED;
    }

    public boolean defendingUnit(Entity subject, UUID realmId) {
        if (realmOf(subject).filter(realmId::equals).isEmpty()) return false;
        if (subject instanceof ServerPlayer) {
            return subject.getUUID().equals(realmId) || member(subject.getUUID()).filter(TerritoryMember::military).isPresent();
        }
        return subject instanceof IronGolem
                || npcIdentity.apply(subject).filter(identity -> identity.realmId().equals(realmId)
                        && identity.rank().isAtLeast(Rank.SILVER)).isPresent()
                || roster.find(subject.getUUID()).filter(profile -> profile.role().military()).isPresent();
    }

    public boolean mayOpenGate(Entity actor, Territory territory) {
        return switch (access(territory.realmId(), actor, territory.id())) {
            case MEMBER, APPROVED, TEMPORARY -> true;
            case UNAUTHORIZED, ENEMY -> false;
        };
    }

    public boolean mayEnterAtGate(Entity actor, Territory territory, UUID gate, BlockPos position) {
        Territory latest = current(territory);
        return latest != null && position != null && latest.bounds().contains(position) && mayOpenGate(actor, latest);
    }

    private boolean eligibleVisitor(UUID holder) {
        var member = member(holder).orElse(null);
        return member == null || member.badge().active();
    }

    public void validate(UUID realmId, TerritoryBounds bounds) {
        validateShape(bounds, limits.sideLength());
        requireFree(bounds, null);
        validateCapacity(realmId, bounds, null);
    }

    public void validate(ServerLevel level, UUID realmId, TerritoryBounds bounds) {
        validateDimension(level, bounds);
        validate(realmId, bounds);
    }

    public Territory found(UUID founder, String kingdomName, String territoryName, TerritoryBounds bounds, RealmStyle style) {
        if (realmOf(founder).isPresent() || member(founder).isPresent()) {
            throw new IllegalStateException("Leave your current realm before founding another.");
        }
        Objects.requireNonNull(style);
        String label = Territory.requireName(territoryName);
        validate(founder, bounds);
        kingdoms.create(founder, kingdomName);
        Territory first = new Territory(UUID.randomUUID(), founder, label, bounds, TerritoryStatus.PEACE, false, true);
        insert(first);
        styles.put(founder, style);
        capitals.put(founder, first.id());
        changed(founder, founder, "found", label);
        return first;
    }

    public Territory found(ServerLevel level, UUID founder, String kingdomName, String territoryName,
                           TerritoryBounds bounds, RealmStyle style) {
        validateDimension(level, bounds);
        return found(founder, kingdomName, territoryName, bounds, style);
    }

    public Territory claim(UUID actor, UUID realmId, String name, TerritoryBounds bounds) {
        requireAuthority(actor, realmId, Permission.MANAGE_TERRITORY, null);
        validate(realmId, bounds);
        return addTerritory(actor, realmId, name, bounds);
    }

    /** Called by server world generation after validating the physical structure placement. */
    public Territory claimGenerated(ServerLevel level, UUID realmId, String name, TerritoryBounds bounds) {
        if (!kingdomExists(realmId) || !list(realmId).isEmpty()) {
            throw new IllegalStateException("A generated city requires a new realm without territory.");
        }
        if (records.size() >= MAX_TERRITORIES) throw new IllegalStateException("The world territory limit is full.");
        validateDimension(level, bounds);
        validateShape(bounds, MAX_GENERATED_SIDE);
        requireFree(bounds, null);
        return addTerritory(realmId, realmId, name, bounds);
    }

    private Territory addTerritory(UUID actor, UUID realmId, String name, TerritoryBounds bounds) {
        String label = Territory.requireName(name);
        boolean first = list(realmId).isEmpty();
        Territory territory = new Territory(UUID.randomUUID(), realmId, label, bounds, TerritoryStatus.PEACE, false, first);
        insert(territory);
        if (first) capitals.put(realmId, territory.id());
        changed(realmId, actor, "claim", label);
        return territory;
    }

    public Territory claim(ServerLevel level, UUID actor, UUID realmId, String name, TerritoryBounds bounds) {
        validateDimension(level, bounds);
        return claim(actor, realmId, name, bounds);
    }

    public Territory resize(UUID actor, UUID territoryId, TerritoryBounds bounds) {
        Territory original = checkedResize(actor, territoryId, bounds);
        Territory updated = new Territory(original.id(), original.realmId(), original.name(), bounds, original.status(),
                false, original.capital());
        replace(updated);
        changed(updated.realmId(), actor, "resize", updated.name());
        return updated;
    }

    public void validateResize(ServerLevel level, UUID actor, UUID territoryId, TerritoryBounds bounds) {
        validateDimension(level, bounds);
        checkedResize(actor, territoryId, bounds);
    }

    private Territory checkedResize(UUID actor, UUID territoryId, TerritoryBounds bounds) {
        Territory original = requireExact(territoryId);
        requireAuthority(actor, original.realmId(), Permission.MANAGE_TERRITORY, territoryId);
        boolean shrinking = original.bounds().encloses(bounds);
        if (!shrinking && !bounds.encloses(original.bounds())) {
            throw new IllegalArgumentException("Expand or shrink a rectangle without moving it or changing dimension.");
        }
        validateShape(bounds, shrinking ? MAX_GENERATED_SIDE : limits.sideLength());
        requireFree(bounds, original.id());
        if (!shrinking) validateCapacity(original.realmId(), bounds, original.id());
        for (VisitorPermit permit : permits.values()) {
            if (permit.territoryId().equals(territoryId) && !bounds.encloses(permit.zone())) {
                throw new IllegalStateException("Revoke affected visitor permits before narrowing this territory.");
            }
        }
        return original;
    }

    public Territory resize(ServerLevel level, UUID actor, UUID territoryId, TerritoryBounds bounds) {
        validateDimension(level, bounds);
        return resize(actor, territoryId, bounds);
    }

    public void abandon(UUID actor, UUID territoryId) {
        Territory original = requireExact(territoryId);
        requireAuthority(actor, original.realmId(), Permission.MANAGE_TERRITORY, territoryId);
        erase(original);
        revokeTerritoryPermits(territoryId);
        capitals.remove(original.realmId(), territoryId);
        chooseCapital(original.realmId());
        changed(original.realmId(), actor, "abandon", original.name());
    }

    public void setCapital(UUID actor, UUID territoryId) {
        Territory territory = requireTerritory(territoryId);
        requireAuthority(actor, territory.realmId(), Permission.MANAGE_TERRITORY, territoryId);
        if (!territoryId.equals(capitals.put(territory.realmId(), territoryId))) {
            changed(territory.realmId(), actor, "capital", territory.name());
        }
    }

    public void setStyle(UUID actor, UUID realmId, RealmStyle style) {
        requireAuthority(actor, realmId, Permission.MANAGE_TERRITORY, null);
        if (!Objects.requireNonNull(style).equals(styles.put(realmId, style))) {
            changed(realmId, actor, "style", style.icon());
        }
    }

    public Territory setStatus(UUID actor, UUID territoryId, TerritoryStatus status) {
        Territory territory = requireExact(territoryId);
        requireAuthority(actor, territory.realmId(), Permission.MANAGE_GATES, territoryId);
        if (territory.status() == status) return territory;
        Territory updated = new Territory(territory.id(), territory.realmId(), territory.name(), territory.bounds(),
                status, false, territory.capital());
        replace(updated);
        changed(updated.realmId(), actor, "status", status.name());
        return updated;
    }

    public TransferOffer transfer(UUID actor, UUID territoryId, UUID nextRealmId) {
        Territory territory = requireExact(territoryId);
        requireAuthority(actor, territory.realmId(), Permission.MANAGE_TERRITORY, territoryId);
        if (territory.realmId().equals(nextRealmId) || !kingdomExists(nextRealmId)) {
            throw new IllegalArgumentException("Choose a different, existing realm.");
        }
        validateCapacity(nextRealmId, territory.bounds(), territoryId);
        transferOffers.values().removeIf(offer -> offer.territoryId().equals(territoryId));
        if (transferOffers.size() >= MAX_TERRITORIES) throw new IllegalStateException("Too many pending transfers.");
        var offer = new TransferOffer(UUID.randomUUID(), territory.realmId(), nextRealmId, actor, territoryId,
                territory.bounds(), now() + TRANSFER_LIFETIME);
        transferOffers.put(offer.id(), offer);
        return offer;
    }

    public List<TransferOffer> transfers(UUID realmId) {
        long time = now();
        return transferOffers.values().stream().filter(offer -> offer.expiresAtMillis() > time
                && (offer.fromRealm().equals(realmId) || offer.nextRealm().equals(realmId)))
                .sorted(Comparator.comparingLong(TransferOffer::expiresAtMillis)).toList();
    }

    public Territory acceptTransfer(UUID actor, UUID offerId) {
        var offer = transferOffers.get(offerId);
        if (offer == null || offer.expiresAtMillis() <= now()) throw new IllegalStateException("Transfer offer expired.");
        requireAuthority(actor, offer.nextRealm(), Permission.MANAGE_TERRITORY, null);
        Territory source = requireExact(offer.territoryId());
        if (!source.realmId().equals(offer.fromRealm()) || !source.bounds().equals(offer.bounds())
                || !mayRealm(offer.actor(), offer.fromRealm(), Permission.MANAGE_TERRITORY, source.id())) {
            throw new IllegalStateException("The source offer changed or is no longer authorized.");
        }
        Territory updated = changeOwner(source, offer.nextRealm(), TerritoryStatus.PEACE, actor, "transfer");
        transferOffers.remove(offerId);
        return updated;
    }

    /** Only call after a trusted in-world timed conquest path approves this specific territory. */
    public Territory annexVerified(UUID attackerOwner, UUID territoryId) {
        Territory source = requireExact(territoryId);
        Realm attack = kingdoms.realm(attackerOwner).orElseThrow(() -> new IllegalStateException("No attacking realm."));
        Realm defender = kingdoms.realm(source.realmId()).orElseThrow(() -> new IllegalStateException("No defending realm."));
        if (!kingdoms.atWar(attack.id(), defender.id())) throw new IllegalStateException("Annexation requires active war.");
        return changeOwner(source, attackerOwner, TerritoryStatus.OCCUPATION, attackerOwner, "annex");
    }

    /** Commit a verified whole-realm conquest alongside the core's transactional realm merge. */
    public List<Territory> annexRealmVerified(UUID winner, UUID defeated, Runnable coreConquest) {
        if (!atWar(winner, defeated)) throw new IllegalStateException("Annexation requires active war.");
        return reassignHoldings(winner, defeated, coreConquest, false);
    }

    /** Mirror an authorized killing-blow transaction without invoking the timed war campaign. */
    public List<Territory> occupyAfterMonarchDeath(UUID winner, UUID defeated, Runnable coreConquest) {
        return reassignHoldings(winner, defeated, coreConquest, true);
    }

    private List<Territory> reassignHoldings(UUID winner, UUID defeated, Runnable coreConquest, boolean succession) {
        var parcels = records.values().stream().filter(territory -> territory.realmId().equals(defeated)).toList();
        var formerSubjects = new HashSet<>(kingdoms.realm(defeated).orElseThrow().citizens());
        formerSubjects.add(defeated);
        boolean winnerHasCapital = !list(winner).isEmpty();
        UUID retainedCapital = capitals.get(defeated);
        boolean newRuler = succession && !kingdoms.hasRealm(winner);
        RealmStyle inheritedStyle = newRuler ? styles.get(defeated) : null;
        coreConquest.run();
        if (newRuler) {
            var formerMembership = members.get(winner);
            if (formerMembership != null && !formerMembership.realmId().equals(winner)) {
                depart(formerMembership, winner, "assume crown");
            }
        }
        var annexed = new ArrayList<Territory>(parcels.size());
        // Inherited parcels keep their original dimensions and do not count as a new placement.
        for (Territory lost : parcels) {
            var site = new Territory(lost.id(), winner, lost.name(), lost.bounds(), TerritoryStatus.OCCUPATION, false, false);
            replace(site);
            annexed.add(site);
            revokeTerritoryPermits(site.id());
        }
        if (!winnerHasCapital && !annexed.isEmpty()) {
            UUID capital = annexed.stream().map(Territory::id).filter(id -> id.equals(retainedCapital))
                    .findFirst().orElseGet(() -> annexed.getFirst().id());
            capitals.put(winner, capital);
        }
        removeRealm(defeated);
        if (inheritedStyle != null) styles.put(winner, inheritedStyle);
        for (UUID subject : formerSubjects) accessBook.withdraw(winner, subject);
        permits.values().stream().filter(permit -> permit.realmId().equals(winner) && formerSubjects.contains(permit.holder()))
                .map(VisitorPermit::id).toList().forEach(this::removePermit);
        changed(winner, winner, "annex realm", defeated.toString());
        return annexed.stream().map(this::withCapital).toList();
    }

    public TerritoryMember appoint(UUID actor, UUID realmId, UUID holder, Rank rank) {
        requireAuthority(actor, realmId, Permission.MANAGE_MEMBERS, null);
        requireRankControl(actor, realmId, holder, rank);
        if (kingdoms.hasRealm(holder) || animals.containsKey(holder)
                || kingdoms.citizenOwner(holder).filter(owner -> !owner.equals(realmId)).isPresent()) {
            throw new IllegalStateException("This UUID belongs to a different realm or is not a person.");
        }
        TerritoryMember old = members.get(holder);
        if (old != null && validMember(old) && !old.realmId().equals(realmId)) {
            throw new IllegalStateException("The person must leave the other realm first.");
        }
        if (old != null && old.realmId().equals(realmId) && validMember(old)) {
            return setRank(actor, holder, rank);
        }
        if (members.size() >= MAX_MEMBERS || members(realmId).size() >= MAX_MEMBERS_PER_REALM) {
            throw new IllegalStateException("The realm member limit has been reached.");
        }
        TerritoryMember member = new TerritoryMember(holder, realmId, rank, false,
                new Badge(UUID.randomUUID(), holder, realmId, rank, true), Set.of());
        members.put(holder, member);
        changed(realmId, actor, "appoint", holder + " " + rank.name());
        return member;
    }

    public TerritoryMember setRank(UUID actor, UUID holder, Rank rank) {
        TerritoryMember target = requireMember(holder);
        requireAuthority(actor, target.realmId(), Permission.MANAGE_BADGES, null);
        requireRankControl(actor, target.realmId(), holder, rank);
        Set<TerritoryMember.Grant> retained = new HashSet<>();
        for (var grant : target.grants()) {
            if (rank.isAtLeast(grant.permission().minimumRank())
                    && !requiresRealmCommandRank(rank, grant.permission(), grant.scope())) retained.add(grant);
        }
        return updateMember(actor, target, rank, target.military(), retained, target.badge().active(), "rank", true);
    }

    public TerritoryMember setMilitary(UUID actor, UUID holder, boolean military) {
        TerritoryMember target = requireMember(holder);
        requireAuthority(actor, target.realmId(), Permission.TRAIN, null);
        requireRankControl(actor, target.realmId(), holder, target.rank());
        if (military && !target.rank().isAtLeast(Rank.SILVER)) {
            throw new IllegalStateException("Military duty requires Silver rank or higher.");
        }
        Set<TerritoryMember.Grant> retained = new HashSet<>(target.grants());
        if (!military) retained.removeIf(grant -> grant.permission().requiresMilitary());
        return updateMember(actor, target, target.rank(), military, retained, target.badge().active(), "military", false);
    }

    public TerritoryMember grant(UUID actor, UUID holder, Permission permission, UUID scope) {
        TerritoryMember target = requireMember(holder);
        requireAuthority(actor, target.realmId(), Permission.MANAGE_BADGES, null);
        requireRankControl(actor, target.realmId(), holder, target.rank());
        requireAuthority(actor, target.realmId(), permission, scope);
        if (permission.ordinary() || !target.rank().isAtLeast(permission.minimumRank())
                || permission.requiresMilitary() && !target.military()) {
            throw new IllegalStateException("The member cannot receive this delegation at their rank or duty.");
        }
        if (requiresRealmCommandRank(target.rank(), permission, scope)) {
            throw new IllegalStateException("Gold and Emerald officers must be assigned specific soldiers. Realm-wide command requires Diamond.");
        }
        Set<TerritoryMember.Grant> grants = new HashSet<>(target.grants());
        grants.add(new TerritoryMember.Grant(permission, scope));
        return updateMember(actor, target, target.rank(), target.military(), grants,
                target.badge().active(), "grant " + permission.name(), false);
    }

    public TerritoryMember removeGrant(UUID actor, UUID holder, Permission permission, UUID scope) {
        TerritoryMember target = requireMember(holder);
        requireAuthority(actor, target.realmId(), Permission.MANAGE_BADGES, null);
        requireRankControl(actor, target.realmId(), holder, target.rank());
        Set<TerritoryMember.Grant> grants = new HashSet<>(target.grants());
        grants.remove(new TerritoryMember.Grant(permission, scope));
        return updateMember(actor, target, target.rank(), target.military(), grants,
                target.badge().active(), "revoke " + permission.name(), false);
    }

    public TerritoryMember revoke(UUID actor, UUID holder) {
        TerritoryMember target = requireMember(holder);
        requireAuthority(actor, target.realmId(), Permission.MANAGE_BADGES, null);
        requireRankControl(actor, target.realmId(), holder, target.rank());
        return updateMember(actor, target, target.rank(), target.military(), target.grants(), false, "revoke badge", false);
    }

    public TerritoryMember reissue(UUID actor, UUID holder) {
        TerritoryMember target = requireMember(holder);
        requireAuthority(actor, target.realmId(), Permission.MANAGE_BADGES, null);
        requireRankControl(actor, target.realmId(), holder, target.rank());
        return updateMember(actor, target, target.rank(), target.military(), target.grants(), true, "reissue badge", true);
    }

    public void expel(UUID actor, UUID holder) {
        TerritoryMember target = requireMember(holder);
        requireAuthority(actor, target.realmId(), Permission.MANAGE_MEMBERS, null);
        requireRankControl(actor, target.realmId(), holder, target.rank());
        depart(target, actor, "expel");
    }

    public void withdrawDeceasedCitizen(UUID holder) {
        var member = members.get(holder);
        if (member != null && kingdoms.citizenOwner(holder).filter(member.realmId()::equals).isPresent()) {
            depart(member, holder, "death");
        }
    }

    public void leave(UUID holder) {
        depart(requireMember(holder), holder, "leave");
    }

    public void removeRealm(UUID realmId) {
        List<Territory> removed = records.values().stream().filter(territory -> territory.realmId().equals(realmId)).toList();
        removed.forEach(this::erase);
        members.values().removeIf(member -> member.realmId().equals(realmId));
        animals.values().removeIf(realmId::equals);
        styles.remove(realmId);
        capitals.remove(realmId);
        transferOffers.values().removeIf(offer -> offer.fromRealm().equals(realmId) || offer.nextRealm().equals(realmId));
        List<UUID> invalid = permits.values().stream().filter(permit -> permit.realmId().equals(realmId))
                .map(VisitorPermit::id).toList();
        invalid.forEach(this::removePermit);
        accessBook.removeRealm(realmId);
        changed(realmId, realmId, "remove realm", "");
    }

    public void registerAnimal(UUID actor, UUID realmId, Entity animal) {
        requireAuthority(actor, realmId, Permission.MANAGE_ANIMALS, null);
        if (!(animal.level() instanceof ServerLevel level) || !animal.isAlive()
                || !(animal instanceof Animal) && !(animal instanceof IronGolem golem && golem.isPlayerCreated())
                || badge(animal).isPresent()) {
            throw new IllegalArgumentException("Only an eligible unregistered non-hostile creature can be registered.");
        }
        if (at(level, animal.blockPosition()).filter(territory -> !territory.realmId().equals(realmId)).isPresent()) {
            throw new IllegalStateException("An animal in a foreign territory cannot be registered.");
        }
        if (animal instanceof OwnableEntity owned && owned.getOwnerReference() != null
                && realmOf(owned.getOwnerReference().getUUID()).filter(realmId::equals).isEmpty()) {
            throw new IllegalStateException("The animal is already tamed by someone outside your realm.");
        }
        UUID old = animals.get(animal.getUUID());
        if (old != null && !realmId.equals(old) || old == null && animals.size() >= MAX_ANIMALS) {
            throw new IllegalStateException("The animal is affiliated elsewhere or registration is full.");
        }
        animals.put(animal.getUUID(), realmId);
        changed(realmId, actor, "register animal", animal.getUUID().toString());
        if (animal instanceof IronGolem golem) dev.kingdomsofmc.fabric.medieval.golem.GolemController.refreshOwnership(golem);
    }

    public void unregisterAnimal(UUID actor, UUID realmId, UUID animal) {
        requireAuthority(actor, realmId, Permission.MANAGE_ANIMALS, null);
        if (animals.remove(animal, realmId)) changed(realmId, actor, "unregister animal", animal.toString());
    }

    public boolean canProposeAccess(UUID actor, UUID realmId) {
        return mayRealm(actor, realmId, Permission.PROPOSE_ACCESS);
    }

    public boolean canIssueAccess(UUID actor, UUID realmId, UUID territoryId, boolean permanent) {
        if (territoryId != null && territory(territoryId).filter(site -> site.realmId().equals(realmId)).isEmpty()) return false;
        return mayRealm(actor, realmId, Permission.MANAGE_ACCESS, territoryId)
                || !permanent && territoryId != null && mayRealm(actor, realmId, Permission.ISSUE_PERMITS, territoryId);
    }

    public List<UUID> militaryAccessTargets(UUID sourceRealm) {
        if (!kingdomExists(sourceRealm)) return List.of();
        var soldiers = kingdoms.realm(sourceRealm).orElseThrow().citizens().stream()
                .filter(member -> roster.find(member).filter(profile -> profile.role().military()).isPresent());
        return java.util.stream.Stream.concat(soldiers, nativeArmy.apply(sourceRealm).stream()).distinct().sorted().toList();
    }

    public List<AccessGrant> accessGrants(UUID realmId) {
        return accessBook.grants(realmId, now());
    }

    public List<AccessProposal> accessProposals(UUID realmId) {
        return accessBook.proposals(realmId, now());
    }

    public List<AccessGrant> grantAccess(UUID actor, UUID realmId, UUID territoryId, Collection<UUID> holders,
                                       int durationSeconds) {
        requireAccessAuthority(actor, realmId, territoryId, durationSeconds == 0);
        return issueAccess(checkedAccessRequest(actor, realmId, territoryId, holders, durationSeconds), actor);
    }

    public AccessProposal proposeAccess(UUID actor, UUID realmId, UUID territoryId, Collection<UUID> holders,
                                       int durationSeconds) {
        requireAuthority(actor, realmId, Permission.PROPOSE_ACCESS, null);
        AccessProposal proposal = checkedAccessRequest(actor, realmId, territoryId, holders, durationSeconds);
        accessBook.submit(proposal);
        changed(realmId, actor, "propose access", accessDetail(proposal.holders()));
        return proposal;
    }

    public List<AccessGrant> approveAccess(UUID actor, UUID proposalId) {
        AccessProposal proposal = requireAccessProposal(proposalId);
        requireAccessAuthority(actor, proposal.realmId(), proposal.territoryId(), proposal.permanent());
        requireAuthority(proposal.proposer(), proposal.realmId(), Permission.PROPOSE_ACCESS, null);
        checkedAccessRequest(actor, proposal.realmId(), proposal.territoryId(), proposal.holders(), proposal.durationSeconds());
        List<AccessGrant> result = issueAccess(proposal, actor);
        accessBook.remove(proposal);
        changed(proposal.realmId(), actor, "approve access", proposal.id().toString());
        return result;
    }

    public void rejectAccess(UUID actor, UUID proposalId) {
        AccessProposal proposal = requireAccessProposal(proposalId);
        if (!actor.equals(proposal.proposer())) {
            requireAccessAuthority(actor, proposal.realmId(), proposal.territoryId(), proposal.permanent());
        }
        accessBook.remove(proposal);
        changed(proposal.realmId(), actor, "reject access", accessDetail(proposal.holders()));
    }

    public void revokeAccess(UUID actor, UUID grantId) {
        AccessGrant grant = accessBook.grant(grantId);
        if (grant == null || !grant.active(now())) throw new IllegalStateException("The access grant no longer exists.");
        requireAccessAuthority(actor, grant.realmId(), grant.territoryId(), grant.permanent());
        accessBook.remove(grant);
        changed(grant.realmId(), actor, "revoke access", grant.holder().toString());
    }

    public List<AuditEvent> accessHistory(UUID realmId) {
        return history(realmId).stream().filter(event -> event.operation().endsWith(" access")
                || event.operation().endsWith(" permit")).toList();
    }

    private AccessProposal requireAccessProposal(UUID id) {
        AccessProposal proposal = accessBook.proposal(id);
        if (proposal == null || !proposal.active(now())) throw new IllegalStateException("The access proposal is no longer pending.");
        return proposal;
    }

    private void requireAccessAuthority(UUID actor, UUID realmId, UUID territoryId, boolean permanent) {
        if (!canIssueAccess(actor, realmId, territoryId, permanent)) {
            throw new IllegalStateException("Your rank and delegated area do not allow this access grant.");
        }
    }

    private AccessProposal checkedAccessRequest(UUID actor, UUID realmId, UUID territoryId, Collection<UUID> holders,
                                                int durationSeconds) {
        if (territoryId != null && territory(territoryId).filter(site -> site.realmId().equals(realmId)).isEmpty()) {
            throw new IllegalArgumentException("Select a territory belonging to this realm.");
        }
        if (holders.size() > Kingdoms.MAX_CITIZENS) throw new IllegalArgumentException("Too many visitors in one action.");
        List<UUID> recipients = holders.stream().distinct().sorted().toList();
        for (UUID holder : recipients) {
            if (actor.equals(holder) || !eligibleVisitor(holder) || enemy(realmId, holder)
                    || realmOf(holder).filter(realmId::equals).isPresent()) {
                throw new IllegalStateException("This recipient cannot receive a visitor grant.");
            }
        }
        return new AccessProposal(UUID.randomUUID(), realmId, territoryId, actor, recipients, durationSeconds, now());
    }

    private List<AccessGrant> issueAccess(AccessProposal request, UUID actor) {
        long expiry = request.permanent() ? 0 : now() + request.durationSeconds() * 1_000L;
        List<AccessGrant> granted = accessBook.issue(actor, request.realmId(), request.territoryId(), request.holders(), expiry);
        changed(request.realmId(), actor, "grant access", accessDetail(request.holders()));
        return granted;
    }

    private static String accessDetail(List<UUID> holders) {
        return holders.size() == 1 ? holders.getFirst().toString() : holders.size() + " soldiers";
    }

    public VisitorPermit issuePermit(UUID actor, UUID holder, UUID territoryId, UUID gateId, TerritoryBounds zone,
                                    Set<Permission> permissions, int durationSeconds) {
        Territory territory = requireTerritory(territoryId);
        requireAuthority(actor, territory.realmId(), Permission.ISSUE_PERMITS, territoryId);
        if (durationSeconds < 1 || durationSeconds > 604_800 || !territory.bounds().encloses(zone)) {
            throw new IllegalArgumentException("A visitor permit must cover space inside the territory and last at most seven days.");
        }
        if (permits.size() >= MAX_PERMITS || permits(territory.realmId()).size() >= MAX_PERMITS_PER_REALM) {
            throw new IllegalStateException("The visitor permit limit has been reached.");
        }
        Set<Permission> granted = EnumSet.of(Permission.ENTER);
        granted.addAll(permissions);
        if (enemy(territory.realmId(), holder)) throw new IllegalStateException("A realm at war cannot receive a visitor permit.");
        for (Permission permission : granted) requireAuthority(actor, territory.realmId(), permission, territoryId);
        VisitorPermit permit = new VisitorPermit(UUID.randomUUID(), holder, territory.realmId(), territoryId, gateId,
                actor, zone, granted, now() + durationSeconds * 1_000L);
        addPermit(permit);
        changed(territory.realmId(), actor, "issue permit", holder.toString());
        return permit;
    }

    public List<VisitorPermit> permits(UUID realmId) {
        return permits.values().stream().filter(permit -> permit.realmId().equals(realmId)).toList();
    }

    public void revokePermit(UUID actor, UUID permitId) {
        var permit = permits.get(permitId);
        if (permit == null) throw new IllegalStateException("The permit no longer exists.");
        requireAccessAuthority(actor, permit.realmId(), permit.territoryId(), false);
        removePermit(permitId);
        changed(permit.realmId(), actor, "revoke permit", permit.holder().toString());
    }

    public void tick() {
        long time = now();
        transferOffers.values().removeIf(offer -> offer.expiresAtMillis() <= time);
        if (time < nextAccessCleanup) return;
        nextAccessCleanup = time + 1_000L;
        var expired = permits.values().stream().filter(permit -> permit.expiresAtMillis() <= time)
                .toList();
        for (var permit : expired) {
            removePermit(permit.id());
            changed(permit.realmId(), permit.issuer(), "expire permit", permit.holder().toString());
        }
        for (var grant : accessBook.expired(time)) {
            accessBook.remove(grant);
            changed(grant.realmId(), grant.issuer(), "expire access", grant.holder().toString());
        }
        for (var proposal : accessBook.expiredProposals(time)) {
            accessBook.remove(proposal);
            changed(proposal.realmId(), proposal.proposer(), "expire proposed access", proposal.id().toString());
        }
    }

    private Territory current(Territory reference) {
        if (reference.legacy()) refreshLegacy();
        Territory latest = reference.legacy() ? legacyRecords.get(reference.id()) : records.get(reference.id());
        return latest != null && kingdomExists(latest.realmId()) ? latest : null;
    }

    private boolean legacyPermit(UUID actor, UUID realm, UUID territoryId, long time, Permission permission,
                                 Territory territory, BlockPos position) {
        if (territoryId == null) return false;
        Set<UUID> held = permitsByHolder.get(actor);
        if (held == null) return false;
        for (UUID id : held) {
            VisitorPermit permit = permits.get(id);
            if (permit != null && permit.territoryId().equals(territoryId) && permit.realmId().equals(realm)
                    && permit.expiresAtMillis() > time && permit.permissions().contains(permission)
                    && mayRealm(permit.issuer(), realm, Permission.ISSUE_PERMITS, territoryId)
                    && (territory == null || territory.status().permitsVisitors() && permit.zone().contains(position)
                    && mayRealm(permit.issuer(), realm, permission, territoryId))) return true;
        }
        return false;
    }

    private void addPermit(VisitorPermit permit) {
        permits.put(permit.id(), permit);
        permitsByHolder.computeIfAbsent(permit.holder(), ignored -> new HashSet<>()).add(permit.id());
    }

    private void removePermit(UUID id) {
        VisitorPermit permit = permits.remove(id);
        if (permit == null) return;
        Set<UUID> held = permitsByHolder.get(permit.holder());
        if (held != null) {
            held.remove(id);
            if (held.isEmpty()) permitsByHolder.remove(permit.holder());
        }
    }

    private void revokeTerritoryPermits(UUID territoryId) {
        permits.values().stream().filter(permit -> permit.territoryId().equals(territoryId)).map(VisitorPermit::id)
                .toList().forEach(this::removePermit);
        accessBook.removeTerritory(territoryId);
    }

    private Territory changeOwner(Territory source, UUID next, TerritoryStatus status, UUID actor, String event) {
        validateCapacity(next, source.bounds(), source.id());
        boolean first = list(next).isEmpty();
        Territory updated = new Territory(source.id(), next, source.name(), source.bounds(), status, false, first);
        replace(updated);
        capitals.remove(source.realmId(), source.id());
        chooseCapital(source.realmId());
        if (first) capitals.put(next, source.id());
        revokeTerritoryPermits(source.id());
        changed(source.realmId(), actor, event, source.name());
        changed(next, actor, event, source.name());
        return updated;
    }

    private TerritoryMember updateMember(UUID actor, TerritoryMember target, Rank rank, boolean military,
                                         Set<TerritoryMember.Grant> grants, boolean active, String action, boolean issue) {
        UUID id = issue ? UUID.randomUUID() : target.badge().id();
        var badge = new Badge(id, target.holder(), target.realmId(), rank, active);
        var updated = new TerritoryMember(target.holder(), target.realmId(), rank,
                military && rank.isAtLeast(Rank.SILVER), badge, grants);
        members.put(updated.holder(), updated);
        changed(updated.realmId(), actor, action, updated.holder().toString());
        return updated;
    }

    private void depart(TerritoryMember member, UUID actor, String event) {
        UUID holder = member.holder();
        kingdoms.citizenOwner(holder).filter(member.realmId()::equals).ifPresent(owner -> kingdoms.release(owner, holder));
        members.remove(holder);
        accessBook.withdraw(member.realmId(), holder);
        permits.values().stream().filter(permit -> permit.realmId().equals(member.realmId())
                && (permit.holder().equals(holder) || permit.issuer().equals(holder)))
                .map(VisitorPermit::id).toList().forEach(this::removePermit);
        changed(member.realmId(), actor, event, holder.toString());
    }

    private void requireRankControl(UUID actor, UUID realm, UUID holder, Rank next) {
        if (actor.equals(holder) || next == Rank.RUBY || kingdoms.hasRealm(holder)) {
            throw new IllegalStateException("Ruby and self-rank changes cannot be assigned.");
        }
        Rank leader = badge(actor).filter(badge -> badge.realmId().equals(realm) && badge.active())
                .map(Badge::rank).orElseThrow(() -> new IllegalStateException("The issuing authority has no active badge."));
        Rank current = badge(holder).filter(badge -> badge.realmId().equals(realm)).map(Badge::rank).orElse(Rank.COPPER);
        if (!leader.outranks(current) || !leader.outranks(next)) {
            throw new IllegalStateException("Only a higher rank may manage this member.");
        }
    }

    private Badge inheritedBadge(UUID holder, UUID realm, Rank rank) {
        return new Badge(stableId("badge:" + realm + ":" + holder + ":" + rank.name()), holder, realm, rank, true);
    }

    private boolean validMember(TerritoryMember member) {
        return kingdomExists(member.realmId()) && !kingdoms.hasRealm(member.holder())
                && kingdoms.citizenOwner(member.holder()).map(member.realmId()::equals).orElse(true);
    }

    private TerritoryMember requireMember(UUID holder) {
        return member(holder).orElseThrow(() -> new IllegalStateException("This person has no managed membership."));
    }

    private void requireAuthority(UUID actor, UUID realm, Permission permission, UUID scope) {
        if (!mayRealm(actor, realm, permission, scope)) {
            throw new IllegalStateException("Your active rank and delegated permissions do not allow this.");
        }
    }

    private boolean kingdomExists(UUID realm) { return realm != null && kingdoms.hasRealm(realm); }
    private long now() { return clock.getAsLong(); }

    private boolean enemy(UUID defendingRealm, UUID visitor) {
        return atWar(defendingRealm, affiliation(visitor));
    }

    private UUID affiliation(Entity subject) {
        if (!(subject instanceof ServerPlayer)) {
            var nativeRealm = npcIdentity.apply(subject).filter(identity -> kingdomExists(identity.realmId()));
            if (nativeRealm.isPresent()) return nativeRealm.orElseThrow().realmId();
        }
        return affiliation(subject.getUUID());
    }

    private UUID affiliation(UUID holder) {
        if (kingdoms.hasRealm(holder)) return holder;
        return kingdoms.citizenOwner(holder).or(() -> member(holder).map(TerritoryMember::realmId)).orElseGet(() -> animals.get(holder));
    }

    public boolean atWar(UUID defendingRealm, UUID visitorRealm) {
        if (visitorRealm == null || visitorRealm.equals(defendingRealm)) return false;
        Realm defender = kingdoms.realm(defendingRealm).orElse(null);
        Realm attacker = kingdoms.realm(visitorRealm).orElse(null);
        return defender != null && attacker != null && kingdoms.atWar(defender.id(), attacker.id());
    }

    private Territory requireTerritory(UUID id) {
        return territory(id).orElseThrow(() -> new IllegalStateException("The territory no longer exists."));
    }

    private Territory requireExact(UUID id) {
        Territory territory = requireTerritory(id);
        if (territory.legacy()) throw new IllegalStateException("Legacy chunk claims retain their original claim and capture rules.");
        return territory;
    }

    private void validateCapacity(UUID realm, TerritoryBounds added, UUID exclude) {
        if (records.size() >= MAX_TERRITORIES && exclude == null) throw new IllegalStateException("The world territory limit is full.");
        int count = 0;
        long combined = added.area();
        for (Territory territory : records.values()) {
            if (territory.realmId().equals(realm) && !territory.id().equals(exclude)) {
                count++;
                combined += territory.bounds().area();
            }
        }
        if (count >= limits.territoriesPerRealm() || combined > limits.totalArea()) {
            throw new IllegalStateException("The realm territory or total area limit has been reached.");
        }
    }

    public static void validateDimension(ServerLevel level, TerritoryBounds bounds) {
        if (!level.dimension().identifier().equals(bounds.dimension())) {
            throw new IllegalArgumentException("Both territory corners must be in the same dimension.");
        }
        int low = bounds.minY() == null ? level.getMinY() : bounds.minY();
        int high = bounds.maxY() == null ? level.getMaxY() : bounds.maxY();
        var min = new BlockPos(bounds.minX(), low, bounds.minZ());
        var max = new BlockPos(bounds.maxX(), high, bounds.maxZ());
        if (!level.isInsideBuildHeight(min) || !level.isInsideBuildHeight(max)
                || !level.getWorldBorder().isWithinBounds(min) || !level.getWorldBorder().isWithinBounds(max)) {
            throw new IllegalArgumentException("The territory extends outside the dimension's build bounds or world border.");
        }
    }

    private void validateShape(TerritoryBounds bounds, int maxSide) {
        if (bounds.minX() < -GLOBAL_AXIS_LIMIT || bounds.minZ() < -GLOBAL_AXIS_LIMIT
                || bounds.maxX() > GLOBAL_AXIS_LIMIT || bounds.maxZ() > GLOBAL_AXIS_LIMIT
                || bounds.width() > maxSide || bounds.depth() > maxSide
                || bounds.minY() != null && (bounds.minY() < -2_048 || bounds.maxY() > 2_047)) {
            throw new IllegalArgumentException("The selected rectangle is outside the permitted world or side-length bounds.");
        }
    }

    private void requireFree(TerritoryBounds bounds, UUID exclude) {
        Map<Long, ArrayList<Territory>> exact = exactIndex.get(bounds.dimension());
        refreshLegacy();
        Map<Long, Territory> legacy = legacyIndex.get(bounds.dimension());
        for (int x = bounds.minX() >> 4; x <= bounds.maxX() >> 4; x++) {
            for (int z = bounds.minZ() >> 4; z <= bounds.maxZ() >> 4; z++) {
                long key = ChunkPos.pack(x, z);
                if (legacy != null && legacy.containsKey(key)) {
                    throw new IllegalStateException("The selection overlaps a preserved legacy chunk claim.");
                }
                var list = exact == null ? null : exact.get(key);
                if (list == null) continue;
                for (Territory other : list) {
                    if (!other.id().equals(exclude) && other.bounds().overlaps(bounds)) {
                        throw new IllegalStateException("The selection overlaps " + other.name() + ".");
                    }
                }
            }
        }
    }

    private void insert(Territory territory) {
        records.put(territory.id(), territory);
        TerritoryBounds bounds = territory.bounds();
        var dimension = exactIndex.computeIfAbsent(bounds.dimension(), ignored -> new HashMap<>());
        for (int x = bounds.minX() >> 4; x <= bounds.maxX() >> 4; x++) {
            for (int z = bounds.minZ() >> 4; z <= bounds.maxZ() >> 4; z++) {
                dimension.computeIfAbsent(ChunkPos.pack(x, z), ignored -> new ArrayList<>()).add(territory);
            }
        }
    }

    private void erase(Territory territory) {
        records.remove(territory.id());
        TerritoryBounds bounds = territory.bounds();
        var dimension = exactIndex.get(bounds.dimension());
        if (dimension == null) return;
        for (int x = bounds.minX() >> 4; x <= bounds.maxX() >> 4; x++) {
            for (int z = bounds.minZ() >> 4; z <= bounds.maxZ() >> 4; z++) {
                long key = ChunkPos.pack(x, z);
                var cell = dimension.get(key);
                if (cell == null) continue;
                cell.removeIf(candidate -> candidate.id().equals(territory.id()));
                if (cell.isEmpty()) dimension.remove(key);
            }
        }
        if (dimension.isEmpty()) exactIndex.remove(bounds.dimension());
    }

    private void replace(Territory update) {
        erase(records.get(update.id()));
        insert(update);
    }

    private void refreshLegacy() {
        long actual = kingdoms.territoryRevision();
        if (actual == legacyVersion) return;
        legacyIndex.clear();
        legacyRecords.clear();
        for (Realm realm : kingdoms.all()) {
            for (Land land : realm.claims()) {
                Identifier dimension = Identifier.parse(land.dimension());
                UUID id = stableId("legacy:" + dimension + ":" + land.x() + ":" + land.z());
                int x = land.x() << 4;
                int z = land.z() << 4;
                Territory territory = new Territory(id, realm.owner(), "Chunk " + land.x() + ", " + land.z(),
                        new TerritoryBounds(dimension, x, z, x + 15, z + 15, null, null),
                        TerritoryStatus.PEACE, true, false);
                legacyRecords.put(id, territory);
                legacyIndex.computeIfAbsent(dimension, ignored -> new HashMap<>())
                        .put(ChunkPos.pack(land.x(), land.z()), territory);
            }
        }
        legacyVersion = actual;
    }

    private Territory withCapital(Territory territory) {
        UUID explicit = capitals.get(territory.realmId());
        boolean capital = explicit == null ? territory.capital() : explicit.equals(territory.id());
        if (capital == territory.capital()) return territory;
        return new Territory(territory.id(), territory.realmId(), territory.name(), territory.bounds(), territory.status(),
                territory.legacy(), capital);
    }

    private void chooseCapital(UUID realmId) {
        if (capitals.containsKey(realmId)) return;
        list(realmId).stream().findFirst().ifPresent(territory -> capitals.put(realmId, territory.id()));
    }

    private void changed(UUID realm, UUID actor, String event, String detail) {
        if (history.size() == MAX_HISTORY) history.removeFirst();
        history.addLast(new AuditEvent(now(), realm, actor, event, detail));
        revision++;
    }

    private static UUID stableId(String name) {
        return UUID.nameUUIDFromBytes(("kingdomsofmc/territory/" + name).getBytes(StandardCharsets.UTF_8));
    }
}
