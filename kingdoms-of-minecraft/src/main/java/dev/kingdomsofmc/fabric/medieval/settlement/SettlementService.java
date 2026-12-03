package dev.kingdomsofmc.fabric.medieval.settlement;

import com.mojang.logging.LogUtils;
import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.core.Kingdoms.Land;
import dev.kingdomsofmc.core.Kingdoms.Realm;
import dev.kingdomsofmc.core.Kingdoms.Resource;
import dev.kingdomsofmc.fabric.IronChains;
import dev.kingdomsofmc.fabric.medieval.KingdomOptions;
import dev.kingdomsofmc.fabric.medieval.golem.GolemController;
import dev.kingdomsofmc.fabric.medieval.golem.GolemSupport;
import dev.kingdomsofmc.fabric.medieval.golem.WardenGolem;
import dev.kingdomsofmc.fabric.medieval.world.CityLayout;
import dev.kingdomsofmc.fabric.medieval.world.CityFortifications;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import dev.kingdomsofmc.fabric.territory.TerritoryService;
import dev.kingdomsofmc.fabric.territory.TerritoryStatus;
import dev.kingdomsofmc.fabric.territory.defense.BorderDefense.PostKind;
import dev.kingdomsofmc.fabric.territory.TerritoryService.NpcIdentity;
import dev.kingdomsofmc.fabric.villager.VillagerPresentation;
import dev.kingdomsofmc.fabric.wanderer.Wanderers;
import dev.kingdomsofmc.simulation.NpcRoster;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

import static dev.kingdomsofmc.fabric.medieval.settlement.SettlementData.Link;
import static dev.kingdomsofmc.fabric.medieval.settlement.SettlementData.Site;
import static dev.kingdomsofmc.fabric.medieval.settlement.SettlementData.Unit;

/** Realm integration for structures registered by a native settlement marker. */
public final class SettlementService implements GolemSupport {
    public static final String MARKER = "kingdomsofmc.medieval_settlement";
    private static final String PROVINCE_TAG = "kingdomsofmc.medieval_biome.";
    private static final String SCALE_TAG = "kingdomsofmc.medieval_scale.";
    private static final int MAX_NPC_REALMS = 40;
    private static final int MAX_UPDATES = 6;
    private static final int SPAWNS_PER_SITE_UPDATE = 4;
    private static final int GOLEM_IRON_COST = 36;
    private static final long SUCCESSION_GRACE = 7_200;
    private static final long GOLEM_REPLACEMENT_DELAY = 2_400;
    private static final long IRON_NOTICE_INTERVAL = 600;
    private static final long AGGRESSION_WINDOW = 100;
    private static final int WAR_PROVOCATIONS = 3;
    private static final int CIVILIAN_INTERVAL = 40;
    private static final int HOSTILE_MEMORY_RANGE = 15;
    private static final long BELL_SHELTER_TICKS = 300;
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Set<String> PROVINCES = Set.of("plains", "desert", "taiga", "snow", "savanna", "swamp", "jungle");
    private static final List<Duty> WORKERS = List.of(
            Duty.FARMER, Duty.SMITH, Duty.MERCHANT, Duty.BUILDER, Duty.CARPENTER, Duty.MINER, Duty.PORTER, Duty.CIVILIAN);
    private static final List<Duty> GUARDS = List.of(
            Duty.GATE_GUARD, Duty.ROYAL_GUARD, Duty.ARCHER, Duty.PATROL, Duty.CROSSBOWMAN, Duty.WALL_GUARD,
            Duty.INFANTRY, Duty.SHIELD_GUARD, Duty.CAPTAIN, Duty.CAVALRY, Duty.COMMANDER, Duty.GENERAL);

    public record Summary(UUID id, String realmName, String province, String scale, BlockPos center, BlockPos throne,
                          UUID ruler, UUID successor, int population, int guards, int golems, boolean occupied) { }
    public record MonarchOccupation(UUID defeated, String realmName, int civilians) { }

    private record Siege(UUID settlement, boolean acceptCivilians, long started, long lastSample) { }
    private record Aggression(UUID settlement, UUID aggressor) { }
    private record Incidents(long began, long lastHit, int hits) { }

    private final MinecraftServer server;
    private final Kingdoms kingdoms;
    private final NpcRoster roster;
    private final SettlementData data;
    private final CivilianSchedule civilianSchedule;
    private final List<Map<UUID, Villager>> civilianPhases = new ArrayList<>(CIVILIAN_INTERVAL);
    private final Map<UUID, Set<Villager>> loadedBuilders = new HashMap<>();
    private final Map<Villager, UUID> builderRealms = new HashMap<>();
    private final Set<GlobalPos> existingWideCities;
    private final Map<UUID, Site> members = new HashMap<>();
    private final Set<Villager> relocatingGateGuards = new HashSet<>();
    private final Map<UUID, Marker> pending = new LinkedHashMap<>();
    private final Map<UUID, CityPopulation> cityPopulation = new HashMap<>();
    private final Map<UUID, Siege> sieges = new HashMap<>();
    private final Set<UUID> besiegedCities = new HashSet<>();
    private final Map<UUID, Long> nextIronNotice = new HashMap<>();
    private final Map<Aggression, Incidents> provocations = new HashMap<>();
    private TerritoryService territories;
    private BiPredicate<UUID, UUID> occupationStockFits = (winner, loser) -> true;
    private BiConsumer<UUID, UUID> transferOccupationStock = (winner, loser) -> { };
    private Predicate<Villager> assignedProject = villager -> false;
    private Predicate<Villager> manualFollow = villager -> false;
    private int cursor;

    public SettlementService(MinecraftServer server, Kingdoms kingdoms, NpcRoster roster) {
        this.server = server;
        this.kingdoms = kingdoms;
        this.roster = roster;
        data = server.overworld().getDataStorage().computeIfAbsent(SettlementData.TYPE);
        civilianSchedule = new CivilianSchedule(data, this::notifyBedLoss);
        for (int phase = 0; phase < CIVILIAN_INTERVAL; phase++) civilianPhases.add(new LinkedHashMap<>());
        existingWideCities = data.sites.values().stream().filter(site -> site.width() > KingdomOptions.COMPACT_CITY_WIDTH)
                .map(site -> GlobalPos.of(ResourceKey.create(Registries.DIMENSION, site.dimension), site.center.atY(0)))
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        for (Site site : data.sites.values()) {
            for (var entry : site.units.entrySet()) {
                Unit unit = entry.getValue();
                if (unit.dead()) continue;
                members.put(unit.id(), site);
                if (unit.duty() != Duty.GATE_GUARD || unit.post().isEmpty()) continue;
                var old = unit.post().orElseThrow();
                var inside = interiorGatePost(site, old);
                if (!inside.equals(old)) {
                    entry.setValue(new Unit(unit.id(), unit.duty(), false, unit.changedAt(), Optional.of(inside), unit.mobile()));
                    data.setDirty();
                }
            }
        }
    }

    public void territories(TerritoryService service) {
        territories = Objects.requireNonNull(service);
    }

    public void setOccupationStock(BiPredicate<UUID, UUID> fits, BiConsumer<UUID, UUID> transfer) {
        occupationStockFits = Objects.requireNonNull(fits);
        transferOccupationStock = Objects.requireNonNull(transfer);
    }

    public void assignedProject(Predicate<Villager> active) {
        assignedProject = Objects.requireNonNull(active);
    }

    public void manualFollow(Predicate<Villager> active) {
        manualFollow = Objects.requireNonNull(active);
    }

    public void trackCivilian(Villager villager) {
        civilianPhases.get(civilianPhase(villager.getUUID())).put(villager.getUUID(), villager);
        refreshBuilder(villager);
    }

    public Set<Villager> loadedBuilders(UUID realm) {
        var workers = loadedBuilders.get(realm);
        return workers == null ? Set.of() : Set.copyOf(workers);
    }

    private void refreshBuilder(Villager villager) {
        UUID id = villager.getUUID();
        UUID owner = villager.isAlive() && !villager.isBaby()
                && roster.find(id).map(profile -> profile.role() == NpcRoster.Role.BUILDER).orElse(false)
                ? kingdoms.citizenOwner(id).orElse(null) : null;
        if (Objects.equals(builderRealms.get(villager), owner)) return;
        untrackBuilder(villager);
        if (owner != null) {
            builderRealms.put(villager, owner);
            loadedBuilders.computeIfAbsent(owner, ignored -> new HashSet<>()).add(villager);
        }
    }

    private void untrackBuilder(Villager villager) {
        UUID owner = builderRealms.remove(villager);
        if (owner == null) return;
        var workers = loadedBuilders.get(owner);
        if (workers != null && workers.remove(villager) && workers.isEmpty()) loadedBuilders.remove(owner);
    }

    private static int civilianPhase(UUID id) {
        return Math.floorMod(id.hashCode(), CIVILIAN_INTERVAL);
    }

    /** Immutable saved-city index for world generation workers. */
    public boolean protectsExistingCity(ServerLevel level, BlockPos center) {
        return existingWideCities.contains(GlobalPos.of(level.dimension(), center.atY(0)));
    }

    public void discoverLoaded() {
        for (ServerLevel level : server.getAllLevels()) {
            var markers = new ArrayList<Marker>();
            level.getEntities(EntityTypes.MARKER, SettlementService::settlementMarker, markers, 128);
            for (Marker marker : markers) onLoad(marker, level);
            var guards = new ArrayList<Villager>();
            level.getEntities(EntityTypes.VILLAGER, this::needsGateSentryMigration, guards, 128);
            for (Villager guard : guards) onLoad(guard, level);
        }
    }

    public void onLoad(Entity entity, ServerLevel level) {
        if (entity instanceof Villager villager) {
            Site site = members.get(villager.getUUID());
            Unit unit = site == null ? null : site.units.get(villager.getUUID());
            if (unit != null && unit.duty() == Duty.DISCHARGED) {
                discharge(site, villager);
                return;
            }
            if (unit != null) SettlementWork.professionLook(villager, unit.duty());
            reconcileGateGuard(level, villager, site, unit);
            trackCivilian(villager);
        }
        if (entity instanceof Marker marker && settlementMarker(marker)
                && !marker.entityTags().contains("kingdomsofmc.medieval_existing_village") && pending.size() < 128) {
            BlockPos center = markerCenter(marker);
            if (center == null) return;
            UUID id = siteId(level, center);
            Site site = data.sites.get(id);
            if (site == null || !site.initialized || !site.occupied && kingdoms.realm(id).isEmpty()) {
                Marker previous = pending.get(id);
                if (previous == null || !active(level, previous.blockPosition()) && active(level, marker.blockPosition())) {
                    pending.put(id, marker);
                }
            }
        }
    }

    public void onUnload(Entity entity, ServerLevel level) {
        if (entity instanceof Villager villager) {
            if (entity.getRemovalReason() != null && entity.getRemovalReason().shouldDestroy() && isAssignedRoyalGuard(villager)) {
                onDeath(villager);
            }
            relocatingGateGuards.remove(villager);
            civilianPhases.get(civilianPhase(villager.getUUID())).remove(villager.getUUID(), villager);
            untrackBuilder(villager);
            civilianSchedule.unload(villager);
        }
        if (entity instanceof Marker marker && settlementMarker(marker)) {
            BlockPos center = markerCenter(marker);
            if (center != null) pending.remove(siteId(level, center), marker);
        }
    }

    public void onDeath(LivingEntity entity) {
        if (!(entity instanceof Villager) && !(entity instanceof IronGolem)) return;
        if (entity instanceof Villager villager) civilianSchedule.forget(villager);
        UUID unit = entity.getUUID();
        if (data.links.remove(unit) != null) data.setDirty();
        // Invalid smith links are removed so another owner-selected smith can take over.
        if (entity instanceof Villager && data.links.values().removeIf(link -> link.smith().equals(unit))) data.setDirty();
        Site site = members.remove(unit);
        if (site == null) return;
        Unit old = site.units.get(unit);
        if (old == null || old.dead()) return;
        long now = server.overworld().getGameTime();
        if (old.duty() == Duty.GOLEM || !site.initialized || site.city != null && !site.populated) {
            site.units.put(unit, old.died(now));
        } else {
            site.units.remove(unit);
        }
        if (old.duty() != Duty.GOLEM) {
            kingdoms.citizenRealm(unit).ifPresent(realm -> kingdoms.release(realm.owner(), unit));
            roster.remove(unit);
        }
        if (unit.equals(site.ruler)) {
            site.ruler = null;
            site.vacantSince = now;
        }
        if (unit.equals(site.successor)) site.successor = null;
        data.setDirty();
    }

