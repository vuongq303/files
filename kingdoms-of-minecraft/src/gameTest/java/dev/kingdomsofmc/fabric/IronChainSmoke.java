package dev.kingdomsofmc.fabric;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.UUID;

public final class IronChainSmoke {
    private static final String ARENA = "kingdoms_game_test:castle_arena";

    @GameTest(structure = ARENA)
    public void tenChainsHaveIndependentOwnersAndRefunds(GameTestHelper test) {
        var owner = connected(test, profile(), 4, 4);
        var stranger = connected(test, profile(), 4, 3);
        var chain = new ItemStack(IronChains.ITEM, 10);
        chain.set(DataComponents.CUSTOM_NAME, Component.literal("Ten individually paid chains"));
        var one = chain.copyWithCount(1);
        owner.getInventory().setItem(0, chain);
        var villagers = new ArrayList<Villager>();

        IronChains.interact(owner, InteractionHand.MAIN_HAND, stranger);
        test.assertValueEqual(chain.getCount(), 10, "An Iron Chain cannot be placed on a player");
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        var realm = UUID.randomUUID();
        session.kingdoms.create(realm, "Chain" + realm.toString().substring(0, 8));
        test.runBeforeTestEnd(() -> session.kingdoms.disband(realm));
        var resident = villager(test, 5, 4);
        session.kingdoms.recruit(realm, resident.getUUID());
        IronChains.interact(owner, InteractionHand.MAIN_HAND, resident);
        test.assertTrue(!IronChains.isLinked(resident) && chain.getCount() == 10,
                "A foreign kingdom's resident is protected even outside the kingdom's claim");

        for (int count = 0; count < 10; count++) {
            var villager = villager(test, 5, 4);
            villagers.add(villager);
            IronChains.interact(owner, InteractionHand.MAIN_HAND, villager);
            test.assertTrue(IronChains.isLinked(villager) && IronChains.holderEntityId(villager) == owner.getId(),
                    "Every paid chain has its own attached target and visible endpoint");
            test.assertValueEqual(countChains(owner), 9 - count, "Only one survival chain is consumed for this target");
        }
        stranger.getInventory().setItem(0, new ItemStack(IronChains.ITEM));
        stranger.setShiftKeyDown(true);
        IronChains.interact(stranger, InteractionHand.MAIN_HAND, villagers.getFirst());
        test.assertTrue(IronChains.isLinked(villagers.getFirst()) && countChains(stranger) == 1,
                "Another player cannot release or take over a link");

        owner.setShiftKeyDown(true);
        var released = villagers.getFirst();
        IronChains.interact(owner, InteractionHand.MAIN_HAND, released);
        IronChains.interact(owner, InteractionHand.MAIN_HAND, released);
        test.assertTrue(!IronChains.isLinked(released) && IronChains.holderEntityId(released) < 0
                        && countChains(owner) == 1 && ItemStack.matches(owner.getMainHandItem(), one),
                "Only the owner gets the exact retained item once, even on repeat release");
        test.assertTrue(villagers.subList(1, 10).stream().allMatch(IronChains::isLinked),
                "Releasing one target does not release the other nine");

        var captive = villagers.get(1);
        captive.setHealth(0);
        captive.die(captive.damageSources().genericKill());
        int dropped = level.getEntitiesOfClass(ItemEntity.class, captive.getBoundingBox().inflate(3),
                entity -> entity.getItem().is(IronChains.ITEM)).stream()
                .mapToInt(entity -> entity.getItem().getCount()).sum();
        int expected = level.getGameRules().get(GameRules.MOB_DROPS) ? 1 : 0;
        test.assertTrue(dropped == expected && !IronChains.isLinked(captive) && countChains(owner) == 1,
                "Captive death clears the link and drops at most its one escrowed chain");
        test.succeed();
    }

