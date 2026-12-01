package dev.kingdomsofmc.fabric;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.kingdomsofmc.core.Kingdoms.Realm;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.military.VillageDefense.GeneratedPatrol;
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.fabric.territory.defense.BorderDefense.PostKind;
import dev.kingdomsofmc.fabric.territory.protection.FriendlyFire;
import dev.kingdomsofmc.simulation.NpcRoster.Profile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.Registries;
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
    private static final int UPDATE_INTERVAL = 20;
    private static final int ESCORT_THREAT_RANGE = 14;
    private static final int ESCORT_MAX_CHASERS = 4;

    enum Mode { ESCORT, GUARD_GATE, PATROL, GUARD_WALL }

    private record Unit(UUID realm, UUID soldier) { }

    private record Order(Mode mode, Identifier dimension, BlockPos point, UUID commander, UUID soldier,
                         Formation formation, GeneratedPatrol route, boolean validated) { }

    private static final Codec<GeneratedPatrol> ROUTE_CODEC = RecordCodecBuilder.create(instance -> instance.group(
            BlockPos.CODEC.listOf(2, 600).fieldOf("points").forGetter(GeneratedPatrol::points),
            Codec.BOOL.fieldOf("wall").forGetter(GeneratedPatrol::wall),
            BlockPos.CODEC.listOf(0, 384).optionalFieldOf("stairs", List.of()).forGetter(GeneratedPatrol::stairs)
    ).apply(instance, GeneratedPatrol::new));

    private record SavedOrder(UUID realm, String mode, Identifier dimension, BlockPos point, UUID commander,
                              Optional<UUID> soldier, float heading, List<UUID> excluded,
                              Optional<GeneratedPatrol> route, boolean validated) {
        static final Codec<SavedOrder> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.CODEC.fieldOf("realm").forGetter(SavedOrder::realm),
                Codec.STRING.fieldOf("mode").forGetter(SavedOrder::mode),
                Identifier.CODEC.fieldOf("dimension").forGetter(SavedOrder::dimension),
                BlockPos.CODEC.fieldOf("point").forGetter(SavedOrder::point),
                UUIDUtil.CODEC.fieldOf("commander").forGetter(SavedOrder::commander),
                UUIDUtil.CODEC.optionalFieldOf("soldier").forGetter(SavedOrder::soldier),
                Codec.FLOAT.fieldOf("heading").forGetter(SavedOrder::heading),
                UUIDUtil.CODEC.listOf(0, 16384).optionalFieldOf("escort_excluded", List.of()).forGetter(SavedOrder::excluded),
                ROUTE_CODEC.optionalFieldOf("route").forGetter(SavedOrder::route),
                Codec.BOOL.optionalFieldOf("validated_post", false).forGetter(SavedOrder::validated)
        ).apply(instance, SavedOrder::new));
    }

    static final SavedDataType<ArmyOrders> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "army_orders"), ArmyOrders::new,
            SavedOrder.CODEC.listOf().fieldOf("orders").xmap(ArmyOrders::new, ArmyOrders::serialize).codec(),
            DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private static final class Formation {
        private final Map<UUID, Integer> slots = new HashMap<>();
        private final Set<UUID> excluded = new HashSet<>();
        private double yaw;
        private Vec3 facingOrigin;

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
            if (slots.size() == soldiers.size() && soldiers.stream().allMatch(actor -> slots.containsKey(actor.getUUID()))) return;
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
    }

    private final Map<Unit, Order> orders = new HashMap<>();
    private final Map<Integer, Set<Unit>> scheduled = new HashMap<>();
    private boolean migrated;

    private ArmyOrders() { }

    private ArmyOrders(List<SavedOrder> savedOrders) {
        for (SavedOrder saved : savedOrders) {
            Mode mode = switch (saved.mode()) {
                case "FOLLOW", "ESCORT" -> Mode.ESCORT;
                case "PATROL" -> Mode.PATROL;
                case "GUARD_GATE" -> Mode.GUARD_GATE;
                case "GUARD_WALL" -> Mode.GUARD_WALL;
                default -> null;
            };
            if (mode == null) {
                migrated = true;
                continue;
            }
            var formation = new Formation(saved.heading(), Vec3.atBottomCenterOf(saved.point()));
            formation.excluded.addAll(saved.excluded());
            UUID soldier = saved.soldier().orElse(null);
            store(new Unit(saved.realm(), soldier), new Order(mode, saved.dimension(), saved.point(),
                    saved.commander(), soldier, formation, saved.route().orElse(null), saved.validated()));
            if (!saved.mode().equals(mode.name())) migrated = true;
        }
    }

    private List<SavedOrder> serialize() {
        return orders.entrySet().stream().map(entry -> {
            Order order = entry.getValue();
            return new SavedOrder(entry.getKey().realm(), order.mode().name(), order.dimension(), order.point(),
                    order.commander(), Optional.ofNullable(order.soldier()), (float) Math.toDegrees(order.formation().yaw),
                    order.formation().excluded.stream().sorted().toList(), Optional.ofNullable(order.route()), order.validated());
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

    void issue(Session session, ServerPlayer player, UUID owner, Mode mode, BlockPos point, UUID soldier) {
        Realm realm = session.kingdoms.realm(owner).orElseThrow(() -> new IllegalStateException("Create a kingdom first."));
        if (!canCommand(session, player.getUUID(), owner, soldier)) {
            throw new IllegalStateException("Your duties do not allow army orders.");
        }
        var unit = new Unit(owner, soldier);
        var order = new Order(mode, player.level().dimension().identifier(), point.immutable(), player.getUUID(), soldier,
                new Formation(player.getYRot(), player.position()), null, false);
        order = resolve(session, player.level(), unit, order);
        Order replaced = store(unit, order);
        if (replaced != null && replaced.mode() == Mode.ESCORT) clearEscort(session, replaced);
        if (mode == Mode.ESCORT) escort(session, realm, order, player, new HashMap<>());
        else post(session, player.level(), realm, order);
        setDirty();
    }

    private static Order resolve(Session session, ServerLevel level, Unit unit, Order order) {
        BlockPos point = order.point();
        GeneratedPatrol route = null;
        UUID seed = unit.soldier() == null ? unit.realm() : unit.soldier();
        switch (order.mode()) {
            case ESCORT -> { }
            case GUARD_GATE -> point = session.gates.orderedGuardPost(level, unit.realm(), point, seed.hashCode())
                    .orElseThrow(() -> rejected("gate_required"));
            case PATROL -> {
                route = ArmyPatrolRoutes.streets(session, level, unit.realm(), order.soldier(), point)
                        .orElseThrow(() -> rejected("patrol_required"));
                point = route.points().getFirst();
            }
            case GUARD_WALL -> {
                route = ArmyPatrolRoutes.wall(session, level, unit.realm(), seed, point)
                        .orElseThrow(() -> rejected("wall_required"));
                point = route.points().getFirst();
            }
        }
        return new Order(order.mode(), order.dimension(), point, order.commander(), order.soldier(),
                order.formation(), route, true);
    }

    private static IllegalStateException rejected(String key) {
        return new IllegalStateException("kingdomsofmc.army." + key);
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
        scheduled.computeIfAbsent(phase(unit, order), ignored -> new HashSet<>()).add(unit);
        return previous;
    }

    private void unschedule(Unit unit, Order order) {
        if (order == null) return;
        int phase = phase(unit, order);
        Set<Unit> batch = scheduled.get(phase);
        if (batch != null && batch.remove(unit) && batch.isEmpty()) scheduled.remove(phase);
    }

    private static int phase(Unit unit, Order order) {
        UUID timing = order.mode() == Mode.ESCORT ? order.commander()
                : unit.soldier() == null ? unit.realm() : unit.soldier();
        return Math.floorMod(timing.hashCode(), UPDATE_INTERVAL);
    }

    static boolean isSoldier(Profile profile) {
        return profile.role().military();
    }

    void tick(Session session, long now) {
        if (migrated) {
            setDirty();
            migrated = false;
        }
        int phase = Math.floorMod(now, UPDATE_INTERVAL);
        Set<Unit> batch = scheduled.get(phase);
        if (batch == null) return;
        var waves = new HashMap<UUID, EscortWave>();
        var realms = new HashMap<UUID, Realm>();
        var iterator = batch.iterator();
        while (iterator.hasNext()) {
            Unit unit = iterator.next();
            Order order = orders.get(unit);
            UUID owner = unit.realm();
            Realm realm = realms.computeIfAbsent(owner, id -> session.kingdoms.realm(id).orElse(null));
            if (realm == null || !canCommand(session, order.commander(), owner, order.soldier())) {
                if (order.mode() == Mode.ESCORT) clearEscort(session, order);
                iterator.remove();
                orders.remove(unit);
                setDirty();
                continue;
            }
            if (order.mode() == Mode.ESCORT) {
                ServerPlayer commander = session.server.getPlayerList().getPlayer(order.commander());
                if (commander == null || !commander.isAlive() || commander.isSpectator()) clearEscort(session, order);
                else escort(session, realm, order, commander, waves);
                continue;
            }
            ServerLevel level = session.server.getLevel(ResourceKey.create(Registries.DIMENSION, order.dimension()));
            if (level == null) continue;
            if (!order.validated()) {
                if (level.getChunkSource().getChunkNow(order.point().getX() >> 4, order.point().getZ() >> 4) == null) continue;
                try {
                    order = resolve(session, level, unit, order);
                    orders.put(unit, order);
                } catch (IllegalStateException unavailable) {
                    orders.remove(unit);
                    iterator.remove();
                    setDirty();
                    continue;
                }
                setDirty();
            }
            if (!session.territories.owns(level, order.point(), owner)) {
                orders.remove(unit);
                iterator.remove();
                setDirty();
                continue;
            }
            post(session, level, realm, order);
        }
        if (batch.isEmpty()) scheduled.remove(phase);
    }

    private void post(Session session, ServerLevel level, Realm realm, Order order) {
        PostKind kind = switch (order.mode()) {
            case GUARD_GATE -> PostKind.MAIN_GATE;
            case GUARD_WALL -> PostKind.WALL;
            case PATROL -> PostKind.SQUARE;
            case ESCORT -> throw new IllegalArgumentException("Escort is a mobile duty");
        };
        if (order.soldier() != null) {
            if (level.getEntity(order.soldier()) instanceof Villager guard && available(session, guard)) {
                VillageDefense.postOrdered(guard, realm.owner(), order.point(), kind, order.route());
            }
            return;
        }
        for (Villager guard : nearbySoldiers(session, level, Vec3.atBottomCenterOf(order.point()), realm, null,
                actor -> !orders.containsKey(new Unit(realm.owner(), actor.getUUID())))) {
            VillageDefense.postOrdered(guard, realm.owner(), order.point(), kind, order.route());
        }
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
        return npc.distanceToSqr(center) <= 48 * 48 && available(session, npc);
    }

    private static boolean available(Session session, Villager npc) {
        return npc.isAlive() && !npc.isBaby() && !npc.isSleeping() && !IronChains.isLinked(npc)
                && session.roster.find(npc.getUUID()).map(ArmyOrders::isSoldier).orElse(false);
    }
}
