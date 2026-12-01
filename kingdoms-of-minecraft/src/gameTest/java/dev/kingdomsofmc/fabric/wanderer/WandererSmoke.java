package dev.kingdomsofmc.fabric.wanderer;

import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.fabric.villager.ProfessionActions;
import dev.kingdomsofmc.fabric.villager.ProfessionActions.Action;
import dev.kingdomsofmc.fabric.villager.VillagerPresentation;
import dev.kingdomsofmc.simulation.NpcRoster;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;

import java.util.UUID;

public final class WandererSmoke {
    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void successfulGatheringEmitsItsActualAction(GameTestHelper test) {
        var level = test.getLevel();
        var kingdoms = new Kingdoms();
        var owner = UUID.randomUUID();
        kingdoms.create(owner, "WorkActionQA");
        var worker = test.spawn(EntityTypes.VILLAGER, new BlockPos(7, 12, 10));
        worker.setNoAi(true);
        var ore = new BlockPos(8, 12, 10);
        var stump = new BlockPos(9, 12, 10);
        test.setBlock(ore, Blocks.IRON_ORE);
        test.setBlock(stump.below(), Blocks.DIRT);
        test.setBlock(stump, Blocks.BIRCH_LOG);
        var mine = new Wanderers.WorkAssignment(Wanderers.PastJob.MINER,
                GlobalPos.of(level.dimension(), test.absolutePos(ore)), java.util.Optional.empty());
        var chop = new Wanderers.WorkAssignment(Wanderers.PastJob.LUMBERJACK,
                GlobalPos.of(level.dimension(), test.absolutePos(stump)), java.util.Optional.empty());
        test.assertTrue(ProfessionActions.cue(worker) == null, "Waiting produces no work cue");
        test.assertTrue(WandererWork.perform(level, worker, mine, owner, kingdoms, pos -> true)
                        && level.getBlockState(test.absolutePos(ore)).isAir()
                        && ProfessionActions.cue(worker).action() == Action.MINE,
                "A mined ore block produces the mining cue");
        worker.getInventory().setItem(0, new ItemStack(Items.BIRCH_SAPLING, 2));
        test.assertTrue(WandererWork.perform(level, worker, chop, owner, kingdoms, pos -> true)
                        && level.getBlockState(test.absolutePos(stump)).is(Blocks.BIRCH_SAPLING)
                        && worker.getInventory().getItem(0).getCount() == 1
                        && ProfessionActions.cue(worker).action() == Action.CHOP,
                "Chopping suitable owned terrain spends one matching sapling from inventory");
        test.assertTrue(worker.getMainHandItem().isEmpty(), "The occupational cue does not issue a held item");
        test.succeed();
    }

    @GameTest(structure = "kingdoms_game_test:royal_castle_arena")
    public void generatedRanchAndClinicWorkFromExistingStock(GameTestHelper test) {
        var level = test.getLevel();
        var kingdoms = new Kingdoms();
        var owner = UUID.randomUUID();
        kingdoms.create(owner, "WorkshopQA");
        var rancher = test.spawn(EntityTypes.VILLAGER, new BlockPos(9, 12, 10));
        var corral = new BlockPos(10, 12, 10);
        var provisions = new BlockPos(7, 12, 8);
        test.setBlock(corral, Blocks.LOOM);
        test.setBlock(provisions, Blocks.CHEST);
        var feed = (ChestBlockEntity) level.getBlockEntity(test.absolutePos(provisions));
        var table = ResourceKey.create(Registries.LOOT_TABLE,
                Identifier.fromNamespaceAndPath("kingdomsofmc", "chests/city_rancher"));
        feed.setLootTable(table);
        var cow = test.spawn(EntityTypes.COW, new BlockPos(10, 12, 11));
        var mate = test.spawn(EntityTypes.COW, new BlockPos(11, 12, 11));
        cow.setAge(0);
        mate.setAge(0);
        var ranch = test.absolutePos(corral);
        var stock = test.absolutePos(provisions);
        test.assertFalse(Wanderers.isWorkplace(level, Wanderers.PastJob.RANCHER, GlobalPos.of(level.dimension(), ranch)),
                "A loom cannot be assigned as a player-controlled feed barrel");
        test.assertFalse(Wanderers.performSettlementWork(level, rancher, Wanderers.PastJob.RANCHER, ranch,
                stock, owner, kingdoms, pos -> true), "Work leaves unopened generated loot alone");
        test.assertValueEqual(feed.getLootTable(), table, "Unopened loot stays attached to the same chest");
        feed.unpackLootTable(null);
        feed.clearContent();
        feed.setItem(0, new ItemStack(Items.WHEAT, 2));
        test.assertTrue(Wanderers.performSettlementWork(level, rancher, Wanderers.PastJob.RANCHER, ranch,
                stock, owner, kingdoms, pos -> true), "A working generated ranch can feed two eligible animals");
        test.assertTrue(cow.isInLove() && mate.isInLove() && feed.isEmpty(), "Ranch work spends two real items");

        var healer = test.spawn(EntityTypes.VILLAGER, new BlockPos(20, 12, 10));
        var patient = test.spawn(EntityTypes.VILLAGER, new BlockPos(20, 12, 11));
        kingdoms.recruit(owner, patient.getUUID());
        patient.setHealth(6);
        var clinic = new BlockPos(21, 12, 10);
        var medicine = new BlockPos(18, 12, 8);
        test.setBlock(clinic, Blocks.BREWING_STAND);
        test.setBlock(medicine, Blocks.CHEST);
        var apples = (ChestBlockEntity) level.getBlockEntity(test.absolutePos(medicine));
        apples.setItem(0, new ItemStack(Items.GOLDEN_APPLE, 2));
        test.assertTrue(Wanderers.performSettlementWork(level, healer, Wanderers.PastJob.HEALER, test.absolutePos(clinic),
                test.absolutePos(medicine), owner, kingdoms, pos -> true), "The clinic treats a nearby injured citizen");
        test.assertValueEqual(patient.getHealth(), 12.0F, "Clinic work keeps the existing six-point heal");
        test.assertValueEqual(apples.getItem(0).getCount(), 1, "Clinic work spends one real golden apple");
        test.succeed();
    }

