package dev.kingdomsofmc.fabric.medieval.golem;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;

public final class GolemSmoke {
    @GameTest
    public void existingGolemAndSavedTactics(GameTestHelper test) {
        var level = test.getLevel();
        var original = EntityTypes.IRON_GOLEM.create(level, EntitySpawnReason.LOAD);
        test.assertTrue(original != null, "Legacy golem exists");
        original.setHealth(42);
        original.snapTo(at(test, 1, 1));
        var legacy = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        original.saveWithoutId(legacy);
        var loaded = EntityTypes.IRON_GOLEM.create(level, EntitySpawnReason.LOAD);
        test.assertTrue(loaded != null, "Loaded golem exists");
        loaded.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), legacy.buildResult()));
        test.assertTrue(level.addFreshEntity(loaded), "Legacy golem enters the world");
        test.assertTrue(loaded.getMaxHealth() == 300 && Math.abs(loaded.getHealth() - 126) < 0.05,
                "Old golems receive current stats without erasing their health ratio");

        long clock = level.getServer().overworld().getGameTime();
        GolemMemory tactics = new GolemMemory(clock + 240, clock + 360, clock + 900, clock + 200, true);
        GolemController.update(loaded, tactics);
        var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        loaded.saveWithoutId(output);
        var reloaded = EntityTypes.IRON_GOLEM.create(level, EntitySpawnReason.LOAD);
        test.assertTrue(reloaded != null, "Reloaded golem exists");
        reloaded.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), output.buildResult()));
        test.assertTrue(tactics.equals(GolemController.memory(reloaded)),
                "Minecraft entity save/load preserves each cooldown and the retreat flag");
        loaded.discard();
        test.succeed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 150)
    public void earthquakeAndAllies(GameTestHelper test) {
        arena(test);
        var golem = spawn(test, EntityTypes.IRON_GOLEM, 6, 6, false);
        var left = spawn(test, EntityTypes.HUSK, 9, 7, true);
        var right = spawn(test, EntityTypes.HUSK, 5, 9, true);
        var ally = spawn(test, EntityTypes.VILLAGER, 7, 4, true);
        float allyHealth = ally.getHealth();
        float leftHealth = left.getHealth();
        float rightHealth = right.getHealth();
        long[] used = new long[1];

        test.assertTrue(golem.getMaxHealth() == 300 && golem.getHealth() == 300, "Golem loads real 300 HP");
        test.assertTrue(golem.getAttributeValue(Attributes.ARMOR) == 20, "Golem loads real armor");
        test.assertTrue(golem.getAttributeValue(Attributes.ARMOR_TOUGHNESS) == 8, "Golem loads real armor toughness");
        test.assertTrue(golem.getAttributeValue(Attributes.FOLLOW_RANGE) == 40, "Golem loads real detection range");
        test.assertTrue(golem.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE) == 1, "Golem resists knockback");
        test.assertTrue(golem.getAttributeValue(Attributes.ATTACK_DAMAGE) == 26, "Golem loads real attack damage");

        test.startSequence().thenWaitUntil(() -> test.assertTrue(GolemController.memory(golem).slamReady() > 0,
                "Earthquake should trigger when two hostile mobs approach")).thenExecute(() -> {
            used[0] = GolemController.memory(golem).slamReady();
            test.assertTrue(left.getHealth() < leftHealth && right.getHealth() < rightHealth,
                    "Earthquake must actually hurt both armored enemies");
            test.assertTrue(ally.getHealth() == allyHealth, "Earthquake must not harm a civilian");
            test.assertTrue(test.getBlockState(new BlockPos(6, 0, 6)).is(Blocks.STONE),
                    "Earthquake must preserve terrain by default");
        }).thenIdle(30).thenExecute(() -> {
            test.assertTrue(used[0] == GolemController.memory(golem).slamReady(),
                    "Earthquake must not recast during its independent cooldown");
            golem.discard();
            left.discard();
            right.discard();
            ally.discard();
        }).thenSucceed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 150)
    public void guardianActuallyReducesDamage(GameTestHelper test) {
        arena(test);
        IronGolem golem = spawn(test, EntityTypes.IRON_GOLEM, 6, 6, false);
        var left = spawn(test, EntityTypes.HUSK, 9, 8, true);
        var right = spawn(test, EntityTypes.HUSK, 9, 5, true);
        golem.setHealth(150);
        test.startSequence().thenWaitUntil(() -> test.assertTrue(GolemController.memory(golem).guardianUntil() > 0,
                "Guardian mode activates under 60% health with multiple enemies")).thenExecute(() -> {
            test.assertTrue(golem.getAttributeValue(Attributes.ATTACK_DAMAGE) == 32.5,
                    "Guardian mode increases melee attack by 25 percent");
            var level = test.getLevel();
            float health = golem.getHealth();
            boolean hurt = golem.hurtServer(level, level.damageSources().magic(), 8.0F);
            test.assertTrue(hurt && Math.abs(health - golem.getHealth() - 4.0F) < 0.05F,
                    "Guardian mode halves a real incoming hit without making the golem invulnerable");
            test.assertTrue(GolemController.memory(golem).guardianReady() > GolemController.memory(golem).guardianUntil(),
                    "Guardian stays on cooldown after the effect ends");
            golem.discard();
            left.discard();
            right.discard();
        }).thenSucceed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 150)
    public void ironChargeCrossesGround(GameTestHelper test) {
        arena(test);
        var golem = spawn(test, EntityTypes.IRON_GOLEM, 3, 8, false);
        var enemy = spawn(test, EntityTypes.HUSK, 12, 8, true);
        var ally = spawn(test, EntityTypes.VILLAGER, 8, 9, true);
        var start = golem.position();
        float health = enemy.getHealth();
        float allyHealth = ally.getHealth();
        test.startSequence().thenWaitUntil(() -> test.assertTrue(GolemController.memory(golem).chargeReady() > 0,
                "One distant enemy on a clear path should trigger Iron Charge")).thenWaitUntil(() -> {
            test.assertTrue(golem.position().distanceToSqr(start) >= 4 * 4, "The golem must actually cross the ground");
            test.assertTrue(enemy.getHealth() < health, "Charge or its impact must damage the target");
            test.assertTrue(ally.getHealth() == allyHealth, "The charge must preserve allied NPC health");
        }).thenExecute(() -> {
            enemy.discard();
            golem.discard();
            ally.discard();
        }).thenSucceed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 700)
    public void forgeRepairConsumesRealIron(GameTestHelper test) {
        arena(test);
        var level = test.getLevel();
        var player = test.makeMockServerPlayerInLevel();
        player.setGameMode(GameType.SURVIVAL);
        player.snapTo(at(test, 7, 7));
        var smith = spawn(test, EntityTypes.VILLAGER, 7, 8, false);
        smith.setVillagerData(smith.getVillagerData().withProfession(level.registryAccess(), VillagerProfession.TOOLSMITH));
        smith.setVillagerXp(1);
        var golem = spawn(test, EntityTypes.IRON_GOLEM, 4, 7, false);
        golem.setPlayerCreated(true);
        var forge = test.absolutePos(new BlockPos(9, 1, 8));
        level.setBlockAndUpdate(forge, Blocks.SMITHING_TABLE.defaultBlockState());
        String realm = "GolemTest" + player.getUUID().toString().substring(0, 6);
        execute(test, player, "kingdom create " + realm);
        execute(test, player, "kingdom claim");
        if (forge.getX() >> 4 != player.blockPosition().getX() >> 4
                || forge.getZ() >> 4 != player.blockPosition().getZ() >> 4) {
            player.snapTo(Vec3.atBottomCenterOf(forge));
            execute(test, player, "kingdom claim");
            player.snapTo(at(test, 7, 7));
        }
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.EMERALD));
        execute(test, player, "kingdom recruit");
        execute(test, player, "kingdom medieval link_golem "
                + forge.getX() + " " + forge.getY() + " " + forge.getZ());
        golem.setHealth(60);

        test.startSequence().thenWaitUntil(() -> test.assertTrue(
                GolemController.inspect(golem).startsWith("WAITING_REPAIR"),
                "A golem below 25% retreats to its linked forge and waits for iron")).thenIdle(60).thenExecute(() -> {
            test.assertTrue(golem.getHealth() == 60, "An empty stockpile cannot restore any health");
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_INGOT, 8));
            execute(test, player, "kingdom resources deposit iron 8");
        }).thenWaitUntil(() -> test.assertTrue(golem.getHealth() == 260,
                "Eight irons must restore 200 HP. " + GolemController.inspect(golem)
                        + " · golem/forge distance " + golem.distanceToSqr(Vec3.atBottomCenterOf(forge))
                        + " · smith/golem distance " + smith.distanceToSqr(golem))).thenIdle(45).thenExecute(() -> {
            test.assertTrue(golem.getHealth() == 260, "The golem stops repairing when it has spent all eight iron");
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_INGOT, 2));
            execute(test, player, "kingdom resources deposit iron 2");
        }).thenWaitUntil(() -> test.assertTrue(golem.getHealth() == golem.getMaxHealth()
                && !GolemController.memory(golem).retreating(), "Repaired golem leaves the retreat state")).thenExecute(() -> {
            execute(test, player, "kingdom disband confirm");
            smith.discard();
            golem.discard();
            level.getServer().getPlayerList().remove(player);
        }).thenSucceed();
    }

    private static void execute(GameTestHelper helper, ServerPlayer player, String command) {
        try {
            int result = player.level().getServer().getCommands().getDispatcher()
                    .execute(command, player.createCommandSourceStack().withSuppressedOutput());
            helper.assertTrue(result == 1, "Command failed: /" + command);
        } catch (CommandSyntaxException exception) {
            throw helper.assertionException("Command %s failed: %s", command, exception);
        }
    }

    private static void arena(GameTestHelper test) {
        for (int x = 1; x <= 15; x++) {
            for (int z = 1; z <= 15; z++) {
                test.setBlock(x, 0, z, Blocks.STONE);
                if (x == 1 || x == 15 || z == 1 || z == 15) {
                    for (int y = 1; y <= 4; y++) test.setBlock(x, y, z, Blocks.STONE);
                }
            }
        }
    }

    private static Vec3 at(GameTestHelper test, int x, int z) {
        return Vec3.atBottomCenterOf(test.absolutePos(new BlockPos(x, 1, z)));
    }

    private static <T extends Mob> T spawn(GameTestHelper test, EntityType<T> type, int x, int z, boolean noAi) {
        T mob = type.create(test.getLevel(), EntitySpawnReason.COMMAND);
        if (mob == null) {
            throw test.assertionException("Could not create %s", type);
        }
        mob.setNoAi(noAi);
        mob.snapTo(at(test, x, z));
        mob.setPersistenceRequired();
        test.assertTrue(test.getLevel().addFreshEntity(mob), "Spawn " + type);
        return mob;
    }
}
