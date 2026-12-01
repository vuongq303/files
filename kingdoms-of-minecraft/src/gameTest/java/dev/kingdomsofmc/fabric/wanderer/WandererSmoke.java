package dev.kingdomsofmc.fabric.wanderer;

import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.fabric.KingdomsMod;
import dev.kingdomsofmc.fabric.villager.ProfessionActions;
import dev.kingdomsofmc.fabric.villager.ProfessionActions.Action;
import dev.kingdomsofmc.fabric.villager.VillagerPresentation;
import dev.kingdomsofmc.simulation.NpcRoster;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class WandererSmoke {
    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void stockRunsActualHarvestAndSmelting(GameTestHelper test) {
        var level = test.getLevel();
        var owner = UUID.randomUUID();
        var stock = KingdomsMod.warehouse(level.getServer());
        var worker = test.spawn(EntityTypes.VILLAGER, new BlockPos(7, 12, 10));
        worker.setNoAi(true);
        var cropPos = new BlockPos(8, 12, 10);
        test.setBlock(cropPos.below(), Blocks.FARMLAND);
        var wheat = (CropBlock) Blocks.WHEAT;
        level.setBlockAndUpdate(test.absolutePos(cropPos), wheat.getStateForAge(wheat.getMaxAge()));
        var crop = test.absolutePos(cropPos);
        test.assertFalse(Wanderers.performRegisteredWork(level, worker, owner, Wanderers.Career.FARMER,
                crop, null, ignored -> true), "Farming cannot issue free seeds or tools");
        test.assertTrue(stock.deposit(owner, List.of(new ItemStack(Items.WHEAT_SEEDS, 2),
                new ItemStack(Items.STONE_HOE), new ItemStack(Items.RAW_IRON, 4), new ItemStack(Items.COAL))),
                "The test workers receive real seeds, a hoe, ore and fuel");
        test.assertTrue(Wanderers.performRegisteredWork(level, worker, owner, Wanderers.Career.FARMER,
                        crop, null, ignored -> true) && Wanderers.hasWorkCargo(worker),
                "A farmer physically harvests the ripe crop and carries the output");
        test.assertTrue(!wheat.isMaxAge(level.getBlockState(crop))
                        && stock.count(owner, Items.WHEAT_SEEDS) == 1 && stock.count(owner, Items.WHEAT) == 0
                        && ProfessionActions.cue(worker).action() == Action.HARVEST,
                "Harvesting replants real seeds and publishes the matching pose without premature delivery");
        test.assertTrue(Wanderers.deliverWorkCargo(level, worker, owner) && stock.count(owner, Items.WHEAT) == 2
                        && !Wanderers.deliverWorkCargo(level, worker, owner),
                "Delivery moves the two harvested wheat exactly once");
        test.assertTrue(Wanderers.performRegisteredWork(level, worker, owner, Wanderers.Career.SMITH,
                        crop, null, ignored -> true) && ProfessionActions.cue(worker).action() == Action.SMITH
                        && stock.count(owner, Items.RAW_IRON) == 0 && stock.count(owner, Items.COAL) == 0,
                "Smelting consumes actual ore and fuel and emits the smithing cue");
        test.assertTrue(Wanderers.deliverWorkCargo(level, worker, owner) && stock.count(owner, Items.IRON_INGOT) == 4,
                "The same output path delivers real iron to shared stock");
        test.assertTrue(worker.getMainHandItem().isEmpty(), "The occupational cues never issue a held item");
        stock.consume(owner, Map.of(Items.WHEAT_SEEDS, 1, Items.WHEAT, 2, Items.STONE_HOE, 1, Items.IRON_INGOT, 4));
        test.succeed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 100)
    public void paidHuntCarriesNativeLootOnce(GameTestHelper test) {
        var level = test.getLevel();
        UUID owner = UUID.randomUUID();
        var stock = KingdomsMod.warehouse(level.getServer());
        for (int x = 5; x <= 11; x++) for (int z = 4; z <= 10; z++) {
            test.setBlock(x, 11, z, Blocks.STONE);
            for (int y = 12; y <= 15; y++) test.setBlock(x, y, z, Blocks.AIR);
        }
        var hunter = test.spawn(EntityTypes.VILLAGER, new BlockPos(6, 12, 7));
        var quarry = test.spawnEntity(EntityTypes.RABBIT, new BlockPos(9, 12, 7)).requirePersistence(false).spawn();
        var other = test.spawnEntity(EntityTypes.RABBIT, new BlockPos(9, 12, 5)).requirePersistence(false).spawn();
        var third = test.spawnEntity(EntityTypes.RABBIT, new BlockPos(9, 12, 9)).requirePersistence(false).spawn();
        hunter.setNoAi(true);
        for (var rabbit : List.of(quarry, other, third)) {
            rabbit.setNoAi(true);
            rabbit.setAge(0);
        }
        test.assertTrue(stock.deposit(owner, List.of(new ItemStack(Items.BOW), new ItemStack(Items.ARROW))),
                "A hunt needs a physical bow and arrow");
        test.assertFalse(WandererWork.huntFromStock(level, hunter.blockPosition(), hunter, ignored -> true, owner, stock),
                "The hunter aims before releasing a projectile");
        test.assertTrue(Wanderers.isHunting(hunter), "A hunter aims at one of the three wild rabbits");
        var loot = ResourceKey.<LootTable>create(Registries.LOOT_TABLE,
                Identifier.fromNamespaceAndPath("kingdoms_game_test", "hunt_fixture"));
        test.startSequence().thenIdle(21).thenExecute(() -> {
            test.assertTrue(WandererWork.huntFromStock(level, hunter.blockPosition(), hunter, ignored -> true, owner, stock),
                    "The native ranged shot spends the warehouse arrow");
            test.assertValueEqual(stock.count(owner, Items.ARROW), 0, "Exactly one arrow is paid");
            Arrow arrow = level.getEntitiesOfClass(Arrow.class, new AABB(hunter.blockPosition()).inflate(3),
                    candidate -> WandererWork.paidShotFor(candidate, quarry.getUUID())).stream().findFirst()
                    .orElseThrow(() -> test.assertionException("The shot must record its exact quarry UUID"));
            var damage = level.damageSources().arrow(arrow, hunter);
            quarry.dropFromLootTable(level, damage, false, loot);
            other.dropFromLootTable(level, damage, false, loot);
            test.assertTrue(Wanderers.deliverWorkCargo(level, hunter, owner)
                            && !Wanderers.deliverWorkCargo(level, hunter, owner)
                            && stock.count(owner, Items.RABBIT_HIDE) == 1,
                    "Exactly the tagged quarry's native loot goes to the hunter's stock once");
            test.assertValueEqual(level.getEntitiesOfClass(ItemEntity.class,
                    new AABB(quarry.blockPosition()).inflate(4), item -> item.getItem().is(Items.RABBIT_HIDE)).size(), 1,
                    "Another animal's loot remains an ordinary world drop");
            arrow.discard();
            stock.consume(owner, Map.of(Items.BOW, 1, Items.RABBIT_HIDE, 1));
        }).thenSucceed();
    }

    @GameTest
    public void releaseSavesLegacyIntendedOccupation(GameTestHelper test) {
        var level = test.getLevel();
        var wanderers = new Wanderers(level.getServer(), new Kingdoms(), new NpcRoster());
        var old = test.spawn(EntityTypes.VILLAGER, new BlockPos(1, 1, 1));
        var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        old.saveWithoutId(output);
        var stored = output.buildResult();
        var attachments = stored.getCompound("fabric:attachments").orElseGet(CompoundTag::new);
        attachments.putString("kingdomsofmc:recruited_profession", "miner");
        stored.put("fabric:attachments", attachments);
        old.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), stored));
        test.assertValueEqual(wanderers.currentCareer(old), Wanderers.Career.MINER, "The old job is initially recognized");
        wanderers.onRelease(old);
        test.assertTrue(Wanderers.intendedProfession(old) == null && Wanderers.selectedCareer(old) == Wanderers.Career.MINER,
                "Release clears the superseded work request while retaining the real persisted career");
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
            try {
                wanderers.assignProfession(player, villager, Wanderers.PastJob.MINER, GlobalPos.of(level.dimension(), ore), null);
                throw test.assertionException("A placed ore block cannot serve as the mine blueprint");
            } catch (IllegalStateException expected) {
                test.assertValueEqual(expected.getMessage(), "kingdomsofmc.profession.need_structure",
                        "An old arbitrary ore assignment is retired");
            }
            test.assertTrue(level.getBlockState(ore).is(Blocks.IRON_ORE)
                            && kingdoms.realm(player.getUUID()).orElseThrow().balance(Kingdoms.Resource.IRON) == 0,
                    "The deprecated mining route does not mutate natural ore or abstract stock");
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
