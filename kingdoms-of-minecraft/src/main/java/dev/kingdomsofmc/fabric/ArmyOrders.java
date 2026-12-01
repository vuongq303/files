package dev.kingdomsofmc.fabric;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.kingdomsofmc.core.Kingdoms.Land;
import dev.kingdomsofmc.core.Kingdoms.Realm;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.fabric.territory.protection.FriendlyFire;
import dev.kingdomsofmc.simulation.NpcRoster.Profile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

final class ArmyOrders extends SavedData {
    private static final int LARGE_ROSTER = 128;
    private static final int ESCORT_INTERVAL = 20;
    private static final int ESCORT_THREAT_RANGE = 14;
    private static final int ESCORT_MAX_CHASERS = 4;
    enum Mode { FOLLOW, HOLD, DEFEND, ATTACK, RETREAT, CAPTURE, PATROL, GUARD_GATE, GUARD_KING, GUARD_GOLEM, BARRACKS, ESCORT }
    private record Order(Mode mode, Land land, BlockPos point, String rival, UUID commander, UUID soldier, UUID tracked,
                         Formation formation) { }

    private record Unit(UUID realm, UUID soldier) { }

    private record SavedOrder(UUID realm, String mode, Identifier dimension, BlockPos point, Optional<String> rival,
                              UUID commander, Optional<UUID> soldier, Optional<UUID> tracked, float heading, int waypoint,
                              List<UUID> excluded) {
        static final Codec<SavedOrder> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.CODEC.fieldOf("realm").forGetter(SavedOrder::realm),
                Codec.STRING.fieldOf("mode").forGetter(SavedOrder::mode),
                Identifier.CODEC.fieldOf("dimension").forGetter(SavedOrder::dimension),
                BlockPos.CODEC.fieldOf("point").forGetter(SavedOrder::point),
                Codec.STRING.optionalFieldOf("rival").forGetter(SavedOrder::rival),
                UUIDUtil.CODEC.fieldOf("commander").forGetter(SavedOrder::commander),
                UUIDUtil.CODEC.optionalFieldOf("soldier").forGetter(SavedOrder::soldier),
                UUIDUtil.CODEC.optionalFieldOf("tracked").forGetter(SavedOrder::tracked),
                Codec.FLOAT.fieldOf("heading").forGetter(SavedOrder::heading),
                Codec.intRange(0, 3).optionalFieldOf("waypoint", 0).forGetter(SavedOrder::waypoint),
                UUIDUtil.CODEC.listOf(0, 16384).optionalFieldOf("escort_excluded", List.of()).forGetter(SavedOrder::excluded)
        ).apply(instance, SavedOrder::new));
    }

    static final SavedDataType<ArmyOrders> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "army_orders"),
            ArmyOrders::new, SavedOrder.CODEC.listOf().fieldOf("orders").xmap(ArmyOrders::new, ArmyOrders::serialize).codec(),
            DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private static final class Formation {
        private final Map<UUID, Integer> slots = new HashMap<>();
        private final Set<UUID> excluded = new HashSet<>();
        private double yaw;
        private Vec3 facingOrigin;
        private int waypoint;
        private long patrolSince = Long.MIN_VALUE;

        Formation(float heading, Vec3 origin) {
            yaw = Math.toRadians(heading);
            facingOrigin = origin;
        }

        void faceTravel(Vec3 position) {
            Vec3 advance = position.subtract(facingOrigin);
            if (advance.horizontalDistanceSqr() < 16D) return;
            double desired = Math.atan2(-advance.x, advance.z);
            double turn = Math.IEEEremainder(desired - yaw, Math.TAU);
            yaw += Math.clamp(turn, -Math.PI / 6D, Math.PI / 6D);
            facingOrigin = position;
        }

        void update(List<Villager> soldiers) {
            if (unchanged(soldiers)) return;
            var active = new HashSet<UUID>();
            for (Villager soldier : soldiers) active.add(soldier.getUUID());
            slots.keySet().retainAll(active);
            var taken = new BitSet();
            for (int slot : slots.values()) taken.set(slot);
            for (Villager soldier : soldiers) {
                UUID id = soldier.getUUID();
                if (slots.containsKey(id)) continue;
                int slot = taken.nextClearBit(0);
                taken.set(slot);
                slots.put(id, slot);
            }
        }

        private boolean unchanged(List<Villager> soldiers) {
            if (slots.size() != soldiers.size()) return false;
            for (Villager soldier : soldiers) {
                if (!slots.containsKey(soldier.getUUID())) return false;
            }
            return true;
        }
    }

    private final Map<Unit, Order> orders = new HashMap<>();
    private final Map<Integer, Set<Unit>> scheduledEscorts = new HashMap<>();

    private ArmyOrders() {}

    private ArmyOrders(List<SavedOrder> records) {
        for (SavedOrder saved : records) {
            Mode mode = Mode.valueOf(saved.mode());
            BlockPos point = saved.point();
            Land land = new Land(saved.dimension().toString(), point.getX() >> 4, point.getZ() >> 4);
            var formation = new Formation(saved.heading(), Vec3.atBottomCenterOf(point));
            formation.waypoint = saved.waypoint();
            formation.excluded.addAll(saved.excluded());
            var soldier = saved.soldier().orElse(null);
            store(new Unit(saved.realm(), soldier), new Order(mode, land, point, saved.rival().orElse(null),
                    saved.commander(), soldier, saved.tracked().orElse(null), formation));
        }
    }

    private List<SavedOrder> serialize() {
        return orders.entrySet().stream().map(entry -> {
            Order order = entry.getValue();
            return new SavedOrder(entry.getKey().realm(), order.mode().name(), Identifier.parse(order.land().dimension()),
                    order.point(), Optional.ofNullable(order.rival()), order.commander(), Optional.ofNullable(order.soldier()),
                    Optional.ofNullable(order.tracked()), (float) Math.toDegrees(order.formation().yaw), order.formation().waypoint,
                    order.formation().excluded.stream().sorted().toList());
        }).toList();
    }

    static boolean canCommand(Session session, UUID commander, UUID owner, UUID soldier) {
        if (soldier != null) {
            return session.kingdoms.citizenOwner(soldier).filter(owner::equals).isPresent()
                    && session.roster.find(soldier).map(ArmyOrders::isSoldier).orElse(false)
                    && (canCommand(session, commander, owner, null)
                    || session.territories.mayRealm(commander, owner, Permission.COMMAND_ARMY, soldier)
                    && session.territories.member(commander).map(member -> member.grants().stream().anyMatch(
                            grant -> grant.permission() == Permission.COMMAND_ARMY && soldier.equals(grant.scope()))).orElse(false));
        }
        return session.territories.mayRealm(commander, owner, Permission.COMMAND_ARMY)
                && session.territories.badge(commander).map(badge -> badge.rank().isAtLeast(Rank.DIAMOND)).orElse(false);
    }

    static boolean isMonarchTarget(Session session, UUID owner, String rival) {
        return rival != null && session.kingdoms.find(rival).filter(realm -> !realm.owner().equals(owner)
                && session.settlements.hasMonarch(realm.owner())
                && !session.campaigns.allied(owner, realm.owner())).isPresent();
    }

    private static boolean mayTargetRival(Session session, Realm attacker, String rival) {
        return rival != null && (session.kingdoms.atWar(attacker.id(), rival)
                || isMonarchTarget(session, attacker.owner(), rival));
    }

    void issue(Session session, ServerPlayer player, UUID owner, Mode mode, String rival, BlockPos point,
               UUID soldier, UUID tracked) {
        Realm realm = session.kingdoms.realm(owner).orElseThrow(() -> new IllegalStateException("Create a kingdom first."));
        if (!canCommand(session, player.getUUID(), owner, soldier)) {
            throw new IllegalStateException("Your duties do not allow army orders.");
        }
        Land land = Session.land(player.level(), point);
        if (mode == Mode.ATTACK && !mayTargetRival(session, realm, rival)) {
            throw new IllegalArgumentException("Declare war on that kingdom first.");
        }
        if (mode == Mode.DEFEND || mode == Mode.RETREAT || mode == Mode.GUARD_GATE || mode == Mode.BARRACKS) {
            if (session.territories.at(player.level(), point).filter(site -> site.realmId().equals(owner)).isEmpty()) {
                throw new IllegalArgumentException("Select a position inside your own territory.");
            }
        }
        if (mode == Mode.CAPTURE) {
            if (soldier != null) throw new IllegalStateException("Select the entire company to occupy a legacy claim.");
            if (session.settlements.isSovereignLand(player.level(), point)) {
                throw new IllegalArgumentException("Defeat the royal guards and monarch to occupy this settlement.");
            }
            var defender = session.kingdoms.territory(land)
                    .orElseThrow(() -> new IllegalArgumentException("Stand inside a legacy rival claim, or besiege an exact territory at its gate."));
            if (!session.kingdoms.atWar(realm.id(), defender.id())) {
                throw new IllegalArgumentException("Declare war on this claim's owner first.");
            }
            rival = defender.id();
        }
        if (soldier == null) session.kingdoms.cancelCapture(owner);
        var order = new Order(mode, land, point.immutable(), rival, player.getUUID(), soldier,
                tracked, new Formation(player.getYRot(), player.position()));
        Order replaced = store(new Unit(owner, soldier), order);
        if (replaced != null && replaced.mode() == Mode.ESCORT) clearEscort(session, replaced);
        if (mode == Mode.ESCORT) escort(session, realm, order, player, new HashMap<>());
        setDirty();
    }

    boolean escorting(UUID owner, UUID soldier) {
        Order direct = orders.get(new Unit(owner, soldier));
        if (direct != null) return direct.mode() == Mode.ESCORT;
        Order company = orders.get(new Unit(owner, null));
        return soldier != null && company != null && company.mode() == Mode.ESCORT && !company.formation().excluded.contains(soldier);
    }

    void cancelEscort(Session session, ServerPlayer player, UUID owner, UUID soldier) {
        if (!canCommand(session, player.getUUID(), owner, soldier)) {
            throw new IllegalStateException("Your duties do not allow army orders.");
        }
        if (!escorting(owner, soldier)) return;
        Unit unit = new Unit(owner, soldier);
        Order direct = orders.remove(unit);
        unschedule(unit, direct);
        if (direct != null) clearEscort(session, direct);
        Order company = orders.get(new Unit(owner, null));
        if (soldier != null && company != null && company.mode() == Mode.ESCORT) {
            company.formation().excluded.add(soldier);
            company.formation().slots.remove(soldier);
            clearEscort(session, company.commander(), soldier, true);
        }
        setDirty();
    }

    void remove(UUID owner) {
        if (orders.entrySet().removeIf(entry -> {
            if (!entry.getKey().realm().equals(owner)) return false;
            unschedule(entry.getKey(), entry.getValue());
            return true;
        })) setDirty();
    }

    private Order store(Unit unit, Order order) {
        Order previous = orders.put(unit, order);
        unschedule(unit, previous);
        if (order.mode() == Mode.ESCORT) scheduledEscorts.computeIfAbsent(escortPhase(order), ignored -> new HashSet<>()).add(unit);
        return previous;
    }

    private void unschedule(Unit unit, Order order) {
        if (order == null || order.mode() != Mode.ESCORT) return;
        int phase = escortPhase(order);
        Set<Unit> batch = scheduledEscorts.get(phase);
        if (batch != null && batch.remove(unit) && batch.isEmpty()) scheduledEscorts.remove(phase);
    }

    private static int escortPhase(Order order) {
        return Math.floorMod(order.commander().hashCode(), ESCORT_INTERVAL);
    }

    static boolean isSoldier(Profile profile) {
        return profile.role().military();
    }

    void tick(Session session, long now) {
        if (orders.isEmpty()) return;
        Map<UUID, Realm> realms = new HashMap<>();
        Map<String, Realm> rivals = new HashMap<>();
        boolean removed = orders.entrySet().removeIf(entry -> {
            UUID owner = entry.getKey().realm();
            Order order = entry.getValue();
            if (order.mode() == Mode.ESCORT) return false;
            ServerPlayer player = session.server.getPlayerList().getPlayer(order.commander());
            Realm realm = realms.computeIfAbsent(owner, id -> session.kingdoms.realm(id).orElse(null));
            if (realm == null || !canCommand(session, order.commander(), owner, order.soldier())) {
                if (realm != null && order.mode() == Mode.CAPTURE) session.kingdoms.cancelCapture(owner);
                return true;
            }

            boolean mobile = order.mode() == Mode.FOLLOW || order.mode() == Mode.ATTACK || order.mode() == Mode.CAPTURE;
            if (mobile && (player == null || !player.isAlive() || player.isSpectator())) {
                if (order.mode() == Mode.CAPTURE) session.kingdoms.cancelCapture(owner);
                return false;
            }
            ServerLevel level = mobile ? player.level() : session.server.getLevel(ResourceKey.create(Registries.DIMENSION,
                    Identifier.parse(order.land().dimension())));
            if (level == null) return false;
            Land current = mobile ? Session.land(level, player.blockPosition()) : order.land();
            if (order.mode() != Mode.FOLLOW && !order.land().dimension().equals(current.dimension())) {
                if (order.mode() == Mode.CAPTURE) session.kingdoms.cancelCapture(owner);
                return false;
            }

            BlockPos destination = order.point();
            if (order.tracked() != null) {
                var defended = level.getEntity(order.tracked());
                if (defended == null) return false; // A tracked ruler can be in an unloaded chunk.
                if (!defended.isAlive() || session.territories.realmOf(defended).filter(owner::equals).isEmpty()) {
                    return true;
                }
                destination = defended.blockPosition();
            }
            Vec3 search = mobile ? player.position() : Vec3.atBottomCenterOf(destination);
            List<Villager> soldiers = nearbySoldiers(session, level, search, realm, order.soldier()).stream()
                    .filter(npc -> order.soldier() != null || !orders.containsKey(new Unit(owner, npc.getUUID())))
                    .toList();
            order.formation().update(soldiers);
            if (order.mode() == Mode.PATROL) destination = patrolPoint(order, soldiers, now);
            if (order.mode() == Mode.CAPTURE) {
                if (session.settlements.isSovereignLand(level, player.blockPosition())
                        || !current.equals(order.land()) || !session.kingdoms.territory(current)
                        .map(defender -> defender.id().equals(order.rival())).orElse(false)
                        || !session.kingdoms.atWar(realm.id(), order.rival())) {
                    session.kingdoms.cancelCapture(owner);
                    return true;
                }
                boolean present = soldiers.stream().anyMatch(npc -> Session.land(level, npc.blockPosition()).equals(current));
                boolean defended = hasDefender(session, level, current,
                        rivals.computeIfAbsent(order.rival(), id -> session.kingdoms.find(id).orElseThrow()));
                try {
                    if (session.kingdoms.capture(owner, current, now, present && !defended)) {
                        player.sendSystemMessage(Component.translatable("kingdomsofmc.conquest.chunk_taken"));
                        return true;
                    }
                } catch (dev.kingdomsofmc.core.Kingdoms.Failure ex) {
                    player.sendSystemMessage(Component.translatable("kingdomsofmc.conquest.failed", ex.getMessage()));
                    return true;
                }
            }

            if (order.mode() == Mode.ATTACK && !mayTargetRival(session, realm, order.rival())) {
                return true;
            }

            boolean defending = defendsPosition(order.mode());
            boolean facingRival = order.mode() == Mode.ATTACK || order.mode() == Mode.CAPTURE;
            Realm rival = facingRival && !soldiers.isEmpty()
                    ? rivals.computeIfAbsent(order.rival(), id -> session.kingdoms.find(id).orElse(null)) : null;
            List<LivingEntity> candidates = soldiers.isEmpty() ? List.of() : candidates(session, level, order, destination, defending, rival);
            if (order.mode() == Mode.FOLLOW || order.mode() == Mode.ATTACK) order.formation().faceTravel(player.position());
            double facingX = Math.cos(order.formation().yaw);
            double facingZ = Math.sin(order.formation().yaw);
            Vec3 center = order.mode() == Mode.FOLLOW || order.mode() == Mode.ATTACK
                    ? player.position() : Vec3.atBottomCenterOf(destination);
            for (Villager npc : soldiers) {
                LivingEntity target = selectTarget(npc, destination, defending, candidates);
                if (target == null) {
                    rally(npc, order, center, facingX, facingZ);
                } else {
                    VillageDefense.attackOrdered(npc, target, () -> session.roster.addExperience(npc.getUUID(), 1));
                }
            }
            return false;
        });
        if (removed) setDirty();
    }

    void tickEscorts(Session session, long now) {
        int phase = Math.floorMod(now, ESCORT_INTERVAL);
        Set<Unit> batch = scheduledEscorts.get(phase);
        if (batch == null) return;
        var waves = new HashMap<UUID, EscortWave>();
        var iterator = batch.iterator();
        while (iterator.hasNext()) {
            Unit unit = iterator.next();
            Order order = orders.get(unit);
            UUID owner = unit.realm();
            Realm realm = session.kingdoms.realm(owner).orElse(null);
            if (realm == null || !canCommand(session, order.commander(), owner, order.soldier())) {
                clearEscort(session, order);
                iterator.remove();
                orders.remove(unit);
                setDirty();
                continue;
            }
            ServerPlayer commander = session.server.getPlayerList().getPlayer(order.commander());
            if (commander == null || !commander.isAlive() || commander.isSpectator()) clearEscort(session, order);
            else escort(session, realm, order, commander, waves);
        }
        if (batch.isEmpty()) scheduledEscorts.remove(phase);
    }

    private record EscortWave(List<LivingEntity> threats, LivingEntity attacker, Map<UUID, Integer> chasers, BitSet occupied, double yaw) {
        private static EscortWave scan(ServerPlayer commander, double yaw) {
            LivingEntity attacker = commander.tickCount - commander.getLastHurtByMobTimestamp() < 100
                    ? commander.getLastHurtByMob() : null;
            var threats = commander.level().getEntitiesOfClass(Mob.class, commander.getBoundingBox().inflate(ESCORT_THREAT_RANGE),
                    mob -> mob instanceof Enemy && mob.isAlive() && !mob.isSpectator()
                            && commander.distanceToSqr(mob) <= ESCORT_THREAT_RANGE * ESCORT_THREAT_RANGE
                            && (!(mob instanceof NeutralMob) || mob == attacker || threatensEscort(commander, mob.getTarget())));
            var nearest = threats.stream().sorted(Comparator.comparingInt((Mob mob) -> priority(mob, commander, attacker))
                    .thenComparingDouble(commander::distanceToSqr)).limit(24).map(mob -> (LivingEntity) mob).toList();
            return new EscortWave(nearest, attacker, new HashMap<>(), new BitSet(), yaw);
        }

        private static boolean threatensEscort(ServerPlayer commander, LivingEntity victim) {
            return victim == commander || victim != null && FriendlyFire.blocks(commander.level(), commander, victim);
        }

        private static int priority(LivingEntity enemy, ServerPlayer commander, LivingEntity attacker) {
            if (enemy == attacker || enemy instanceof Mob mob && mob.getTarget() == commander) return 0;
            return commander.distanceToSqr(enemy) <= 36 ? 1 : 2;
        }

        private LivingEntity allocate(Villager soldier, ServerPlayer commander) {
            if (soldier.distanceToSqr(commander) > VillageDefense.ESCORT_LEASH * VillageDefense.ESCORT_LEASH) return null;
            LivingEntity previous = VillageDefense.orderedTarget(soldier);
            LivingEntity best = null;
            int rank = Integer.MAX_VALUE;
            double distance = Double.POSITIVE_INFINITY;
            for (LivingEntity candidate : threats) {
                int threat = priority(candidate, commander, attacker);
                if (threat > rank) break;
                if (chasers.getOrDefault(candidate.getUUID(), 0) >= ESCORT_MAX_CHASERS
                        || !VillageDefense.canPursue(soldier, candidate)) continue;
                double squared = candidate == previous ? -1 : candidate.distanceToSqr(soldier);
                if (threat < rank || squared < distance) {
                    best = candidate;
                    rank = threat;
                    distance = squared;
                }
            }
            if (best != null) chasers.merge(best.getUUID(), 1, Integer::sum);
            return best;
        }

        private int reserve(int preferred) {
            int slot = occupied.get(preferred) ? occupied.nextClearBit(0) : preferred;
            occupied.set(slot);
            return slot;
        }
    }

    private void escort(Session session, Realm realm, Order order, ServerPlayer commander, Map<UUID, EscortWave> waves) {
        var formation = order.formation();
        if (formation.excluded.removeIf(id -> !realm.citizens().contains(id))) setDirty();
        List<Villager> soldiers = nearbySoldiers(session, commander.level(), commander.position(), realm, order.soldier(),
                npc -> order.soldier() != null || !orders.containsKey(new Unit(realm.owner(), npc.getUUID()))
                        && !formation.excluded.contains(npc.getUUID()));
        formation.update(soldiers);
        if (soldiers.isEmpty()) return;
        formation.faceTravel(commander.position());
        EscortWave wave = waves.computeIfAbsent(commander.getUUID(), ignored -> EscortWave.scan(commander, formation.yaw));
        for (Villager npc : soldiers) {
            LivingEntity threat = wave.allocate(npc, commander);
            int slot = wave.reserve(formation.slots.get(npc.getUUID()));
            VillageDefense.escortOrdered(npc, commander, order.soldier() == null, escortPoint(slot, wave.yaw(), commander.position()), threat,
                    () -> session.roster.addExperience(npc.getUUID(), 1));
        }
    }

    private static Vec3 escortPoint(int slot, double yaw, Vec3 center) {
        int places = 8;
        double radius = 3.5;
        while (slot >= places) {
            slot -= places;
            places += 4;
            radius += 2;
        }
        double angle = yaw + Math.TAU * (slot + 0.5) / places;
        return center.add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
    }

    private static void clearEscort(Session session, Order order) {
        for (UUID soldier : order.formation().slots.keySet()) clearEscort(session, order.commander(), soldier, order.soldier() == null);
        order.formation().slots.clear();
    }

    private static void clearEscort(Session session, UUID commander, UUID soldier, boolean company) {
        for (ServerLevel level : session.server.getAllLevels()) {
            if (level.getEntity(soldier) instanceof Villager actor) VillageDefense.clearEscort(actor, commander, company);
        }
    }

    private BlockPos patrolPoint(Order order, List<Villager> soldiers, long now) {
        var formation = order.formation();
        BlockPos destination = patrolCorner(order.point(), formation.waypoint);
        if (soldiers.isEmpty()) {
            formation.patrolSince = Long.MIN_VALUE;
            return destination;
        }
        if (formation.patrolSince == Long.MIN_VALUE) formation.patrolSince = now;
        long elapsed = now - formation.patrolSince;
        Vec3 center = Vec3.atBottomCenterOf(destination);
        double facingX = Math.cos(formation.yaw);
        double facingZ = Math.sin(formation.yaw);
        long arrived = soldiers.stream().filter(actor -> actor.distanceToSqr(
                rallyPoint(actor, order, center, facingX, facingZ)) <= 4 * 4).count();
        if (elapsed >= 60 && (arrived * 2 >= soldiers.size() || elapsed >= 280)) {
            formation.waypoint = (formation.waypoint + 1) % 4;
            formation.patrolSince = now;
            setDirty();
            return patrolCorner(order.point(), formation.waypoint);
        }
        return destination;
    }

    private static BlockPos patrolCorner(BlockPos center, int waypoint) {
        return switch (waypoint) {
            case 0 -> center.offset(6, 0, 0);
            case 1 -> center.offset(0, 0, 6);
            case 2 -> center.offset(-6, 0, 0);
            default -> center.offset(0, 0, -6);
        };
    }

    private static List<Villager> nearbySoldiers(Session session, ServerLevel level, Vec3 center, Realm realm, UUID selected) {
        return nearbySoldiers(session, level, center, realm, selected, npc -> true);
    }

    private static List<Villager> nearbySoldiers(Session session, ServerLevel level, Vec3 center, Realm realm, UUID selected,
                                                 Predicate<Villager> eligible) {
        int limit = Settings.current().activeSoldiers();
        if (limit == 0) return List.of();
        if (selected != null) {
            Villager soldier = nearbySoldier(session, level, center, selected);
            return soldier == null || !eligible.test(soldier) ? List.of() : List.of(soldier);
        }
        if (realm.citizens().size() > LARGE_ROSTER) {
            // Visit spatially nearby loaded entities when a kingdom's roster includes many remote citizens.
            var local = level.getEntitiesOfClass(Villager.class, new AABB(BlockPos.containing(center)).inflate(48),
                    npc -> realm.citizens().contains(npc.getUUID()) && nearbySoldier(session, center, npc) && eligible.test(npc));
            return closestSoldiers(center, limit, local);
        }
        List<Villager> result = new ArrayList<>();
        for (UUID id : realm.citizens()) {
            Villager soldier = nearbySoldier(session, level, center, id);
            if (soldier != null && eligible.test(soldier)) result.add(soldier);
        }
        return closestSoldiers(center, limit, result);
    }

    private static List<Villager> closestSoldiers(Vec3 center, int limit, List<Villager> candidates) {
        candidates.sort(Comparator.comparingDouble((Villager npc) -> npc.distanceToSqr(center)).thenComparing(Villager::getUUID));
        return candidates.subList(0, Math.min(candidates.size(), limit));
    }

    private static Villager nearbySoldier(Session session, ServerLevel level, Vec3 center, UUID id) {
        return level.getEntity(id) instanceof Villager npc && nearbySoldier(session, center, npc) ? npc : null;
    }

    private static boolean nearbySoldier(Session session, Vec3 center, Villager npc) {
        return npc.isAlive() && !npc.isBaby() && !npc.isSleeping() && !IronChains.isLinked(npc) && npc.distanceToSqr(center) <= 48 * 48
                && session.roster.find(npc.getUUID()).map(ArmyOrders::isSoldier).orElse(false);
    }

    private static boolean hasDefender(Session session, ServerLevel level, Land land, Realm realm) {
        ServerPlayer lord = session.server.getPlayerList().getPlayer(realm.owner());
        if (lord != null && lord.level() == level && lord.isAlive() && !lord.isSpectator()
                && Session.land(level, lord.blockPosition()).equals(land)) {
            return true;
        }
        return realm.citizens().stream().anyMatch(id -> level.getEntity(id) instanceof Villager npc
                && npc.isAlive() && Session.land(level, npc.blockPosition()).equals(land)
                && session.roster.find(id).map(ArmyOrders::isSoldier).orElse(false));
    }

    private static boolean defendsPosition(Mode mode) {
        return mode == Mode.DEFEND || mode == Mode.GUARD_GATE || mode == Mode.GUARD_KING
                || mode == Mode.GUARD_GOLEM || mode == Mode.PATROL;
    }

    private static List<LivingEntity> candidates(Session session, ServerLevel level, Order order, BlockPos destination,
                                                 boolean defending, Realm rival) {
        if (defending) {
            return level.getEntitiesOfClass(LivingEntity.class, new AABB(destination).inflate(14), hostile ->
                    hostile instanceof Enemy && hostile.isAlive() && destination.distSqr(hostile.blockPosition()) <= 14 * 14);
        }
        if (order.mode() != Mode.ATTACK && order.mode() != Mode.CAPTURE) {
            return List.of();
        }
        if (rival == null) return List.of();
        var targets = new ArrayList<LivingEntity>();
        for (UUID id : rival.citizens()) {
            if (level.getEntity(id) instanceof Villager foe && foe.isAlive()
                    && (session.roster.find(id).map(ArmyOrders::isSoldier).orElse(false)
                        || order.mode() == Mode.ATTACK && rival.owner().equals(session.settlements.monarchRealm(foe))
                        && !session.settlements.royalGuardProtects(foe))
                    && (order.mode() != Mode.CAPTURE || Session.land(level, foe.blockPosition()).equals(order.land()))) {
                targets.add(foe);
            }
        }
        return targets;
    }

    private static LivingEntity selectTarget(Villager npc, BlockPos destination, boolean defending, List<LivingEntity> candidates) {
        if (candidates.isEmpty() || defending && destination.distSqr(npc.blockPosition()) > 14 * 14) return null;
        AABB nearby = defending ? npc.getBoundingBox().inflate(10) : null;
        LivingEntity previous = VillageDefense.orderedTarget(npc);
        if (previous != null && candidates.contains(previous) && inOrderRange(npc.distanceToSqr(previous), previous, nearby)
                && VillageDefense.canPursue(npc, previous)) return previous;

        LivingEntity closest = null;
        double distance = Double.POSITIVE_INFINITY;
        for (LivingEntity target : candidates) {
            double squared = npc.distanceToSqr(target);
            if (squared >= distance || !inOrderRange(squared, target, nearby)
                    || !VillageDefense.canPursue(npc, target)) continue;
            closest = target;
            distance = squared;
        }
        return closest;
    }

    private static boolean inOrderRange(double squared, LivingEntity target, AABB nearby) {
        return nearby == null ? squared < 12 * 12 : nearby.intersects(target.getBoundingBox());
    }

    private static void rally(Villager npc, Order order, Vec3 center, double facingX, double facingZ) {
        VillageDefense.moveOrdered(npc, rallyPoint(npc, order, center, facingX, facingZ));
    }

    private static Vec3 rallyPoint(Villager npc, Order order, Vec3 center, double facingX, double facingZ) {
        int index = order.formation().slots.get(npc.getUUID());
        double sideways = (index % 4 - 1.5) * 1.5;
        double back = 2 + (index / 4) * 1.5;
        double x = center.x + facingX * sideways + facingZ * back;
        double z = center.z + facingZ * sideways - facingX * back;
        return new Vec3(x, center.y, z);
    }
}
