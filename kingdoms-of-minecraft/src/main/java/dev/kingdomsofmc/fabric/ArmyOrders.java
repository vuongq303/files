package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.core.Kingdoms.Land;
import dev.kingdomsofmc.core.Kingdoms.Realm;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.simulation.NpcRoster.Profile;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class ArmyOrders {
    private static final int LARGE_ROSTER = 128;
    enum Mode { FOLLOW, HOLD, DEFEND, ATTACK, RETREAT, CAPTURE, PATROL, GUARD_GATE, GUARD_KING, GUARD_GOLEM, BARRACKS }
    private record Order(Mode mode, Land land, BlockPos point, String rival, UUID commander, UUID soldier, UUID tracked,
                         Formation formation) { }

    private record Unit(UUID realm, UUID soldier) { }

    private static final class Formation {
        private final Map<UUID, Integer> slots = new HashMap<>();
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

    void issue(Session session, ServerPlayer player, UUID owner, Mode mode, String rival, BlockPos point,
               UUID soldier, UUID tracked) {
        Realm realm = session.kingdoms.realm(owner).orElseThrow(() -> new IllegalStateException("Create a kingdom first."));
        if (!canCommand(session, player.getUUID(), owner, soldier)) {
            throw new IllegalStateException("Your duties do not allow army orders.");
        }
        Land land = Session.land(player.level(), point);
        if (mode == Mode.ATTACK && (rival == null || !session.kingdoms.atWar(realm.id(), rival))) {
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
                throw new IllegalArgumentException("Take an NPC settlement from the throne after the siege.");
            }
            var defender = session.kingdoms.territory(land)
                    .orElseThrow(() -> new IllegalArgumentException("Stand inside a legacy rival claim, or besiege an exact territory at its gate."));
            if (!session.kingdoms.atWar(realm.id(), defender.id())) {
                throw new IllegalArgumentException("Declare war on this claim's owner first.");
            }
            rival = defender.id();
        }
        if (soldier == null) session.kingdoms.cancelCapture(owner);
        orders.put(new Unit(owner, soldier), new Order(mode, land, point.immutable(), rival, player.getUUID(), soldier,
                tracked, new Formation(player.getYRot(), player.position())));
    }

    void remove(UUID owner) {
        orders.keySet().removeIf(unit -> unit.realm().equals(owner));
    }

    void clear() {
        orders.clear();
    }

    static boolean isSoldier(Profile profile) {
        return profile.role().military();
    }

    void tick(Session session, long now) {
        if (orders.isEmpty()) return;
        Map<UUID, Realm> realms = new HashMap<>();
        Map<String, Realm> rivals = new HashMap<>();
        orders.entrySet().removeIf(entry -> {
            UUID owner = entry.getKey().realm();
            Order order = entry.getValue();
            ServerPlayer player = session.server.getPlayerList().getPlayer(order.commander());
            Realm realm = player == null ? null : realms.computeIfAbsent(owner, id -> session.kingdoms.realm(id).orElse(null));
            if (player == null || realm == null || !canCommand(session, player.getUUID(), owner, order.soldier())) {
                if (order.mode() == Mode.CAPTURE) session.kingdoms.cancelCapture(owner);
                return true;
            }

            ServerLevel level = player.level();
            Land current = Session.land(level, player.blockPosition());
            if (order.mode() != Mode.FOLLOW && !order.land().dimension().equals(current.dimension())) {
                if (order.mode() == Mode.CAPTURE) session.kingdoms.cancelCapture(owner);
                return order.mode() == Mode.CAPTURE;
            }

            BlockPos destination = order.point();
            if (order.tracked() != null) {
                var defended = level.getEntity(order.tracked());
                if (defended == null || !defended.isAlive() || session.territories.realmOf(defended).filter(owner::equals).isEmpty()) {
                    return true;
                }
                destination = defended.blockPosition();
            } else if (order.mode() == Mode.PATROL) {
                destination = switch ((int) (now / 100 % 4)) {
                    case 0 -> destination.offset(6, 0, 0);
                    case 1 -> destination.offset(0, 0, 6);
                    case 2 -> destination.offset(-6, 0, 0);
                    default -> destination.offset(0, 0, -6);
                };
            }
            List<Villager> soldiers = nearbySoldiers(session, player, realm, order.soldier()).stream()
                    .filter(npc -> order.soldier() != null || !orders.containsKey(new Unit(owner, npc.getUUID())))
                    .toList();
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

            if (order.mode() == Mode.ATTACK && !session.kingdoms.atWar(realm.id(), order.rival())) {
                return true;
            }

            boolean defending = defendsPosition(order.mode());
            boolean facingRival = order.mode() == Mode.ATTACK || order.mode() == Mode.CAPTURE;
            Realm rival = facingRival && !soldiers.isEmpty()
                    ? rivals.computeIfAbsent(order.rival(), id -> session.kingdoms.find(id).orElse(null)) : null;
            List<LivingEntity> candidates = soldiers.isEmpty() ? List.of() : candidates(session, level, order, destination, defending, rival);
            order.formation().update(soldiers);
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
    }

    private static List<Villager> nearbySoldiers(Session session, ServerPlayer player, Realm realm, UUID selected) {
        int limit = Settings.current().activeSoldiers();
        if (limit == 0) return List.of();
        if (selected != null) {
            Villager soldier = nearbySoldier(session, player, selected);
            return soldier == null ? List.of() : List.of(soldier);
        }
        if (realm.citizens().size() > LARGE_ROSTER) {
            // Visit spatially nearby loaded entities when a kingdom's roster includes many remote citizens.
            var local = player.level().getEntitiesOfClass(Villager.class, player.getBoundingBox().inflate(48),
                    npc -> realm.citizens().contains(npc.getUUID()) && nearbySoldier(session, player, npc));
            return closestSoldiers(player, limit, local);
        }
        List<Villager> result = new ArrayList<>();
        for (UUID id : realm.citizens()) {
            Villager soldier = nearbySoldier(session, player, id);
            if (soldier != null) result.add(soldier);
        }
        return closestSoldiers(player, limit, result);
    }

    private static List<Villager> closestSoldiers(ServerPlayer player, int limit, List<Villager> candidates) {
        candidates.sort(Comparator.comparingDouble((Villager npc) -> npc.distanceToSqr(player)).thenComparing(Villager::getUUID));
        return candidates.subList(0, Math.min(candidates.size(), limit));
    }

    private static Villager nearbySoldier(Session session, ServerPlayer player, UUID id) {
        return player.level().getEntity(id) instanceof Villager npc && nearbySoldier(session, player, npc) ? npc : null;
    }

    private static boolean nearbySoldier(Session session, ServerPlayer player, Villager npc) {
        return npc.isAlive() && !npc.isBaby() && !npc.isSleeping() && npc.distanceToSqr(player) <= 48 * 48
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
                    && session.roster.find(id).map(ArmyOrders::isSoldier).orElse(false)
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
        int index = order.formation().slots.get(npc.getUUID());
        double sideways = (index % 4 - 1.5) * 1.5;
        double back = 2 + (index / 4) * 1.5;
        double x = center.x + facingX * sideways + facingZ * back;
        double z = center.z + facingZ * sideways - facingX * back;
        VillageDefense.moveOrdered(npc, new Vec3(x, center.y, z));
    }
}
