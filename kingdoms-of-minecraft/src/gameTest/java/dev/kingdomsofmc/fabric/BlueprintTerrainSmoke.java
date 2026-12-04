package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.medieval.world.Blueprint;
import dev.kingdomsofmc.fabric.medieval.world.BlueprintCatalog;
import dev.kingdomsofmc.fabric.medieval.world.BuilderScaffolding;
import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.fabric.territory.RealmStyle;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import dev.kingdomsofmc.fabric.villager.ProfessionActions;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class BlueprintTerrainSmoke {
    private static final String ARENA = "kingdoms_game_test:royal_castle_arena";
    private static final String DAY = "kingdoms_game_test:overworld_blueprint_working_day";
    private static final Identifier DESIGN = Identifier.parse("kingdomsofmc:fletcher");
    private static final int WATER_GAP_START = 2;
    private static final int WATER_GAP_END = 8;
    private static final int BAY_HALF_WIDTH = 11;
    private static final int BAY_START = -13;
    private static final int BAY_END = 17;

    private enum Terrain { LAKE, SEA, SUBMERGED, CHASM }

    @GameTest(structure = ARENA, environment = DAY, maxTicks = 4_800)
    public void builderDescendsSupportedStairsWithoutStartingPitRecovery(GameTestHelper test) {
        var yard = yard(test);
        var local = new BlockPos(28, 14, 29);
        var origin = test.absolutePos(local);
        var level = test.getLevel();
        buildStairApproach(level, origin);
        var worker = builder(test, yard, local.south(14).above(5));
        var work = paid(test, yard, origin);
        var movement = new Witness(worker, origin);
        Set<Integer> stairSteps = new HashSet<>();
        test.onEachTick(() -> {
            movement.sample(level);
            BlockPos feet = worker.blockPosition();
            int step = feet.getZ() - origin.getZ();
            if (step >= 9 && step <= 12 && worker.onGround()
                    && (level.getBlockState(feet).getBlock() instanceof StairBlock
                    || level.getBlockState(feet.below()).getBlock() instanceof StairBlock)) stairSteps.add(step);
            test.assertTrue(!yard.session().blueprints.recovering(worker),
                    "A supported stair descent must not trigger pit recovery at " + feet);
        });

        test.startSequence().thenWaitUntil(() -> complete(test, work, movement)).thenExecute(() -> {
            test.assertTrue(stairSteps.size() >= 3, "The original worker uses the real staircase to reach the lower worksite");
            assertBlueprint(test, work, false);
        }).thenSucceed();
    }

    @GameTest(structure = ARENA, environment = DAY, maxTicks = 4_800)
    public void paidWorkerCrossesALakeAndBuildsOnItsFarShore(GameTestHelper test) {
        Yard yard = yard(test);
        var local = new BlockPos(28, 14, 29);
        var origin = test.absolutePos(local);
        basin(test.getLevel(), origin, Terrain.LAKE);
        var worker = builder(test, yard, local.south(12));
        Paid work = paid(test, yard, origin);
        test.assertValueEqual(work.view().builders(), List.of(worker.getUUID()), "The lake job assigns its real builder");
        var travel = new Witness(worker, origin);
        test.onEachTick(() -> travel.sample(test.getLevel()));

        test.startSequence().thenWaitUntil(() -> complete(test, work, travel))
                .thenExecute(() -> {
                    test.assertTrue(travel.crossedGap, "The worker moved through the lake's footprint before reaching the far shore");
                    test.assertTrue(inWater(test.getLevel(), origin.offset(8, -1, 5)),
                            "The lake outside the design remains flooded");
                    assertBlueprint(test, work, false);
                }).thenSucceed();
    }

    // Allow an offshore crew to reclaim the wet deck after placing the last paid block.
    @GameTest(structure = ARENA, environment = DAY, maxTicks = 8_000)
    public void independentPaidCrewsBuildOverAnOpenSeaAndUnevenChasm(GameTestHelper test) {
        Yard yard = yard(test);
        var seaLocal = new BlockPos(14, 14, 29);
        var chasmLocal = new BlockPos(41, 14, 29);
        var sea = test.absolutePos(seaLocal);
        var chasm = test.absolutePos(chasmLocal);
        basin(test.getLevel(), sea, Terrain.SEA);
        basin(test.getLevel(), chasm, Terrain.CHASM);
        var sailor = builder(test, yard, seaLocal.south(13));
        var climber = builder(test, yard, chasmLocal.south(13).below(2));
        Paid offshore = paid(test, yard, sea);
        Paid inland = paid(test, yard, chasm);
        test.assertValueEqual(offshore.view().builders(), List.of(sailor.getUUID()), "The near worker takes the offshore job");
        test.assertValueEqual(inland.view().builders(), List.of(climber.getUUID()), "The second worker has an independent job");
        var seaTravel = new Witness(sailor, sea);
        var landTravel = new Witness(climber, chasm);
        test.onEachTick(() -> {
            seaTravel.sample(test.getLevel());
            landTravel.sample(test.getLevel());
            test.assertTrue(!offshore.view().builders().contains(climber.getUUID())
                    && !inland.view().builders().contains(sailor.getUUID()), "One site does not take the other's builder");
        });

        test.startSequence().thenWaitUntil(() -> {
            test.assertTrue(seaTravel.placed && landTravel.placed && offshore.view().completed() < offshore.view().total()
                            && inland.view().completed() < inland.view().total(),
                    "The two separate workers both place paid blueprint materials before either job ends: "
                            + offshore.summary() + " / " + inland.summary());
        }).thenWaitUntil(() -> {
            complete(test, offshore, seaTravel);
            complete(test, inland, landTravel);
        }).thenExecute(() -> {
            assertBlueprint(test, offshore, false);
            assertBlueprint(test, inland, false);
            test.assertTrue(seaTravel.crossedGap && landTravel.crossedGap && landTravel.highestY >= chasm.getY(),
                    "Both builders physically cross their barriers, and the inland worker reaches the higher bank");
            test.assertTrue(!seaTravel.wetScaffolds.isEmpty()
                            && seaTravel.wetScaffolds.stream().allMatch(pos -> test.getLevel().getFluidState(pos).isSource()),
                    "The ocean route uses waterlogged temporary supports and returns their water sources after completion");
            test.assertTrue(inWater(test.getLevel(), sea.offset(8, -1, 0))
                            && inWater(test.getLevel(), sea.offset(-8, -1, 0))
                            && inWater(test.getLevel(), sea.north(10).below()),
                    "The offshore project has no permanent landing around it and does not drain the surrounding sea");
            test.assertTrue(test.getLevel().isEmptyBlock(chasm.offset(8, -1, 5))
                            && test.getLevel().isEmptyBlock(chasm.offset(8, -5, 5)),
                    "The temporary chasm route does not permanently fill the original void");
        }).thenSucceed();
    }

    // The single villager returns to the surface to breathe between underwater batches.
    @GameTest(structure = ARENA, environment = DAY, maxTicks = 22_000)
    public void submergedPaidWorkshopKeepsNaturalWaterAndWaterlogsCompatibleBlocks(GameTestHelper test) {
        Yard yard = yard(test);
        var local = new BlockPos(28, 14, 29);
        var origin = test.absolutePos(local);
        var level = test.getLevel();
        basin(level, origin, Terrain.SUBMERGED);
        Blueprint blueprint = BlueprintCatalog.get(DESIGN, "plains");
        var floor = blueprint.blocks().stream().filter(block -> block.position().getY() == 0
                && block.state().is(Blocks.COBBLESTONE)).findFirst().orElseThrow();
        BlockPos obstructed = origin.offset(floor.position());
        level.setBlock(obstructed, Blocks.OAK_SLAB.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true),
                Block.UPDATE_CLIENTS);
        var worker = builder(test, yard, local.south(13).above(waterTop(Terrain.SUBMERGED) + 1));
        Paid work = paid(test, yard, origin);
        test.assertValueEqual(work.quote().grading(), 1, "Only the waterlogged solid is a cut, not the surrounding water");
        test.assertTrue(!work.quote().required().containsKey(Items.WATER_BUCKET), "Ambient water is outside the material bill");
        var travel = new Witness(worker, origin);
        test.onEachTick(() -> travel.sample(level));

        test.startSequence().thenWaitUntil(() -> complete(test, work, travel)).thenExecute(() -> {
            assertBlueprint(test, work, true);
            test.assertTrue(level.getBlockState(obstructed).is(Blocks.COBBLESTONE)
                            && !inWater(level, obstructed), "The paid solid displaces only the water in its own position");
            test.assertTrue(inWater(level, origin.offset(8, 1, -4)), "Unauthored water outside the blueprint is preserved");
            test.assertTrue(blueprint.clearance().stream().anyMatch(cell -> cell.getY() >= 1
                            && inWater(level, origin.offset(cell))), "Authored clear spaces admit ambient water");
            test.assertValueEqual(yard.session().warehouse.count(yard.realm(), Items.OAK_SLAB), 1,
                    "The obstruction is recovered exactly once");
            test.assertValueEqual(yard.session().warehouse.count(yard.realm(), Items.WATER_BUCKET), 0,
                    "The crew neither consumes nor generates a bucket for waterlogging");
        }).thenSucceed();
    }

    private static Yard yard(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        var owner = test.makeMockServerPlayerInLevel();
        UUID realm = owner.getUUID();
        owner.snapTo(Vec3.atBottomCenterOf(test.absolutePos(new BlockPos(28, 24, 47))));
        session.territories.found(level, realm, "Terrain" + realm.toString().substring(0, 7), "Wet blueprint test",
                TerritoryBounds.between(level.dimension().identifier(), test.absolutePos(new BlockPos(1, 1, 8)),
                        test.absolutePos(new BlockPos(55, 34, 53)), false), RealmStyle.DEFAULT);
        test.runBeforeTestEnd(() -> {
            session.territories.removeRealm(realm);
            session.kingdoms.disband(realm);
            level.getServer().getPlayerList().remove(owner);
        });
        stock(test, session, realm, Map.of(Items.BREAD, 128));
        return new Yard(session, owner, realm);
    }

    private static Villager builder(GameTestHelper test, Yard yard, BlockPos start) {
        var actor = test.spawn(EntityTypes.VILLAGER, start);
        actor.setAge(0);
        var session = yard.session();
        session.kingdoms.recruit(yard.realm(), actor.getUUID());
        session.roster.register(actor.getUUID(), null, true);
        session.roster.assign(actor.getUUID(), Role.BUILDER);
        session.territories.appoint(yard.realm(), yard.realm(), actor.getUUID(), Rank.COPPER);
        session.loadBadge(actor);
        test.runBeforeTestEnd(actor::discard);
        return actor;
    }

    private static Paid paid(GameTestHelper test, Yard yard, BlockPos origin) {
        var construction = yard.session().blueprints;
        var quote = construction.quote(yard.session(), yard.owner(), yard.realm(), DESIGN.toString(), "plains",
                origin, Rotation.NONE, true);
        test.assertTrue(quote.valid(), "The real water/chasm site accepts a paid blueprint: " + quote.reasonKey());
        stock(test, yard.session(), yard.realm(), quote.required());
        UUID id = construction.start(yard.session(), yard.owner(), yard.realm(), DESIGN.toString(), "plains",
                origin, Rotation.NONE, true);
        return new Paid(yard, origin, quote, id);
    }

    private static void stock(GameTestHelper test, Session session, UUID realm, Map<Item, Integer> items) {
        items.forEach((item, count) -> {
            int size = new ItemStack(item).getMaxStackSize();
            for (int left = count; left > 0; left -= size) {
                test.assertTrue(session.warehouse.deposit(realm, new ItemStack(item, Math.min(left, size))),
                        "The native warehouse receives the required bill");
            }
        });
    }

    private static void complete(GameTestHelper test, Paid work, Witness travel) {
        test.assertTrue(work.view().status() == BlueprintConstruction.Status.COMPLETE && travel.authoredWork(work),
                "The actual builder finishes the paid structure: " + work.summary() + " at " + travel.worker.blockPosition());
        test.assertTrue(work.view().stock().isEmpty(), "The exact material escrow is exhausted once");
        test.assertTrue(travel.worker.isAlive() && travel.largestStep < 1.4D,
                "Access uses physical movement and keeps the original Villager alive");
        test.assertTrue(travel.scaffolds.stream().noneMatch(pos -> BuilderScaffolding.isScaffold(test.getLevel().getBlockState(pos))),
                "Completing clears all witnessed temporary access blocks");
    }

    private static void assertBlueprint(GameTestHelper test, Paid work, boolean submerged) {
        int waterlogged = 0;
        for (var cell : work.quote().blueprint().blocks()) {
            BlockPos pos = work.origin().offset(cell.position());
            BlockState expected = cell.state();
            BlockState actual = test.getLevel().getBlockState(pos);
            if (actual.is(expected.getBlock()) && expected.hasProperty(BlockStateProperties.WATERLOGGED)
                    && actual.getValue(BlockStateProperties.WATERLOGGED)) {
                waterlogged++;
                if (submerged) expected = expected.setValue(BlockStateProperties.WATERLOGGED, true);
            }
            test.assertTrue(BlueprintConstruction.matches(actual, expected),
                    "The paid design retains authored shape and orientation at " + cell.position() + ": " + actual);
        }
        if (submerged) test.assertTrue(waterlogged > 0, "At least one compatible paid component is naturally waterlogged");
    }

    private static boolean inWater(ServerLevel level, BlockPos pos) {
        return level.getFluidState(pos).is(FluidTags.WATER);
    }

    private static int waterTop(Terrain terrain) {
        return terrain == Terrain.SUBMERGED ? 7 : -1;
    }

    private static void buildStairApproach(ServerLevel level, BlockPos origin) {
        var stone = Blocks.STONE.defaultBlockState();
        var stair = Blocks.STONE_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH);
        for (int x = -8; x <= 8; x++) {
            for (int z = -11; z <= 16; z++) {
                int floor = Math.clamp(z - 9, -1, 4);
                if (z > 8 && Math.abs(x) >= 2) {
                    if (Math.abs(x) == 2) for (int y = -2; y <= 9; y++) {
                        level.setBlock(origin.offset(x, y, z), stone, Block.UPDATE_CLIENTS);
                    }
                    continue;
                }
                level.setBlock(origin.offset(x, floor - 1, z), stone, Block.UPDATE_CLIENTS);
                level.setBlock(origin.offset(x, floor, z), z >= 9 && z <= 12 ? stair : stone, Block.UPDATE_CLIENTS);
                for (int y = floor + 1; y <= 9; y++) {
                    level.setBlock(origin.offset(x, y, z), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
        }
    }

    private static void basin(ServerLevel level, BlockPos origin, Terrain terrain) {
        for (int x = -BAY_HALF_WIDTH; x <= BAY_HALF_WIDTH; x++) {
            for (int z = BAY_START; z <= BAY_END; z++) {
                boolean rim = Math.abs(x) == BAY_HALF_WIDTH || z == BAY_START || z == BAY_END;
                boolean dryBank = (terrain == Terrain.LAKE || terrain == Terrain.CHASM)
                        && (z < WATER_GAP_START || z > WATER_GAP_END);
                boolean launch = Math.abs(x) <= 2 && z >= 12 && z <= 15;
                int bottom = terrain == Terrain.SUBMERGED ? -2 : -7 - Math.floorMod(x + z, 4);
                int bankHeight = terrain == Terrain.CHASM && z > WATER_GAP_END ? -Math.min(z - WATER_GAP_END, 3) : -1;
                for (int y = -11; y <= 10; y++) {
                    var state = Blocks.AIR.defaultBlockState();
                    if (y <= bottom || rim && y <= 8 || dryBank && y == bankHeight
                            || terrain != Terrain.CHASM && launch && y == waterTop(terrain)) {
                        state = Blocks.STONE.defaultBlockState();
                    } else if (terrain != Terrain.CHASM && !dryBank && y <= waterTop(terrain)) {
                        state = Blocks.WATER.defaultBlockState();
                    }
                    level.setBlock(origin.offset(x, y, z), state, Block.UPDATE_CLIENTS);
                }
            }
        }
    }

    private record Yard(Session session, ServerPlayer owner, UUID realm) { }

    private record Paid(Yard yard, BlockPos origin, BlueprintConstruction.Quote quote, UUID id) {
        BlueprintConstruction.View view() { return yard.session().blueprints.project(yard.realm(), id); }
        String summary() {
            var current = view();
            return current.status() + " " + current.stage() + " " + current.completed() + "/" + current.total()
                    + " " + current.reasonKey();
        }
    }

    private static final class Witness {
        final Villager worker;
        final BlockPos origin;
        final Set<BlockPos> placements = new HashSet<>();
        final Set<BlockPos> scaffolds = new HashSet<>();
        final Set<BlockPos> wetScaffolds = new HashSet<>();
        Vec3 previous;
        double largestStep;
        double highestY;
        boolean crossedGap;
        boolean placed;
        long previousStroke = -1;

        Witness(Villager worker, BlockPos origin) {
            this.worker = worker;
            this.origin = origin;
            previous = worker.position();
            highestY = previous.y;
        }

        void sample(ServerLevel level) {
            Vec3 position = worker.position();
            largestStep = Math.max(largestStep, position.distanceTo(previous));
            highestY = Math.max(highestY, position.y);
            previous = position;
            int relativeZ = worker.blockPosition().getZ() - origin.getZ();
            crossedGap |= relativeZ >= WATER_GAP_START && relativeZ <= WATER_GAP_END;
            var cue = ProfessionActions.cue(worker);
            if (cue == null || cue.action() != ProfessionActions.Action.BUILD_PLACE) return;
            var site = cue.workSite().orElseThrow();
            if (cue.prop() == Items.SCAFFOLDING) {
                if (BuilderScaffolding.isScaffold(level.getBlockState(site))) {
                    scaffolds.add(site);
                    if (level.getFluidState(site).isSource() && inWater(level, site)) wetScaffolds.add(site);
                }
                return;
            }
            if (cue.startedAt() != previousStroke) {
                previousStroke = cue.startedAt();
                placements.add(site);
                placed = true;
            }
        }

        boolean authoredWork(Paid work) {
            return work.quote().blueprint().blocks().stream()
                    .anyMatch(cell -> placements.contains(work.origin().offset(cell.position())));
        }
    }
}