    private boolean isAssignedRoyalGuard(Villager villager) {
        Site site = members.get(villager.getUUID());
        Unit unit = site == null ? null : site.units.get(villager.getUUID());
        return unit != null && !unit.dead() && unit.duty() == Duty.ROYAL_GUARD
                && kingdoms.citizenOwner(unit.id()).filter(site.id::equals).isPresent();
    }

    private Site monarchSite(LivingEntity entity) {
        Site site = members.get(entity.getUUID());
        if (!(entity instanceof Villager) || site == null || site.occupied || !entity.getUUID().equals(site.ruler)) return null;
        Unit unit = site.units.get(entity.getUUID());
        return unit != null && !unit.dead() && unit.duty() == Duty.KING ? site : null;
    }

    public UUID monarchRealm(LivingEntity entity) {
        Site site = monarchSite(entity);
        return site == null ? null : site.id;
    }

    public boolean hasMonarch(UUID settlement) {
        Site site = data.sites.get(settlement);
        return site != null && !site.occupied && site.ruler != null;
    }

    public Map<UUID, UUID> pendingOccupations() {
        return Map.copyOf(data.pendingOccupations);
    }

    public boolean occupationPending(UUID settlement) {
        return data.pendingOccupations.containsKey(settlement);
    }

    /** Reserve the victor's claim before the normal death handler clears the ruler. */
    public Optional<MonarchOccupation> occupyAfterMonarchDeath(LivingEntity monarch, UUID winner) {
        Site site = monarchSite(monarch);
        if (site == null || monarch.isAlive() || winner.equals(site.id)
                || !(monarch.level() instanceof ServerLevel level)
                || controller(site).filter(site.id::equals).isEmpty()
                || data.pendingOccupations.putIfAbsent(site.id, winner) != null) {
            return Optional.empty();
        }
        data.setDirty();
        sieges.values().removeIf(siege -> siege.settlement().equals(site.id));
        besiegedCities.remove(site.id);
        return occupy(site, level, winner);
    }

    public Optional<MonarchOccupation> resolvePendingOccupation(UUID settlement) {
        UUID winner = data.pendingOccupations.get(settlement);
        Site site = data.sites.get(settlement);
        if (winner == null || site == null || site.ruler != null || site.occupied
                || controller(site).filter(site.id::equals).isEmpty()) return Optional.empty();
        ServerLevel level = level(site.dimension);
        return level == null ? Optional.empty() : occupy(site, level, winner);
    }

    private Optional<MonarchOccupation> occupy(Site site, ServerLevel level, UUID winner) {
        Realm former = kingdoms.realm(site.id).orElse(null);
        if (former == null) return Optional.empty();
        Set<UUID> accepted = civilianSuccessors(site, former);
        if (!occupationStockFits.test(winner, site.id)) throw new Kingdoms.Failure(Kingdoms.Reason.RESOURCE_LIMIT);
        if (territories == null) {
            kingdoms.occupyAfterMonarchDeath(winner, site.id, accepted);
        } else {
            territories.occupyAfterMonarchDeath(winner, site.id,
                    () -> kingdoms.occupyAfterMonarchDeath(winner, site.id, accepted));
        }
        transferOccupationStock.accept(winner, site.id);
        site.ruler = null;
        completeOccupation(site, level, accepted, server.overworld().getGameTime());
        data.pendingOccupations.remove(site.id);
        data.setDirty();
        cityPopulation.remove(site.id);
        return Optional.of(new MonarchOccupation(site.id, former.name(), accepted.size()));
    }

    public void onDamage(LivingEntity defender, DamageSource source) {
        if (!(source.getEntity() instanceof ServerPlayer attacker) || source.getDirectEntity() != attacker
                || !attacker.isAlive() || attacker.isCreative() || attacker.isSpectator()
                || attacker.level() != defender.level()) return;
        Site site = members.get(defender.getUUID());
        if (site == null || site.occupied || site.ruler == null || !(defender.level() instanceof ServerLevel level)
                || !site.dimension.equals(level.dimension().identifier()) || !close(defender, site.center, 44)
                || !(level.getEntity(site.ruler) instanceof Villager ruler) || !ruler.isAlive()) return;
        Realm sovereign = kingdoms.realm(site.id).orElse(null);
        UUID aggressor = attacker.getUUID();
        Realm foreign = kingdoms.realm(aggressor).orElse(null);
        if (sovereign == null || foreign == null || sovereign.owner().equals(aggressor)
                || kingdoms.atWar(sovereign.id(), foreign.id())) return;

        long now = server.overworld().getGameTime();
        Aggression key = new Aggression(site.id, aggressor);
        Incidents previous = provocations.get(key);
        if (previous != null && previous.lastHit() == now) return; // One swing can hit several residents.
        Incidents effect = previous == null || now < previous.lastHit() || now - previous.began() > AGGRESSION_WINDOW
                ? new Incidents(now, now, 1)
                : new Incidents(previous.began(), now, previous.hits() + 1);
        if (effect.hits() < WAR_PROVOCATIONS) {
            provocations.put(key, effect);
            return;
        }
        provocations.remove(key);
        kingdoms.war(site.id, foreign.id());
        VillageDefense.raiseAlarm(level, site.id, attacker);
        attacker.sendSystemMessage(Component.literal(sovereign.name() + " declared war after repeated attacks on its residents."));
    }

    public void tick(long now) {
        if (now % IRON_NOTICE_INTERVAL == 0) nextIronNotice.values().removeIf(until -> until <= now);
        provocations.values().removeIf(incidents -> now < incidents.lastHit() || now - incidents.began() > AGGRESSION_WINDOW);
        if (now % 20 == 0) {
            for (var guard : List.copyOf(relocatingGateGuards)) {
                if (settleGateGuardInside(guard)) relocatingGateGuards.remove(guard);
            }
        }
        seedLoaded(now);
        tickSieges(now);
        besiegedCities.clear();
        for (Siege siege : sieges.values()) besiegedCities.add(siege.settlement());
        if (data.sites.isEmpty()) return;
        List<Site> sites = List.copyOf(data.sites.values());
        int count = Math.min(MAX_UPDATES, sites.size());
        for (int index = 0; index < count; index++) {
            Site site = sites.get(Math.floorMod(cursor + index, sites.size()));
            ServerLevel level = level(site.dimension);
            if (level == null || !active(level, site)) continue;
            var owner = controller(site);
            if (owner.isEmpty()) continue;
            if (owner.orElseThrow().equals(site.id) && !occupationPending(site.id)) {
                if (site.city != null && !site.occupied && !site.populated) seedCity(level, site, now);
                considerSuccession(level, site, now);
            }
            replaceGolem(level, site, owner.orElseThrow(), now);
        }
        cursor = (cursor + count) % sites.size();
    }

    public void tickCivilians(long now) {
        int phase = Math.floorMod(now, CIVILIAN_INTERVAL);
        runCivilianPhase(civilianPhases.get(phase), now, false);
        runCivilianPhase(civilianPhases.get((phase + CIVILIAN_INTERVAL / 2) % CIVILIAN_INTERVAL), now, true);
    }

    private void runCivilianPhase(Map<UUID, Villager> residents, long now, boolean nearOnly) {
        for (var villager : residents.values()) {
            if (!nearOnly) refreshBuilder(villager);
            if (!villager.isAlive() || villager.isNoAi() || !(villager.level() instanceof ServerLevel level)
                    || !level.isPositionEntityTicking(villager.blockPosition())) continue;
            Site site = members.get(villager.getUUID());
            if (site != null && !site.dimension.equals(level.dimension().identifier())) continue;
            Unit unit = site == null ? null : site.units.get(villager.getUUID());
            if (unit != null && unit.duty() == Duty.KING) {
                if (!nearOnly && kingdoms.citizenOwner(unit.id()).isPresent()) SettlementWork.tickCourt(villager, site);
                continue;
            }
            UUID owner = civilianOwner(villager);
            if (owner == null && !independentCivilian(villager, unit)) {
                if (!nearOnly) {
                    if (civilianSchedule.isTracked(villager)) {
                        if (kingdoms.citizenOwner(villager.getUUID()).isPresent()) civilianSchedule.suspendHome(villager);
                        else civilianSchedule.forget(villager);
                    }
                    if (site != null && site.city != null && unit != null && unit.duty().military()) {
                        civilianSchedule.releaseMilitaryHome(villager, site.city);
                    }
                }
                continue;
            }
            if (nearOnly && !level.hasNearbyAlivePlayer(villager.getX(), villager.getY(), villager.getZ(), 96)) continue;
            clearExpiredThreat(villager, level);
            boolean alert = shouldShelter(villager, level, site, owner);
            boolean explicit = IronChains.isLinked(villager) || manualFollow.test(villager) || Wanderers.exitingMine(villager);
            BlockPos anchor = owner == null ? civilianSchedule.independentAnchor(level, villager)
                    : civilianAnchor(villager, level, site, owner);
            Predicate<BlockPos> bounds = owner == null
                    ? pos -> anchor.distSqr(pos) <= 48 * 48
                            && (territories == null || territories.at(level, pos).isEmpty())
                            && kingdoms.territory(land(level, pos)).isEmpty()
                    : pos -> ownsHome(level, site, owner, pos);
            boolean careerScheduled = owner != null && Wanderers.schedulesCareer(villager);
            boolean assigned = owner != null && (Wanderers.atActiveCareerSite(villager)
                    || !careerScheduled && Wanderers.profession(villager) != null || assignedProject.test(villager));
            boolean baseOrder = !alert && !CivilianSchedule.isNight(level) && Wanderers.orders(villager) != null
                    && Wanderers.orders(villager).base().isPresent();
            boolean nativeWorker = owner != null && unit != null && !site.adopted && unit.duty() != Duty.CIVILIAN
                    && !unit.dead() && !villager.isBaby() && Wanderers.selectedCareer(villager) == null && !assigned && !baseOrder;
            BlockPos workstation = assigned || baseOrder || nativeWorker || careerScheduled || villager.isBaby()
                    ? null : workstation(level, villager, bounds);
            civilianSchedule.update(villager, owner == null ? villager.getUUID() : owner, site == null ? null : site.city,
                    anchor, bounds, now, alert, explicit, assigned || nativeWorker || baseOrder, workstation);
            if (nativeWorker && !explicit && !alert && !CivilianSchedule.isNight(level)
                    && !villager.isSleeping() && !villager.isPassenger()) {
                SettlementWork.tickWorker(level, site, owner, kingdoms, roster, now, unit, villager);
            }
        }
    }

    private boolean independentCivilian(Villager villager, Unit unit) {
        return (unit == null || !unit.dead() && unit.duty() != Duty.DISCHARGED && !unit.duty().military())
                && VillageDefense.militaryRole(villager) == null
                && roster.find(villager.getUUID()).map(profile -> profile.training() == null && !profile.role().military())
                .orElse(true);
    }

    private static BlockPos workstation(ServerLevel level, Villager villager, Predicate<BlockPos> bounds) {
        var brain = villager.getBrain();
        var profession = villager.getVillagerData().profession().value();
        return brain.getMemory(MemoryModuleType.JOB_SITE)
                .filter(site -> inBounds(level, site, bounds) && level.getPoiManager().exists(site.pos(), profession.heldJobSite()))
                .or(() -> brain.getMemory(MemoryModuleType.POTENTIAL_JOB_SITE)
                        .filter(site -> inBounds(level, site, bounds) && level.getPoiManager().exists(site.pos(), profession.acquirableJobSite())))
                .map(GlobalPos::pos).orElse(null);
    }

    private static boolean inBounds(ServerLevel level, GlobalPos site, Predicate<BlockPos> bounds) {
        return site.dimension().equals(level.dimension()) && loaded(level, site.pos()) && bounds.test(site.pos());
    }

