package dev.kingdomsofmc.fabric.medieval.golem;

import com.mojang.authlib.GameProfile;
import dev.kingdomsofmc.fabric.TestManagement;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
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

import java.util.UUID;

public final class GolemSmoke {
    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void existingGolemAndSavedTactics(GameTestHelper test) {
        var level = test.getLevel();
        var owner = realmOwner(test);
        var original = EntityTypes.IRON_GOLEM.create(level, EntitySpawnReason.LOAD);
        test.assertTrue(original != null, "Legacy golem exists");
        original.setHealth(42);
        original.setPlayerCreated(true);
        original.setCustomName(Component.literal("Warden Golem"));
        original.snapTo(at(test, 6, 6));
        float regularWidth = original.getBbWidth();
        float regularHeight = original.getBbHeight();
        var legacy = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        original.saveWithoutId(legacy);
        var loaded = EntityTypes.IRON_GOLEM.create(level, EntitySpawnReason.LOAD);
        test.assertTrue(loaded != null, "Loaded golem exists");
        loaded.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), legacy.buildResult()));
        test.assertTrue(level.addFreshEntity(loaded), "Legacy golem enters the world");
        test.assertTrue(!WardenGolem.isWarden(loaded) && loaded.getMaxHealth() == 100 && loaded.getHealth() == 42
                        && loaded.getBbHeight() == regularHeight && loaded.getBbWidth() == regularWidth,
                "An unregistered legacy golem remains vanilla despite the Warden name, creation flag and saved health");
        TestManagement.registerGolem(owner, loaded);
        test.assertTrue(WardenGolem.isWarden(loaded) && loaded.getMaxHealth() == 300 && Math.abs(loaded.getHealth() - 126) < 0.05,
                "Authoritative registration updates the same golem and preserves its health fraction");
        test.assertTrue(loaded.getType() == EntityTypes.IRON_GOLEM && loaded.getCustomName().getString().equals("Warden Golem")
                        && loaded.getBbWidth() == WardenGolem.WIDTH && loaded.getBbHeight() == WardenGolem.HEIGHT
                        && loaded.getEyeHeight() == WardenGolem.EYE_HEIGHT,
                "The native entity ID and custom name survive with the authoritative hitbox and eye height");
        loaded.setCustomName(null);
        test.assertValueEqual(loaded.getName(), Component.translatable(WardenGolem.NAME), "The default Warden name is localized");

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
        test.assertTrue(!WardenGolem.isWarden(reloaded) && reloaded.getMaxHealth() == 300 && Math.abs(reloaded.getHealth() - 126) < 0.05,
                "Trusted variant state is derived and the full health range survives NBT. Received "
                        + reloaded.getHealth() + "/" + reloaded.getMaxHealth());
        loaded.discard();
        test.assertTrue(level.addFreshEntity(reloaded) && reloaded.getUUID().equals(original.getUUID())
                        && WardenGolem.isWarden(reloaded) && reloaded.getMaxHealth() == 300 && Math.abs(reloaded.getHealth() - 126) < 0.05,
                "Existing ownership applies to the same UUID on entity load and retains current health");
        TestManagement.unregisterGolem(owner, reloaded);
        GolemController.refreshOwnership(reloaded);
        test.assertTrue(!WardenGolem.isWarden(reloaded) && reloaded.getMaxHealth() == 100 && Math.abs(reloaded.getHealth() - 42) < 0.05
                        && reloaded.getBbHeight() == regularHeight && reloaded.getBbWidth() == regularWidth,
                "Upon losing authorization, the golem regains vanilla stats and hitbox while preserving its health fraction");
        reloaded.discard();
        test.succeed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", environment = "kingdoms_game_test:overworld_night", maxTicks = 150)
    public void earthquakeAndAllies(GameTestHelper test) {
        arena(test);
        var golem = spawnGuard(test, 6, 6);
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
            test.assertTrue(WardenGolem.animation(golem).animation() == WardenGolem.Animation.SPECIAL,
                    "The Earthquake starts the synchronized special animation");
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

    @GameTest(structure = "kingdoms_game_test:castle_arena", environment = "kingdoms_game_test:overworld_night", maxTicks = 150)
    public void guardianActuallyReducesDamage(GameTestHelper test) {
        arena(test);
        IronGolem golem = spawnGuard(test, 6, 6);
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

    @GameTest(structure = "kingdoms_game_test:castle_arena", environment = "kingdoms_game_test:overworld_night", maxTicks = 150)
    public void ironChargeCrossesGround(GameTestHelper test) {
        arena(test);
        var golem = spawnGuard(test, 3, 8);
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

    @GameTest(structure = "kingdoms_game_test:castle_arena", environment = "kingdoms_game_test:overworld_night", maxTicks = 180)
    public void pursuitRetainsItsTargetAroundCover(GameTestHelper test) {
        arena(test);
        var golem = spawnGuard(test, 5, 6);
        var enemy = spawn(test, EntityTypes.HUSK, 12, 6, true);
        var other = spawn(test, EntityTypes.HUSK, 12, 12, true);
        Vec3 start = golem.position();
        long now = test.getLevel().getGameTime();
        GolemController.update(golem, GolemController.memory(golem).charge(now + 180).slam(now + 180));

        test.startSequence().thenWaitUntil(() -> test.assertTrue(golem.getTarget() == enemy,
                "The Warden selects the first visible enemy")).thenExecute(() -> {
            for (int y = 1; y <= 4; y++) {
                for (int z = 4; z <= 8; z++) test.setBlock(8, y, z, Blocks.STONE);
            }
            test.assertTrue(!golem.hasLineOfSight(enemy), "The wall obscures the current target");
            other.snapTo(at(test, 4, 11));
            golem.setTarget(other);
            test.assertTrue(golem.getTarget() == enemy, "A competing native target request cannot replace a live pursuit");
        }).thenIdle(12).thenExecute(() -> {
            test.assertTrue(golem.getTarget() == enemy, "Brief loss of sight leaves the existing pursuit active");
        }).thenWaitUntil(() -> test.assertTrue(Math.abs(golem.getZ() - start.z) > 1.5,
                "The Warden follows a path around the new obstacle")).thenExecute(enemy::discard)
                .thenWaitUntil(() -> test.assertTrue(golem.getTarget() == other,
                        "An invalidated target releases the pursuit for a new enemy"))
                .thenExecute(() -> {
                    other.discard();
                    golem.discard();
                }).thenSucceed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 130)
    public void patrolAdvancesWhenItReachesItsWaypoint(GameTestHelper test) {
        arena(test);
        var owner = realmOwner(test);
        var forge = test.absolutePos(new BlockPos(9, 1, 8));
        owner.snapTo(at(test, 7, 7));
        TestManagement.claimLegacy(owner);
        if (forge.getX() >> 4 != owner.blockPosition().getX() >> 4
                || forge.getZ() >> 4 != owner.blockPosition().getZ() >> 4) {
            owner.snapTo(Vec3.atBottomCenterOf(forge));
            TestManagement.claimLegacy(owner);
            owner.snapTo(at(test, 7, 7));
        }
        var smith = spawn(test, EntityTypes.VILLAGER, 7, 8, true);
        smith.setVillagerData(smith.getVillagerData().withProfession(test.getLevel().registryAccess(), VillagerProfession.TOOLSMITH));
        smith.setVillagerXp(1);
        TestManagement.recruit(owner, smith);
        var golem = spawn(test, EntityTypes.IRON_GOLEM, 10, 6, false);
        golem.setPlayerCreated(true);
        test.getLevel().setBlockAndUpdate(forge, Blocks.SMITHING_TABLE.defaultBlockState());
        TestManagement.linkForge(owner, forge);
        Vec3 start = golem.position();
        BlockPos[] first = new BlockPos[1];
        long[] departure = new long[1];
        test.runBeforeTestEnd(() -> {
            smith.discard();
            golem.discard();
        });

        test.startSequence().thenWaitUntil(() -> test.assertTrue(
                GolemController.inspect(golem).startsWith("PATROLLING") && golem.getNavigation().isInProgress(),
                "The Warden starts its assigned patrol")).thenExecute(() -> {
            first[0] = golem.getNavigation().getTargetPos();
            departure[0] = test.getTick();
        }).thenWaitUntil(() -> test.assertTrue(golem.getNavigation().isInProgress()
                        && !first[0].equals(golem.getNavigation().getTargetPos()),
                "The Warden advances to another patrol waypoint")).thenExecute(() -> {
            test.assertTrue(test.getTick() - departure[0] < 60, "A completed leg does not wait out the old patrol interval");
            test.assertTrue(golem.distanceToSqr(start) > 0.5, "The Warden physically walked between route decisions");
        }).thenSucceed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 700)
    public void forgeRepairConsumesRealIron(GameTestHelper test) {
        arena(test);
        var level = test.getLevel();
        var player = connectedPlayer(test);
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
        TestManagement.createLegacy(player, realm);
        TestManagement.claimLegacy(player);
        if (forge.getX() >> 4 != player.blockPosition().getX() >> 4
                || forge.getZ() >> 4 != player.blockPosition().getZ() >> 4) {
            player.snapTo(Vec3.atBottomCenterOf(forge));
            TestManagement.claimLegacy(player);
            player.snapTo(at(test, 7, 7));
        }
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.EMERALD));
        TestManagement.recruit(player, smith);
        TestManagement.linkForge(player, forge);
        test.assertTrue(WardenGolem.isWarden(golem), "An owned link at a valid forge appoints a Warden");
        golem.setHealth(60);

        test.startSequence().thenWaitUntil(() -> test.assertTrue(
                GolemController.inspect(golem).startsWith("WAITING_REPAIR"),
                "A golem below 25% retreats to its linked forge and waits for iron")).thenIdle(60).thenExecute(() -> {
            test.assertTrue(golem.getHealth() == 60, "An empty stockpile cannot restore any health");
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_INGOT, 8));
            TestManagement.depositIron(player, 8);
        }).thenWaitUntil(() -> test.assertTrue(golem.getHealth() == 260,
                "Eight irons must restore 200 HP. " + GolemController.inspect(golem)
                        + " · golem/forge distance " + golem.distanceToSqr(Vec3.atBottomCenterOf(forge))
                        + " · smith/golem distance " + smith.distanceToSqr(golem))).thenIdle(45).thenExecute(() -> {
            test.assertTrue(golem.getHealth() == 260, "The golem stops repairing when it has spent all eight iron");
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_INGOT, 2));
            TestManagement.depositIron(player, 2);
        }).thenWaitUntil(() -> test.assertTrue(golem.getHealth() == golem.getMaxHealth()
                && !GolemController.memory(golem).retreating(), "Repaired golem leaves the retreat state")).thenExecute(() -> {
            TestManagement.dissolve(player);
            smith.discard();
            golem.discard();
            level.getServer().getPlayerList().remove(player);
        }).thenSucceed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 110)
    public void injuredWardenCanBeKilledAfterReload(GameTestHelper test) {
        arena(test);
        var level = test.getLevel();
        var attacker = connectedPlayer(test);
        attacker.setGameMode(GameType.SURVIVAL);
        attacker.snapTo(at(test, 9, 9));
        var golem = spawnGuard(test, 5, 6);
        golem.setNoAi(true);
        var strike = level.damageSources().playerAttack(attacker);
        test.assertTrue(golem.hurtServer(level, strike, 100) && golem.getHealth() < golem.getMaxHealth(),
                "A neutral player's attack damages a registered Warden");
        float woundedHealth = golem.getHealth();
        test.runAfterDelay(22, () -> {
            test.assertTrue(golem.hurtServer(level, strike, 100) && golem.getHealth() < woundedHealth,
                    "A later normal hit wounds the Warden again");
            float savedHealth = golem.getHealth();
            var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
            golem.saveWithoutId(output);
            golem.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            var reloaded = EntityTypes.IRON_GOLEM.create(level, EntitySpawnReason.LOAD);
            reloaded.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), output.buildResult()));
            test.assertTrue(level.addFreshEntity(reloaded) && WardenGolem.isWarden(reloaded)
                            && reloaded.getUUID().equals(golem.getUUID()) && reloaded.getHealth() == savedHealth,
                    "The original registered Warden reloads with its exact wounds");
            test.runAfterDelay(22, () -> {
                test.assertTrue(reloaded.hurtServer(level, strike, 1_000) && !reloaded.isAlive(),
                        "The reloaded Warden dies from lethal hostile damage");
                test.succeed();
            });
        });
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 110)
    public void onlyWardenRetainsTheFullDeathAnimation(GameTestHelper test) {
        arena(test);
        var level = test.getLevel();
        var warden = spawnGuard(test, 5, 6);
        var regular = spawn(test, EntityTypes.IRON_GOLEM, 11, 6, true);
        warden.kill(level);
        regular.kill(level);
        test.startSequence().thenIdle(25).thenExecute(() -> {
            test.assertTrue(!warden.isAlive() && !warden.isRemoved() && warden.deathTime >= 20,
                    "A dead Warden remains until its authored animation finishes");
            test.assertTrue(regular.isRemoved(), "Vanilla Iron Golem uses its standard death time");
        }).thenWaitUntil(() -> test.assertTrue(warden.isRemoved() && warden.deathTime >= WardenGolem.DEATH_TICKS,
                "Warden is removed normally when its extended death animation finishes")).thenSucceed();
    }

    private static IronGolem spawnGuard(GameTestHelper test, int x, int z) {
        var owner = realmOwner(test);
        var golem = spawn(test, EntityTypes.IRON_GOLEM, x, z, false);
        golem.setPlayerCreated(true);
        TestManagement.registerGolem(owner, golem);
        return golem;
    }

    private static ServerPlayer realmOwner(GameTestHelper test) {
        var owner = connectedPlayer(test);
        owner.snapTo(at(test, 2, 2));
        TestManagement.createLegacy(owner, owner.getGameProfile().name());
        test.runBeforeTestEnd(() -> TestManagement.dissolve(owner));
        return owner;
    }

    private static ServerPlayer connectedPlayer(GameTestHelper test) {
        var level = test.getLevel();
        var id = UUID.randomUUID();
        var profile = new GameProfile(id, "Forge" + id.toString().substring(0, 8));
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        var channel = new EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        test.runBeforeTestEnd(() -> {
            if (!player.isRemoved()) level.getServer().getPlayerList().remove(player);
            channel.finishAndReleaseAll();
        });
        return player;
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
