package dev.kingdomsofmc.fabric.recruitment;

import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.core.Kingdoms.Resource;
import dev.kingdomsofmc.fabric.WorldTasks;
import dev.kingdomsofmc.fabric.medieval.settlement.SettlementService;
import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.fabric.territory.TerritoryService;
import dev.kingdomsofmc.fabric.territory.gate.GateOptions;
import dev.kingdomsofmc.fabric.territory.gate.GateService;
import dev.kingdomsofmc.fabric.wanderer.Wanderers;
import dev.kingdomsofmc.simulation.NpcRoster;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Map;
import java.util.Set;

public final class RecruitmentSmoke {
    @GameTest
    public void emeraldEscrowAndMilitaryBatch(GameTestHelper test) {
        var level = test.getLevel();
        var server = level.getServer();
        var kingdoms = new Kingdoms();
        var roster = new NpcRoster();
        var territories = new TerritoryService(kingdoms, roster);
        var settlements = new SettlementService(server, kingdoms, roster);
        var gates = new GateService(server, kingdoms, roster, territories, settlements, GateOptions::defaults);
        var wanderers = new Wanderers(server, kingdoms, roster);
        var service = new RecruitmentService(server, kingdoms, roster, wanderers, territories, gates, new WorldTasks(),
                () -> new RecruitmentService.Options(true, true, true, 3, 5, 600, Map.of(RecruitmentService.Kind.CIVILIAN, 6)));
        var player = test.makeMockServerPlayerInLevel();
        var center = test.absolutePos(new BlockPos(2, 2, 2));
        prepareFloor(level, center);
        player.setGameMode(GameType.SURVIVAL);
        player.teleportTo(center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
        var civilian = spawn(level, center.west(2));
        civilian.addTag("kingdomsofmc.wanderer");
        var soldierOne = spawn(level, center.south(2));
        var soldierTwo = spawn(level, center.south(3));
        var people = List.of(civilian, soldierOne, soldierTwo);
        var type = RecruitmentService.Kind.CIVILIAN;
        var bed = center.east(2);
        var bell = center.north(3);
        try {
            player.getInventory().setItem(0, new ItemStack(Items.EMERALD, 4));
            reject(test, () -> service.recruitFromInventory(player, type, bed, 1, civilian.getUUID()), "Unauthorized hiring");
            var owner = player.getUUID();
            kingdoms.create(owner, "RecruitQA");
            for (var pos : BlockPos.betweenClosed(center.offset(-6, 0, -6), center.offset(6, 0, 6))) {
                var land = new Kingdoms.Land(level.dimension().identifier().toString(), pos.getX() >> 4, pos.getZ() >> 4);
                if (kingdoms.territory(land).isEmpty()) kingdoms.claim(owner, land);
            }
            reject(test, () -> service.recruitFromInventory(player, type, bed, 1, civilian.getUUID()), "No physical receiving point");
            completeBed(level, bed);
            reject(test, () -> service.recruitFromInventory(player, type, bed, 1, civilian.getUUID()), "Insufficient Emeralds");
            test.assertValueEqual(count(player), 4, "Failed purchases preserve the entire inventory");
            test.assertTrue(kingdoms.citizenOwner(civilian.getUUID()).isEmpty(), "Failed purchase does not enroll the candidate");

            service.openPayment(player, type, bed, 1, civilian.getUUID());
            var cancelled = (RecruitmentMenu) player.containerMenu;
            shiftDeposit(player, cancelled);
            test.assertValueEqual(count(player), 0, "Actual Emeralds move from inventory into server escrow");
            cancelled.clicked(7, 0, ContainerInput.PICKUP, player);
            test.assertTrue(player.containerMenu == cancelled, "An underfunded confirmation stays open and does not charge");
            cancelled.clicked(8, 0, ContainerInput.PICKUP, player);
            test.assertValueEqual(count(player), 4, "Cancel returns every deposited Emerald");

            player.getInventory().setItem(0, new ItemStack(Items.EMERALD, 10));
            service.openPayment(player, type, bed, 1, civilian.getUUID());
            var paid = (RecruitmentMenu) player.containerMenu;
            shiftDeposit(player, paid);
            paid.clicked(7, 0, ContainerInput.PICKUP, player);
            test.assertValueEqual(count(player), 4, "A configured six-Emerald payment is charged once and change is returned");
            test.assertTrue(level.getEntity(civilian.getUUID()) == civilian, "Existing Wanderer is enrolled with the same UUID");
            test.assertValueEqual(territories.badge(civilian).orElseThrow().rank(), Rank.COPPER, "Newly recruited civilian has Copper authority");
            paid.clicked(7, 0, ContainerInput.PICKUP, player);
            test.assertValueEqual(count(player), 4, "A completed menu does not consume a repeated confirmation");
            reject(test, () -> service.recruitFromInventory(player, type, bed, 1, civilian.getUUID()), "Same UUID cannot be hired twice");

            var crossbow = RecruitmentService.Kind.CROSSBOWMAN;
            level.setBlock(bell, Blocks.BELL.defaultBlockState(), Block.UPDATE_CLIENTS);
            reject(test, () -> service.recruitFromInventory(player, crossbow, bell, 1, soldierOne.getUUID()), "A bell alone is not a barracks");
            completeBed(level, bell.west(2));
            completeBed(level, bell.east(2));
            level.setBlock(bell.north(), Blocks.BARREL.defaultBlockState(), Block.UPDATE_CLIENTS);
            player.getInventory().setItem(0, new ItemStack(Items.EMERALD, 64));
            kingdoms.add(owner, Resource.FOOD, 16);
            kingdoms.add(owner, Resource.IRON, 12);
            reject(test, () -> service.recruitFromInventory(player, crossbow, bell, 3, null), "Population cap rejects the whole batch");
            test.assertValueEqual(count(player), 64, "Rejected batch keeps inventory");
            test.assertValueEqual(kingdoms.realm(owner).orElseThrow().balance(Resource.FOOD), 16, "Rejected batch keeps training provisions");
            test.assertTrue(kingdoms.citizenOwner(soldierOne.getUUID()).isEmpty() && kingdoms.citizenOwner(soldierTwo.getUUID()).isEmpty(),
                    "Rejected batch does not enroll a partial roster");
            var enrolled = service.recruitFromInventory(player, crossbow, bell, 2, soldierOne.getUUID());
            test.assertValueEqual(Set.copyOf(enrolled), Set.of(soldierOne.getUUID(), soldierTwo.getUUID()), "Batch enrolls the two existing independent adults");
            test.assertValueEqual(count(player), 0, "Two crossbow recruits cost 64 actual Emeralds");
            test.assertValueEqual(kingdoms.realm(owner).orElseThrow().balance(Resource.FOOD), 8, "Barracks consumes training food once");
            test.assertValueEqual(kingdoms.realm(owner).orElseThrow().balance(Resource.IRON), 6, "Barracks consumes training iron once");
            for (var npc : List.of(soldierOne, soldierTwo)) {
                var trainee = roster.find(npc.getUUID()).orElseThrow();
                test.assertTrue(trainee.role() == NpcRoster.Role.CIVILIAN && trainee.training().role() == NpcRoster.Role.CROSSBOWMAN,
                        "A recruit follows a native training schedule before becoming a soldier");
            }
            reject(test, () -> service.trainExisting(player, civilian, RecruitmentService.Kind.INFANTRY, bell), "Existing training also costs Emeralds");
            player.getInventory().setItem(0, new ItemStack(Items.EMERALD, 24));
            service.trainExisting(player, civilian, RecruitmentService.Kind.INFANTRY, bell);
            test.assertValueEqual(count(player), 0, "Existing soldier training charges the configured Emerald cost");
            test.assertValueEqual(roster.find(civilian.getUUID()).orElseThrow().training().role(), NpcRoster.Role.INFANTRY,
                    "Existing citizen begins actual training without a new entity");
            roster.advance(server.overworld().getGameTime() + 1200);
            test.assertValueEqual(RecruitmentService.combatRole(roster.find(soldierOne.getUUID()).orElseThrow().role()),
                    dev.kingdomsofmc.fabric.military.VillageDefense.Role.CROSSBOWMAN, "Finished training maps to real crossbow combat");
            test.succeed();
        } finally {
            player.closeContainer();
            people.forEach(Villager::discard);
            server.getPlayerList().remove(player);
        }
    }

    private static void prepareFloor(ServerLevel level, BlockPos center) {
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-6, -1, -6), center.offset(6, -1, 6))) {
            level.setBlock(pos, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    private static void completeBed(ServerLevel level, BlockPos foot) {
        var floor = Blocks.BED.red().defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, Direction.EAST);
        level.setBlock(foot, floor.setValue(BedBlock.PART, BedPart.FOOT), Block.UPDATE_CLIENTS);
        level.setBlock(foot.east(), floor.setValue(BedBlock.PART, BedPart.HEAD), Block.UPDATE_CLIENTS);
    }

    private static Villager spawn(ServerLevel level, BlockPos pos) {
        var villager = EntityTypes.VILLAGER.create(level, EntitySpawnReason.COMMAND);
        if (villager == null) throw new IllegalStateException("Could not create test villager.");
        villager.setNoAi(true);
        villager.snapTo(Vec3.atBottomCenterOf(pos));
        if (!level.addFreshEntity(villager)) throw new IllegalStateException("Could not add test villager.");
        return villager;
    }

    private static void shiftDeposit(ServerPlayer player, RecruitmentMenu menu) {
        for (int slot = 9; slot < menu.slots.size(); slot++) {
            if (menu.getSlot(slot).getItem().is(Items.EMERALD)) menu.quickMoveStack(player, slot);
        }
    }

    private static int count(ServerPlayer player) {
        return RecruitmentService.emeralds(player.getInventory());
    }

    private static void reject(GameTestHelper test, Runnable action, String reason) {
        try {
            action.run();
        } catch (IllegalArgumentException | IllegalStateException expected) {
            return;
        }
        throw test.assertionException("%s must be rejected", reason);
    }
}
