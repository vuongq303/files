package dev.kingdomsofmc.fabric.wanderer;

import dev.kingdomsofmc.core.Kingdoms;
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
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

public final class WandererSmoke {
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

    @GameTest(maxTicks = 800)
    public void naturalSpawnRecruitmentWorkAndTraining(GameTestHelper test) {
        var level = test.getLevel();
        var kingdoms = new Kingdoms();
        var roster = new NpcRoster();
        var wanderers = new Wanderers(level.getServer(), kingdoms, roster);
        var player = test.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        var scout = test.absolutePos(new BlockPos(4, 2, 4));
        player.teleportTo(scout.getX() + 0.5, scout.getY(), scout.getZ() + 0.5);
        level.getChunkSource().move(player);
        var forced = ChunkPos.rangeClosed(ChunkPos.containing(scout), 4)
                .filter(chunk -> level.setChunkForced(chunk.x(), chunk.z(), true)).toList();
        var found = new AtomicReference<Villager>();
        test.startSequence().thenWaitUntil(() -> {
            test.assertTrue(level.isPositionEntityTicking(scout), "The scout chunk is ticking");
            int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, scout.getX(), scout.getZ());
            if (Math.abs(player.getY() - ground) > 1) player.teleportTo(scout.getX() + 0.5, ground, scout.getZ() + 0.5);
            var rules = level.getGameRules();
            boolean spawning = rules.get(GameRules.SPAWN_MOBS);
            Villager villager;
            try {
                rules.set(GameRules.SPAWN_MOBS, true, level.getServer());
                villager = wanderers.tryNaturalSpawnNear(player);
            } finally {
                rules.set(GameRules.SPAWN_MOBS, spawning, level.getServer());
            }
            test.assertTrue(villager != null, "An eligible ticked surface can naturally spawn a wanderer");
            found.set(villager);
        }).thenExecute(() -> {
            var villager = found.get();
            var id = villager.getUUID();
            var appearance = Wanderers.profile(villager);
            try {
                test.assertTrue(appearance != null && appearance.age() >= 18, "Adult wanderer has a real saved profile");
                test.assertValueEqual(VillagerPresentation.outfit(villager), VillagerPresentation.Outfit.WANDERER,
                        "Free wanderer wears regional civilian travel clothes");
                test.assertTrue(villager.getItemBySlot(EquipmentSlot.CHEST).isEmpty() && !VillagerPresentation.showName(villager),
                        "Unrecruited wanderer is unarmored and unnamed");
                test.assertTrue(kingdoms.citizenOwner(id).isEmpty(), "Naturally spawned wanderer has no membership");
                var workerPos = test.absolutePos(new BlockPos(2, 2, 2));
                test.setBlock(new BlockPos(2, 1, 2), Blocks.STONE);
                test.setBlock(new BlockPos(1, 1, 2), Blocks.STONE);
                player.teleportTo(workerPos.getX() - 0.5, workerPos.getY(), workerPos.getZ() + 0.5);
                villager.snapTo(Vec3.atBottomCenterOf(workerPos));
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
                forced.forEach(chunk -> level.setChunkForced(chunk.x(), chunk.z(), false));
                level.getServer().getPlayerList().remove(player);
            }
        }).thenSucceed();
    }
}
