package dev.kingdomsofmc.core;

import java.io.IOException;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/** World-scoped kingdom state, owned by the server thread. */
public final class Kingdoms {
    public static final int MAX_REALMS = 64;
    public static final int MAX_CITIZENS = 512;
    public static final int MAX_CLAIMS = 64;
    public static final int MAX_RESOURCE = 1_000_000;
    public static final long CAPTURE_TICKS = 600;
    private static final int CAPTURE_MAX_SAMPLE_GAP = 40;
    private static final Pattern NAME = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N}_-]{1,23}");
    private static final Pattern DIMENSION = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    public enum Resource { FOOD, WOOD, STONE, IRON, GOLD, TREASURY }

    public enum Reason {
        INVALID_NAME, OWNER_ALREADY_HAS_REALM, NAME_TAKEN, REALM_LIMIT, NO_REALM,
        UNKNOWN_RIVAL, SAME_REALM, NPC_ALREADY_RECRUITED, NPC_NOT_IN_REALM, CITIZEN_LIMIT,
        CLAIM_LIMIT, LAND_ALREADY_CLAIMED, LAND_NOT_CLAIMED, OWN_LAND, RESOURCE_LIMIT,
        INSUFFICIENT_RESOURCES, NOT_AT_WAR
    }

    public static final class Failure extends IllegalStateException {
        private static final long serialVersionUID = 1L;
        private final Reason reason;

        private Failure(Reason reason) {
            super(reason.name().toLowerCase(Locale.ROOT).replace('_', ' '));
            this.reason = reason;
        }

        public Reason reason() {
            return reason;
        }
    }

    public record Land(String dimension, int x, int z) {
        public Land {
            Objects.requireNonNull(dimension, "dimension");
            if (dimension.length() > 128 || !DIMENSION.matcher(dimension).matches()) {
                throw new IllegalArgumentException("Invalid dimension");
            }
        }
    }

    public record Realm(String id, String name, UUID owner, Set<UUID> citizens,
                        Map<Resource, Integer> resources, Set<Land> claims) {
        public Realm {
            citizens = Set.copyOf(citizens);
            resources = Map.copyOf(resources);
            claims = Set.copyOf(claims);
        }

        public int balance(Resource resource) {
            return resources.getOrDefault(resource, 0);
        }
    }

    /** first and second are sorted realm IDs. The offer comes from one side or is absent. */
    public record War(String first, String second, String peaceOfferedBy) { }

    public record Snapshot(List<Realm> realms, List<War> wars) {
        public Snapshot {
            realms = List.copyOf(realms);
            wars = List.copyOf(wars);
        }

        public void save(Path file) throws IOException {
            RealmStore.save(file, this);
        }
    }

    private record Conflict(String first, String second) {
        private static Conflict between(String first, String second) {
            return first.compareTo(second) < 0 ? new Conflict(first, second) : new Conflict(second, first);
        }
    }

    private record Capture(String attacker, long startTick, long lastTick) { }

    private static final class RealmState {
        private final String id;
        private final String name;
        private final UUID owner;
        private final Set<UUID> citizens = new HashSet<>();
        private final Set<Land> claims = new HashSet<>();
        private final Map<Resource, Integer> resources = new EnumMap<>(Resource.class);

        private RealmState(String id, String name, UUID owner) {
            this.id = id;
            this.name = name;
            this.owner = owner;
        }

        private Realm view() {
            return new Realm(id, name, owner, citizens, resources, claims);
        }
    }

    private final Map<UUID, RealmState> owners = new HashMap<>();
    private final Map<String, RealmState> realms = new HashMap<>();
    private final Map<Land, RealmState> territory = new HashMap<>();
    private final Map<UUID, RealmState> citizenship = new HashMap<>();
    private final Map<Conflict, Optional<String>> wars = new HashMap<>();
    private final Map<Land, Capture> captures = new HashMap<>();
    private Predicate<Land> additionalClaims = land -> false;
    private long revision;
    private long territoryRevision;

    public static Kingdoms load(Path file) throws IOException {
        return RealmStore.load(file);
    }

    public static Kingdoms loadBackup(Path file) throws IOException {
        return RealmStore.loadBackup(file);
    }

    public void save(Path file) throws IOException {
        snapshot().save(file);
    }

    /** Changes whenever durable state changes. Useful to skip redundant snapshots. */
    public long revision() {
        return revision;
    }

    public long territoryRevision() { return territoryRevision; }

    /** Bind the server's exact-territory index before accepting new legacy claims or NPC realms. */
    public void protectAdditionalClaims(Predicate<Land> overlaps) {
        additionalClaims = Objects.requireNonNull(overlaps);
    }

    /** Snapshot on the server thread. Its save method may be called off-thread. */
    public Snapshot snapshot() {
        List<War> warsInOrder = wars.entrySet().stream()
                .map(entry -> new War(entry.getKey().first(), entry.getKey().second(), entry.getValue().orElse(null)))
                .sorted(Comparator.comparing(War::first).thenComparing(War::second))
                .toList();
        return new Snapshot(all(), warsInOrder);
    }

    public Realm create(UUID owner, String name) {
        Objects.requireNonNull(owner, "owner");
        String display = Normalizer.normalize(Objects.requireNonNull(name, "name").strip(), Normalizer.Form.NFC);
        if (!NAME.matcher(display).matches()) throw new Failure(Reason.INVALID_NAME);
        String id = normalize(display);
        if (owners.containsKey(owner)) throw new Failure(Reason.OWNER_ALREADY_HAS_REALM);
        if (realms.containsKey(id)) throw new Failure(Reason.NAME_TAKEN);
        if (realms.size() >= MAX_REALMS) throw new Failure(Reason.REALM_LIMIT);

        RealmState realm = new RealmState(id, display, owner);
        owners.put(owner, realm);
        realms.put(id, realm);
        revision++;
        return realm.view();
    }

    public Optional<Realm> realm(UUID owner) {
        return viewOf(owners.get(owner));
    }

    public boolean hasRealm(UUID owner) { return owners.containsKey(owner); }

    public Optional<Realm> find(String id) {
        return viewOf(realms.get(normalize(id)));
    }

    public List<Realm> all() {
        return realms.values().stream()
                .sorted(Comparator.comparing(realm -> realm.id))
                .map(RealmState::view)
                .toList();
    }

    public void disband(UUID owner) {
        RealmState realm = requireRealm(owner);
        owners.remove(owner);
        realms.remove(realm.id);
        realm.citizens.forEach(citizenship::remove);
        realm.claims.forEach(land -> {
            territory.remove(land);
            captures.remove(land);
        });
        captures.values().removeIf(capture -> capture.attacker.equals(realm.id));
        wars.keySet().removeIf(conflict -> conflict.first.equals(realm.id) || conflict.second.equals(realm.id));
        if (!realm.claims.isEmpty()) territoryRevision++;
        revision++;
    }

    public void recruit(UUID owner, UUID npc) {
        RealmState realm = requireRealm(owner);
        Objects.requireNonNull(npc, "npc");
        if (citizenship.containsKey(npc)) throw new Failure(Reason.NPC_ALREADY_RECRUITED);
        if (realm.citizens.size() >= MAX_CITIZENS) throw new Failure(Reason.CITIZEN_LIMIT);
        realm.citizens.add(npc);
        citizenship.put(npc, realm);
        revision++;
    }

    public void release(UUID owner, UUID npc) {
        RealmState realm = requireRealm(owner);
        if (!realm.citizens.remove(npc)) throw new Failure(Reason.NPC_NOT_IN_REALM);
        citizenship.remove(npc);
        revision++;
    }

    public Optional<Realm> citizenRealm(UUID npc) {
        return viewOf(citizenship.get(npc));
    }

    public Optional<UUID> citizenOwner(UUID npc) {
        return Optional.ofNullable(citizenship.get(npc)).map(realm -> realm.owner);
    }

    public void transferCitizen(UUID previousOwner, UUID nextOwner, UUID npc) {
        RealmState source = requireRealm(previousOwner);
        RealmState target = requireRealm(nextOwner);
        if (source == target) throw new Failure(Reason.SAME_REALM);
        if (!source.citizens.contains(npc)) throw new Failure(Reason.NPC_NOT_IN_REALM);
        if (target.citizens.size() >= MAX_CITIZENS) throw new Failure(Reason.CITIZEN_LIMIT);
        source.citizens.remove(npc);
        target.citizens.add(npc);
        citizenship.put(npc, target);
        revision++;
    }

    public void add(UUID owner, Resource resource, int amount) {
        RealmState realm = requireRealm(owner);
        requirePositive(amount);
        int balance = realm.resources.getOrDefault(Objects.requireNonNull(resource, "resource"), 0);
        if (amount > MAX_RESOURCE - balance) throw new Failure(Reason.RESOURCE_LIMIT);
        realm.resources.put(resource, balance + amount);
        revision++;
    }

    public void spend(UUID owner, Resource resource, int amount) {
        spend(owner, Map.of(resource, amount));
    }

    public void spend(UUID owner, Map<Resource, Integer> costs) {
        RealmState realm = requireRealm(owner);
        costs.forEach((resource, amount) -> {
            requirePositive(amount);
            if (realm.resources.getOrDefault(resource, 0) < amount) {
                throw new Failure(Reason.INSUFFICIENT_RESOURCES);
            }
        });
        costs.forEach((resource, amount) -> {
            int remaining = realm.resources.get(resource) - amount;
            if (remaining == 0) realm.resources.remove(resource);
            else realm.resources.put(resource, remaining);
        });
        if (!costs.isEmpty()) revision++;
    }

    public void claim(UUID owner, Land land) {
        RealmState realm = requireRealm(owner);
        Objects.requireNonNull(land, "land");
        if (territory.containsKey(land) || additionalClaims.test(land)) throw new Failure(Reason.LAND_ALREADY_CLAIMED);
        checkClaimCapacity(realm);
        realm.claims.add(land);
        territory.put(land, realm);
        territoryRevision++;
        revision++;
    }

    /** Reserve an entire settlement footprint without partial ownership when a claim overlaps. */
    public void claimAll(UUID owner, Set<Land> lands) {
        RealmState realm = requireRealm(owner);
        Set<Land> requested = Set.copyOf(lands);
        for (Land land : requested) {
            if (territory.containsKey(land) || additionalClaims.test(land)) throw new Failure(Reason.LAND_ALREADY_CLAIMED);
        }
        if (requested.size() > MAX_CLAIMS - realm.claims.size()) throw new Failure(Reason.CLAIM_LIMIT);
        if (requested.isEmpty()) return;
        for (Land land : requested) territory.put(land, realm);
        realm.claims.addAll(requested);
        territoryRevision++;
        revision++;
    }

    public Optional<Realm> territory(Land land) {
        return viewOf(territory.get(land));
    }

    public Optional<UUID> territoryOwner(Land land) {
        return Optional.ofNullable(territory.get(land)).map(realm -> realm.owner);
    }

    public void unclaim(UUID owner, Land land) {
        RealmState realm = requireRealm(owner);
        if (!realm.claims.remove(land)) throw new Failure(Reason.LAND_NOT_CLAIMED);
        territory.remove(land);
        captures.remove(land);
        territoryRevision++;
        revision++;
    }

    public void war(UUID owner, String rivalId) {
        Conflict conflict = conflict(owner, rivalId);
        if (wars.putIfAbsent(conflict, Optional.empty()) == null) revision++;
    }

    /** First call proposes a ceasefire. A call from the other owner accepts it. */
    public boolean offerPeace(UUID owner, String rivalId) {
        RealmState realm = requireRealm(owner);
        Conflict conflict = conflict(owner, rivalId);
        Optional<String> offer = wars.get(conflict);
        if (offer == null) throw new Failure(Reason.NOT_AT_WAR);
        if (offer.isEmpty()) {
            wars.put(conflict, Optional.of(realm.id));
            revision++;
            return false;
        }
        if (offer.orElseThrow().equals(realm.id)) return false;
        wars.remove(conflict);
        captures.entrySet().removeIf(entry -> {
            RealmState defender = territory.get(entry.getKey());
            return defender != null && conflict.equals(Conflict.between(entry.getValue().attacker, defender.id));
        });
        revision++;
        return true;
    }

    public boolean atWar(String first, String second) {
        return wars.containsKey(Conflict.between(normalize(first), normalize(second)));
    }

    /** Merge a defeated realm after the world adapter verifies control of its seat. */
    public Realm annex(UUID conqueror, UUID defeated) {
        return annex(conqueror, defeated, requireRealm(defeated).citizens);
    }

    /** Validate ownership, capacity and the accepted population before any settlement side effects. */
    public void validateAnnexation(UUID conqueror, UUID defeated, Set<UUID> acceptedCitizens) {
        RealmState winner = requireRealm(conqueror);
        RealmState loser = requireRealm(defeated);
        if (winner == loser) throw new Failure(Reason.SAME_REALM);
        if (!atWar(winner.id, loser.id)) throw new Failure(Reason.NOT_AT_WAR);
        validateAbsorption(winner, loser, acceptedCitizens);
    }

    private static void validateAbsorption(RealmState winner, RealmState loser, Set<UUID> acceptedCitizens) {
        if (!loser.citizens.containsAll(acceptedCitizens)) throw new Failure(Reason.NPC_NOT_IN_REALM);
        if (loser.claims.size() > MAX_CLAIMS - winner.claims.size()) throw new Failure(Reason.CLAIM_LIMIT);
        if (acceptedCitizens.size() > MAX_CITIZENS - winner.citizens.size()) throw new Failure(Reason.CITIZEN_LIMIT);
        loser.resources.forEach((resource, amount) -> {
            if (amount > MAX_RESOURCE - winner.resources.getOrDefault(resource, 0)) {
                throw new Failure(Reason.RESOURCE_LIMIT);
            }
        });
    }

    /** Transfer land and stock once. The world adapter chooses which residents accept citizenship. */
    public Realm annex(UUID conqueror, UUID defeated, Set<UUID> acceptedCitizens) {
        Set<UUID> acquiredCitizens = Set.copyOf(acceptedCitizens);
        validateAnnexation(conqueror, defeated, acquiredCitizens);
        return absorb(requireRealm(conqueror), requireRealm(defeated), acquiredCitizens);
    }

    /** The world adapter has verified a legitimate killing blow against this kingdom's current monarch. */
    public Realm occupyAfterMonarchDeath(UUID conqueror, UUID defeated, Set<UUID> acceptedCitizens) {
        Set<UUID> acquiredCitizens = Set.copyOf(acceptedCitizens);
        RealmState winner = validatedMonarchSuccessor(conqueror, defeated, acquiredCitizens);
        return absorb(winner, requireRealm(defeated), acquiredCitizens);
    }

    public void validateMonarchOccupation(UUID conqueror, UUID defeated, Set<UUID> acceptedCitizens) {
        validatedMonarchSuccessor(conqueror, defeated, acceptedCitizens);
    }

    private RealmState validatedMonarchSuccessor(UUID conqueror, UUID defeated, Set<UUID> acceptedCitizens) {
        Objects.requireNonNull(conqueror, "conqueror");
        if (conqueror.equals(defeated)) throw new Failure(Reason.SAME_REALM);
        RealmState loser = requireRealm(defeated);
        RealmState winner = owners.get(conqueror);
        if (winner == null) winner = new RealmState(loser.id, loser.name, conqueror);
        validateAbsorption(winner, loser, acceptedCitizens);
        return winner;
    }

    private Realm absorb(RealmState winner, RealmState loser, Set<UUID> acquiredCitizens) {
        Set<Land> acquiredLand = Set.copyOf(loser.claims);
        Map<Resource, Integer> acquiredResources = Map.copyOf(loser.resources);
        disband(loser.owner);
        owners.put(winner.owner, winner);
        realms.put(winner.id, winner);
        winner.claims.addAll(acquiredLand);
        acquiredLand.forEach(land -> territory.put(land, winner));
        winner.citizens.addAll(acquiredCitizens);
        acquiredCitizens.forEach(npc -> citizenship.put(npc, winner));
        acquiredResources.forEach((resource, amount) -> winner.resources.merge(resource, amount, Integer::sum));
        return winner.view();
    }

    /**
     * Record continuous presence in the target chunk. The adapter validates eligible presence
     * (including any nearby defenders) and samples whenever the server clock advances 20 ticks.
     * An interrupted attempt starts over and is intentionally not restored after a restart.
     */
    public boolean capture(UUID owner, Land land, long gameTick, boolean eligible) {
        RealmState attacker = requireRealm(owner);
        RealmState defender = territory.get(Objects.requireNonNull(land, "land"));
        if (!eligible) {
            cancelCapture(owner);
            return false;
        }
        if (gameTick < 0) throw new IllegalArgumentException("Negative game tick");
        if (defender == null) throw new Failure(Reason.LAND_NOT_CLAIMED);
        if (defender == attacker) throw new Failure(Reason.OWN_LAND);
        if (!atWar(attacker.id, defender.id)) throw new Failure(Reason.NOT_AT_WAR);
        checkClaimCapacity(attacker);
        captures.entrySet().removeIf(entry -> entry.getValue().attacker.equals(attacker.id) && !entry.getKey().equals(land));
        Capture capture = captures.get(land);
        if (capture == null || !capture.attacker.equals(attacker.id)
                || gameTick < capture.lastTick || gameTick - capture.lastTick > CAPTURE_MAX_SAMPLE_GAP) {
            captures.put(land, new Capture(attacker.id, gameTick, gameTick));
            return false;
        }
        if (gameTick - capture.startTick < CAPTURE_TICKS) {
            captures.put(land, new Capture(attacker.id, capture.startTick, gameTick));
            return false;
        }
        defender.claims.remove(land);
        attacker.claims.add(land);
        territory.put(land, attacker);
        captures.remove(land);
        territoryRevision++;
        revision++;
        return true;
    }

    public void cancelCapture(UUID owner) {
        RealmState attacker = owners.get(owner);
        if (attacker != null) captures.values().removeIf(capture -> capture.attacker.equals(attacker.id));
    }

    static Kingdoms fromSnapshot(Snapshot snapshot) {
        Kingdoms kingdoms = new Kingdoms();
        for (Realm realm : snapshot.realms()) {
            if (!kingdoms.create(realm.owner(), realm.name()).id().equals(realm.id())) {
                throw new IllegalArgumentException("Realm ID does not match its name");
            }
            realm.citizens().forEach(npc -> kingdoms.recruit(realm.owner(), npc));
            realm.resources().forEach((resource, amount) -> kingdoms.add(realm.owner(), resource, amount));
            realm.claims().forEach(land -> kingdoms.claim(realm.owner(), land));
        }
        for (War war : snapshot.wars()) {
            RealmState first = kingdoms.realms.get(war.first());
            Conflict conflict = kingdoms.conflict(first == null ? null : first.owner, war.second());
            if (!conflict.first.equals(war.first()) || !conflict.second.equals(war.second())
                    || kingdoms.atWar(war.first(), war.second())) {
                throw new IllegalArgumentException("Invalid or duplicate war");
            }
            kingdoms.war(first.owner, war.second());
            String offeredBy = war.peaceOfferedBy();
            if (conflict.first.equals(offeredBy)) kingdoms.offerPeace(first.owner, war.second());
            else if (conflict.second.equals(offeredBy)) kingdoms.offerPeace(kingdoms.realms.get(war.second()).owner, war.first());
            else if (offeredBy != null) throw new IllegalArgumentException("Invalid ceasefire offer");
        }
        kingdoms.revision = 0;
        kingdoms.territoryRevision = 0;
        return kingdoms;
    }

    private RealmState requireRealm(UUID owner) {
        RealmState realm = owners.get(owner);
        if (realm == null) throw new Failure(Reason.NO_REALM);
        return realm;
    }

    private Conflict conflict(UUID owner, String rivalId) {
        RealmState realm = requireRealm(owner);
        RealmState rival = realms.get(normalize(rivalId));
        if (rival == null) throw new Failure(Reason.UNKNOWN_RIVAL);
        if (rival == realm) throw new Failure(Reason.SAME_REALM);
        return Conflict.between(realm.id, rival.id);
    }

    private static void checkClaimCapacity(RealmState realm) {
        if (realm.claims.size() >= MAX_CLAIMS) throw new Failure(Reason.CLAIM_LIMIT);
    }

    private static void requirePositive(int amount) {
        if (amount <= 0) throw new IllegalArgumentException("Amount must be positive");
    }

    private static String normalize(String name) {
        return Normalizer.normalize(name.strip().toLowerCase(Locale.ROOT), Normalizer.Form.NFC);
    }

    private static Optional<Realm> viewOf(RealmState realm) {
        return Optional.ofNullable(realm).map(RealmState::view);
    }
}
