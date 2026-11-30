package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.core.Kingdoms.Resource;
import dev.kingdomsofmc.fabric.badge.BadgePresentation;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.recruitment.RecruitmentService.Kind;
import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class RecruitmentOrdersSmoke {
    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void emeraldHiresCreateCommandReadyVillagersWithoutBuildings(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        var player = test.makeMockServerPlayerInLevel();
        var owner = player.getUUID();
        var center = test.absolutePos(new BlockPos(8, 3, 8));
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-6, -1, -6), center.offset(6, -1, 6))) {
            level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
        }
        player.setGameMode(GameType.SURVIVAL);
        player.snapTo(Vec3.atBottomCenterOf(center));
        session.kingdoms.create(owner, "Hiring" + owner.toString().substring(0, 6));
        var service = session.recruitment;
        var spawned = new ArrayList<Villager>();
        try {
            test.assertTrue(session.territories.list(owner).isEmpty(), "Hiring starts without a claim or recruiting building");
            test.assertValueEqual(service.price(Kind.CIVILIAN), 5, "The existing civilian price remains five Emeralds");
            test.assertValueEqual(service.price(Kind.CROSSBOWMAN), 32, "The existing crossbow price remains 32 Emeralds");
            player.getInventory().setItem(0, new ItemStack(Items.EMERALD, 5));
            var civilianIds = service.recruitFromInventory(player, Kind.CIVILIAN, 1, null);
            test.assertValueEqual(civilianIds.size(), 1, "Catalog purchase creates exactly one civilian");
            var civilian = (Villager) level.getEntity(civilianIds.getFirst());
            test.assertTrue(civilian != null, "The new civilian is present immediately");
            spawned.add(civilian);
            test.assertValueEqual(BadgePresentation.display(civilian).rank(), Rank.COPPER, "The civilian shows a Copper badge immediately");

            player.getInventory().setItem(0, new ItemStack(Items.EMERALD, 40));
            player.getInventory().setItem(8, new ItemStack(Items.EMERALD, 24));
            player.getInventory().setItem(2, new ItemStack(Items.DIAMOND, 3));
            var soldiers = service.recruitFromInventory(player, Kind.CROSSBOWMAN, 2, null);
            test.assertTrue(soldiers.size() == 2 && new HashSet<>(soldiers).size() == 2
                            && !soldiers.contains(civilian.getUUID()), "Two distinct new soldiers are placed");
            test.assertValueEqual(player.getInventory().countItem(Items.EMERALD), 0, "The batch consumes exactly 64 Emeralds across stacks");
            test.assertValueEqual(player.getInventory().countItem(Items.DIAMOND), 3, "Other player inventory is untouched");
            for (var id : soldiers) {
                var actor = level.getEntity(id);
                test.assertTrue(actor instanceof Villager && actor.isAlive(), "The new soldier is live in the same world");
                var soldier = (Villager) actor;
                spawned.add(soldier);
                var profile = session.roster.find(id).orElseThrow();
                test.assertTrue(profile.role() == Role.CROSSBOWMAN && profile.training() == null,
                        "Fresh crossbow recruits start in their active role");
                test.assertValueEqual(VillageDefense.militaryRole(soldier), VillageDefense.Role.CROSSBOWMAN,
                        "The existing defense service sees the native crossbow role");
                test.assertValueEqual(BadgePresentation.display(soldier).rank(), Rank.SILVER, "The soldier shows its Silver badge immediately");
                test.assertTrue(soldier.getMainHandItem().is(Items.CROSSBOW)
                                && List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET)
                                .stream().noneMatch(slot -> soldier.getItemBySlot(slot).isEmpty()),
                        "The existing crossbow loadout is available before the next tick");
                test.assertTrue(ArmyOrders.canCommand(session, owner, owner, id), "The new soldier accepts current army authority");
                session.army.issue(session, player, owner, ArmyOrders.Mode.FOLLOW, null, center, id, null);
            }
            test.assertTrue(spawned.stream().map(Villager::blockPosition).distinct().count() == spawned.size(),
                    "Fresh NPCs occupy separate positions");
            for (var npc : spawned) {
                var feet = npc.blockPosition();
                test.assertTrue(feet.distSqr(center) < 100.0D
                                && level.getBlockState(feet.below()).isFaceSturdy(level, feet.below(), Direction.UP),
                        "The server puts the NPC close by on a supported safe position");
            }
            test.assertValueEqual(session.kingdoms.realm(owner).orElseThrow().balance(Resource.FOOD), 0, "Hiring does not withdraw food");
            test.assertValueEqual(session.kingdoms.realm(owner).orElseThrow().balance(Resource.IRON), 0, "Hiring does not withdraw iron");

            BlockPos high = center.above(130);
            level.setBlockAndUpdate(high.east(3).below(), Blocks.STONE.defaultBlockState());
            player.snapTo(Vec3.atBottomCenterOf(high));
            player.getInventory().setItem(0, new ItemStack(Items.EMERALD, 10));
            int profiles = session.roster.remainingCapacity();
            var citizens = session.kingdoms.realm(owner).orElseThrow().citizens();
            test.assertTrue(service.quote(player, Kind.CIVILIAN, 1, null).ready(), "The isolated pad fits one candidate");
            reject(test, () -> service.recruitFromInventory(player, Kind.CIVILIAN, 2, null));
            test.assertValueEqual(player.getInventory().countItem(Items.EMERALD), 10, "Unsafe batch rejection charges nothing");
            test.assertValueEqual(session.kingdoms.realm(owner).orElseThrow().citizens(), citizens, "No partial membership is recorded");
            test.assertValueEqual(session.roster.remainingCapacity(), profiles, "No partial roster profile is recorded");
            test.assertTrue(level.getEntitiesOfClass(Villager.class, new AABB(high).inflate(12)).isEmpty(), "No partial entity remains");
            test.succeed();
        } finally {
            for (var npc : spawned) {
                session.roster.remove(npc.getUUID());
                npc.discard();
            }
            session.army.remove(owner);
            session.territories.removeRealm(owner);
            session.kingdoms.disband(owner);
            level.getServer().getPlayerList().remove(player);
        }
    }

    private static void reject(GameTestHelper test, Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException | IllegalStateException expected) {
            return;
        }
        throw test.assertionException("The two-recruit batch must be rejected when only one safe position exists");
    }
}