    @GameTest
    public void savedWandererKeepsRecruitmentWorkAndTraining(GameTestHelper test) {
        var level = test.getLevel();
        var kingdoms = new Kingdoms();
        var roster = new NpcRoster();
        var wanderers = new Wanderers(level.getServer(), kingdoms, roster);
        var player = test.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        var relative = new BlockPos(2, 2, 2);
        var workerPos = test.absolutePos(relative);
        test.setBlock(relative.below(), Blocks.STONE);
        test.setBlock(relative.below().west(), Blocks.STONE);
        player.teleportTo(workerPos.getX() - 0.5, workerPos.getY(), workerPos.getZ() + 0.5);
        var villager = test.spawn(EntityTypes.VILLAGER, relative);
        // Older saved worlds may have the legacy tag without its attached profile.
        villager.addTag("kingdomsofmc.wanderer");
        wanderers.onLoad(villager);
        var id = villager.getUUID();
        var appearance = Wanderers.profile(villager);
        try {
            test.assertTrue(appearance != null && appearance.age() >= 18, "The old wanderer recovers a real saved profile");
            test.assertValueEqual(VillagerPresentation.outfit(villager), VillagerPresentation.Outfit.WANDERER,
                    "A saved free wanderer keeps the travel clothes");
            test.assertTrue(villager.getItemBySlot(EquipmentSlot.CHEST).isEmpty() && !VillagerPresentation.showName(villager),
                    "An unrecruited wanderer is unarmored and unnamed");
            test.assertTrue(kingdoms.citizenOwner(id).isEmpty(), "The restored wanderer has no membership");
            kingdoms.create(player.getUUID(), "WandererQA");
            kingdoms.recruit(player.getUUID(), id);
            roster.register(id, null, true);
            var receiving = GlobalPos.of(level.dimension(), workerPos);
            wanderers.receiveRecruit(villager, receiving, null, receiving, null);
            test.assertValueEqual(kingdoms.citizenOwner(id).orElseThrow(), player.getUUID(), "The existing entity joins the realm");
            test.assertTrue(level.getEntity(id) == villager, "Receiving a Wanderer neither replaces nor duplicates the entity");
            test.assertValueEqual(Wanderers.profile(villager), appearance, "Receiving preserves past job and skills");
            wanderers.setFollowing(player, villager, true);
            test.assertValueEqual(Wanderers.orders(villager).follower().orElseThrow(), player.getUUID(), "Recruit follows its recruiter");
            var ore = workerPos.east();
            kingdoms.claim(player.getUUID(), new Kingdoms.Land(level.dimension().identifier().toString(), ore.getX() >> 4, ore.getZ() >> 4));
            level.setBlockAndUpdate(ore, Blocks.IRON_ORE.defaultBlockState());
            wanderers.assignProfession(player, villager, Wanderers.PastJob.MINER, GlobalPos.of(level.dimension(), ore), null);
            for (long tick = 20; tick <= 120; tick += 20) wanderers.tick(tick);
            test.assertTrue(level.getBlockState(ore).isAir(), "The job removes only the explicitly assigned ore");
            test.assertValueEqual(kingdoms.realm(player.getUUID()).orElseThrow().balance(Kingdoms.Resource.IRON), 1,
                    "The mining operation produces one real iron stock unit");
            test.assertValueEqual(roster.find(id).orElseThrow().experience(), 1, "Work produces experience");
            long now = level.getServer().overworld().getGameTime();
            roster.train(id, NpcRoster.Role.INFANTRY, now, 20);
            roster.advance(now + 20);
            test.assertValueEqual(roster.find(id).orElseThrow().role(), NpcRoster.Role.INFANTRY,
                    "The recruited adult completes actual existing military training");
        } finally {
            villager.discard();
            level.getServer().getPlayerList().remove(player);
        }
        test.succeed();
    }
}
