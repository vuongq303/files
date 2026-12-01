package dev.kingdomsofmc.fabric;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Action;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Page;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Request;
import dev.kingdomsofmc.fabric.territory.RealmStyle;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

public final class FoundingTerrainSmoke {
    private static final String ARENA = "kingdoms_game_test:castle_arena";

    @GameTest(structure = ARENA, maxTicks = 140, skyAccess = true)
    public void secondCornerStartsResumableTerrainBeforeSingleConfirmation(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        makeGround(test);
        var first = point(test, 5, 2, 5);
        var second = point(test, 9, 4, 9);
        var dip = point(test, 7, 2, 7);
        var adjacent = point(test, 10, 3, 9);
        level.setBlockAndUpdate(dip, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(dip.below(), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(second.below(), Blocks.OAK_LOG.defaultBlockState());
        level.setBlockAndUpdate(second, Blocks.OAK_LEAVES.defaultBlockState());
        level.setBlockAndUpdate(adjacent, Blocks.COBBLESTONE.defaultBlockState());
        var player = player(test, session);
        player.setGameMode(GameType.ADVENTURE);
        try {
            session.foundingTerrain.start(session, player, first, second);
            throw test.assertionException("Adventure mode cannot start terrain preparation");
        } catch (IllegalStateException denied) {
            test.assertValueEqual(denied.getMessage(), "kingdomsofmc.founding_terrain.permission",
                    "A player who cannot build receives the permission denial");
        }
        player.setGameMode(GameType.SURVIVAL);
        var management = session.management;
        var selection = management.openView(player, null, false);
        management.update(player, selection, Page.FOUNDING);
        management.request(player, new Request(selection.token, selection.revision, 1, "begin_found", "", List.of(), false));
        test.assertTrue(management.block(player, first, true) && management.block(player, second, false),
                "The authentic two corner actions start automatic terrain preparation");
        test.assertTrue(level.getBlockState(dip).isAir() && level.getBlockState(second).is(Blocks.OAK_LEAVES),
                "Second click does not synchronously edit the world");
        var view = management.openView(player, null, false);
        var snapshot = management.update(player, view, Page.FOUNDING);
        test.assertTrue(snapshot.sections().getFirst().actions().stream().map(Action::id).toList().equals(List.of("found"))
                        && !snapshot.sections().getFirst().actions().getFirst().lockReason().getString().isEmpty(),
                "The surveyed menu keeps only confirmation, disabled during work");
        management.request(player, new Request(view.token, view.revision, 1, "found", "", List.of(), false));
        test.assertTrue(!session.kingdoms.hasRealm(player.getUUID()), "A forged premature confirmation cannot claim the area");

        player.setGameMode(GameType.SPECTATOR);
        test.startSequence().thenIdle(3).thenExecute(() -> {
            test.assertValueEqual(session.foundingTerrain.status(player, first, second), FoundingTerrain.PAUSED,
                    "Without a valid active founder, the terrain remains paused");
            test.assertTrue(level.getBlockState(dip).isAir(), "Paused terrain never edits the selection");
            var codec = FoundingTerrain.TYPE.codec();
            var context = level.registryAccess().createSerializationContext(JsonOps.INSTANCE);
            var restored = codec.parse(context, codec.encodeStart(context, session.foundingTerrain).getOrThrow()).getOrThrow();
            test.assertValueEqual(restored.status(player, first, second), FoundingTerrain.WORKING,
                    "Native SavedData retains the pending work and its exact selected corners");
            player.setGameMode(GameType.SURVIVAL);
        }).thenIdle(2).thenExecute(() ->
                test.assertTrue(level.getBlockState(dip).isAir(), "Whole-area preflight precedes any terrain edits"))
                .thenWaitUntil(() ->
                        test.assertValueEqual(session.foundingTerrain.status(player, first, second), "",
                                "The live server eventually levels and fills every selected column"))
                .thenExecute(() -> {
                    test.assertTrue(level.getBlockState(dip).is(Blocks.GRASS_BLOCK)
                                    && level.getBlockState(dip.below()).is(Blocks.DIRT)
                                    && level.getBlockState(second).isAir() && level.getBlockState(second.below()).isAir()
                                    && level.getBlockState(adjacent).is(Blocks.COBBLESTONE),
                            "The first Y governs cut and fill, and even adjacent obstructions are untouched");
                    var ready = management.openView(player, null, false);
                    var review = management.update(player, ready, Page.FOUNDING).sections().getFirst();
                    test.assertTrue(review.actions().size() == 1 && review.actions().getFirst().id().equals("found")
                                    && review.actions().getFirst().lockReason().getString().isEmpty(),
                            "Reopening keeps both points and unlocks the one confirmation");
                    management.request(player, new Request(ready.token, ready.revision, 1, "found", "", List.of(), false));
                    var expected = TerritoryBounds.between(level.dimension().identifier(), first, second, false);
                    test.assertTrue(session.territories.list(player.getUUID()).stream().anyMatch(area -> area.bounds().equals(expected)),
                            "Confirmation claims precisely the area that was prepared");
                }).thenSucceed();
    }

    @GameTest(structure = ARENA, maxTicks = 100, skyAccess = true)
    public void entirePreflightProtectsExistingBuildAndClaim(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        makeGround(test);
        var first = point(test, 5, 2, 5);
        var second = point(test, 9, 2, 9);
        var firstCut = point(test, 5, 3, 5);
        level.setBlockAndUpdate(firstCut, Blocks.SHORT_GRASS.defaultBlockState());
        var player = player(test, session);
        var builder = connected(test);
        builder.snapTo(Vec3.atBottomCenterOf(point(test, 10, 3, 9)));
        builder.setGameMode(GameType.SURVIVAL);
        var grass = new ItemStack(Items.SHORT_GRASS);
        builder.setItemInHand(InteractionHand.MAIN_HAND, grass);
        var placement = new BlockHitResult(Vec3.atBottomCenterOf(second.above()), Direction.UP, second, false);
        test.assertTrue(builder.gameMode.useItemOn(builder, level, grass, InteractionHand.MAIN_HAND, placement).consumesAction()
                        && level.getBlockState(second.above()).is(Blocks.SHORT_GRASS),
                "Another actual player's native placement makes a natural-looking block");
        session.foundingTerrain.start(session, player, first, second);
        test.startSequence().thenWaitUntil(() -> test.assertValueEqual(session.foundingTerrain.status(player, first, second),
                "kingdomsofmc.founding_terrain.protected", "The later protected column aborts the full inspection"))
                .thenExecute(() -> {
                    test.assertTrue(level.getBlockState(firstCut).is(Blocks.SHORT_GRASS)
                                    && level.getBlockState(second.above()).is(Blocks.SHORT_GRASS),
                            "Preflight blocks both the destructive edit and earlier proposed terrain cuts");
                    var realm = UUID.randomUUID();
                    var bounds = TerritoryBounds.between(level.dimension().identifier(), first, second, false);
                    session.territories.found(level, realm, "Land" + realm.toString().substring(0, 6),
                            "Claim fixture", bounds, RealmStyle.DEFAULT);
                    try {
                        session.foundingTerrain.start(session, player, first, second);
                        throw test.assertionException("Founding terrain cannot overlap a claimed area");
                    } catch (IllegalStateException expected) {
                        test.assertTrue(level.getBlockState(firstCut).is(Blocks.SHORT_GRASS),
                                "Overlapping terrain jobs are denied before any edit");
                    } finally {
                        session.territories.removeRealm(realm);
                        session.kingdoms.disband(realm);
                    }
                }).thenSucceed();
    }

    private static void makeGround(GameTestHelper test) {
        var level = test.getLevel();
        for (int x = 4; x <= 10; x++) for (int z = 4; z <= 10; z++) {
            test.setBlock(x, 0, z, Blocks.STONE);
            test.setBlock(x, 1, z, Blocks.DIRT);
            test.setBlock(x, 2, z, Blocks.GRASS_BLOCK);
            var base = point(test, x, 2, z);
            int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, base.getX(), base.getZ());
            for (int y = base.getY() + 1; y < top; y++) {
                level.setBlockAndUpdate(base.atY(y), Blocks.AIR.defaultBlockState());
            }
        }
    }

    private static BlockPos point(GameTestHelper test, int x, int y, int z) {
        return test.absolutePos(new BlockPos(x, y, z));
    }

    private static ServerPlayer player(GameTestHelper test, Session session) {
        var actor = connected(test);
        actor.snapTo(Vec3.atBottomCenterOf(point(test, 4, 3, 6)));
        actor.setGameMode(GameType.SURVIVAL);
        actor.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(CommandStick.ITEM));
        test.runBeforeTestEnd(() -> {
            var id = actor.getUUID();
            session.foundingTerrain.remove(id);
            if (session.kingdoms.hasRealm(id)) TestManagement.dissolve(actor);
        });
        return actor;
    }

    private static ServerPlayer connected(GameTestHelper test) {
        var level = test.getLevel();
        var server = level.getServer();
        var id = UUID.randomUUID();
        var profile = new GameProfile(id, "Terrain" + id.toString().substring(0, 8));
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var actor = new ServerPlayer(server, level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        var channel = new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, actor, cookie);
        test.runBeforeTestEnd(() -> {
            server.getPlayerList().remove(actor);
            channel.finishAndReleaseAll();
        });
        return actor;
    }
}
