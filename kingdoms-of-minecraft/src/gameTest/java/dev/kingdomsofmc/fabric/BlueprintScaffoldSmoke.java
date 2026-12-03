package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.medieval.world.BlueprintCatalog;
import dev.kingdomsofmc.fabric.medieval.world.BuilderScaffolding;
import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.fabric.territory.RealmStyle;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import dev.kingdomsofmc.fabric.villager.ProfessionActions;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashSet;
import java.util.List;
import java.util.stream.Collectors;

public final class BlueprintScaffoldSmoke {
    private static final String ARENA = "kingdoms_game_test:royal_castle_arena";
    private static final String DAY = "kingdoms_game_test:overworld_blueprint_working_day";

    @GameTest(structure = ARENA, environment = DAY, maxTicks = 36_000)
    public void oneBuilderReachesTheWatchtowerAndRemovesTemporaryScaffolds(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        var origin = test.absolutePos(new BlockPos(27, 12, 33));
        String design = "kingdomsofmc:watchtower";
        var blueprint = BlueprintCatalog.get(Identifier.parse(design), "plains");
        var bounds = blueprint.bounds();
        for (int x = bounds.minX() - 6; x <= bounds.maxX() + 6; x++) {
            for (int z = bounds.minZ() - 6; z <= bounds.maxZ() + 6; z++) {
                var floor = origin.offset(x, bounds.minY() - 1, z);
                level.setBlock(floor, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                for (int y = bounds.minY(); y <= bounds.maxY(); y++) {
                    level.setBlock(origin.offset(x, y, z), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
                if (x < bounds.minX() || x > bounds.maxX() || z < bounds.minZ() || z > bounds.maxZ()) {
                    level.setBlock(origin.offset(x, -1, z), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
        }
        var vanillaScaffold = origin.offset(bounds.maxX() + 4, 0, bounds.maxZ() + 4);
        level.setBlockAndUpdate(vanillaScaffold, Blocks.SCAFFOLDING.defaultBlockState());

        var owner = test.makeMockServerPlayerInLevel();
        var realm = owner.getUUID();
        owner.snapTo(Vec3.atBottomCenterOf(origin.offset(bounds.minX() - 5, 0, bounds.maxZ() + 5)));
        session.territories.found(level, realm, "Scaffold" + realm.toString().substring(0, 7), "Watchtower",
                TerritoryBounds.between(level.dimension().identifier(), origin.offset(-22, -7, -22),
                        origin.offset(22, 38, 22), false), RealmStyle.DEFAULT);
        test.runBeforeTestEnd(() -> {
            session.territories.removeRealm(realm);
            session.kingdoms.disband(realm);
            level.getServer().getPlayerList().remove(owner);
        });
        var first = test.spawn(EntityTypes.VILLAGER, new BlockPos(25, 12, 39));
        var second = test.spawn(EntityTypes.VILLAGER, new BlockPos(29, 12, 39));
        for (var worker : List.of(first, second)) {
            worker.setAge(0);
            var id = worker.getUUID();
            session.kingdoms.recruit(realm, id);
            session.roster.register(id, null, true);
            session.roster.assign(id, Role.BUILDER);
            session.territories.appoint(realm, realm, id, Rank.COPPER);
            session.loadBadge(worker);
            test.runBeforeTestEnd(worker::discard);
        }

        var construction = session.blueprints;
        var quote = construction.quote(session, owner, realm, design, "plains", origin, Rotation.NONE, true);
        test.assertTrue(quote.valid(), "The watchtower has a valid supply quote, issue " + quote.reasonKey());
        test.assertTrue(!quote.required().containsKey(Items.SCAFFOLDING), "Temporary access does not enter the material bill");
        quote.required().forEach((item, count) -> {
            int size = new ItemStack(item).getMaxStackSize();
            for (int left = count; left > 0; left -= size) {
                test.assertTrue(session.warehouse.deposit(realm, new ItemStack(item, Math.min(left, size))),
                        "The warehouse accepts required materials");
            }
        });
        for (int i = 0; i < 3; i++) {
            test.assertTrue(session.warehouse.deposit(realm, new ItemStack(Items.BREAD, 64)), "The warehouse accepts food");
        }
        var job = construction.start(session, owner, realm, design, "plains", origin, Rotation.NONE, true);
        var assigned = construction.projects(realm).stream().filter(project -> project.id().equals(job))
                .findFirst().orElseThrow().builders();
        test.assertValueEqual(assigned.size(), 1, "One builder is assigned to the watchtower");

        var witnessed = new HashSet<BlockPos>();
        var climbed = new boolean[1];
        test.onEachTick(() -> {
            var crew = construction.project(realm, job).builders();
            test.assertTrue(crew.size() <= 1, "Only one worker can build the watchtower at a time");
            for (var actor : List.of(first, second)) {
                var cue = ProfessionActions.cue(actor);
                if (cue != null && cue.action() == ProfessionActions.Action.BUILD_PLACE
                        && cue.prop() == Items.SCAFFOLDING && cue.target() != null
                        && BuilderScaffolding.isScaffold(level.getBlockState(cue.target()))) {
                    test.assertTrue(crew.contains(actor.getUUID()), "Only the currently assigned worker builds this scaffold");
                    witnessed.add(cue.target());
                    test.assertTrue(actor.getMainHandItem().isEmpty() && actor.getOffhandItem().isEmpty(),
                            "An access segment is shown as a prop without issuing an item");
                }
                var feet = actor.blockPosition();
                if (feet.getY() >= origin.getY() + 4 && (BuilderScaffolding.isScaffold(level.getBlockState(feet))
                        || BuilderScaffolding.isScaffold(level.getBlockState(feet.below())))) climbed[0] = true;
            }
        });
        test.startSequence().thenWaitUntil(() -> {
            var view = construction.projects(realm).stream().filter(project -> project.id().equals(job)).findFirst().orElseThrow();
            test.assertTrue(view.status() == BlueprintConstruction.Status.COMPLETE,
                    "One worker completes the paid high work using physical access, actual " + view.status() + " "
                            + view.completed() + "/" + view.total() + " " + view.reasonKey() + ", scaffold cells "
                            + witnessed.size() + ", crew " + first.blockPosition() + " / " + second.blockPosition());
            test.assertTrue(view.stock().isEmpty(), "Exactly the original bill is consumed");
            test.assertTrue(witnessed.size() >= 3 && climbed[0], "The builder places and ascends a temporary scaffold");
            test.assertTrue(witnessed.stream().noneMatch(pos -> BuilderScaffolding.isScaffold(level.getBlockState(pos))),
                    "Completion removes each witnessed temporary segment");
            test.assertTrue(List.of(first, second).stream().allMatch(actor -> actor.isAlive()
                            && actor.getHealth() == actor.getMaxHealth()),
                    "The builder and the other nearby villager remain healthy");
            test.assertValueEqual(session.warehouse.count(realm, Items.SCAFFOLDING), 0,
                    "Temporary access neither spends nor returns scaffold items");
            test.assertTrue(level.getBlockState(vanillaScaffold).is(Blocks.SCAFFOLDING),
                    "Unrelated vanilla scaffold is left intact");
        }).thenSucceed();
    }

    @GameTest(structure = ARENA, environment = DAY, maxTicks = 3_500)
    public void scaffoldProvidesRealAccessToCastleRoof(GameTestHelper test) {
        assertHighWorkAccess(test, "castle", new BlockPos(12, 26, -13), new BlockPos(12, 0, -11));
    }

    @GameTest(structure = ARENA, environment = DAY, maxTicks = 3_500)
    public void scaffoldProvidesRealAccessToWallBattlement(GameTestHelper test) {
        assertHighWorkAccess(test, "wall", new BlockPos(-1, 15, 0), new BlockPos(-1, 0, 2));
    }

    @GameTest(structure = ARENA, environment = DAY, maxTicks = 3_500)
    public void scaffoldProvidesRealAccessToTerraceRoof(GameTestHelper test) {
        assertHighWorkAccess(test, "house_terrace", new BlockPos(1, 16, -16), new BlockPos(1, 0, -18));
    }

    @GameTest(structure = ARENA, environment = DAY, maxTicks = 3_500)
    public void builderReachesTheTargetAfterTheScaffoldRouteBreaks(GameTestHelper test) {
        var level = test.getLevel();
        var ground = test.absolutePos(new BlockPos(28, 12, 32));
        var work = ground.south().above(8);
        var firstShaft = ground.above();
        var secondShaft = ground.east(2).south().above();
        for (int x = -4; x <= 7; x++) {
            for (int z = -4; z <= 6; z++) {
                var floor = ground.offset(x, 0, z);
                level.setBlock(floor, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                for (int y = 1; y <= 10; y++) {
                    level.setBlock(floor.above(y), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
        }
        var worker = EntityTypes.VILLAGER.create(level, EntitySpawnReason.COMMAND);
        if (worker == null) throw test.assertionException("Could not create a builder");
        worker.snapTo(Vec3.atBottomCenterOf(ground.north().above()));
        worker.setAge(0);
        test.assertTrue(level.addFreshEntity(worker), "The builder starts on the prepared ground by the first shaft");
        test.runBeforeTestEnd(worker::discard);
        var access = new BuilderScaffoldAccess();
        var owned = new HashSet<BlockPos>();
        for (int y = 0; y < 5; y++) {
            var segment = firstShaft.above(y);
            level.setBlockAndUpdate(segment, BuilderScaffolding.state());
            owned.add(segment);
        }
        var breakAt = firstShaft.above(4);
        var broken = new boolean[1];
        var largestStep = new double[1];
        var previous = new Vec3[]{worker.position()};
        var placements = new int[1];
        test.runBeforeTestEnd(() -> {
            for (var pos : owned) {
                if (BuilderScaffolding.isScaffold(level.getBlockState(pos))) {
                    level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
                }
            }
        });
        test.onEachTick(() -> {
            Vec3 next = worker.position();
            largestStep[0] = Math.max(largestStep[0], previous[0].distanceTo(next));
            previous[0] = next;
            var workers = List.of(worker);
            access.tickMotion(level, workers, owned);
            if (!broken[0] && shaftAt(worker.blockPosition(), firstShaft) && worker.getY() > ground.getY() + 2
                    && !worker.getBoundingBox().intersects(new AABB(breakAt))) {
                test.assertTrue(level.destroyBlock(breakAt, false), "A real scaffold segment is broken during ascent");
                level.setBlockAndUpdate(breakAt, Blocks.OBSIDIAN.defaultBlockState());
                broken[0] = true;
            }
            if (!BlueprintConstruction.canWorkAt(worker, work)) {
                access.tryReach(level, workers, work, owned,
                        pos -> shaftAt(pos, broken[0] ? secondShaft : firstShaft),
                        level.getGameTime(), () -> placements[0]++);
            }
        });
        test.startSequence().thenWaitUntil(() -> {
            test.assertTrue(broken[0], "The builder really climbs before their scaffold route breaks, at " + worker.position());
            test.assertTrue(BlueprintConstruction.canWorkAt(worker, work) && BuilderScaffoldAccess.onPlatform(worker),
                    "The builder reaches the elevated position on a valid replacement route, at "
                            + worker.position() + ", placed " + owned);
        }).thenExecute(() -> {
            test.assertTrue(largestStep[0] < 1.1D, "The builder reaches the position without a teleport");
            test.assertTrue(worker.isAlive() && worker.getHealth() == worker.getMaxHealth(),
                    "The builder remains healthy after changing routes");
            test.assertTrue(level.getBlockState(breakAt).is(Blocks.OBSIDIAN)
                            && owned.stream().anyMatch(pos -> shaftAt(pos, secondShaft)),
                    "The second shaft is used without replacing the obstruction in the first");
            test.assertTrue(placements[0] <= 14, "Recovery does not repeatedly rebuild access, placed " + placements[0]);
        }).thenSucceed();
    }

    @GameTest(structure = ARENA, environment = DAY, maxTicks = 2_200)
    public void rescueUsesItsOwnLadderBackingAndRecoversFromABrokenRung(GameTestHelper test) {
        var level = test.getLevel();
        BlockPos base = test.absolutePos(new BlockPos(27, 12, 33));
        for (int x = -4; x <= 4; x++) {
            for (int z = -4; z <= 4; z++) {
                level.setBlock(base.offset(x, -1, z), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                for (int y = 0; y <= 8; y++) {
                    level.setBlock(base.offset(x, y, z), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
        }
        BlockPos rim = base.east().above(5);
        for (int x = 0; x <= 3; x++) {
            for (int z = -2; z <= 2; z++) {
                level.setBlockAndUpdate(rim.offset(x, -1, z), Blocks.STONE.defaultBlockState());
            }
        }
        var worker = EntityTypes.VILLAGER.create(level, EntitySpawnReason.COMMAND);
        if (worker == null) throw test.assertionException("Could not create the builder at the bottom");
        worker.snapTo(Vec3.atBottomCenterOf(base));
        worker.setAge(0);
        test.assertTrue(level.addFreshEntity(worker), "The builder starts on the actual pit floor");
        var owned = new HashSet<BlockPos>();
        var rescue = new BuilderRescue();
        var work = rim.east();
        java.util.function.Predicate<BlockPos> permitted = pos -> Math.abs(pos.getX() - base.getX()) <= 2
                && Math.abs(pos.getZ() - base.getZ()) <= 2 && pos.getY() >= base.getY()
                && pos.getY() < rim.getY();
        var sawBacking = new boolean[1];
        var climbed = new boolean[1];
        var broken = new BlockPos[1];
        var landed = new boolean[1];
        var conflictingOrders = new int[1];
        var previous = new Vec3[]{worker.position()};
        var largestStep = new double[1];
        var largestFrom = new Vec3[1];
        var largestTo = new Vec3[1];
        var firstInjury = new Vec3[1];
        test.runBeforeTestEnd(() -> {
            worker.discard();
            for (var pos : owned) {
                if (BuilderRescue.isTemporary(level.getBlockState(pos))) {
                    level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
                }
            }
        });
        test.onEachTick(() -> {
            Vec3 position = worker.position();
            double step = previous[0].distanceTo(position);
            if (!landed[0] && step > largestStep[0]) {
                largestStep[0] = step;
                largestFrom[0] = previous[0];
                largestTo[0] = position;
            }
            if (!landed[0] && firstInjury[0] == null && worker.getHealth() < worker.getMaxHealth()) firstInjury[0] = position;
            previous[0] = position;
            sawBacking[0] |= owned.stream().anyMatch(pos -> BuilderRescue.isTemporary(level.getBlockState(pos))
                    && !BuilderRescue.isLadder(level.getBlockState(pos)));
            BlockPos feet = worker.blockPosition();
            climbed[0] |= worker.onClimbable() && feet.getY() >= base.getY() + 1
                    && BuilderRescue.isLadder(level.getBlockState(feet));
            if (broken[0] == null && climbed[0] && !landed[0]) {
                var next = owned.stream().filter(pos -> shaftAt(pos, feet.above())
                                && BuilderRescue.isLadder(level.getBlockState(pos)))
                        .max(java.util.Comparator.comparingInt(BlockPos::getY)).orElse(null);
                if (next != null) {
                    test.assertTrue(level.destroyBlock(next, false), "The fixture breaks a real rung ahead of the climber");
                    broken[0] = next;
                }
            }
            long now = level.getGameTime();
            if (rescue.controls(worker)) {
                if (worker.onClimbable()) {
                    var competing = base.west(3);
                    worker.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(competing, .75F, 0));
                    worker.getMoveControl().setWantedPosition(competing.getX() + .5D, competing.getY(),
                            competing.getZ() + .5D, .75D);
                    conflictingOrders[0]++;
                }
                rescue.tickMotion(level, worker, owned, permitted, now, () -> {});
            } else {
                if (!landed[0] && worker.onGround() && feet.getY() == rim.getY()
                        && feet.getX() >= rim.getX() && feet.getX() <= rim.getX() + 3
                        && Math.abs(feet.getZ() - rim.getZ()) <= 2) {
                    landed[0] = true;
                    worker.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
                    worker.getNavigation().stop();
                }
                if (landed[0]) rescue.cleanup(level, owned, now);
                else rescue.tryReach(level, worker, work, owned, permitted, now, () -> {});
            }
        });
        test.startSequence().thenWaitUntil(() -> {
            test.assertTrue(landed[0] && owned.isEmpty(),
                    "The builder reaches the permanent rim and tidies the rescue blocks: at " + worker.position()
                            + ", installed " + owned.size() + ", broken " + broken[0]);
            test.assertTrue(sawBacking[0] && climbed[0] && broken[0] != null,
                    "The builder installs backing and physically climbs a ladder with a deliberately broken rung");
            test.assertTrue(conflictingOrders[0] > 3, "Competing ordinary movement orders were present during the climb");
            test.assertTrue(largestStep[0] < 1.1D && firstInjury[0] == null && worker.getHealth() == worker.getMaxHealth(),
                    "The ladder rescue preserves health and uses bounded motion: largest step " + largestStep[0]
                            + " from " + largestFrom[0] + " to " + largestTo[0]
                            + ", health " + worker.getHealth() + ", injury " + firstInjury[0]);
            test.assertTrue(level.getBlockState(rim.below()).is(Blocks.STONE), "The permanent landing stays intact");
        }).thenSucceed();
    }

    @GameTest(structure = ARENA, environment = DAY, maxTicks = 1_200)
    public void borrowedScaffoldWaitsForItsColumnAndTransfersNoOwnership(GameTestHelper test) {
        var level = test.getLevel();
        BlockPos ground = test.absolutePos(new BlockPos(28, 12, 33));
        BlockPos base = ground.above();
        BlockPos work = ground.south().above(8);
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) {
                level.setBlock(ground.offset(x, 0, z), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                for (int y = 1; y <= 10; y++) {
                    level.setBlock(ground.offset(x, y, z), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
        }
        var foreign = new HashSet<BlockPos>();
        for (int y = 0; y <= 4; y++) {
            BlockPos segment = base.above(y);
            level.setBlockAndUpdate(segment, BuilderScaffolding.state());
            foreign.add(segment);
        }
        var worker = EntityTypes.VILLAGER.create(level, EntitySpawnReason.COMMAND);
        if (worker == null) throw test.assertionException("Could not create the builder borrowing a scaffold");
        worker.snapTo(Vec3.atBottomCenterOf(base.north()));
        worker.setAge(0);
        test.assertTrue(level.addFreshEntity(worker), "The second site's builder starts beside the scaffold");
        var access = new BuilderScaffoldAccess();
        var owned = new HashSet<BlockPos>();
        var released = new boolean[1];
        var leasedBeforeRelease = new boolean[1];
        var placed = new int[1];
        var workers = List.of(worker);
        test.runBeforeTestEnd(() -> {
            worker.discard();
            for (var pos : foreign) level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        });
        test.onEachTick(() -> {
            access.tickMotion(level, workers, owned, foreign);
            if (!BlueprintConstruction.canWorkAt(worker, work)) {
                access.tryReach(level, workers, work, owned, foreign,
                        pos -> released[0] || pos.getX() != base.getX() || pos.getZ() != base.getZ(),
                        pos -> false, level.getGameTime(), false, true, () -> placed[0]++);
            }
            leasedBeforeRelease[0] |= !released[0] && access.controlling(worker);
        });
        test.startSequence().thenExecuteAfter(60, () -> {
            test.assertTrue(!leasedBeforeRelease[0] && worker.getY() <= base.getY() + .1D,
                    "A scaffold cannot be leased from a project that still reserves its column");
            released[0] = true;
        }).thenWaitUntil(() -> {
            test.assertTrue(BlueprintConstruction.canWorkAt(worker, work) && BuilderScaffoldAccess.onPlatform(worker),
                    "The waiting builder climbs the newly available existing scaffold at " + worker.position());
            test.assertTrue(owned.isEmpty() && placed[0] == 0 && foreign.size() == 5
                            && foreign.stream().allMatch(pos -> BuilderScaffolding.isScaffold(level.getBlockState(pos))),
                    "Borrowing preserves the first site's blocks and ownership without new placements");
        }).thenSucceed();
    }

    private static boolean shaftAt(BlockPos pos, BlockPos shaft) {
        return pos.getX() == shaft.getX() && pos.getZ() == shaft.getZ() && pos.getY() >= shaft.getY();
    }

    private static void assertHighWorkAccess(GameTestHelper test, String design, BlockPos work, BlockPos approach) {
        var level = test.getLevel();
        var blueprint = BlueprintCatalog.get(Identifier.fromNamespaceAndPath("kingdomsofmc", design), "plains");
        var origin = test.absolutePos(new BlockPos(26, 12, 32)).subtract(approach);
        var workSite = origin.offset(work);
        var nearby = blueprint.blocks().stream().filter(cell -> cell.position().getY() >= 0
                && Math.abs(cell.position().getX() - approach.getX()) <= 7
                && Math.abs(cell.position().getZ() - approach.getZ()) <= 7).toList();
        test.assertTrue(nearby.stream().anyMatch(cell -> cell.position().equals(work)),
                "The elevated work cell comes from the original architectural plan");
        for (int dx = -7; dx <= 7; dx++) {
            for (int dz = -7; dz <= 7; dz++) {
                BlockPos ground = origin.offset(approach).offset(dx, 0, dz);
                level.setBlock(ground, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                for (int y = 1; y <= work.getY() + 2; y++) {
                    level.setBlock(ground.above(y), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
        }
        for (var cell : nearby) {
            if (!cell.position().equals(work)) {
                level.setBlock(origin.offset(cell.position()), cell.state(), Block.UPDATE_KNOWN_SHAPE);
            }
        }
        var unavailable = nearby.stream().map(cell -> origin.offset(cell.position())).collect(Collectors.toSet());
        var worker = test.spawn(EntityTypes.VILLAGER, new BlockPos(26, 13, 32));
        worker.setAge(0);
        var access = new BuilderScaffoldAccess();
        var owned = new HashSet<BlockPos>();
        List<Villager> workers = List.of(worker);
        test.runBeforeTestEnd(() -> {
            worker.discard();
            for (var pos : owned) {
                if (BuilderScaffolding.isScaffold(level.getBlockState(pos))) {
                    level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
                }
            }
        });
        test.onEachTick(() -> {
            access.tickMotion(level, workers, owned);
            if (!BlueprintConstruction.canWorkAt(worker, workSite)) {
                access.tryReach(level, workers, workSite, owned, pos -> !unavailable.contains(pos), level.getGameTime(), () -> {});
            }
        });
        test.startSequence().thenWaitUntil(() -> {
            test.assertTrue(owned.size() >= 5 && BuilderScaffoldAccess.onPlatform(worker)
                            && BlueprintConstruction.canWorkAt(worker, workSite),
                    "A real scaffold reaches the authored cell for " + design + ", built " + owned.size()
                            + " and worker at " + worker.blockPosition());
            test.assertTrue(level.getBlockState(workSite).isAir() && !owned.contains(workSite),
                    "Temporary access leaves the actual planned block cell free");
        }).thenSucceed();
    }
}
