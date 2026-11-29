package dev.kingdomsofmc.fabric.wanderer;

import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.fabric.villager.VillagerPresentation;
import dev.kingdomsofmc.simulation.NpcRoster;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.Vec3;

import java.util.concurrent.atomic.AtomicReference;

public final class WandererSmoke {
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
                test.assertFalse(wanderers.recruitmentIssue(player, villager, Wanderers.Offer.EMERALD).isEmpty(),
                        "An offer is rejected without sufficient payment");
                player.getInventory().setItem(0, new ItemStack(Wanderers.Offer.EMERALD.payment(), 3));
                wanderers.recruit(player, villager, Wanderers.Offer.EMERALD);
                test.assertValueEqual(player.getInventory().getItem(0).getCount(), 1, "Exactly two emeralds were paid");
                test.assertValueEqual(kingdoms.citizenOwner(id).orElseThrow(), player.getUUID(), "The existing entity joins the realm");
                test.assertTrue(level.getEntity(id) == villager, "Recruitment neither replaces nor duplicates the entity");
                test.assertValueEqual(Wanderers.profile(villager), appearance, "Recruitment preserves past job and skills");
                test.assertValueEqual(Wanderers.orders(villager).follower().orElseThrow(), player.getUUID(), "Recruit follows its recruiter");
                test.assertFalse(wanderers.recruitmentIssue(player, villager, Wanderers.Offer.EMERALD).isEmpty(),
                        "A second recruitment is rejected");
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