    private UUID civilianOwner(Villager villager) {
        UUID id = villager.getUUID();
        Site site = members.get(id);
        Unit unit = site == null ? null : site.units.get(id);
        if (unit != null && (unit.dead() || unit.duty().military() || unit.duty() == Duty.KING || unit.duty() == Duty.DISCHARGED)) return null;
        var profile = roster.find(id).orElse(null);
        if (profile != null && (profile.role().military() || profile.training() != null)) return null;
        return kingdoms.citizenOwner(id).orElse(null);
    }

    private boolean danger(Villager villager, ServerLevel level, Site site, UUID owner) {
        if (site != null && (besiegedCities.contains(site.id) || VillageDefense.shelterAlarm(level, site.id))) return true;
        if (VillageDefense.shelterAlarm(level, owner)) return true;
        return territories != null && territories.at(level, villager.blockPosition())
                .filter(territory -> territory.realmId().equals(owner) && territory.status() == TerritoryStatus.SIEGE).isPresent();
    }

    private boolean shouldShelter(Villager villager, ServerLevel level, Site site, UUID owner) {
        var brain = villager.getBrain();
        var hostile = brain.getMemory(MemoryModuleType.NEAREST_HOSTILE).orElse(null);
        boolean recentHit = brain.hasMemoryValue(MemoryModuleType.HURT_BY) && villager.getLastDamageSource() != null;
        boolean bell = brain.isActive(Activity.HIDE) && brain.getMemory(MemoryModuleType.HEARD_BELL_TIME)
                .filter(heardAt -> level.getGameTime() - heardAt <= BELL_SHELTER_TICKS).isPresent();
        return recentHit || activeHostile(villager, level, hostile) || bell || brain.isActive(Activity.RAID)
                || brain.isActive(Activity.PRE_RAID) || owner != null && danger(villager, level, site, owner);
    }

    private static void clearExpiredThreat(Villager villager, ServerLevel level) {
        var brain = villager.getBrain();
        var hostile = brain.getMemory(MemoryModuleType.NEAREST_HOSTILE).orElse(null);
        if (hostile != null && !activeHostile(villager, level, hostile)) brain.eraseMemory(MemoryModuleType.NEAREST_HOSTILE);
        if (brain.hasMemoryValue(MemoryModuleType.HURT_BY) && villager.getLastDamageSource() == null) {
            brain.eraseMemory(MemoryModuleType.HURT_BY);
        }
    }

    private static boolean activeHostile(Villager villager, ServerLevel level, LivingEntity hostile) {
        // Keep the vanilla sensor's own mob-specific detection; its largest range is 15 blocks.
        return hostile != null && hostile.isAlive() && hostile.level() == level
                && villager.distanceToSqr(hostile) <= HOSTILE_MEMORY_RANGE * HOSTILE_MEMORY_RANGE;
    }

    private boolean ownsHome(ServerLevel level, Site site, UUID owner, BlockPos pos) {
        if (territories != null && territories.owns(level, pos, owner)) return true;
        if (site != null && !site.dimension.equals(level.dimension().identifier())) return false;
        if (site != null && site.city != null && !site.city.contains(pos.getX(), pos.getZ(), 0)) return false;
        return kingdoms.territory(land(level, pos)).map(Realm::owner).filter(owner::equals).isPresent();
    }

    private BlockPos civilianAnchor(Villager villager, ServerLevel level, Site site, UUID owner) {
        if (site != null && site.dimension.equals(level.dimension().identifier())) {
            if (site.city != null) return CityPopulation.closest(site.city, CityLayout.District.RESIDENTIAL, villager.blockPosition());
            return site.adopted ? site.center : site.center.offset(-16, 0, 14);
        }
        var explicit = Wanderers.profession(villager);
        if (explicit != null && explicit.station().dimension().equals(level.dimension()) && ownsHome(level, null, owner, explicit.station().pos())) {
            return explicit.station().pos();
        }
        return civilianSchedule.independentAnchor(level, villager);
    }

    public boolean managesCivilianShelter(Villager villager) {
        return !villager.isNoAi() && civilianOwner(villager) != null;
    }

    public boolean permitsCivilianWork(Villager villager) {
        if (!(villager.level() instanceof ServerLevel level)) return false;
        if (IronChains.isLinked(villager) || manualFollow.test(villager)) return false;
        UUID owner = civilianOwner(villager);
        if (owner == null) return true; // Military training and travel keep their existing rules.
        return !CivilianSchedule.isNight(level) && !shouldShelter(villager, level, members.get(villager.getUUID()), owner);
    }

    public int housingShortage(UUID owner) {
        return civilianSchedule.shortage(owner);
    }

    public boolean lackingHome(Villager villager) {
        return civilianSchedule.lackingHome(villager);
    }

    public boolean hasAssignedHome(Villager villager) {
        return civilianSchedule.hasAssignedHome(villager);
    }

