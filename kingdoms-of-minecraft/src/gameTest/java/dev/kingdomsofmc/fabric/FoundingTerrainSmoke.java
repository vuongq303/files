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
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

public final class FoundingTerrainSmoke {
    private static final String ARENA = "kingdoms_game_test:castle_arena";

    @GameTest(structure = ARENA, maxTicks = 180, skyAccess = true)
    public void secondCornerGradesWithFirstYAndOneConfirmation(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        int plane = 6;
        makeGround(test, plane);
        var first = point(test, 11, plane, 11);
        var second = point(test, 4, plane + 4, 4);
        var forest = point(test, 5, plane + 1, 6);
        var cliff = point(test, 6, plane + 3, 4);
        var chest = point(test, 7, plane + 2, 7);
        var water = point(test, 5, plane + 2, 10);
        var lava = point(test, 9, plane + 2, 5);
        var cave = point(test, 9, plane, 9);
        var outside = point(test, 12, plane + 2, 11);
        var existingMaterial = point(test, 8, plane - 1, 6);
        var oldBedrock = point(test, 10, plane + 6, 11);
        level.setBlockAndUpdate(first, Blocks.SAND.defaultBlockState());
        level.setBlockAndUpdate(second, Blocks.COBBLESTONE.defaultBlockState());
        level.setBlockAndUpdate(cliff, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(forest, Blocks.OAK_LOG.defaultBlockState());
        level.setBlockAndUpdate(forest.above(), Blocks.OAK_LEAVES.defaultBlockState());
        level.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState());
        ((ChestBlockEntity) level.getBlockEntity(chest)).setItem(0, new ItemStack(Items.DIAMOND, 5));
        level.setBlock(water, Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(lava, Blocks.LAVA.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlockAndUpdate(outside, Blocks.OBSIDIAN.defaultBlockState());
        level.setBlockAndUpdate(existingMaterial, Blocks.DEEPSLATE.defaultBlockState());
        level.setBlockAndUpdate(oldBedrock, Blocks.BEDROCK.defaultBlockState());
        for (int depth = 0; depth <= 6; depth++) {
            level.setBlockAndUpdate(cave.below(depth), Blocks.AIR.defaultBlockState());
        }
        level.setBlockAndUpdate(cave.below(6), Blocks.AMETHYST_BLOCK.defaultBlockState());

        var playerPlaced = point(test, 10, plane + 1, 9);
        var builder = connected(test);
        builder.snapTo(Vec3.atBottomCenterOf(point(test, 12, plane + 1, 9)));
        builder.setGameMode(GameType.SURVIVAL);
        var material = new ItemStack(Items.STONE_BRICKS);
        builder.setItemInHand(InteractionHand.MAIN_HAND, material);
        var clicked = new BlockHitResult(Vec3.atBottomCenterOf(playerPlaced), Direction.UP, playerPlaced.below(), false);
        test.assertTrue(builder.gameMode.useItemOn(builder, level, material, InteractionHand.MAIN_HAND, clicked).consumesAction()
                        && level.getBlockState(playerPlaced).is(Blocks.STONE_BRICKS),
                "A second player really builds inside the selected footprint through vanilla placement");

        var player = player(test, session);
        var management = session.management;
        var selection = management.openView(player, null, false);
        management.update(player, selection, Page.FOUNDING);
        management.request(player, new Request(selection.token, selection.revision, 1, "begin_found", "", List.of(), false));
        player.snapTo(Vec3.atBottomCenterOf(point(test, 12, plane + 1, 11)));
        test.assertTrue(management.block(player, first, true) && session.foundingTerrain.progress(player, first, second) == null,
                "The first point records the leveling height without starting a job");
        player.snapTo(Vec3.atBottomCenterOf(point(test, 3, plane + 1, 4)));
        test.assertTrue(management.block(player, second, false), "The second point starts the terrain job");
        var started = session.foundingTerrain.progress(player, first, second);
        test.assertTrue(started != null && started.groundY() == first.getY()
                        && started.processedColumns() == 0 && started.totalColumns() == 64,
                "The reversed diagonal keeps first-corner Y and the inclusive X/Z bounds");
        var view = management.openView(player, null, false);
        var busy = management.update(player, view, Page.FOUNDING).sections().getFirst();
        test.assertTrue(busy.actions().stream().map(Action::id).toList().equals(List.of("found"))
                        && !busy.actions().getFirst().lockReason().getString().isEmpty(),
                "The selected area keeps only confirmation, locked while the job runs");
        test.assertTrue(busy.rows().getFirst().details().stream().anyMatch(detail ->
                        detail.getContents() instanceof TranslatableContents text
                                && text.getKey().equals("kingdomsofmc.founding_terrain.progress")),
                "The in-progress panel sends a translatable percentage to the client");
        management.request(player, new Request(view.token, view.revision, 1, "found", "", List.of(), false));
        test.assertFalse(session.kingdoms.hasRealm(player.getUUID()), "Premature confirmation cannot claim the area");

        test.startSequence().thenWaitUntil(() -> test.assertValueEqual(session.foundingTerrain.status(player, first, second), "",
                "The live leveling job eventually runs through all permitted columns")).thenExecute(() -> {
            for (int x = 4; x <= 11; x++) for (int z = 4; z <= 11; z++) {
                var ground = point(test, x, plane, z);
                var surface = level.getBlockState(ground);
                int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, ground.getX(), ground.getZ()) - 1;
                test.assertTrue(surface.is(Blocks.GRASS_BLOCK) && top == ground.getY(),
                        "Column at local (" + x + ", " + z + ") has surface " + surface
                                + " and highest block " + level.getBlockState(ground.atY(top)) + " at Y=" + top
                                + ". Expected grass at Y=" + ground.getY() + " and air above");
            }
            test.assertTrue(level.getBlockEntity(chest) == null && level.getBlockState(playerPlaced).isAir()
                            && level.getBlockState(water).isAir() && level.getBlockState(lava).isAir()
                            && level.getBlockState(outside).is(Blocks.OBSIDIAN),
                    "Cut removes the chest, both fluids and player construction, and leaves the neighboring column intact");
            test.assertTrue(level.getEntitiesOfClass(ItemEntity.class, new AABB(chest).inflate(4)).stream()
                            .noneMatch(drop -> drop.getItem().is(Items.DIAMOND)),
                    "Deleting a filled chest does not scatter the deleted contents");
            for (int depth = 1; depth <= 4; depth++) {
                test.assertTrue(level.getBlockState(cave.below(depth)).is(Blocks.DIRT),
                        "The depression is filled with exactly four lower Dirt layers");
            }
            test.assertTrue(level.getBlockState(cave.below(5)).isAir()
                            && level.getBlockState(cave.below(6)).is(Blocks.AMETHYST_BLOCK)
                            && level.getBlockState(existingMaterial).is(Blocks.DEEPSLATE),
                    "Deep air, the cave floor and existing sound underground layers are preserved");
            level.setBlockAndUpdate(first.above(2), Blocks.REDSTONE_BLOCK.defaultBlockState());
        }).thenIdle(8).thenExecute(() -> {
            test.assertTrue(level.getBlockState(first.above(2)).is(Blocks.REDSTONE_BLOCK),
                    "A completed job never runs again over new construction");
            var ready = management.openView(player, null, false);
            var review = management.update(player, ready, Page.FOUNDING).sections().getFirst();
            test.assertTrue(review.actions().size() == 1 && review.actions().getFirst().id().equals("found")
                            && review.actions().getFirst().lockReason().getString().isEmpty(),
                    "A fresh menu keeps the two corners and unlocks one confirmation");
            management.request(player, new Request(ready.token, ready.revision, 1, "found", "", List.of(), false));
            var expected = TerritoryBounds.between(level.dimension().identifier(), first, second, false);
            test.assertTrue(session.territories.list(player.getUUID()).stream().anyMatch(area -> area.bounds().equals(expected)),
                    "Confirmation claims the exact selected rectangle after work finishes");
        }).thenSucceed();
    }

    @GameTest(structure = ARENA, maxTicks = 180, skyAccess = true)
    public void activeLevelingPreventsWaterFromRefillingAnEarlierColumn(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        int plane = 6;
        makeGround(test, plane);
        var first = point(test, 4, plane, 4);
        var second = point(test, 11, plane, 11);
        var target = first.above(2);
        var source = target.south();
        var spillFromInside = source.west();
        var outsideSource = target.west();
        var flowingOutside = outsideSource.north();
        level.setBlockAndUpdate(target, Blocks.COBBLESTONE.defaultBlockState());
        level.setBlockAndUpdate(source.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(source.east(), Blocks.COBBLESTONE.defaultBlockState());
        level.setBlockAndUpdate(source.south(), Blocks.COBBLESTONE.defaultBlockState());
        for (int height = 1; height <= 285; height++) {
            level.setBlock(source.above(height), Blocks.DEEPSLATE.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        int quietPlacement = Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_ALL_SIDEEFFECTS;
        level.setBlock(source, Blocks.WATER.defaultBlockState(), quietPlacement);

        var player = player(test, session);
        player.snapTo(Vec3.atBottomCenterOf(point(test, 3, plane + 1, 4)));
        session.foundingTerrain.start(session, player, first, second);
        test.startSequence().thenWaitUntil(() -> test.assertTrue(level.getBlockState(first).is(Blocks.GRASS_BLOCK)
                        && level.getBlockState(target).isAir() && level.getFluidState(source).isSource(),
                "The adjacent column is graded before the tall source column can be processed")).thenExecute(() -> {
            level.scheduleTick(source, Fluids.WATER, 1);
        }).thenIdle(2).thenExecute(() -> {
            test.assertTrue(FoundingTerrain.WORKING.equals(session.foundingTerrain.status(player, first, second))
                            && level.getFluidState(source).isSource() && level.getBlockState(target).isAir()
                            && level.getFluidState(spillFromInside).isEmpty(),
                    "A scheduled interior source waits to spread until grading removes it");
            level.setBlock(outsideSource.below(), Blocks.STONE.defaultBlockState(), quietPlacement);
            level.setBlock(outsideSource, Blocks.WATER.defaultBlockState(), quietPlacement);
            level.scheduleTick(outsideSource, Fluids.WATER, 1);
        }).thenWaitUntil(() -> test.assertTrue(level.getFluidState(flowingOutside).is(FluidTags.WATER),
                "The exterior source's scheduled Vanilla tick still flows outside the boundary")).thenExecute(() -> {
            test.assertTrue(FoundingTerrain.WORKING.equals(session.foundingTerrain.status(player, first, second))
                            && level.getBlockState(target).isAir(),
                    "That same exterior source cannot refill the already cleared inside column");
        }).thenWaitUntil(() -> test.assertValueEqual(session.foundingTerrain.status(player, first, second), "",
                "Water activity cannot keep the grade from finishing")).thenExecute(() -> {
            test.assertTrue(level.getBlockState(target).isAir() && level.getBlockState(source).isAir()
                            && level.getFluidState(outsideSource).isSource(),
                    "Completed leveling contains no residual fluid and preserves the neighboring source");
            level.scheduleTick(outsideSource, Fluids.WATER, 1);
        }).thenWaitUntil(() -> test.assertTrue(level.getFluidState(target).is(FluidTags.WATER),
                "The neighboring source can flow normally into the area after the job finishes")).thenSucceed();
    }

    @GameTest(structure = ARENA, maxTicks = 130, skyAccess = true)
    public void permissionAndOverlapStillApplyWithLowerSecondCorner(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        int plane = 9;
        makeGround(test, plane);
        var first = point(test, 5, plane, 5);
        var second = point(test, 9, plane - 3, 9);
        var cut = first.above();
        level.setBlockAndUpdate(cut, Blocks.STONE_BRICKS.defaultBlockState());
        level.setBlockAndUpdate(second, Blocks.COBBLESTONE.defaultBlockState());
        var player = player(test, session);
        player.setGameMode(GameType.ADVENTURE);
        try {
            session.foundingTerrain.start(session, player, first, second);
            throw test.assertionException("Adventure mode cannot start terrain preparation");
        } catch (IllegalStateException denied) {
            test.assertValueEqual(denied.getMessage(), "kingdomsofmc.founding_terrain.permission",
                    "A player who cannot build receives a permission denial");
        }
        player.setGameMode(GameType.SURVIVAL);
        player.snapTo(Vec3.atBottomCenterOf(point(test, 4, plane + 1, 6)));
        var realm = UUID.randomUUID();
        var bounds = TerritoryBounds.between(level.dimension().identifier(), first, second, false);
        session.territories.found(level, realm, "Land" + realm.toString().substring(0, 6),
                "Claim fixture", bounds, RealmStyle.DEFAULT);
        try {
            session.foundingTerrain.start(session, player, first, second);
            throw test.assertionException("Founding terrain cannot overlap a claimed area");
        } catch (IllegalArgumentException | IllegalStateException expected) {
            test.assertTrue(session.foundingTerrain.progress(player, first, second) == null
                            && level.getBlockState(cut).is(Blocks.STONE_BRICKS),
                    "Overlap denies leveling before the job starts or edits a block");
        } finally {
            session.territories.removeRealm(realm);
            session.kingdoms.disband(realm);
        }
        session.foundingTerrain.start(session, player, first, second);
        test.startSequence().thenWaitUntil(() -> test.assertValueEqual(session.foundingTerrain.status(player, first, second), "",
                "The same area can be leveled once unclaimed")).thenExecute(() ->
                test.assertTrue(level.getBlockState(second.atY(first.getY())).is(Blocks.GRASS_BLOCK)
                                && level.getBlockState(second).is(Blocks.COBBLESTONE) && level.getBlockState(cut).isAir(),
                        "A second point below the first neither lowers the plane nor replaces sound buried blocks")).thenSucceed();
    }

    @GameTest(structure = ARENA, maxTicks = 220, skyAccess = true)
    public void savedCursorResumesAProgressingGradeWithoutStartingOver(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        int plane = 6;
        makeGround(test, plane);
        var player = player(test, session);
        player.snapTo(Vec3.atBottomCenterOf(point(test, 3, plane + 1, 4)));
        var first = point(test, 4, plane, 4);
        var second = point(test, 11, plane, 11);
        var tall = first.east(2);
        for (int height = 1; height <= 180; height++) {
            level.setBlock(tall.above(height), Blocks.DEEPSLATE.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        var terrain = new FoundingTerrain();
        terrain.start(session, player, first, second);
        var restored = new FoundingTerrain[1];
        test.startSequence().thenWaitUntil(() -> {
            terrain.tick(session);
            var progress = terrain.progress(player, first, second);
            test.assertTrue(progress != null && progress.processedColumns() > 0 && progress.processedColumns() < progress.totalColumns()
                            && level.getBlockState(tall.above(180)).isAir() && level.getBlockState(tall.above()).is(Blocks.DEEPSLATE),
                    "One tick can finish early columns and partly cut a very tall later column");
        }).thenExecute(() -> {
            var nativeProgress = terrain.progress(player, first, second);
            restored[0] = restore(test, terrain, false);
            test.assertValueEqual(restored[0].progress(player, first, second), nativeProgress,
                    "Native SavedData restores the exact cursor and first-corner height");
            player.setGameMode(GameType.SPECTATOR);
            restored[0].tick(session);
            test.assertValueEqual(restored[0].status(player, first, second), FoundingTerrain.PAUSED,
                    "Restored work pauses while the founder cannot act in the current world");
            test.assertValueEqual(restored[0].progress(player, first, second), nativeProgress,
                    "Paused ticks neither advance the cursor nor restart completed work");
            player.setGameMode(GameType.SURVIVAL);
            level.setBlockAndUpdate(first.above(2), Blocks.REDSTONE_BLOCK.defaultBlockState());
        }).thenWaitUntil(() -> {
            restored[0].tick(session);
            test.assertValueEqual(restored[0].status(player, first, second), "", "Restored native work eventually finishes");
        }).thenExecute(() -> {
            level.setBlockAndUpdate(second.above(2), Blocks.LAPIS_BLOCK.defaultBlockState());
            var completed = restore(test, restored[0], false);
            var progress = completed.progress(player, first, second);
            test.assertTrue(progress != null && progress.processedColumns() == progress.totalColumns(),
                    "SavedData preserves completion before the final confirmation");
            completed.tick(session);
            var legacyCompleted = restore(test, restored[0], true);
            legacyCompleted.start(session, player, first, second);
            legacyCompleted.tick(session);
            test.assertValueEqual(legacyCompleted.status(player, first, second), "",
                    "A completed legacy survey remains complete after reload and reopening");
            var legacyPending = restore(test, terrain, true);
            legacyPending.tick(session);
            test.assertTrue(legacyPending.status(player, first, second) == null,
                    "An unfinished legacy survey waits for an explicit request under the changed editing rules");
            test.assertTrue(level.getBlockState(first.above(2)).is(Blocks.REDSTONE_BLOCK)
                            && level.getBlockState(tall.above()).isAir()
                            && level.getBlockState(tall).is(Blocks.GRASS_BLOCK)
                            && level.getBlockState(second).is(Blocks.GRASS_BLOCK)
                            && level.getBlockState(second.above(2)).is(Blocks.LAPIS_BLOCK),
                    "Restored work completes the tall cut and touches only columns not previously finished");
            legacyPending.start(session, player, first, second);
            test.assertValueEqual(legacyPending.status(player, first, second), FoundingTerrain.WORKING,
                    "An explicit request restarts the legacy pending survey using the current rules");
        }).thenSucceed();
    }

    private static FoundingTerrain restore(GameTestHelper test, FoundingTerrain terrain, boolean legacy) {
        var codec = FoundingTerrain.TYPE.codec();
        var context = test.getLevel().registryAccess().createSerializationContext(JsonOps.INSTANCE);
        var saved = codec.encodeStart(context, terrain).getOrThrow();
        if (legacy) {
            for (var survey : saved.getAsJsonObject().getAsJsonArray("surveys")) {
                survey.getAsJsonObject().remove("format");
                survey.getAsJsonObject().remove("next_y");
            }
        }
        return codec.parse(context, saved).getOrThrow();
    }

    private static void makeGround(GameTestHelper test, int plane) {
        var level = test.getLevel();
        for (int x = 3; x <= 12; x++) for (int z = 3; z <= 12; z++) {
            var base = point(test, x, plane, z);
            level.setBlockAndUpdate(base.below(), Blocks.DIRT.defaultBlockState());
            level.setBlockAndUpdate(base, Blocks.STONE.defaultBlockState());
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
