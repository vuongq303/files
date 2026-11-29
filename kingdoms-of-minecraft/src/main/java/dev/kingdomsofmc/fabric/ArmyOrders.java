package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.core.Kingdoms.Land;
import dev.kingdomsofmc.core.Kingdoms.Realm;
import dev.kingdomsofmc.simulation.NpcRoster.Profile;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class ArmyOrders {
    enum Mode { FOLLOW, HOLD, DEFEND, ATTACK, RETREAT, CAPTURE }
    private record Order(Mode mode, Land land, BlockPos point, String rival) { }

    private final Map<UUID, Order> orders = new HashMap<>();

    void issue(Session session, ServerPlayer player, Mode mode, String rival) {
        UUID owner = player.getUUID();
        Realm realm = session.kingdoms.realm(owner).orElseThrow(() -> new IllegalStateException("Create a kingdom first."));
        BlockPos point = player.blockPosition();
        Land land = Session.land(player.level(), point);
        if (mode == Mode.ATTACK && !session.kingdoms.atWar(realm.id(), rival)) {
            throw new IllegalArgumentException("Declare war on that kingdom first.");
        }
        if (mode == Mode.DEFEND || mode == Mode.RETREAT) {
            if (!realm.claims().contains(land)) {
                throw new IllegalArgumentException("Stand inside your own territory.");
            }
        }
        if (mode == Mode.CAPTURE) {
            Realm defender = session.kingdoms.territory(land)
                    .orElseThrow(() -> new IllegalArgumentException("Stand inside a rival claim."));
            if (!session.kingdoms.atWar(realm.id(), defender.id())) {
                throw new IllegalArgumentException("Declare war on this claim's owner first.");
            }
            rival = defender.id();
        }
        session.kingdoms.cancelCapture(owner);
        orders.put(owner, new Order(mode, land, point, rival));
    }

    void remove(UUID owner) {
        orders.remove(owner);
    }

    void clear() {
        orders.clear();
    }

    static boolean isSoldier(Profile profile) {
        return profile.role() == Role.GUARD || profile.role() == Role.INFANTRY;
    }

    void tick(Session session, long now) {
        orders.entrySet().removeIf(entry -> {
            UUID owner = entry.getKey();
            ServerPlayer player = session.server.getPlayerList().getPlayer(owner);
            Realm realm = session.kingdoms.realm(owner).orElse(null);
            if (player == null || realm == null) {
                session.kingdoms.cancelCapture(owner);
                return true;
            }

            Order order = entry.getValue();
            ServerLevel level = player.level();
            Land current = Session.land(level, player.blockPosition());
            if (order.mode() != Mode.FOLLOW && !order.land().dimension().equals(current.dimension())) {
                session.kingdoms.cancelCapture(owner);
                return order.mode() == Mode.CAPTURE;
            }

            List<Villager> soldiers = nearbySoldiers(session, player, realm);
            if (order.mode() == Mode.CAPTURE) {
                if (!current.equals(order.land()) || !session.kingdoms.territory(current)
                        .map(defender -> defender.id().equals(order.rival())).orElse(false)
                        || !session.kingdoms.atWar(realm.id(), order.rival())) {
                    session.kingdoms.cancelCapture(owner);
                    return true;
                }
                boolean present = soldiers.stream().anyMatch(npc -> Session.land(level, npc.blockPosition()).equals(current));
                boolean defended = hasDefender(session, level, current, order.rival());
                try {
                    if (session.kingdoms.capture(owner, current, now, present && !defended)) {
                        player.sendSystemMessage(session.text(player, "Territory captured.", "Đã chiếm lãnh thổ."));
                        return true;
                    }
                } catch (dev.kingdomsofmc.core.Kingdoms.Failure ex) {
                    player.sendSystemMessage(session.text(player, "Capture stopped: " + ex.getMessage(),
                            "Đã dừng chiếm đóng: " + ex.getMessage()));
                    return true;
                }
            }

            if (order.mode() == Mode.ATTACK && !session.kingdoms.atWar(realm.id(), order.rival())) {
                return true;
            }

            for (int i = 0; i < soldiers.size(); i++) {
                Villager npc = soldiers.get(i);
                if (npc.getMainHandItem().isEmpty() || WorldTasks.hasIssuedWorkTool(npc)) {
                    npc.removeTag("kingdomsofmc.work_tool");
                    npc.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.STONE_SWORD));
                    npc.setDropChance(EquipmentSlot.MAINHAND, 0.0F);
                }
                LivingEntity target = selectTarget(session, level, npc, order);
                if (target == null) {
                    rally(player, npc, order, i);
                } else if (npc.distanceToSqr(target) <= 6.25 && npc.hasLineOfSight(target)) {
                    npc.getNavigation().stop();
                    npc.swingForAttack(InteractionHand.MAIN_HAND);
                    if (target.hurtServer(level, npc.damageSources().mobAttack(npc), 4.0F)) {
                        session.roster.addExperience(npc.getUUID(), 1);
                    }
                } else {
                    npc.getNavigation().moveTo(target, 1.1);
                }
            }
            return false;
        });
    }

    private static List<Villager> nearbySoldiers(Session session, ServerPlayer player, Realm realm) {
        List<Villager> result = new ArrayList<>();
        for (UUID id : realm.citizens()) {
            if (player.level().getEntity(id) instanceof Villager npc && npc.isAlive() && !npc.isBaby()
                    && !npc.isSleeping() && npc.distanceToSqr(player) <= 48 * 48
                    && session.roster.find(id).map(ArmyOrders::isSoldier).orElse(false)) {
                result.add(npc);
            }
        }
        result.sort(Comparator.comparingDouble(npc -> npc.distanceToSqr(player)));
        return result.subList(0, Math.min(result.size(), Settings.current().activeSoldiers()));
    }

    private static boolean hasDefender(Session session, ServerLevel level, Land land, String rival) {
        Realm realm = session.kingdoms.find(rival).orElseThrow();
        ServerPlayer lord = session.server.getPlayerList().getPlayer(realm.owner());
        if (lord != null && lord.level() == level && lord.isAlive() && !lord.isSpectator()
                && Session.land(level, lord.blockPosition()).equals(land)) {
            return true;
        }
        return realm.citizens().stream().anyMatch(id -> level.getEntity(id) instanceof Villager npc
                && npc.isAlive() && Session.land(level, npc.blockPosition()).equals(land)
                && session.roster.find(id).map(ArmyOrders::isSoldier).orElse(false));
    }

    private static LivingEntity selectTarget(Session session, ServerLevel level, Villager npc, Order order) {
        if (order.mode() == Mode.DEFEND) {
            if (order.point().distSqr(npc.blockPosition()) > 14 * 14) {
                return null;
            }
            return level.getEntitiesOfClass(Zombie.class, npc.getBoundingBox().inflate(8), zombie ->
                    zombie.isAlive() && order.point().distSqr(zombie.blockPosition()) <= 14 * 14)
                    .stream().min(Comparator.comparingDouble(npc::distanceToSqr)).orElse(null);
        }
        if (order.mode() != Mode.ATTACK && order.mode() != Mode.CAPTURE) {
            return null;
        }
        Realm rival = session.kingdoms.find(order.rival()).orElse(null);
        LivingEntity closest = null;
        double distance = 12 * 12;
        if (rival != null) {
            for (UUID id : rival.citizens()) {
                if (level.getEntity(id) instanceof Villager foe && foe.isAlive()
                        && session.roster.find(id).map(ArmyOrders::isSoldier).orElse(false)
                        && (order.mode() != Mode.CAPTURE || Session.land(level, foe.blockPosition()).equals(order.land()))) {
                    double squared = npc.distanceToSqr(foe);
                    if (squared < distance) {
                        distance = squared;
                        closest = foe;
                    }
                }
            }
        }
        return closest;
    }

    private static void rally(ServerPlayer player, Villager npc, Order order, int index) {
        Vec3 center = switch (order.mode()) {
            case FOLLOW, ATTACK -> player.position();
            case HOLD, DEFEND, RETREAT, CAPTURE -> Vec3.atBottomCenterOf(order.point());
        };
        double rotation = Math.toRadians(player.getYRot());
        double sideways = (index % 4 - 1.5) * 1.5;
        double back = 2 + (index / 4) * 1.5;
        double x = center.x + Math.cos(rotation) * sideways + Math.sin(rotation) * back;
        double z = center.z + Math.sin(rotation) * sideways - Math.cos(rotation) * back;
        if (npc.distanceToSqr(x, center.y, z) > 3.0) {
            npc.getNavigation().moveTo(x, center.y, z, 1.05);
        } else {
            npc.getNavigation().stop();
        }
    }
}
