package dev.kingdomsofmc.fabric.medieval.settlement;

import com.mojang.logging.LogUtils;
import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.core.Kingdoms.Land;
import dev.kingdomsofmc.core.Kingdoms.Realm;
import dev.kingdomsofmc.core.Kingdoms.Resource;
import dev.kingdomsofmc.fabric.medieval.KingdomOptions;
import dev.kingdomsofmc.fabric.medieval.golem.GolemSupport;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.fabric.territory.TerritoryService.NpcIdentity;
import dev.kingdomsofmc.fabric.villager.VillagerPresentation;
import dev.kingdomsofmc.simulation.NpcRoster;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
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
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Set<String> PROVINCES = Set.of("plains", "desert", "taiga", "snow", "savanna", "swamp", "jungle");
    private static final List<Duty> WORKERS = List.of(
            Duty.FARMER, Duty.SMITH, Duty.MERCHANT, Duty.BUILDER, Duty.CARPENTER, Duty.MINER, Duty.PORTER, Duty.CIVILIAN);
    private static final List<Duty> GUARDS = List.of(
            Duty.GATE_GUARD, Duty.ROYAL_GUARD, Duty.ARCHER, Duty.PATROL, Duty.CROSSBOWMAN, Duty.WALL_GUARD,
            Duty.INFANTRY, Duty.SHIELD_GUARD, Duty.CAPTAIN, Duty.CAVALRY, Duty.COMMANDER, Duty.GENERAL);

    public record Summary(UUID id, String realmName, String province, String scale, BlockPos center, BlockPos throne,
                          UUID ruler, UUID successor, int population, int guards, int golems, boolean occupied) { }

    private record Siege(UUID settlement, long started, long lastSample) { }
    private record Aggression(UUID settlement, UUID aggressor) { }
    private record Incidents(long began, long lastHit, int hits) { }

    private final MinecraftServer server;
    private final Kingdoms kingdoms;
    private final NpcRoster roster;
    private final SettlementData data;
    private final Map<UUID, Site> members = new HashMap<>();
    private final Map<UUID, Marker> pending = new LinkedHashMap<>();
    private final Map<UUID, Siege> sieges = new HashMap<>();
    private final Map<UUID, Long> nextIronNotice = new HashMap<>();
    private final Map<Aggression, Incidents> provocations = new HashMap<>();
    private int cursor;

    public SettlementService(MinecraftServer server, Kingdoms kingdoms, NpcRoster roster) {
        this.server = server;
        this.kingdoms = kingdoms;
        this.roster = roster;
        data = server.overworld().getDataStorage().computeIfAbsent(SettlementData.TYPE);
        for (Site site : data.sites.values()) {
            for (Unit unit : site.units.values()) {
                if (!unit.dead()) members.put(unit.id(), site);
            }
        }
    }

    public void discoverLoaded() {
        for (ServerLevel level : server.getAllLevels()) {
            var markers = new ArrayList<Marker>();
            level.getEntities(EntityTypes.MARKER, marker -> marker.entityTags().contains(MARKER), markers, 64);
            for (Marker marker : markers) onLoad(marker, level);
        }
    }

    public void onLoad(Entity entity, ServerLevel level) {
        if (entity instanceof Marker marker && marker.entityTags().contains(MARKER)
                && !marker.entityTags().contains("kingdomsofmc.medieval_existing_village") && pending.size() < 128) {
            UUID id = siteId(level, marker.blockPosition());
            Site site = data.sites.get(id);
            if (site == null || !site.initialized || !site.occupied && kingdoms.realm(id).isEmpty()) {
                pending.put(id, marker);
            }
        }
    }

    public void onUnload(Entity entity, ServerLevel level) {
        if (entity instanceof Marker marker && marker.entityTags().contains(MARKER)) {
            pending.remove(siteId(level, marker.blockPosition()), marker);
        }
    }

    public void onDeath(LivingEntity entity) {
        if (!(entity instanceof Villager) && !(entity instanceof IronGolem)) return;
        UUID unit = entity.getUUID();
        if (data.links.remove(unit) != null) data.setDirty();
        // Invalid smith links are removed so another owner-selected smith can take over.
        if (entity instanceof Villager && data.links.values().removeIf(link -> link.smith().equals(unit))) data.setDirty();
        Site site = members.remove(unit);
        if (site == null) return;
        Unit old = site.units.get(unit);
        if (old == null || old.dead()) return;
        long now = server.overworld().getGameTime();
        if (old.duty() == Duty.GOLEM || !site.initialized) {
            site.units.put(unit, new Unit(unit, old.duty(), true, now));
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
        seedLoaded(now);
        tickSieges(now);
        if (data.sites.isEmpty()) return;
        List<Site> sites = List.copyOf(data.sites.values());
        int count = Math.min(MAX_UPDATES, sites.size());
        for (int index = 0; index < count; index++) {
            Site site = sites.get(Math.floorMod(cursor + index, sites.size()));
            ServerLevel level = level(site.dimension);
            if (level == null || !active(level, site.center)) continue;
            var owner = controller(site);
            if (owner.isEmpty()) continue;
            if (owner.orElseThrow().equals(site.id)) considerSuccession(level, site, now);
            defendAgainstHostilePlayers(level, site);
            SettlementWork.tick(level, site, owner.orElseThrow(), kingdoms, roster, now);
            replaceGolem(level, site, owner.orElseThrow(), now);
        }
        cursor = (cursor + count) % sites.size();
    }

    public Optional<Summary> settlementAt(ServerLevel level, BlockPos position) {
        return nearest(level, position).map(this::summary);
    }

    public boolean isSovereignLand(ServerLevel level, BlockPos position) {
        return isSovereignLand(land(level, position));
    }

    public boolean isSovereignLand(Land land) {
        return kingdoms.territory(land).map(realm -> data.sites.containsKey(realm.owner())).orElse(false);
    }

    /** Answer a ruler-to-ruler ceasefire offer through the same core diplomacy transaction. */
    public boolean respondToPeaceOffer(UUID requester, String targetName) {
        Realm challenger = kingdoms.realm(requester).orElse(null);
        Realm defender = kingdoms.find(targetName).orElse(null);
        if (challenger == null || defender == null || !kingdoms.atWar(challenger.id(), defender.id())) return false;
        Site site = data.sites.get(defender.owner());
        if (site == null || site.ruler == null || site.occupied
                || sieges.values().stream().anyMatch(siege -> site.id.equals(siege.settlement()))) return false;
        ServerLevel level = level(site.dimension);
        if (level != null && level.players().stream().anyMatch(player -> player.getUUID().equals(requester)
                && player.isAlive() && close(player, throne(site), 24))) return false;
        return kingdoms.offerPeace(site.id, challenger.id());
    }

    public boolean canRecruit(Villager villager) {
        Site site = members.get(villager.getUUID());
        if (site == null || villager.isBaby()) return false;
        Unit unit = site.units.get(villager.getUUID());
        return unit != null && !unit.dead() && !unit.duty().military() && unit.duty() != Duty.KING
                && controller(site).filter(site.id::equals).isPresent();
    }

    /** Voluntary transfer of a civilian from a sovereign settlement into the player's realm. */
    public boolean recruitCivilian(ServerPlayer player, Villager villager) {
        if (!canRecruit(villager)) return false;
        if (villager.level() != player.level() || !villager.isAlive() || villager.distanceToSqr(player) > 25
                || !player.hasLineOfSight(villager)) {
            throw new IllegalStateException("Choose a visible adult civilian within five blocks.");
        }
        Site site = members.get(villager.getUUID());
        UUID owner = player.getUUID();
        if (enemyBetween(Optional.of(site.id), Optional.of(owner))) {
            throw new IllegalStateException("Civilians cannot be recruited from a settlement you are at war with.");
        }
        if (roster.find(villager.getUUID()).isEmpty()) {
            roster.register(villager.getUUID(), null, true);
        }
        kingdoms.transferCitizen(site.id, owner, villager.getUUID());
        detach(villager);
        return true;
    }

    public void onReleased(Villager villager) {
        if (members.containsKey(villager.getUUID())) detach(villager);
    }

    private void detach(Villager villager) {
        UUID id = villager.getUUID();
        Site site = members.remove(id);
        if (site == null) return;
        if (site.initialized) site.units.remove(id);
        else {
            Unit unit = site.units.get(id);
            site.units.put(id, new Unit(id, unit.duty(), true, server.overworld().getGameTime()));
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

    public Villager spawnGuard(ServerLevel level, BlockPos position) {
        Site site = requireNearby(level, position);
        if (!site.initialized || controller(site).isEmpty() || count(site, Duty::military) >= KingdomOptions.current().guardCap()) {
            throw new IllegalStateException("This settlement has reached its garrison limit.");
        }
        return (Villager) spawnExtra(level, site, Duty.INFANTRY, server.overworld().getGameTime());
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
                && count(site, Duty::military) < options.guardCap()) {
            try {
                guards.add(spawnExtra(level, site, Duty.GATE_GUARD, server.overworld().getGameTime()).getUUID());
            } catch (IllegalStateException failure) {
                LOGGER.debug("Gate staffing postponed at {}", site.center, failure);
            }
        }
        return List.copyOf(guards);
    }

    public Optional<NpcIdentity> npcIdentity(Entity entity) {
        if (!(entity instanceof Villager) && !(entity instanceof IronGolem)) return Optional.empty();
        UUID id = entity.getUUID();
        Site site = members.get(id);
        if (site == null) {
            Link link = data.links.get(id);
            return link == null ? Optional.empty() : Optional.of(new NpcIdentity(link.owner(), Rank.SILVER));
        }
        Unit unit = site.units.get(id);
        if (unit == null || unit.dead()) return Optional.empty();
        return controller(site).map(realm -> new NpcIdentity(realm, switch (unit.duty()) {
            case KING -> !site.occupied && realm.equals(site.id) && id.equals(site.ruler) ? Rank.RUBY : Rank.COPPER;
            case GENERAL -> Rank.DIAMOND;
            case COMMANDER -> Rank.EMERALD;
            case CAPTAIN -> Rank.GOLD;
            case GOLEM -> Rank.SILVER;
            default -> unit.duty().military() ? Rank.SILVER : Rank.COPPER;
        }));
    }

    /** Match the exact preserved legacy footprint of this generated settlement. */
    public boolean isSettlementLand(UUID siteId, ServerLevel level, BlockPos position) {
        Site site = data.sites.get(siteId);
        if (site == null || !site.dimension.equals(level.dimension().identifier())) return false;
        int x = position.getX() >> 4;
        int z = position.getZ() >> 4;
        int radius = site.adopted ? 0 : 30;
        return x >= ((site.center.getX() - radius) >> 4) && x <= ((site.center.getX() + radius) >> 4)
                && z >= ((site.center.getZ() - radius) >> 4) && z <= ((site.center.getZ() + radius) >> 4);
    }

    public IronGolem spawnGolem(ServerLevel level, BlockPos position) {
        Site site = requireNearby(level, position);
        UUID owner = controller(site).orElseThrow(() -> new IllegalStateException("This settlement has no controller."));
        if (!site.initialized || count(site, duty -> duty == Duty.GOLEM) >= KingdomOptions.current().golemCap()) {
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
                || !loaded(level, smithingBlock) || !forgeBlock(level, smithingBlock)) {
            throw new IllegalStateException("Use a nearby player-built golem and adult citizen at a smithing block on your land.");
        }
        if (old == null && (data.links.size() >= SettlementData.MAX_LINKS
                || data.links.values().stream().filter(link -> link.owner().equals(ownerId)).count() >= KingdomOptions.current().golemCap())) {
            throw new IllegalStateException("This realm has reached its linked golem limit.");
        }
        BlockPos station = null;
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            BlockPos candidate = smithingBlock.relative(direction);
            if (clear(level, candidate, 3) && ownedStation(kingdoms, level, ownerId, candidate)) {
                station = candidate;
                break;
            }
        }
        if (station == null) throw new IllegalStateException("Leave clear space beside the smithing block for the golem.");
        data.links.put(golem.getUUID(), new Link(golem.getUUID(), ownerId, smith.getUUID(),
                level.dimension().identifier(), smithingBlock.immutable()));
        data.setDirty();
    }

    public BlockPos startConquest(ServerPlayer player, long now) {
        Site site = requireNearby(player.level(), player.blockPosition());
        String blocked = conquestBlocker(player, site);
        if (blocked != null) throw new IllegalStateException(blocked);
        var active = sieges.get(player.getUUID());
        if (active == null || !active.settlement().equals(site.id)) {
            sieges.put(player.getUUID(), new Siege(site.id, now, now));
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
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                BlockPos stand = link.forge().relative(direction);
                if (clear(level, stand, 3) && ownedStation(kingdoms, level, link.owner(), stand)) {
                    return Optional.of(new RepairSite(link.owner(), stand, link.smith()));
                }
            }
        }
        Site site = members.get(golem.getUUID());
        if (site == null || site.adopted || !site.dimension.equals(level.dimension().identifier())
                || !KingdomOptions.current().generateBlacksmith() || controller(site).isEmpty()) return Optional.empty();
        BlockPos station = station(site, Duty.SMITH);
        if (!clear(level, station, 3) || !nearForgeBlock(level, station)) return Optional.empty();
        return site.units.values().stream().filter(unit -> unit.duty() == Duty.SMITH && !unit.dead())
                .filter(unit -> level.getEntity(unit.id()) instanceof Villager smith && GolemSupport.isRepairSmith(smith))
                .map(unit -> new RepairSite(site.id, station, unit.id())).findFirst();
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
    public boolean enemyOf(IronGolem golem, Entity other) {
        if (friendOf(golem, other)) return false;
        if (other instanceof Enemy) return true;
        return enemyBetween(factionOwner(golem), factionOwner(other));
    }

    @Override
    public Optional<BlockPos> dutyPosition(IronGolem golem) {
        Site site = members.get(golem.getUUID());
        if (site != null) return Optional.of(site.adopted ? site.center : site.center.offset(0, 0, 22));
        Link link = data.links.get(golem.getUUID());
        return link == null ? Optional.empty() : Optional.of(link.forge());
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
        Link link = data.links.get(entity.getUUID());
        if (link != null) return Optional.of(link.owner());
        Site site = members.get(entity.getUUID());
        if (site != null && entity instanceof IronGolem) return controller(site);
        return kingdoms.citizenOwner(entity.getUUID());
    }

    private void defendAgainstHostilePlayers(ServerLevel level, Site site) {
        level.players().stream().filter(player -> player.isAlive() && !player.isCreative() && !player.isSpectator()
                        && close(player, site.center, 38) && isEnemy(site.id, player))
                .min(Comparator.comparingDouble(player -> player.distanceToSqr(Vec3.atBottomCenterOf(site.center))))
                .ifPresent(player -> VillageDefense.raiseAlarm(level, site.id, player));
    }

    private void seedLoaded(long now) {
        for (var entry : List.copyOf(pending.entrySet()).stream().limit(MAX_UPDATES).toList()) {
            Marker marker = entry.getValue();
            if (!marker.isAlive() || !(marker.level() instanceof ServerLevel level)) {
                pending.remove(entry.getKey(), marker);
                continue;
            }
            BlockPos center = marker.blockPosition();
            if (!active(level, center)) {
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
                    site = new Site(entry.getKey(), level.dimension().identifier(), center, biome, scale, false);
                    establishRealm(level, site);
                }
                if (site.occupied || controller(site).filter(owner -> !owner.equals(entry.getKey())).isPresent()) {
                    site.occupied = true;
                    data.setDirty();
                    pending.remove(entry.getKey());
                    continue;
                }
                if (kingdoms.realm(site.id).isEmpty()) establishRealm(level, site);
                if (!site.initialized && seedPopulation(level, site, now)) {
                    site.initialized = true;
                    site.units.values().removeIf(unit -> unit.dead() && unit.duty() != Duty.GOLEM);
                    data.setDirty();
                }
                if (site.initialized) pending.remove(entry.getKey());
            } catch (IllegalStateException failure) {
                LOGGER.debug("Medieval settlement at {} could not initialize", center, failure);
                pending.remove(entry.getKey());
            }
        }
    }

    private boolean seedPopulation(ServerLevel level, Site site, long now) {
        KingdomOptions options = KingdomOptions.current();
        KingdomOptions.Scale scale = switch (site.scale) {
            case "large" -> KingdomOptions.Scale.LARGE;
            case "medium" -> KingdomOptions.Scale.MEDIUM;
            default -> KingdomOptions.Scale.SMALL;
        };
        List<Duty> plan = new ArrayList<>();
        if (options.generateKing()) plan.add(Duty.KING);
        int civilians = Math.min(options.civilianCap(), scale.civilians());
        for (int index = 0; index < civilians; index++) {
            Duty worker = WORKERS.get(index % WORKERS.size());
            if (worker == Duty.SMITH && !options.generateBlacksmith()) worker = Duty.CIVILIAN;
            if (!options.generateProfessionBuildings() && worker != Duty.FARMER && worker != Duty.SMITH) worker = Duty.CIVILIAN;
            plan.add(worker);
        }
        if (options.generateMilitaryDistrict()) {
            int guards = Math.min(options.guardCap(), scale.guards());
            for (int index = 0; index < guards; index++) {
                Duty guard = GUARDS.get(index % GUARDS.size());
                if (guard == Duty.ROYAL_GUARD && !VillageDefense.royalGuardEnabled()) guard = Duty.INFANTRY;
                plan.add(guard);
            }
            for (int index = 0; index < Math.min(options.golemCap(), scale.golems()); index++) plan.add(Duty.GOLEM);
        }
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

    private Mob spawnExtra(ServerLevel level, Site site, Duty duty, long now) {
        if (site.units.size() >= SettlementData.MAX_UNITS) throw new IllegalStateException("Settlement unit storage is full.");
        int serial = Math.addExact(site.serial, 1);
        UUID id = deterministic(site.id + ":reinforcement:" + serial);
        Mob result = spawn(level, site, duty, id, serial, now);
        if (result == null) throw new IllegalStateException("No loaded, walkable spawn point is available.");
        site.serial = serial;
        data.setDirty();
        return result;
    }

    private Mob spawn(ServerLevel level, Site site, Duty duty, UUID id, int offset, long now) {
        BlockPos post = station(site, duty);
        if (!loaded(level, post)) return null;
        if (level.getEntity(id) instanceof Mob existing) {
            associate(site, existing, duty, now, true);
            return existing;
        }
        Mob actor = duty == Duty.GOLEM ? EntityTypes.IRON_GOLEM.create(level, EntitySpawnReason.STRUCTURE)
                : EntityTypes.VILLAGER.create(level, EntitySpawnReason.STRUCTURE);
        if (actor == null) return null;
        actor.setUUID(id);
        actor.setPersistenceRequired();
        if (actor instanceof Villager villager) villager.setAge(0);
        int height = duty == Duty.GOLEM ? 3 : 2;
        boolean positioned = spawnPosition(level, actor, post, height, offset)
                || !post.equals(site.center) && spawnPosition(level, actor, site.center, height, offset);
        if (!positioned) return null;
        if (!loaded(level, actor.blockPosition())
                || actor.distanceToSqr(Vec3.atBottomCenterOf(site.center)) > 44 * 44) return null;
        if (!level.addFreshEntity(actor)) return null;
        try {
            associate(site, actor, duty, now, true);
            return actor;
        } catch (IllegalStateException failure) {
            actor.discard();
            throw failure;
        }
    }

    private static boolean spawnPosition(ServerLevel level, Mob actor, BlockPos post, int height, int offset) {
        for (int index = 0; index < 25; index++) {
            int candidate = Math.floorMod(index + offset, 25);
            BlockPos trial = post.offset(candidate % 5 - 2, 0, candidate / 5 - 2);
            if (!clear(level, trial, height)) continue;
            actor.snapTo(Vec3.atBottomCenterOf(trial));
            if (level.noCollision(actor) && level.getEntitiesOfClass(LivingEntity.class, actor.getBoundingBox(),
                    Entity::isAlive).isEmpty()) return true;
        }
        return false;
    }

    private void associate(Site site, Mob actor, Duty duty, long now, boolean generated) {
        UUID id = actor.getUUID();
        if (actor instanceof Villager villager) {
            UUID owner = controller(site).orElseThrow();
            Optional<Realm> prior = kingdoms.citizenRealm(id);
            if (prior.isPresent() && !prior.orElseThrow().owner().equals(owner)) {
                throw new IllegalStateException("Villager already belongs to another realm.");
            }
            roster.register(id, null, !villager.isBaby());
            if (prior.isEmpty()) kingdoms.recruit(owner, id);
            configureVillager(site, villager, duty, generated);
        }
        site.units.put(id, new Unit(id, duty, false, now));
        members.put(id, site);
        if (duty == Duty.KING) {
            site.ruler = id;
            site.vacantSince = -1;
        }
        data.setDirty();
    }

    private void configureVillager(Site site, Villager villager, Duty duty, boolean generated) {
        SettlementWork.profession(villager, site, duty, generated);
        BlockPos shelter = site.adopted ? site.center : site.center.offset(-16, 0, 14);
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
            List<BlockPos> patrol = (duty == Duty.PATROL || duty == Duty.CAVALRY) && VillageDefense.patrolEnabled()
                    ? List.of(site.center.offset(0, 0, 23), site.center.offset(21, 0, 17), site.center.offset(21, 0, -15),
                            site.center.offset(-19, 0, -15), site.center.offset(-19, 0, 19))
                    : List.of();
            VillageDefense.assignGuard(villager, site.id, guard, villager.blockPosition(), patrol);
            roster.commission(villager.getUUID(), switch (duty) {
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
                || count(site, duty -> duty == Duty.GOLEM) >= KingdomOptions.current().golemCap()) return;
        var lost = site.units.values().stream().filter(unit -> unit.duty() == Duty.GOLEM && unit.dead())
                .filter(unit -> now - unit.changedAt() >= GOLEM_REPLACEMENT_DELAY).findFirst();
        if (lost.isEmpty() || controller(site).isEmpty()
                || site.units.values().stream().noneMatch(unit -> unit.duty() == Duty.SMITH && !unit.dead()
                && level.getEntity(unit.id()) instanceof Villager smith && GolemSupport.isRepairSmith(smith))
                || kingdoms.realm(owner).map(realm -> realm.balance(Resource.IRON)).orElse(0) < GOLEM_IRON_COST) return;
        try {
            spawnGolem(level, site.center);
            site.units.remove(lost.orElseThrow().id());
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
            String blocked = player == null || site == null ? "Siege interrupted." : conquestBlocker(player, site);
            if (blocked != null || now < siege.lastSample() || now - siege.lastSample() > 40) {
                if (player != null) player.sendSystemMessage(Component.literal(blocked == null ? "Siege interrupted." : blocked));
                iterator.remove();
            } else if (now - siege.started() >= Kingdoms.CAPTURE_TICKS) {
                iterator.remove();
                try {
                    kingdoms.annex(entry.getKey(), site.id);
                    site.occupied = true;
                    site.successor = null;
                    data.setDirty();
                    player.sendSystemMessage(Component.literal("The medieval settlement has joined your realm."));
                } catch (Kingdoms.Failure rejected) {
                    player.sendSystemMessage(Component.literal("Cannot annex settlement: " + rejected.getMessage()));
                }
            } else {
                entry.setValue(new Siege(siege.settlement(), siege.started(), now));
            }
        }
    }

    private String conquestBlocker(ServerPlayer player, Site site) {
        BlockPos point = throne(site);
        if (!player.isAlive() || player.isCreative() || player.isSpectator()
                || !site.dimension.equals(player.level().dimension().identifier()) || !close(player, point, 4)) {
            return "Enter Survival or Adventure mode and hold the throne position.";
        }
        Realm defender = kingdoms.realm(site.id).orElse(null);
        Realm attacker = kingdoms.realm(player.getUUID()).orElse(null);
        if (defender == null || attacker == null || !kingdoms.atWar(attacker.id(), defender.id())) {
            return "Declare war on this sovereign realm before beginning a siege.";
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
                kingdoms.claimAll(owner, footprint(level, site.center, site.adopted));
                kingdoms.add(owner, Resource.FOOD, 24);
                kingdoms.add(owner, Resource.IRON, 54);
                kingdoms.add(owner, Resource.WOOD, 20);
                kingdoms.add(owner, Resource.STONE, 20);
            } catch (Kingdoms.Failure failure) {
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
                .filter(site -> site.center.distSqr(position) <= 44.0 * 44.0)
                .min(Comparator.comparingDouble(site -> site.center.distSqr(position)));
    }

    private Site requireNearby(ServerLevel level, BlockPos position) {
        return nearest(level, position).orElseThrow(() -> new IllegalStateException("No medieval settlement is nearby."));
    }

    private Optional<UUID> controller(Site site) {
        String dimension = site.dimension.toString();
        return kingdoms.territory(new Land(dimension, site.center.getX() >> 4, site.center.getZ() >> 4)).map(Realm::owner);
    }

    private Summary summary(Site site) {
        var realm = controller(site).flatMap(kingdoms::realm);
        return new Summary(site.id, realm.map(Realm::name).orElse("Unclaimed"), site.province, site.scale,
                site.center, throne(site), site.ruler, site.successor,
                count(site, duty -> duty != Duty.GOLEM), count(site, Duty::military),
                count(site, duty -> duty == Duty.GOLEM), site.occupied);
    }

    private static int count(Site site, java.util.function.Predicate<Duty> duties) {
        return (int) site.units.values().stream().filter(unit -> !unit.dead() && duties.test(unit.duty())).count();
    }

    static BlockPos station(Site site, Duty duty) {
        if (site.adopted) return site.center;
        return switch (duty) {
            case KING -> throne(site);
            case FARMER -> site.center.offset(17, 0, 16);
            case SMITH -> site.center.offset(16, 0, 0);
            case MERCHANT -> site.center.offset(6, 0, 10);
            case PORTER -> site.center.offset(7, 0, 21);
            case BUILDER -> site.center.offset(-5, 0, 13);
            case CARPENTER -> site.center.offset(-15, 0, -12);
            case MINER -> site.center.offset(15, 0, -11);
            case CIVILIAN -> site.center.offset(-16, 0, 14);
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
        };
    }

    private static BlockPos throne(Site site) {
        return site.adopted ? site.center : site.center.offset(0, 0, -14);
    }

    private static boolean active(ServerLevel level, BlockPos center) {
        return loaded(level, center) && level.players().stream()
                .anyMatch(player -> player.isAlive() && !player.isSpectator() && close(player, center, 80));
    }

    private static UUID siteId(ServerLevel level, BlockPos center) {
        return deterministic(level.dimension().identifier() + ":" + center.getX() + ":" + center.getY() + ":" + center.getZ());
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