    private boolean notifyBedLoss(UUID owner, BlockPos position) {
        if (territories == null) return false;
        boolean sent = false;
        var message = Component.translatable("kingdomsofmc.recruitment.home_destroyed", position.toShortString());
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!territories.mayRealm(player.getUUID(), owner, Permission.RECRUIT)) continue;
            player.sendSystemMessage(message);
            sent = true;
        }
        return sent;
    }

    /** Used by the Command Stick after the manager chooses a bed for a civilian. */
    public void designateHome(ServerPlayer player, Villager villager, BlockPos clickedBed) {
        ServerLevel level = player.level();
        UUID owner = civilianOwner(villager);
        if (!server.isSameThread() || territories == null || owner == null || villager.level() != level
                || !player.isAlive() || player.isSpectator() || !villager.isAlive() || villager.isNoAi()
                || territories.realmOf(villager).filter(owner::equals).isEmpty()
                || !territories.mayRealm(player.getUUID(), owner, Permission.RECRUIT)) {
            throw new IllegalStateException("kingdomsofmc.recruitment.home_authority");
        }
        if (!clickedBed.closerToCenterThan(player.position(), 12.0D) || !level.isInsideBuildHeight(clickedBed)
                || !level.getWorldBorder().isWithinBounds(clickedBed)) {
            throw new IllegalStateException("kingdomsofmc.recruitment.invalid_home");
        }
        Site site = members.get(villager.getUUID());
        civilianSchedule.designateHome(level, villager, owner, site == null ? null : site.city, clickedBed,
                pos -> ownsHome(level, site, owner, pos));
    }

    public Optional<Summary> settlementAt(ServerLevel level, BlockPos position) {
        return nearest(level, position).map(this::summary);
    }

    public boolean isSovereignLand(ServerLevel level, BlockPos position) {
        return territories != null && territories.at(level, position).map(territory -> data.sites.containsKey(territory.realmId())).orElse(false)
                || isSovereignLand(land(level, position));
    }

    public boolean isSovereignLand(Land land) {
        return kingdoms.territory(land).map(realm -> data.sites.containsKey(realm.owner())).orElse(false);
    }

    public void onReleased(Villager villager) {
        civilianSchedule.forget(villager);
        if (members.containsKey(villager.getUUID())) detach(villager);
    }

    private void detach(Villager villager) {
        UUID id = villager.getUUID();
        Site site = members.remove(id);
        if (site == null) return;
        civilianSchedule.forget(villager);
        if (site.initialized && (site.city == null || site.populated)) site.units.remove(id);
        else {
            Unit unit = site.units.get(id);
            site.units.put(id, unit.died(server.overworld().getGameTime()));
        }
        if (id.equals(site.successor)) site.successor = null;
        VillageDefense.clearAssignment(villager);
        VillagerPresentation.setOutfit(villager, VillagerPresentation.Outfit.CIVILIAN);
        data.setDirty();
    }

    public void validateAdoption(ServerLevel level, BlockPos center, String province, List<Villager> residents) {
        province(province);
        checkVacant(level, center, true);
        if (residents.isEmpty() || residents.size() > KingdomOptions.current().civilianCap()) {
            throw new IllegalStateException("Select unclaimed villagers within the settlement population limit.");
        }
        Set<UUID> seen = new HashSet<>();
        for (Villager villager : residents) {
            if (villager.level() != level || !villager.isAlive() || !close(villager, center, 128)
                    || !seen.add(villager.getUUID()) || members.containsKey(villager.getUUID())
                    || kingdoms.citizenRealm(villager.getUUID()).isPresent()) {
                throw new IllegalStateException("Adoption requires nearby, living, unaffiliated villagers.");
            }
        }
        if (KingdomOptions.current().generateKing() && residents.stream().noneMatch(villager -> !villager.isBaby())) {
            throw new IllegalStateException("At least one adult villager is needed to appoint a king.");
        }
    }

    /** Register a legacy village without moving existing entities or editing its buildings. */
    public Summary adopt(ServerLevel level, BlockPos center, String province, List<Villager> residents) {
        validateAdoption(level, center, province, residents);
        Site site = new Site(siteId(level, center), level.dimension().identifier(), center,
                province(province), "small", true);
        long now = server.overworld().getGameTime();
        establishRealm(level, site);
        try {
            List<Villager> ordered = residents.stream().sorted(Comparator.comparing(Entity::getUUID)).toList();
            Villager king = KingdomOptions.current().generateKing()
                    ? ordered.stream().filter(villager -> !villager.isBaby()).findFirst().orElseThrow() : null;
            for (Villager villager : ordered) {
                associate(site, villager, villager == king ? Duty.KING : Duty.CIVILIAN, now, false);
            }
            site.initialized = true;
            data.setDirty();
            return summary(site);
        } catch (IllegalStateException failure) {
            for (Unit unit : site.units.values()) members.remove(unit.id());
            data.sites.remove(site.id);
            kingdoms.disband(site.id);
            data.setDirty();
            throw failure;
        }
    }

    public Summary appointSuccessor(ServerLevel level, BlockPos position, Villager candidate) {
        Site site = requireNearby(level, position);
        Unit unit = site.units.get(candidate.getUUID());
        if (controller(site).filter(site.id::equals).isEmpty() || unit == null || unit.dead()
                || candidate.isBaby() || !candidate.isAlive() || candidate.level() != level || !close(candidate, site.center, site.adopted ? 128 : 44)
                || candidate.getUUID().equals(site.ruler)) {
            throw new IllegalStateException("Select an adult resident of a sovereign settlement.");
        }
        site.successor = candidate.getUUID();
        data.setDirty();
        return summary(site);
    }

    public Villager spawnKing(ServerLevel level, BlockPos position) {
        Site site = requireNearby(level, position);
        if (!site.initialized || !KingdomOptions.current().generateKing() || site.ruler != null || site.vacantSince >= 0
                || controller(site).filter(site.id::equals).isEmpty()) {
            throw new IllegalStateException("The settlement already has a ruler, or must appoint a successor.");
        }
        return (Villager) spawnExtra(level, site, Duty.KING, server.overworld().getGameTime());
    }

    /** Find the generated gate detail and fill an initial staffing shortage with actual garrison units. */
    public List<UUID> ensureGateGuards(ServerLevel level, UUID siteId, int desired) {
        Site site = data.sites.get(siteId);
        if (site == null || !site.initialized || site.adopted
                || !site.dimension.equals(level.dimension().identifier()) || controller(site).isEmpty()) {
            return List.of();
        }
        int limit = Math.clamp(desired, 0, 8);
        var guards = site.units.values().stream().filter(unit -> !unit.dead() && unit.duty() == Duty.GATE_GUARD)
                .map(Unit::id).limit(limit).collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        var options = KingdomOptions.current();
        if (guards.size() < limit && options.generateMilitaryDistrict() && !site.occupied && active(level, site.center)
                && count(site, Duty::military) < guardLimit(site)) {
            try {
                guards.add(spawnExtra(level, site, Duty.GATE_GUARD, server.overworld().getGameTime()).getUUID());
            } catch (IllegalStateException failure) {
                LOGGER.debug("Gate staffing postponed at {}", site.center, failure);
            }
        }
        return List.copyOf(guards);
    }

    public List<UUID> ensureGateGuards(ServerLevel level, UUID siteId, BlockPos gate, int desired) {
        Site site = data.sites.get(siteId);
        if (site == null || site.city == null) return ensureGateGuards(level, siteId, desired);
        if (!site.initialized || !site.dimension.equals(level.dimension().identifier()) || controller(site).isEmpty()) return List.of();
        int limit = Math.clamp(desired, 0, 8);
        var guards = new ArrayList<UUID>(limit);
        for (Unit unit : site.units.values()) {
            if (guards.size() >= limit) break;
            if (unit.dead() || unit.duty() != Duty.GATE_GUARD
                    || !(level.getEntity(unit.id()) instanceof Villager villager)) continue;
            var assignment = VillageDefense.assignment(villager);
            if (assignment != null && servesGate(site, assignment.station(), gate)) guards.add(unit.id());
        }
        var options = KingdomOptions.current();
        if (guards.size() < limit && site.populated && !site.occupied && options.generateMilitaryDistrict()
                && active(level, gate) && count(site, Duty::military) < guardLimit(site)) {
            site.city.gates().stream().filter(candidate -> candidate.x() == gate.getX() && candidate.z() == gate.getZ()).findFirst()
                    .ifPresent(candidate -> {
                        try {
                            BlockPos post = candidate.post(gate.getY());
                            if (site.formation.isPresent()) {
                                post = CityFortifications.gatePosts(site.city).stream()
                                        .filter(pos -> servesGate(site, pos, gate))
                                        .filter(pos -> site.units.values().stream().noneMatch(unit -> !unit.dead()
                                                && unit.duty() == Duty.GATE_GUARD && unit.post().filter(pos::equals).isPresent()))
                                        .findFirst().orElse(post);
                            }
                            long now = server.overworld().getGameTime();
                            guards.add(spawnExtra(level, site, Duty.GATE_GUARD, now, post, site.formation.isEmpty(), false).getUUID());
                        } catch (IllegalStateException failure) {
                            LOGGER.debug("Gate staffing postponed at {}", gate, failure);
                        }
                    });
        }
        return List.copyOf(guards);
    }

    private static boolean servesGate(Site site, BlockPos post, BlockPos gate) {
        return post.distSqr(site.formation.isPresent() ? gate.atY(post.getY()) : gate) <= 16 * 16;
    }

    /** Supply generated routes without changing the captain's saved post or the assignment format. */
    public VillageDefense.GeneratedPatrol generatedPatrol(Villager guard, VillageDefense.Assignment assignment) {
        if (assignment.patrol().isEmpty()) return null;
        boolean wall = assignment.kind() == PostKind.WALL;
        if (!wall && assignment.kind() != PostKind.SQUARE) return null;
        UUID id = guard.getUUID();
        Site site = members.get(id);
        if (site == null || site.city == null || site.formation.isEmpty() || !site.id.equals(assignment.settlement())
                || !site.dimension.equals(guard.level().dimension().identifier())) return null;
        Unit unit = site.units.get(id);
        if (unit == null || unit.dead() || !unit.duty().military() || unit.post().filter(assignment.station()::equals).isEmpty()) {
            return null;
        }
        // The founding keys still identify every previous patrol member, including saved 2.4/2.5 garrisons.
        int count = wall ? CityPopulation.WALL_GUARDS : CityPopulation.INNER_GUARDS;
        for (int slot = 0; slot < count; slot++) {
            if (!id.equals(cityFounder(site, CityPopulation.formationKey(wall ? "wall" : "inner", slot)))) continue;
            return wall
                    ? new VillageDefense.GeneratedPatrol(CityFortifications.wallCircuit(site.city), true,
                            CityFortifications.wallAccess(site.city))
                    : new VillageDefense.GeneratedPatrol(site.city.innerPatrol(slot), false, List.of());
        }
        return null;
    }

    /** Reuse the settlement's authored road and wall circuits for player-issued assignments. */
    public Optional<VillageDefense.GeneratedPatrol> commandPatrol(ServerLevel level, UUID realm, BlockPos selection,
                                                                 UUID soldier, boolean wall) {
        return nearest(level, selection).filter(site -> site.city != null
                        && site.formation.isPresent() && controller(site).filter(realm::equals).isPresent())
                .map(site -> {
                    if (!wall) {
                        int slot = Math.floorMod(soldier.hashCode(), CityPopulation.INNER_GUARDS);
                        return new VillageDefense.GeneratedPatrol(site.city.innerPatrol(slot), false, List.of());
                    }
                    var deck = CityFortifications.wallCircuit(site.city);
                    boolean nearDeck = deck.stream().anyMatch(point ->
                            Math.abs(point.getY() - selection.getY()) <= 18 && point.atY(selection.getY()).distSqr(selection) <= 12 * 12);
                    return nearDeck ? new VillageDefense.GeneratedPatrol(deck, true, CityFortifications.wallAccess(site.city)) : null;
                });
    }

    private static UUID cityFounder(Site site, String key) {
        return deterministic(site.id + ":city_founder:" + key);
    }

    /** Mirror the old founded post in a natural gate's separate staffing or prior-duty record. */
    public BlockPos migrateExteriorGatePost(ServerLevel level, UUID siteId, UUID guardId, BlockPos savedPost) {
        Site site = members.get(guardId);
        if (site == null || !site.id.equals(siteId) || !site.dimension.equals(level.dimension().identifier())) return savedPost;
        Unit unit = site.units.get(guardId);
        BlockPos inside = interiorGatePost(site, savedPost);
        return unit != null && unit.duty() == Duty.GATE_GUARD
                && unit.post().filter(inside::equals).isPresent() ? inside : savedPost;
    }

    private static BlockPos interiorGatePost(Site site, BlockPos post) {
        if (site.formation.isEmpty() || site.city == null || post.getZ() != site.city.maxZ() + 2
                || post.getY() != site.center.getY() || Math.abs(post.getX() - site.center.getX()) != 8) return post;
        return post.offset(post.getX() < site.center.getX() ? 4 : -4, 0, -7);
    }

    private static BlockPos innerSentryPost(Site site, Unit unit) {
        if (site == null || site.formation.isEmpty() || site.city == null
                || unit == null || unit.dead() || unit.duty() != Duty.GATE_GUARD) return null;
        return unit.post().filter(post -> post.getY() == site.center.getY() && post.getZ() == site.city.maxZ() - 5
                && Math.abs(post.getX() - site.center.getX()) == 4).orElse(null);
    }

    private boolean needsGateSentryMigration(Villager guard) {
        Site site = members.get(guard.getUUID());
        if (site == null) return false;
        var inside = innerSentryPost(site, site.units.get(guard.getUUID()));
        var assignment = inside == null ? null : VillageDefense.assignment(guard);
        return assignment != null && assignment.role() == VillageDefense.Role.GATE_GUARD
                && (outsideGate(guard, site) || !inside.equals(assignment.station())
                && inside.equals(interiorGatePost(site, assignment.station())));
    }

    private static boolean outsideGate(Villager guard, Site site) {
        return guard.getZ() >= site.city.maxZ() + 1 && guard.getZ() < site.city.maxZ() + 9
                && Math.abs(guard.getX() - site.center.getX()) <= 16;
    }

    private void reconcileGateGuard(ServerLevel level, Villager guard, Site site, Unit unit) {
        var inside = innerSentryPost(site, unit);
        if (inside == null || !site.dimension.equals(level.dimension().identifier()) || guard.isBaby()) return;
        var assignment = VillageDefense.assignment(guard);
        if (assignment == null || assignment.role() != VillageDefense.Role.GATE_GUARD) return;
        if (!assignment.station().equals(inside) && interiorGatePost(site, assignment.station()).equals(inside)) {
            VillageDefense.assignGuard(guard, assignment.settlement(), assignment.role(), inside,
                    assignment.patrol(), assignment.kind());
        }
        if (outsideGate(guard, site)) relocatingGateGuards.add(guard);
    }

    private boolean settleGateGuardInside(Villager guard) {
        Site site = members.get(guard.getUUID());
        if (!(guard.level() instanceof ServerLevel level) || site == null || guard.isRemoved() || !guard.isAlive()
                || !site.dimension.equals(level.dimension().identifier())) return true;
        var inside = innerSentryPost(site, site.units.get(guard.getUUID()));
        var assignment = VillageDefense.assignment(guard);
        if (inside == null || assignment == null || !assignment.station().equals(inside) || !outsideGate(guard, site)) return true;
        if (!clear(level, inside, 2)) return false;
        var target = Vec3.atBottomCenterOf(inside);
        var destination = guard.getBoundingBox().move(target.subtract(guard.position()));
        if (!level.noCollision(guard, destination) || !level.getEntitiesOfClass(LivingEntity.class, destination,
                entity -> entity != guard && entity.isAlive()).isEmpty()) return false;
        guard.getNavigation().stop();
        guard.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        guard.teleportTo(target.x, target.y, target.z);
        return true;
    }

    public List<UUID> militaryIds(UUID sovereignRealm) {
        Site site = data.sites.get(sovereignRealm);
        if (site == null || site.occupied || controller(site).filter(sovereignRealm::equals).isEmpty()) return List.of();
        return site.units.values().stream().filter(unit -> !unit.dead() && unit.duty().military()).map(Unit::id).toList();
    }

    public Optional<NpcIdentity> npcIdentity(Entity entity) {
        if (!(entity instanceof Villager) && !(entity instanceof IronGolem)) return Optional.empty();
        return npcIdentity(entity.getUUID());
    }

    public Optional<NpcIdentity> npcIdentity(UUID id) {
        Site site = members.get(id);
        if (site == null) {
            Link link = data.links.get(id);
            return link == null ? Optional.empty() : Optional.of(new NpcIdentity(link.owner(), Rank.SILVER));
        }
        Unit unit = site.units.get(id);
        if (unit == null || unit.dead() || unit.duty() == Duty.DISCHARGED) return Optional.empty();
        return controller(site).map(realm -> new NpcIdentity(realm, switch (unit.duty()) {
            case KING -> !site.occupied && realm.equals(site.id) && id.equals(site.ruler) ? Rank.RUBY : Rank.COPPER;
            case GENERAL -> Rank.DIAMOND;
            case COMMANDER -> Rank.EMERALD;
            case CAPTAIN -> Rank.GOLD;
            case GOLEM -> Rank.SILVER;
            default -> unit.duty().military() ? Rank.SILVER : Rank.COPPER;
        }));
    }

    /** Match the actual city extent or the preserved chunk claims of a compact settlement. */
    public boolean isSettlementLand(UUID siteId, ServerLevel level, BlockPos position) {
        Site site = data.sites.get(siteId);
        if (site == null || !site.dimension.equals(level.dimension().identifier())) return false;
        if (site.city != null) return site.city.contains(position.getX(), position.getZ(), 0);
        int x = position.getX() >> 4;
        int z = position.getZ() >> 4;
        int radius = site.adopted ? 0 : 30;
        return x >= ((site.center.getX() - radius) >> 4) && x <= ((site.center.getX() + radius) >> 4)
                && z >= ((site.center.getZ() - radius) >> 4) && z <= ((site.center.getZ() + radius) >> 4);
    }

    public IronGolem spawnGolem(ServerLevel level, BlockPos position) {
        Site site = requireNearby(level, position);
        UUID owner = controller(site).orElseThrow(() -> new IllegalStateException("This settlement has no controller."));
        if (!site.initialized || count(site, duty -> duty == Duty.GOLEM) >= golemLimit(site)) {
            throw new IllegalStateException("This settlement has reached its Iron Golem limit.");
        }
        kingdoms.spend(owner, Resource.IRON, GOLEM_IRON_COST);
        try {
            return (IronGolem) spawnExtra(level, site, Duty.GOLEM, server.overworld().getGameTime());
        } catch (IllegalStateException failure) {
            kingdoms.add(owner, Resource.IRON, GOLEM_IRON_COST);
            throw failure;
        }
    }

    /** Designate a player-owned forge, repair smith and player-built golem. */
    public void linkGolem(ServerPlayer owner, IronGolem golem, Villager smith, BlockPos smithingBlock) {
        ServerLevel level = owner.level();
        UUID ownerId = owner.getUUID();
        boolean ownedStation = ownedStation(kingdoms, level, ownerId, smithingBlock);
        boolean ownedSmith = kingdoms.citizenRealm(smith.getUUID()).map(Realm::owner).filter(ownerId::equals).isPresent();
        Link old = data.links.get(golem.getUUID());
        if (!GolemSupport.isRepairSmith(smith)) {
            throw new IllegalStateException("Choose a living adult armorer, toolsmith or weaponsmith to repair the golem.");
        }
        if (!golem.isPlayerCreated() || members.containsKey(golem.getUUID()) || !golem.isAlive()
                || !ownedStation || !ownedSmith
                || golem.level() != level || smith.level() != level || !close(owner, smithingBlock, 12)
                || !close(golem, smithingBlock, 12) || !close(smith, smithingBlock, 12)
                || old != null && !old.owner().equals(ownerId)
                || territories != null && territories.realmOf(golem).filter(existing -> !existing.equals(ownerId)).isPresent()
                || !loaded(level, smithingBlock) || !forgeBlock(level, smithingBlock)) {
            throw new IllegalStateException("Use a nearby player-built golem and adult citizen at a smithing block on your land.");
        }
        if (old == null && (data.links.size() >= SettlementData.MAX_LINKS
                || data.links.values().stream().filter(link -> link.owner().equals(ownerId)).count() >= KingdomOptions.current().golemCap())) {
            throw new IllegalStateException("This realm has reached its linked golem limit.");
        }
        BlockPos station = golemStand(level, smithingBlock,
                pos -> ownedStation(kingdoms, level, ownerId, pos));
        if (station == null) throw new IllegalStateException("Leave clear space beside the smithing block for the golem.");
        data.links.put(golem.getUUID(), new Link(golem.getUUID(), ownerId, smith.getUUID(),
                level.dimension().identifier(), smithingBlock.immutable()));
        data.setDirty();
        GolemController.refreshOwnership(golem);
    }

    public boolean isSovereignRealm(UUID owner) {
        var site = data.sites.get(owner);
        return site != null && !site.occupied && kingdoms.hasRealm(owner);
    }

    public BlockPos startConquest(ServerPlayer player, long now) {
        return startConquest(player, now, true);
    }

    public BlockPos startConquest(ServerPlayer player, long now, boolean acceptCivilians) {
        return startConquest(player, requireNearby(player.level(), player.blockPosition()).id, now, acceptCivilians);
    }

    public BlockPos startConquest(ServerPlayer player, UUID defender, long now, boolean acceptCivilians) {
        var site = data.sites.get(defender);
        if (site == null) throw new IllegalStateException("The selected kingdom has no recorded throne.");
        String blocked = conquestBlocker(player, site, false);
        if (blocked != null) throw new IllegalStateException(blocked);
        var active = sieges.get(player.getUUID());
        if (active == null || !active.settlement().equals(site.id)) {
            if (sieges.values().stream().anyMatch(siege -> siege.settlement().equals(site.id))) {
                throw new IllegalStateException("A force is already contesting this throne.");
            }
            kingdoms.war(player.getUUID(), kingdoms.realm(site.id).orElseThrow().id());
            sieges.put(player.getUUID(), new Siege(site.id, acceptCivilians, now, now));
        }
        return throne(site);
    }

    @Override
    public Optional<RepairSite> findForge(IronGolem golem) {
        ServerLevel level = (ServerLevel) golem.level();
        Link link = data.links.get(golem.getUUID());
        if (link != null && level.dimension().identifier().equals(link.dimension())
                && loaded(level, link.forge()) && forgeBlock(level, link.forge())
                && ownedStation(kingdoms, level, link.owner(), link.forge())
                && kingdoms.citizenRealm(link.smith()).map(Realm::owner).filter(link.owner()::equals).isPresent()
                && level.getEntity(link.smith()) instanceof Villager smith && GolemSupport.isRepairSmith(smith)) {
            BlockPos stand = golemStand(level, link.forge(), pos -> ownedStation(kingdoms, level, link.owner(), pos));
            if (stand != null) return Optional.of(new RepairSite(link.owner(), stand, link.smith()));
        }
        Site site = members.get(golem.getUUID());
        if (site == null || site.adopted || !site.dimension.equals(level.dimension().identifier())
                || !KingdomOptions.current().generateBlacksmith() || controller(site).isEmpty()) return Optional.empty();
        if (site.city != null) {
            boolean modern = site.formation.isPresent();
            var candidates = new ArrayList<RepairSite>(4);
            for (Unit unit : site.units.values()) {
                if (unit.dead() || !repairDuty(site, unit.duty())
                        || !(level.getEntity(unit.id()) instanceof Villager smith) || !GolemSupport.isRepairSmith(smith)) continue;
                var plot = modern ? CityPopulation.occupation(site.city, unit.duty()) : null;
                BlockPos entry = plot == null ? CityPopulation.forge(site.city, smith.blockPosition()) : plot.entrance(site.center.getY());
                BlockPos work = golemStand(level, CityPopulation.surface(level, entry),
                        pos -> site.city.contains(pos.getX(), pos.getZ(), 0) && nearForgeBlock(level, pos));
                if (work != null && close(smith, work, 20) && close(golem, work, 56)) {
                    var candidate = new RepairSite(site.id, work, unit.id());
                    if (!modern) return Optional.of(candidate);
                    if (!smith.isSleeping()) candidates.add(candidate);
                }
            }
            candidates.sort(Comparator.comparingDouble(candidate -> golem.distanceToSqr(Vec3.atBottomCenterOf(candidate.station()))));
            return candidates.stream().filter(candidate -> reachableForge(golem, candidate.station())).findFirst();
        }
        BlockPos station = golemStand(level, station(site, Duty.SMITH), pos -> nearForgeBlock(level, pos));
        if (station == null) return Optional.empty();
        return site.units.values().stream().filter(unit -> unit.duty() == Duty.SMITH && !unit.dead())
                .filter(unit -> level.getEntity(unit.id()) instanceof Villager smith && GolemSupport.isRepairSmith(smith))
                .map(unit -> new RepairSite(site.id, station, unit.id())).findFirst();
    }

    private boolean reachableForge(IronGolem golem, BlockPos station) {
        if (golem.distanceToSqr(Vec3.atBottomCenterOf(station)) <= 2.4 * 2.4) return true;
        var path = repairPath(golem, station);
        return path != null && path.canReach();
    }

    @Override
    public Path repairPath(IronGolem golem, BlockPos station) {
        Path nearby = GolemSupport.super.repairPath(golem, station);
        Site site = members.get(golem.getUUID());
        if (nearby != null && nearby.canReach() || site == null || site.formation.isEmpty()
                || data.links.containsKey(golem.getUUID())) return nearby;

        var navigation = golem.getNavigation();
        // The normal pursuit range remains unchanged. A retreat can detour along the city's loaded streets.
        navigation.setRequiredPathLength(72.0F);
        try {
            return GolemSupport.super.repairPath(golem, station);
        } finally {
            navigation.setRequiredPathLength(0.0F);
        }
    }

    @Override
    public boolean payIron(UUID settlementId, int amount) {
        Site site = data.sites.get(settlementId);
        UUID owner = site == null ? settlementId : controller(site).orElse(null);
        if (owner == null || amount <= 0) return false;
        try {
            kingdoms.spend(owner, Resource.IRON, amount);
            return true;
        } catch (Kingdoms.Failure rejected) {
            return false;
        }
    }

    @Override
    public boolean friendOf(IronGolem golem, Entity other) {
        Optional<UUID> owner = factionOwner(golem);
        return other == golem || owner.isPresent() && owner.equals(factionOwner(other));
    }

    @Override
    public boolean kingdomGuard(IronGolem golem) {
        return territories != null && territories.realmOf(golem).isPresent();
    }

    @Override
    public boolean enemyOf(IronGolem golem, Entity other) {
        if (friendOf(golem, other)) return false;
        if (other instanceof Enemy) return true;
        return enemyBetween(factionOwner(golem), factionOwner(other));
    }

    @Override
    public Optional<BlockPos> dutyPosition(IronGolem golem) {
        Site site = members.get(golem.getUUID());
        if (site != null) {
            Unit unit = site.units.get(golem.getUUID());
            if (unit != null && unit.post().isPresent()) {
                BlockPos base = unit.post().orElseThrow();
                return Optional.of(unit.mobile() ? mobilePost((ServerLevel) golem.level(), site, base) : base);
            }
            return Optional.of(site.adopted ? site.center : site.center.offset(0, 0, 22));
        }
        Link link = data.links.get(golem.getUUID());
        return link == null ? Optional.empty() : Optional.of(link.forge());
    }

    private static BlockPos mobilePost(ServerLevel level, Site site, BlockPos home) {
        int step = Math.floorMod(level.getGameTime() / 360, 4);
        BlockPos guess = switch (step) {
            case 1 -> home.east(12);
            case 2 -> home.south(12);
            case 3 -> home.west(12);
            default -> home;
        };
        if (!site.city.contains(guess.getX(), guess.getZ(), 4) || !loaded(level, guess)) return home;
        BlockPos post = CityPopulation.surface(level, guess);
        return clear(level, post, 3) ? post : home;
    }

    @Override
    public void report(IronGolem golem, String state) {
        Site site = members.get(golem.getUUID());
        if (site != null && state.equals("RETREATING") && golem.getLastHurtByMob() != null
                && golem.level() instanceof ServerLevel level && enemyOf(golem, golem.getLastHurtByMob())) {
            VillageDefense.raiseAlarm(level, site.id, golem.getLastHurtByMob());
        }
        if (!state.equals("NEEDS_IRON")) return;
        factionOwner(golem).map(owner -> server.getPlayerList().getPlayer(owner)).ifPresent(player -> {
            UUID owner = player.getUUID();
            long now = server.overworld().getGameTime();
            if (now >= nextIronNotice.getOrDefault(owner, 0L)) {
                nextIronNotice.put(owner, now + IRON_NOTICE_INTERVAL);
                player.sendSystemMessage(Component.literal("Your Iron Golem is waiting for iron in the kingdom stock."));
            }
        });
    }

    public boolean isEnemy(UUID settlementId, LivingEntity other) {
        Site site = data.sites.get(settlementId);
        if (site == null) return false;
        return enemyBetween(controller(site), factionOwner(other));
    }

    private boolean enemyBetween(Optional<UUID> first, Optional<UUID> second) {
        if (first.isEmpty() || second.isEmpty() || first.equals(second)) return false;
        var left = kingdoms.realm(first.orElseThrow());
        var right = kingdoms.realm(second.orElseThrow());
        return left.isPresent() && right.isPresent() && kingdoms.atWar(left.orElseThrow().id(), right.orElseThrow().id());
    }

    private Optional<UUID> factionOwner(Entity entity) {
        if (entity instanceof ServerPlayer player) return kingdoms.realm(player.getUUID()).map(Realm::owner);
        if (entity instanceof IronGolem && territories != null) {
            UUID registered = territories.combatRealm(entity);
            if (registered != null) return Optional.of(registered);
        }
        Link link = data.links.get(entity.getUUID());
        if (link != null) return Optional.of(link.owner());
        Site site = members.get(entity.getUUID());
        if (site != null && entity instanceof IronGolem) return controller(site);
        return kingdoms.citizenOwner(entity.getUUID());
    }

    private void seedLoaded(long now) {
        for (var entry : List.copyOf(pending.entrySet()).stream().limit(MAX_UPDATES).toList()) {
            Marker marker = entry.getValue();
            if (!marker.isAlive() || !(marker.level() instanceof ServerLevel level)) {
                pending.remove(entry.getKey(), marker);
                continue;
            }
            BlockPos center = markerCenter(marker);
            if (center == null) {
                pending.remove(entry.getKey(), marker);
                continue;
            }
            if (!active(level, marker.blockPosition())) {
                pending.remove(entry.getKey(), marker);
                pending.put(entry.getKey(), marker);
                continue;
            }
            try {
                Site site = data.sites.get(entry.getKey());
                if (site == null) {
                    checkVacant(level, center, false);
                    String biome = province(tag(marker, PROVINCE_TAG, "plains"));
                    String scale = tag(marker, SCALE_TAG, KingdomOptions.current().scale().name().toLowerCase(Locale.ROOT));
                    int width = Integer.parseInt(tag(marker, CityLayout.WIDTH_TAG, Integer.toString(CityLayout.LEGACY_WIDTH)));
                    boolean modern = width != CityLayout.LEGACY_WIDTH && marker.entityTags().contains(CityLayout.MODERN_TAG);
                    int houseVersion = Integer.parseInt(tag(marker, CityLayout.HOUSE_VERSION_TAG, "0"));
                    site = new Site(entry.getKey(), level.dimension().identifier(), center, biome, scale, false, width, modern, houseVersion);
                    establishRealm(level, site);
                }
                if (site.occupied || controller(site).filter(owner -> !owner.equals(entry.getKey())).isPresent()) {
                    site.occupied = true;
                    data.setDirty();
                    pending.remove(entry.getKey());
                    continue;
                }
                if (kingdoms.realm(site.id).isEmpty()) establishRealm(level, site);
                if (!site.initialized && (site.city != null || seedPopulation(level, site, now))) {
                    site.initialized = true;
                    site.units.values().removeIf(unit -> unit.dead() && unit.duty() != Duty.GOLEM);
                    data.setDirty();
                }
                if (site.initialized) pending.remove(entry.getKey());
            } catch (IllegalArgumentException | IllegalStateException failure) {
                LOGGER.debug("Medieval settlement at {} could not initialize", center, failure);
                pending.remove(entry.getKey());
            }
        }
    }

    private boolean seedPopulation(ServerLevel level, Site site, long now) {
        List<Duty> plan = populationPlan(site);
        boolean complete = true;
        int spawned = 0;
        for (int index = 0; index < plan.size(); index++) {
            UUID id = deterministic(site.id + ":founder:" + index);
            if (site.units.containsKey(id)) continue;
            if (spawned >= SPAWNS_PER_SITE_UPDATE) return false;
            if (spawn(level, site, plan.get(index), id, index, now) == null) {
                complete = false;
            } else {
                spawned++;
            }
        }
        return complete;
    }

    private void seedCity(ServerLevel level, Site site, long now) {
        var orders = cityPopulation.computeIfAbsent(site.id, ignored -> site.formation
                .map(formation -> new CityPopulation(site.city, formation, KingdomOptions.current()))
                .orElseGet(() -> new CityPopulation(site.city, populationPlan(site)))).orders();
        int attempts = Math.min(48, orders.size());
        int spawned = 0;
        int vacantPlaces = Math.min(roster.remainingCapacity(), kingdoms.realm(site.id)
                .map(realm -> Kingdoms.MAX_CITIZENS - realm.citizens().size()).orElse(0));
        while (attempts-- > 0 && spawned < SPAWNS_PER_SITE_UPDATE && !orders.isEmpty()) {
            var order = orders.removeFirst();
            UUID id = cityFounder(site, order.key());
            if (site.units.containsKey(id)) continue;
            if (order.duty() != Duty.GOLEM && vacantPlaces <= 0) {
                orders.addLast(order);
                continue;
            }
            BlockPos post = order.followTerrain() ? CityPopulation.surface(level, order.station()) : order.station();
            boolean ticking = site.formation.isPresent()
                    ? loaded(level, post) && level.isPositionEntityTicking(post) : active(level, post);
            if (ticking && seedAt(level, site, order, id, now, post)) {
                spawned++;
                if (order.duty() != Duty.GOLEM) vacantPlaces--;
            } else orders.addLast(order);
        }
        if (orders.isEmpty()) {
            site.populated = true;
            site.units.values().removeIf(unit -> unit.dead() && unit.duty() != Duty.GOLEM);
            cityPopulation.remove(site.id);
            data.setDirty();
        }
    }

    private boolean seedAt(ServerLevel level, Site site, CityPopulation.Order order, UUID id, long now, BlockPos post) {
        try {
            List<BlockPos> route = order.followTerrain() ? order.patrol().stream()
                    .map(point -> CityPopulation.surface(level, point)).toList() : order.patrol();
            return spawn(level, site, order.duty(), id, order.index(), now, post,
                    order.followTerrain(), route, order.mobile(), order.postKind()) != null;
        } catch (IllegalStateException failure) {
            LOGGER.debug("Could not place settlement founder at {}", post, failure);
            return false;
        }
    }

    private static int guardLimit(Site site) {
        return site.formation.map(SettlementData.Formation::guards).orElseGet(() -> KingdomOptions.current().guardCap());
    }

    private static int golemLimit(Site site) {
        return site.formation.map(SettlementData.Formation::golems).orElseGet(() -> KingdomOptions.current().golemCap());
    }

    private static boolean repairDuty(Site site, Duty duty) {
        return duty == Duty.SMITH || site.formation.isPresent()
                && (duty == Duty.ARMORER || duty == Duty.TOOLSMITH || duty == Duty.WEAPONSMITH);
    }

    private static List<Duty> populationPlan(Site site) {
        var options = KingdomOptions.current();
        var scale = site.cityScale();
        var profile = scale.defaults();
        int civilians = site.city != null ? profile.civilians() : switch (scale) {
            case SMALL -> 18;
            case MEDIUM -> 32;
            case LARGE -> 64;
        };
        int guards = site.city != null ? profile.guards() : switch (scale) {
            case SMALL -> 6;
            case MEDIUM -> 12;
            case LARGE -> 20;
        };
        int golems = site.city != null ? profile.golems() : switch (scale) {
            case SMALL -> 1;
            case MEDIUM -> 2;
            case LARGE -> 4;
        };
        var result = new ArrayList<Duty>();
        if (options.generateKing()) result.add(Duty.KING);
        for (int index = 0; index < Math.min(options.civilianCap(), civilians); index++) {
            Duty job = WORKERS.get(index % WORKERS.size());
            if (job == Duty.SMITH && !options.generateBlacksmith()
                    || !options.generateProfessionBuildings() && job != Duty.SMITH && (site.city != null || job != Duty.FARMER)) {
                job = Duty.CIVILIAN;
            }
            result.add(job);
        }
        if (!options.generateMilitaryDistrict()) return result;
        guards = Math.min(options.guardCap(), guards);
        int gateStaff = site.city != null && options.generateCityWalls() ? Math.min(guards, site.city.gates().size() * 2) : 0;
        for (int index = 0; index < guards; index++) {
            Duty duty = index < gateStaff ? Duty.GATE_GUARD : site.city == null ? GUARDS.get(index % GUARDS.size())
                    : GUARDS.get(1 + (index - gateStaff) % (GUARDS.size() - 1));
            if (duty == Duty.ROYAL_GUARD && !VillageDefense.royalGuardEnabled()) duty = Duty.INFANTRY;
            result.add(duty);
        }
        for (int index = 0; index < Math.min(options.golemCap(), golems); index++) result.add(Duty.GOLEM);
        return result;
    }

    private Mob spawnExtra(ServerLevel level, Site site, Duty duty, long now) {
        return spawnExtra(level, site, duty, now, station(site, duty));
    }

    private Mob spawnExtra(ServerLevel level, Site site, Duty duty, long now, BlockPos post) {
        return spawnExtra(level, site, duty, now, post, site.city != null && !CityPopulation.palaceDuty(duty), false);
    }

    private Mob spawnExtra(ServerLevel level, Site site, Duty duty, long now, BlockPos post, boolean terrain, boolean mobile) {
        if (site.units.size() >= SettlementData.MAX_UNITS) throw new IllegalStateException("Settlement unit storage is full.");
        int serial = Math.addExact(site.serial, 1);
        UUID id = deterministic(site.id + ":reinforcement:" + serial);
        Mob result = spawn(level, site, duty, id, serial, now, post, terrain, List.of(), mobile, null);
        if (result == null) throw new IllegalStateException("No loaded, walkable spawn point is available.");
        site.serial = serial;
        data.setDirty();
        return result;
    }

    private Mob spawn(ServerLevel level, Site site, Duty duty, UUID id, int offset, long now) {
        return spawn(level, site, duty, id, offset, now, station(site, duty), false);
    }

    private Mob spawn(ServerLevel level, Site site, Duty duty, UUID id, int offset, long now, BlockPos post, boolean terrain) {
        return spawn(level, site, duty, id, offset, now, post, terrain, List.of(), false, null);
    }

    private Mob spawn(ServerLevel level, Site site, Duty duty, UUID id, int offset, long now, BlockPos post,
                      boolean terrain, List<BlockPos> patrol, boolean mobile, PostKind postKind) {
        if (!loaded(level, post)) return null;
        if (level.getEntity(id) instanceof Mob existing) {
            if (!existing.isAlive() || (duty == Duty.GOLEM ? !(existing instanceof IronGolem) : !(existing instanceof Villager))) return null;
            associate(site, existing, duty, now, true, post, patrol, mobile, postKind);
            return existing;
        }
        Mob actor = duty == Duty.GOLEM ? EntityTypes.IRON_GOLEM.create(level, EntitySpawnReason.STRUCTURE)
                : EntityTypes.VILLAGER.create(level, EntitySpawnReason.STRUCTURE);
        if (actor == null) return null;
        actor.setUUID(id);
        actor.setPersistenceRequired();
        if (actor instanceof Villager villager) villager.setAge(0);
        int height = duty == Duty.GOLEM ? 3 : 2;
        boolean positioned = site.formation.isPresent() && suitableSpawn(level, actor, post, height)
                || spawnPosition(level, actor, post, height, offset, terrain)
                || site.city == null && !post.equals(site.center) && spawnPosition(level, actor, site.center, height, offset, false);
        if (!positioned) return null;
        if (!loaded(level, actor.blockPosition())
                || (site.city == null ? actor.distanceToSqr(Vec3.atBottomCenterOf(site.center)) > 44 * 44
                : !site.city.contains(actor.blockPosition().getX(), actor.blockPosition().getZ(), 0))) return null;
        if (!level.addFreshEntity(actor)) return null;
        try {
            associate(site, actor, duty, now, true, post, patrol, mobile, postKind);
            return actor;
        } catch (IllegalStateException failure) {
            actor.discard();
            throw failure;
        }
    }

    private static boolean spawnPosition(ServerLevel level, Mob actor, BlockPos post, int height, int offset, boolean terrain) {
        for (int index = 0; index < 25; index++) {
            int candidate = Math.floorMod(index + offset, 25);
            BlockPos trial = post.offset(candidate % 5 - 2, 0, candidate / 5 - 2);
            if (terrain) trial = CityPopulation.surface(level, trial);
            if (suitableSpawn(level, actor, trial, height)) return true;
        }
        return false;
    }

    private static boolean suitableSpawn(ServerLevel level, Mob actor, BlockPos pos, int height) {
        if (!clear(level, pos, height)) return false;
        actor.snapTo(Vec3.atBottomCenterOf(pos));
        var area = actor instanceof IronGolem ? WardenGolem.shape().makeBoundingBox(actor.position()) : actor.getBoundingBox();
        return level.noCollision(actor, area) && level.getEntitiesOfClass(LivingEntity.class, area,
                Entity::isAlive).isEmpty();
    }

    private void associate(Site site, Mob actor, Duty duty, long now, boolean generated) {
        associate(site, actor, duty, now, generated, actor.blockPosition(), List.of(), false, null);
    }

    private void associate(Site site, Mob actor, Duty duty, long now, boolean generated, BlockPos requestedPost,
                           List<BlockPos> patrol, boolean mobile, PostKind postKind) {
        UUID id = actor.getUUID();
        boolean modern = site.formation.isPresent();
        BlockPos assignedPost = modern && clear((ServerLevel) actor.level(), requestedPost, duty == Duty.GOLEM ? 3 : 2)
                ? requestedPost : actor.blockPosition();
        if (actor instanceof Villager villager) {
            UUID owner = controller(site).orElseThrow();
            Optional<Realm> prior = kingdoms.citizenRealm(id);
            if (prior.isPresent() && !prior.orElseThrow().owner().equals(owner)) {
                throw new IllegalStateException("Villager already belongs to another realm.");
            }
            boolean newProfile = roster.find(id).isEmpty();
            boolean recruited = false;
            roster.register(id, null, !villager.isBaby());
            try {
                if (prior.isEmpty()) {
                    kingdoms.recruit(owner, id);
                    recruited = true;
                }
                configureVillager(site, villager, duty, generated, assignedPost, patrol, postKind);
            } catch (IllegalStateException failure) {
                if (recruited) kingdoms.release(owner, id);
                if (newProfile) roster.remove(id);
                throw failure;
            }
        }
        site.units.put(id, new Unit(id, duty, false, now, modern ? Optional.of(assignedPost.immutable()) : Optional.empty(), mobile));
        members.put(id, site);
        if (actor instanceof IronGolem golem) GolemController.refreshOwnership(golem);
        if (duty == Duty.KING) {
            site.ruler = id;
            site.vacantSince = -1;
        }
        data.setDirty();
    }

    private void configureVillager(Site site, Villager villager, Duty duty, boolean generated) {
        configureVillager(site, villager, duty, generated, villager.blockPosition(), List.of(), null);
    }

    private void configureVillager(Site site, Villager villager, Duty duty, boolean generated,
                                   BlockPos station, List<BlockPos> assignedPatrol, PostKind postKind) {
        SettlementWork.profession(villager, site, duty, generated);
        BlockPos shelter = site.city != null ? CityPopulation.surface((ServerLevel) villager.level(),
                CityPopulation.closest(site.city, CityLayout.District.RESIDENTIAL, villager.blockPosition()))
                : site.adopted ? site.center : site.center.offset(-16, 0, 14);
        VillageDefense.Role guard = switch (duty) {
            case GATE_GUARD -> VillageDefense.Role.GATE_GUARD;
            case ROYAL_GUARD -> VillageDefense.Role.ROYAL_GUARD;
            case WALL_GUARD -> VillageDefense.Role.WALL_GUARD;
            case ARCHER -> VillageDefense.Role.ARCHER;
            case CROSSBOWMAN -> VillageDefense.Role.CROSSBOWMAN;
            case PATROL -> VillageDefense.Role.PATROL;
            case INFANTRY -> VillageDefense.Role.INFANTRY;
            case SHIELD_GUARD -> VillageDefense.Role.SHIELD_GUARD;
            case CAVALRY -> VillageDefense.Role.CAVALRY;
            case CAPTAIN -> VillageDefense.Role.CAPTAIN;
            case COMMANDER -> VillageDefense.Role.COMMANDER;
            case GENERAL -> VillageDefense.Role.GENERAL;
            default -> null;
        };
        if (guard != null) {
            List<BlockPos> patrol = VillageDefense.patrolEnabled() ? assignedPatrol : List.of();
            if (patrol.isEmpty() && (duty == Duty.PATROL || duty == Duty.CAVALRY) && VillageDefense.patrolEnabled()) {
                if (site.city == null) {
                    patrol = List.of(site.center.offset(0, 0, 23), site.center.offset(21, 0, 17), site.center.offset(21, 0, -15),
                            site.center.offset(-19, 0, -15), site.center.offset(-19, 0, 19));
                } else {
                    BlockPos anchor = villager.blockPosition();
                    ServerLevel level = (ServerLevel) villager.level();
                    patrol = List.of(anchor, anchor.offset(0, 0, 8), anchor.offset(8, 0, 8), anchor.offset(8, 0, 0)).stream()
                            .filter(post -> site.city.contains(post.getX(), post.getZ(), 0) && loaded(level, post))
                            .map(post -> CityPopulation.surface(level, post)).filter(post -> clear(level, post, 2)).toList();
                }
            }
            VillageDefense.assignGuard(villager, site.id, guard, station, patrol,
                    postKind == null ? PostKind.forRole(guard) : postKind);
            roster.commission(villager.getUUID(), site.formation.isPresent() ? switch (duty) {
                case WALL_GUARD, ARCHER -> NpcRoster.Role.ARCHER;
                case CROSSBOWMAN -> NpcRoster.Role.CROSSBOWMAN;
                case CAVALRY -> NpcRoster.Role.CAVALRY;
                case SHIELD_GUARD -> NpcRoster.Role.SHIELD_GUARD;
                case ROYAL_GUARD, GENERAL, COMMANDER, CAPTAIN -> NpcRoster.Role.ELITE;
                case INFANTRY, PATROL -> NpcRoster.Role.INFANTRY;
                default -> NpcRoster.Role.GUARD;
            } : switch (duty) {
                case ARCHER, CROSSBOWMAN -> NpcRoster.Role.ARCHER;
                case INFANTRY -> NpcRoster.Role.INFANTRY;
                default -> NpcRoster.Role.GUARD;
            });
        } else {
            VillageDefense.assignCivilian(villager, site.id, duty == Duty.KING ? throne(site) : shelter);
        }
        VillagerPresentation.setOutfit(villager, switch (duty) {
            case KING -> VillagerPresentation.Outfit.KING;
            case ROYAL_GUARD -> VillagerPresentation.Outfit.ROYAL_GUARD;
            case INFANTRY, SHIELD_GUARD -> VillagerPresentation.Outfit.INFANTRY;
            case ARCHER, CROSSBOWMAN -> VillagerPresentation.Outfit.ARCHER;
            case GATE_GUARD, WALL_GUARD, PATROL -> VillagerPresentation.Outfit.GUARD;
            case CAVALRY, CAPTAIN, COMMANDER, GENERAL -> VillagerPresentation.Outfit.KNIGHT;
            default -> VillagerPresentation.Outfit.CIVILIAN;
        });
    }

    private void considerSuccession(ServerLevel level, Site site, long now) {
        if (!KingdomOptions.current().generateKing() || site.ruler != null || site.vacantSince < 0
                || now - site.vacantSince < SUCCESSION_GRACE) return;
        Villager candidate = eligibleHeir(level, site.successor);
        if (candidate == null) {
            for (Unit entry : site.units.values()) {
                if (!entry.dead() && entry.duty() != Duty.GOLEM) {
                    candidate = eligibleHeir(level, entry.id());
                    if (candidate != null) break;
                }
            }
        }
        if (candidate == null) return;
        UUID id = candidate.getUUID();
        roster.assign(id, NpcRoster.Role.CIVILIAN);
        if (site.units.get(id).duty().military()) SettlementWork.removeMilitaryEquipment(candidate);
        configureVillager(site, candidate, Duty.KING, false);
        site.ruler = id;
        site.successor = null;
        site.vacantSince = -1;
        site.units.put(id, new Unit(id, Duty.KING, false, now));
        data.setDirty();
    }

    private static Villager eligibleHeir(ServerLevel level, UUID id) {
        return id != null && level.getEntity(id) instanceof Villager villager && villager.isAlive() && !villager.isBaby()
                ? villager : null;
    }

    private void replaceGolem(ServerLevel level, Site site, UUID owner, long now) {
        if (site.adopted || !KingdomOptions.current().generateBlacksmith()
                || count(site, duty -> duty == Duty.GOLEM) >= golemLimit(site)) return;
        var lost = site.units.values().stream().filter(unit -> unit.duty() == Duty.GOLEM && unit.dead())
                .filter(unit -> now - unit.changedAt() >= GOLEM_REPLACEMENT_DELAY).findFirst();
        if (lost.isEmpty() || controller(site).isEmpty()
                || site.units.values().stream().noneMatch(unit -> repairDuty(site, unit.duty()) && !unit.dead()
                && level.getEntity(unit.id()) instanceof Villager smith && GolemSupport.isRepairSmith(smith))
                || kingdoms.realm(owner).map(realm -> realm.balance(Resource.IRON)).orElse(0) < GOLEM_IRON_COST) return;
        try {
            Unit previous = lost.orElseThrow();
            if (previous.post().isPresent()) {
                kingdoms.spend(owner, Resource.IRON, GOLEM_IRON_COST);
                try {
                    spawnExtra(level, site, Duty.GOLEM, now, previous.post().orElseThrow(), false, previous.mobile());
                } catch (IllegalStateException failure) {
                    kingdoms.add(owner, Resource.IRON, GOLEM_IRON_COST);
                    throw failure;
                }
            } else {
                spawnGolem(level, site.center);
            }
            site.units.remove(previous.id());
            data.setDirty();
        } catch (IllegalStateException failure) {
            LOGGER.debug("Golem replacement postponed at {}", site.center, failure);
        }
    }

    private void tickSieges(long now) {
        var iterator = sieges.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            Siege siege = entry.getValue();
            Site site = data.sites.get(siege.settlement());
            String blocked = player == null || site == null ? "Siege interrupted." : conquestBlocker(player, site, true);
            if (blocked != null || now < siege.lastSample() || now - siege.lastSample() > 40) {
                if (player != null) {
                    player.sendSystemMessage(blocked == null || blocked.startsWith("kingdomsofmc.")
                            ? Component.translatable(blocked == null ? "kingdomsofmc.conquest.interrupted" : blocked)
                            : Component.literal(blocked));
                }
                iterator.remove();
            } else if (now - siege.started() >= Kingdoms.CAPTURE_TICKS) {
                iterator.remove();
                try {
                    occupy(player, site, siege.acceptCivilians(), now);
                } catch (IllegalArgumentException | IllegalStateException rejected) {
                    player.sendSystemMessage(Component.translatable("kingdomsofmc.conquest.failed", rejected.getMessage()));
                }
            } else {
                entry.setValue(new Siege(siege.settlement(), siege.acceptCivilians(), siege.started(), now));
            }
        }
    }

    private void occupy(ServerPlayer player, Site site, boolean acceptCivilians, long now) {
        Realm former = kingdoms.realm(site.id).orElseThrow();
        Set<UUID> accepted = acceptCivilians ? civilianSuccessors(site, former) : Set.of();
        UUID winner = player.getUUID();
        if (!occupationStockFits.test(winner, site.id)) throw new Kingdoms.Failure(Kingdoms.Reason.RESOURCE_LIMIT);
        if (territories == null) {
            kingdoms.annex(winner, site.id, accepted);
        } else {
            territories.annexRealmVerified(winner, site.id, () -> kingdoms.annex(winner, site.id, accepted));
        }
        transferOccupationStock.accept(winner, site.id);
        completeOccupation(site, player.level(), accepted, now);
        player.sendSystemMessage(Component.translatable("kingdomsofmc.conquest.complete", former.name(), accepted.size()));
    }

    private static Set<UUID> civilianSuccessors(Site site, Realm former) {
        // The residents who already have civilian posts retain their work and family records.
        Set<UUID> accepted = new HashSet<>();
        for (Unit unit : site.units.values()) {
            if (!unit.dead() && !unit.duty().military() && unit.duty() != Duty.GOLEM
                    && unit.duty() != Duty.KING && unit.duty() != Duty.DISCHARGED
                    && former.citizens().contains(unit.id())) accepted.add(unit.id());
        }
        return accepted;
    }

    private void completeOccupation(Site site, ServerLevel level, Set<UUID> accepted, long now) {
        for (var unit : List.copyOf(site.units.values())) {
            if (unit.dead() || accepted.contains(unit.id())) continue;
            UUID id = unit.id();
            if (unit.duty() == Duty.GOLEM) {
                data.links.remove(id);
                site.units.remove(id);
                members.remove(id, site);
                continue;
            }
            roster.standDown(id);
            site.units.put(id, new Unit(id, Duty.DISCHARGED, false, now));
            if (level.getEntity(id) instanceof Villager villager) discharge(site, villager);
        }
        site.occupied = true;
        site.successor = null;
        data.setDirty();
    }

    private void discharge(Site site, Villager villager) {
        UUID id = villager.getUUID();
        SettlementWork.removeMilitaryEquipment(villager);
        VillageDefense.clearOrderedAttack(villager);
        VillageDefense.clearAssignment(villager);
        VillagerPresentation.setOutfit(villager, VillagerPresentation.Outfit.CIVILIAN);
        members.remove(id, site);
        site.units.remove(id);
        data.setDirty();
    }

    private String conquestBlocker(ServerPlayer player, Site site, boolean ongoing) {
        if (occupationPending(site.id)) return "This settlement already has a claimant.";
        BlockPos point = throne(site);
        if (!player.isAlive() || player.isCreative() || player.isSpectator()
                || !site.dimension.equals(player.level().dimension().identifier()) || !close(player, point, 4)) {
            return "Enter Survival or Adventure mode and hold the throne position.";
        }
        Realm defender = kingdoms.realm(site.id).orElse(null);
        Realm attacker = kingdoms.realm(player.getUUID()).orElse(null);
        if (defender == null || attacker == null || defender.owner().equals(attacker.owner())
                || ongoing && !kingdoms.atWar(attacker.id(), defender.id())) {
            return "kingdomsofmc.conquest.interrupted";
        }
        if (site.ruler != null) return "The settlement still has a king.";
        var rivals = player.level().getEntitiesOfClass(ServerPlayer.class, new AABB(point).inflate(4),
                other -> other != player && other.isAlive() && !other.isCreative() && !other.isSpectator()
                        && kingdoms.realm(other.getUUID()).isPresent());
        if (!rivals.isEmpty()) return "Another realm contests the throne.";
        for (Unit unit : site.units.values()) {
            if (unit.dead() || !unit.duty().military() && unit.duty() != Duty.GOLEM) continue;
            if (player.level().getEntity(unit.id()) instanceof LivingEntity defenderEntity
                    && defenderEntity.isAlive() && close(defenderEntity, point, 40)) {
                return "Defeat or drive back the garrison and Iron Golems.";
            }
        }
        return null;
    }

    private void checkVacant(ServerLevel level, BlockPos center, boolean adopted) {
        if (data.sites.containsKey(siteId(level, center)) || nearest(level, center).isPresent()) {
            throw new IllegalStateException("An existing medieval settlement is too close.");
        }
        if (data.sites.size() >= SettlementData.MAX_SETTLEMENTS
                || data.sites.values().stream().filter(site -> kingdoms.realm(site.id).isPresent()).count() >= MAX_NPC_REALMS
                || kingdoms.all().size() >= Kingdoms.MAX_REALMS) {
            throw new IllegalStateException("The NPC settlement limit has been reached.");
        }
        if (footprint(level, center, adopted).stream().anyMatch(land -> kingdoms.territory(land).isPresent())) {
            throw new IllegalStateException("The settlement footprint overlaps a claimed chunk.");
        }
    }

    private void establishRealm(ServerLevel level, Site site) {
        UUID owner = site.id;
        var existing = kingdoms.realm(owner);
        if (existing.isEmpty()) {
            String name = site.province + "-" + owner.toString().substring(0, 8);
            if (kingdoms.find(name).isPresent()) name = "Realm-" + owner.toString().substring(9, 23);
            kingdoms.create(owner, name);
            try {
                if (site.city == null) {
                    kingdoms.claimAll(owner, footprint(level, site.center, site.adopted));
                } else {
                    if (territories == null) throw new IllegalStateException("Generated city territory is unavailable.");
                    territories.claimGenerated(level, owner, name, new TerritoryBounds(site.dimension, site.city.minX(),
                            site.city.minZ(), site.city.maxX(), site.city.maxZ(), null, null));
                }
                kingdoms.add(owner, Resource.FOOD, 24);
                kingdoms.add(owner, Resource.IRON, 54);
                kingdoms.add(owner, Resource.WOOD, 20);
                kingdoms.add(owner, Resource.STONE, 20);
            } catch (RuntimeException failure) {
                kingdoms.disband(owner);
                throw failure;
            }
        }
        data.sites.put(owner, site);
        data.setDirty();
    }

    private static Set<Land> footprint(ServerLevel level, BlockPos center, boolean adopted) {
        Set<Land> chunks = new HashSet<>();
        int radius = adopted ? 0 : 30;
        for (int x = (center.getX() - radius) >> 4; x <= (center.getX() + radius) >> 4; x++) {
            for (int z = (center.getZ() - radius) >> 4; z <= (center.getZ() + radius) >> 4; z++) {
                chunks.add(new Land(level.dimension().identifier().toString(), x, z));
            }
        }
        return chunks;
    }

    private Optional<Site> nearest(ServerLevel level, BlockPos position) {
        return data.sites.values().stream().filter(site -> site.dimension.equals(level.dimension().identifier()))
                .filter(site -> site.city != null ? site.city.contains(position.getX(), position.getZ(), 0)
                        : site.center.distSqr(position) <= 44.0 * 44.0)
                .min(Comparator.comparingDouble(site -> site.center.distSqr(position)));
    }

    private Site requireNearby(ServerLevel level, BlockPos position) {
        return nearest(level, position).orElseThrow(() -> new IllegalStateException("No medieval settlement is nearby."));
    }

    private Optional<UUID> controller(Site site) {
        if (site.city != null && territories != null) return territories.at(site.dimension, site.center)
                .map(territory -> territory.realmId());
        String dimension = site.dimension.toString();
        return kingdoms.territory(new Land(dimension, site.center.getX() >> 4, site.center.getZ() >> 4)).map(Realm::owner);
    }

    private Summary summary(Site site) {
        var realm = controller(site).flatMap(kingdoms::realm);
        return new Summary(site.id, realm.map(Realm::name).orElse("Unclaimed"), site.province, site.scale,
                site.center, throne(site), site.ruler, site.successor,
                count(site, duty -> duty != Duty.GOLEM && duty != Duty.DISCHARGED), count(site, Duty::military),
                count(site, duty -> duty == Duty.GOLEM), site.occupied);
    }

    private static int count(Site site, java.util.function.Predicate<Duty> duties) {
        return (int) site.units.values().stream().filter(unit -> !unit.dead() && duties.test(unit.duty())).count();
    }

    static BlockPos station(Site site, Duty duty) {
        if (site.adopted) return site.center;
        if (site.city != null) return switch (duty) {
            case KING, GENERAL, ROYAL_GUARD -> throne(site);
            case SMITH, GOLEM -> CityPopulation.closest(site.city, CityLayout.District.REPAIR, site.center);
            case GATE_GUARD -> site.city.gates().getFirst().post(site.center.getY());
            default -> site.center;
        };
        return switch (duty) {
            case KING -> throne(site);
            case FARMER -> site.center.offset(17, 0, 16);
            case SMITH -> site.center.offset(16, 0, 0);
            case MERCHANT -> site.center.offset(6, 0, 10);
            case PORTER -> site.center.offset(7, 0, 21);
            case BUILDER -> site.center.offset(-5, 0, 13);
            case CARPENTER -> site.center.offset(-15, 0, -12);
            case MINER -> site.center.offset(15, 0, -11);
            case GATE_GUARD -> site.center.offset(0, 0, 26);
            case ROYAL_GUARD -> throne(site).offset(3, 0, 2);
            case WALL_GUARD -> site.center.offset(27, 5, 0);
            case ARCHER -> site.center.offset(25, 7, 25);
            case CROSSBOWMAN -> site.center.offset(-25, 7, 25);
            case PATROL -> site.center.offset(0, 0, 17);
            case INFANTRY -> site.center.offset(-16, 0, 0);
            case SHIELD_GUARD -> site.center.offset(2, 0, -8);
            case CAVALRY -> site.center.offset(-12, 0, 17);
            case CAPTAIN -> site.center.offset(-16, 0, 3);
            case COMMANDER -> site.center.offset(6, 0, 10);
            case GENERAL -> throne(site).offset(-3, 0, 2);
            case GOLEM -> site.center.offset(0, 0, 21);
            default -> site.center.offset(-16, 0, 14);
        };
    }

    private static BlockPos throne(Site site) {
        return site.city != null ? site.city.throne() : site.adopted ? site.center : site.center.offset(0, 0, -14);
    }

    private static boolean active(ServerLevel level, Site site) {
        if (site.city == null) return active(level, site.center);
        return level.players().stream().anyMatch(player -> player.isAlive() && !player.isSpectator()
                && site.city.contains(player.getBlockX(), player.getBlockZ(), 48));
    }

    private static boolean active(ServerLevel level, BlockPos center) {
        return loaded(level, center) && level.players().stream()
                .anyMatch(player -> player.isAlive() && !player.isSpectator() && close(player, center, 80));
    }

    private static UUID siteId(ServerLevel level, BlockPos center) {
        return deterministic(level.dimension().identifier() + ":" + center.getX() + ":" + center.getY() + ":" + center.getZ());
    }

    private static boolean settlementMarker(Marker marker) {
        return marker.entityTags().contains(MARKER) || marker.entityTags().contains(CityLayout.SECTION_TAG);
    }

    private static BlockPos markerCenter(Marker marker) {
        if (!marker.entityTags().contains(CityLayout.SECTION_TAG)) return marker.blockPosition();
        for (String tag : marker.entityTags()) {
            if (tag.startsWith(CityLayout.SITE_TAG)) return CityLayout.readSiteTag(tag);
        }
        return null;
    }

    private static UUID deterministic(String key) {
        return UUID.nameUUIDFromBytes(("kingdomsofmc/medieval/" + key).getBytes(StandardCharsets.UTF_8));
    }

    private static String province(String province) {
        String value = Objects.requireNonNull(province).toLowerCase(Locale.ROOT);
        if (!PROVINCES.contains(value)) throw new IllegalArgumentException("Unknown medieval biome: " + province);
        return value;
    }

    private static String tag(Entity entity, String prefix, String fallback) {
        return entity.entityTags().stream().filter(tag -> tag.startsWith(prefix)).sorted().findFirst()
                .map(tag -> tag.substring(prefix.length())).orElse(fallback);
    }

    private static Land land(ServerLevel level, BlockPos pos) {
        return new Land(level.dimension().identifier().toString(), pos.getX() >> 4, pos.getZ() >> 4);
    }

    private ServerLevel level(Identifier dimension) {
        return server.getLevel(ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION, dimension));
    }

    static boolean loaded(ServerLevel level, BlockPos pos) {
        ChunkPos chunk = ChunkPos.containing(pos);
        return level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) != null;
    }

    static boolean clear(ServerLevel level, BlockPos pos, int height) {
        if (!loaded(level, pos) || !level.isInsideBuildHeight(pos.below())) return false;
        if (!level.getBlockState(pos.below()).isCollisionShapeFullBlock(level, pos.below())) return false;
        for (int y = 0; y < height; y++) {
            BlockPos above = pos.above(y);
            var block = level.getBlockState(above);
            if (!block.getCollisionShape(level, above).isEmpty() || !block.getFluidState().isEmpty()) return false;
        }
        return true;
    }

    private static BlockPos golemStand(ServerLevel level, BlockPos origin, Predicate<BlockPos> permitted) {
        for (BlockPos candidate : BlockPos.withinBoxByManhattanDistance(origin, 3, 0, 3)) {
            if (clear(level, candidate, 4)
                    && level.noBlockCollision(null, WardenGolem.shape().makeBoundingBox(Vec3.atBottomCenterOf(candidate)))
                    && permitted.test(candidate)) return candidate.immutable();
        }
        return null;
    }

    static boolean close(Entity entity, BlockPos pos, double distance) {
        return entity.position().distanceToSqr(Vec3.atBottomCenterOf(pos)) <= distance * distance;
    }

    private static boolean ownedStation(Kingdoms kingdoms, ServerLevel level, UUID owner, BlockPos pos) {
        var territory = dev.kingdomsofmc.fabric.KingdomsMod.territories(level.getServer());
        if (territory != null && territory.owns(level, pos, owner)) return true;
        return kingdoms.territory(land(level, pos)).map(Realm::owner).filter(owner::equals).isPresent();
    }

    private static boolean forgeBlock(ServerLevel level, BlockPos pos) {
        var state = level.getBlockState(pos);
        return state.is(Blocks.SMITHING_TABLE) || state.is(Blocks.ANVIL) || state.is(Blocks.CHIPPED_ANVIL)
                || state.is(Blocks.DAMAGED_ANVIL);
    }

    private static boolean nearForgeBlock(ServerLevel level, BlockPos station) {
        for (BlockPos pos : BlockPos.betweenClosed(station.offset(-5, -1, -4), station.offset(5, 1, 4))) {
            if (loaded(level, pos) && forgeBlock(level, pos)) return true;
        }
        return false;
    }
}