    @GameTest(structure = ARENA, maxTicks = 120)
    public void unloadedBindingSurvivesNativeNbtAndRejoinsSamePlayer(GameTestHelper test) {
        var level = test.getLevel();
        var identity = profile();
        for (int x = 3; x <= 6; x++) {
            for (int z = 3; z <= 5; z++) test.setBlock(x, 0, z, Blocks.STONE);
        }
        var owner = connected(test, identity, 4, 4);
        var original = villager(test, 5, 4);
        owner.getInventory().setItem(0, new ItemStack(IronChains.ITEM));
        IronChains.interact(owner, InteractionHand.MAIN_HAND, original);
        test.assertTrue(IronChains.isLinked(original) && countChains(owner) == 0, "Original link has escrow");
        var saved = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        original.saveWithoutId(saved);
        original.discard();
        level.getServer().getPlayerList().remove(owner);

        var reloaded = EntityTypes.VILLAGER.create(level, EntitySpawnReason.COMMAND);
        if (reloaded == null) throw test.assertionException("Could not create reloaded villager");
        reloaded.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), saved.buildResult()));
        test.assertTrue(IronChains.isLinked(reloaded) && IronChains.holderEntityId(reloaded) == -1,
                "World NBT keeps the binding and its item without persisting a stale network entity ID");
        test.assertTrue(level.addFreshEntity(reloaded), "Reloaded target belongs to the arena");
        test.runBeforeTestEnd(reloaded::discard);
        var initial = reloaded.position();
        ServerPlayer[] returning = {null};
        test.startSequence()
                .thenIdle(15)
                .thenWaitUntil(() -> test.assertTrue(IronChains.isLinked(reloaded)
                                && IronChains.holderEntityId(reloaded) == -1
                                && reloaded.position().distanceToSqr(initial) < 0.5D,
                        "The offline owner leaves a durable but paused link"))
                .thenExecute(() -> returning[0] = connected(test, identity, 4, 4))
                .thenWaitUntil(() -> test.assertTrue(returning[0] != null
                                && IronChains.holderEntityId(reloaded) == returning[0].getId(),
                        "The player UUID reconnects the rendering endpoint to their replacement entity"))
                .thenExecute(() -> {
                    var player = returning[0];
                    test.assertTrue(player.getOffhandItem().isEmpty() && countChains(player) == 0,
                            "Reconnecting does not grant an extra chain in inventory");
                    player.setShiftKeyDown(true);
                    IronChains.interact(player, InteractionHand.OFF_HAND, reloaded);
                    test.assertTrue(!IronChains.isLinked(reloaded), "Sneaking with an empty hand releases the restored ownership");
                    IronChains.interact(player, InteractionHand.OFF_HAND, reloaded);
                    test.assertValueEqual(countChains(player), 1,
                            "Only one chain can be recovered after entity unload and player logout");
                })
                .thenSucceed();
    }

    @GameTest(structure = ARENA, maxTicks = 250)
    public void linkedVillagerTakesRealPathAroundAnObstacle(GameTestHelper test) {
        for (int x = 1; x <= 14; x++) {
            for (int z = 1; z <= 14; z++) test.setBlock(x, 0, z, Blocks.STONE);
        }
        for (int y = 1; y <= 3; y++) {
            for (int z = 2; z <= 7; z++) test.setBlock(6, y, z, Blocks.STONE);
        }
        var owner = connected(test, profile(), 3, 4);
        var target = villager(test, 4, 4);
        owner.getInventory().setItem(0, new ItemStack(IronChains.ITEM));
        IronChains.interact(owner, InteractionHand.MAIN_HAND, target);
        test.assertTrue(IronChains.isLinked(target), "The unobstructed first interaction links the villager");
        var contraryOrder = at(test, 1, 4);
        test.assertTrue(!target.getNavigation().moveTo(contraryOrder.x, contraryOrder.y, contraryOrder.z, 1.0),
                "An unrelated navigation order cannot replace the chain route");
        owner.snapTo(at(test, 10, 4));
        Vec3 origin = at(test, 0, 0);
        Vec3 acrossWall = at(test, 1, 0).subtract(origin);
        Vec3 alongWall = at(test, 0, 1).subtract(origin);
        Vec3[] previous = {target.position()};
        boolean[] detour = {false};
        test.onEachTick(() -> {
            var current = target.position();
            test.assertTrue(current.distanceToSqr(previous[0]) < 1.0D, "The target walks without being teleported or pulled");
            previous[0] = current;
            Vec3 offset = current.subtract(origin);
            if (Math.abs(offset.dot(acrossWall) - 6) < 0.5D) {
                double side = offset.dot(alongWall);
                test.assertTrue(side < 1.5D || side >= 7.5D, "The linked villager never crosses the solid wall");
                detour[0] = true;
            }
        });
        test.startSequence().thenWaitUntil(() -> test.assertTrue(detour[0] && target.distanceToSqr(owner) <= 8,
                        "The native navigator reaches the holder via detour, observed " + detour[0]
                                + ", target " + target.position() + ", holder " + owner.position()))
                .thenExecute(() -> test.assertTrue(IronChains.isLinked(target) && countChains(owner) == 0,
                        "Terrain and distance neither break nor refund the link"))
                .thenSucceed();
    }

    private static Vec3 at(GameTestHelper test, int x, int z) {
        return Vec3.atBottomCenterOf(test.absolutePos(new BlockPos(x, 1, z)));
    }

    private static GameProfile profile() {
        UUID id = UUID.randomUUID();
        return new GameProfile(id, "Chain" + id.toString().substring(0, 8));
    }

    private static ServerPlayer connected(GameTestHelper test, GameProfile profile, int x, int z) {
        var level = test.getLevel();
        var server = level.getServer();
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(server, level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        player.snapTo(at(test, x, z));
        test.runBeforeTestEnd(() -> {
            if (!player.isRemoved()) server.getPlayerList().remove(player);
        });
        return player;
    }

    private static Villager villager(GameTestHelper test, int x, int z) {
        var villager = EntityTypes.VILLAGER.create(test.getLevel(), EntitySpawnReason.COMMAND);
        if (villager == null) throw test.assertionException("Could not create a native villager");
        villager.snapTo(at(test, x, z));
        test.assertTrue(test.getLevel().addFreshEntity(villager), "Villager belongs to the fixture level");
        test.runBeforeTestEnd(villager::discard);
        return villager;
    }

    private static int countChains(ServerPlayer player) {
        var inventory = player.getInventory();
        int count = 0;
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            var stack = inventory.getItem(slot);
            if (stack.is(IronChains.ITEM)) count += stack.getCount();
        }
        return count;
    }
}
