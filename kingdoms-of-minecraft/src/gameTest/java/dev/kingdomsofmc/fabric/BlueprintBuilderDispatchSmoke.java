package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.medieval.world.Blueprint;
import dev.kingdomsofmc.fabric.medieval.world.BlueprintCatalog;
import dev.kingdomsofmc.fabric.medieval.world.BlueprintPlan;
import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.fabric.territory.RealmStyle;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import dev.kingdomsofmc.fabric.villager.ProfessionActions;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class BlueprintBuilderDispatchSmoke {
    private static final String ARENA = "kingdoms_game_test:royal_castle_arena";
    private static final String DAY = "kingdoms_game_test:overworld_blueprint_working_day";
    private static final String WORKSHOP = "kingdomsofmc:fletcher";

    @GameTest(structure = ARENA, environment = DAY, maxTicks = 12_000)
    public void oneDistantBuilderCompletesThePaidJobWithoutAnAssignedBed(GameTestHelper test) {
        Blueprint blueprint = BlueprintCatalog.get(Identifier.parse(WORKSHOP), "plains");
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        BlockPos localOrigin = new BlockPos(46, 12, 33);
        BlockPos origin = test.absolutePos(localOrigin);
        for (int x = 1; x < 55; x++) {
            for (int z = 20; z <= 46; z++) {
                level.setBlock(test.absolutePos(new BlockPos(x, 11, z)), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        ServerPlayer owner = test.makeMockServerPlayerInLevel();
        UUID realm = owner.getUUID();
        owner.snapTo(Vec3.atBottomCenterOf(origin.south(8)));
        session.territories.found(level, realm, "Travel" + realm.toString().substring(0, 7), "Builder travel",
                TerritoryBounds.between(level.dimension().identifier(), test.absolutePos(new BlockPos(1, 11, 20)),
                        test.absolutePos(new BlockPos(54, 30, 46)), false), RealmStyle.DEFAULT);
        test.runBeforeTestEnd(() -> {
            session.territories.removeRealm(realm);
            session.kingdoms.disband(realm);
            level.getServer().getPlayerList().remove(owner);
        });
        Villager first = builder(test, session, owner, new BlockPos(2, 12, 32));
        Villager second = builder(test, session, owner, new BlockPos(4, 12, 36));
        test.assertTrue(!session.settlements.hasAssignedHome(first) && !session.settlements.hasAssignedHome(second),
                "Both enrolled builders currently have no assigned bed");
        int oldBoundary = origin.getX() + blueprint.bounds().minX() - 32;
        test.assertTrue(first.getX() < oldBoundary && second.getX() < oldBoundary,
                "Both loaded builders begin beyond the old project search envelope");
        BlockPos obstruction = origin.offset(blueprint.blocks().stream()
                .filter(cell -> cell.position().getY() == 0 && cell.state().is(Blocks.COBBLESTONE))
                .findFirst().orElseThrow().position());
        level.setBlockAndUpdate(obstruction, Blocks.PURPUR_BLOCK.defaultBlockState());

        var construction = session.blueprints;
        var quote = construction.quote(session, owner, realm, WORKSHOP, "plains", origin, Rotation.NONE, true);
        test.assertTrue(quote.valid() && quote.grading() >= 1, "The workspace accepts real obstructions");
        stock(session, realm, quote.required());
        stock(session, realm, Map.of(Items.BREAD, 64));
        UUID job = construction.start(session, owner, realm, WORKSHOP, "plains", origin, Rotation.NONE, true);
        List<UUID> assigned = view(construction, realm, job).builders();
        test.assertTrue(assigned.size() == 1 && Set.of(first.getUUID(), second.getUUID()).contains(assigned.getFirst()),
                "Exactly one of the two available builders is assigned");
        Set<UUID> placed = new HashSet<>();
        var lastStrokes = new HashMap<UUID, Long>();
        var lastEyes = new HashMap<UUID, Vec3>();
        var blueprintCells = new HashMap<BlockPos, Item>();
        for (var step : BlueprintPlan.compute(blueprint).steps()) {
            for (var cell : step.cells()) {
                blueprintCells.put(origin.offset(cell.offset()), BlueprintPlan.placementItem(cell.state()));
            }
        }
        var cleared = new boolean[1];
        var progressBeforePause = new int[1];
        test.onEachTick(() -> {
            for (var worker : List.of(first, second)) {
                Vec3 eye = worker.getEyePosition();
                Vec3 previousEye = lastEyes.put(worker.getUUID(), eye);
                var cue = ProfessionActions.cue(worker);
                if (cue == null || (cue.action() != ProfessionActions.Action.BUILD_PLACE
                        && cue.action() != ProfessionActions.Action.BUILD_CLEAR)) continue;
                if (Long.valueOf(cue.startedAt()).equals(lastStrokes.put(worker.getUUID(), cue.startedAt()))) continue;
                BlockPos target = cue.workSite().orElseThrow();
                Vec3 center = Vec3.atCenterOf(target);
                // Test callbacks straddle the server's end-of-tick work and the following entity tick.
                test.assertTrue(eye.distanceTo(center) <= 3.001
                                || previousEye != null && previousEye.distanceTo(center) <= 3.001,
                        "The worker is within three blocks on the tick around a new stroke");
                test.assertTrue(worker.getMainHandItem().isEmpty() && worker.getOffhandItem().isEmpty(),
                        "A role prop is never part of the worker's actual held equipment");
                if (cue.action() == ProfessionActions.Action.BUILD_PLACE) {
                    Item authored = blueprintCells.get(target);
                    if (authored != null) placed.add(worker.getUUID());
                    test.assertValueEqual(cue.prop(), authored == null ? Items.SCAFFOLDING : authored,
                            "A placement stroke displays either the authored item or temporary scaffold");
                } else if (target.equals(obstruction)) {
                    cleared[0] = true;
                    test.assertValueEqual(cue.prop(), Items.IRON_PICKAXE,
                            "A stone obstruction displays a pickaxe while clearing");
                }
            }
        });
        test.startSequence().thenWaitUntil(() -> {
            var view = view(construction, realm, job);
            test.assertTrue(view.status() != BlueprintConstruction.Status.COMPLETE && placed.equals(Set.copyOf(assigned))
                            && assigned.equals(view.builders()) && cleared[0],
                    "The assigned builder walks to the paid job, clears it and places blocks (status " + view.status()
                            + ", progress " + view.completed() + ", reason " + view.reasonKey() + ")");
        }).thenExecute(() -> {
            progressBeforePause[0] = view(construction, realm, job).completed();
            test.assertTrue(construction.action(session, owner, realm, job, BlueprintConstruction.Action.PAUSE),
                    "Pause the active project after seeing its builder at work");
        }).thenExecuteAfter(45, () -> {
            test.assertValueEqual(view(construction, realm, job).completed(), progressBeforePause[0],
                    "Paused construction cannot place new blocks");
            test.assertTrue(construction.action(session, owner, realm, job, BlueprintConstruction.Action.RESUME),
                    "Resume the existing material reservation");
        }).thenWaitUntil(() -> {
            var view = view(construction, realm, job);
            test.assertTrue(view.status() == BlueprintConstruction.Status.COMPLETE,
                    "The paid workshop finishes after interruption (status " + view.status() + ", completed "
                            + view.completed() + "/" + view.total() + ", reason " + view.reasonKey() + ")");
        }).thenExecute(() -> {
            var view = view(construction, realm, job);
            test.assertTrue(view.completed() == view.total() && view.stock().isEmpty()
                            && level.getBlockState(obstruction).is(Blocks.COBBLESTONE),
                    "The final block matches the design and escrow is exhausted exactly once");
            test.assertValueEqual(session.warehouse.count(realm, Items.PURPUR_BLOCK), 1,
                    "One recovered obstruction is added to the warehouse");
        }).thenSucceed();
    }

    @GameTest(structure = ARENA, environment = DAY, maxTicks = 12_000)
    public void anInitiallyBlockedRouteReportsItsCauseAndResumesThePaidWork(GameTestHelper test) {
        Blueprint blueprint = BlueprintCatalog.get(Identifier.parse(WORKSHOP), "plains");
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        BlockPos origin = test.absolutePos(new BlockPos(42, 12, 33));
        BlockPos cage = new BlockPos(18, 12, 33);
        for (int x = 10; x <= 52; x++) {
            for (int z = 22; z <= 45; z++) {
                level.setBlock(test.absolutePos(new BlockPos(x, 11, z)), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                for (int dy = 0; dy <= 1; dy++) {
                    level.setBlockAndUpdate(test.absolutePos(cage.offset(dx, dy, dz)), Blocks.GLASS.defaultBlockState());
                }
            }
        }
        ServerPlayer owner = test.makeMockServerPlayerInLevel();
        UUID realm = owner.getUUID();
        owner.snapTo(Vec3.atBottomCenterOf(origin.south(8)));
        session.territories.found(level, realm, "Access" + realm.toString().substring(0, 7), "Builder access",
                TerritoryBounds.between(level.dimension().identifier(), test.absolutePos(new BlockPos(10, 11, 22)),
                        test.absolutePos(new BlockPos(52, 30, 45)), false), RealmStyle.DEFAULT);
        test.runBeforeTestEnd(() -> {
            session.territories.removeRealm(realm);
            session.kingdoms.disband(realm);
            level.getServer().getPlayerList().remove(owner);
        });
        Villager worker = builder(test, session, owner, cage);
        BlockPos obstruction = origin.offset(blueprint.blocks().stream()
                .filter(cell -> cell.position().getY() == 0 && cell.state().is(Blocks.COBBLESTONE))
                .findFirst().orElseThrow().position());
        level.setBlockAndUpdate(obstruction, Blocks.PURPUR_BLOCK.defaultBlockState());
        var construction = session.blueprints;
        var quote = construction.quote(session, owner, realm, WORKSHOP, "plains", origin, Rotation.NONE, true);
        test.assertTrue(quote.valid(), "The workshop survey succeeds while the builder's route is closed");
        stock(session, realm, quote.required());
        stock(session, realm, Map.of(Items.BREAD, 64));
        UUID job = construction.start(session, owner, realm, WORKSHOP, "plains", origin, Rotation.NONE, true);
        var paid = view(construction, realm, job).stock();
        test.startSequence().thenWaitUntil(() -> {
            var current = view(construction, realm, job);
            test.assertTrue(current.status() == BlueprintConstruction.Status.BLOCKED
                            && "kingdomsofmc.blueprint.issue.builder_access".equals(current.reasonKey())
                            && current.completed() == 0,
                    "An unreachable first obstacle reports a blocked route, actual " + current.status() + " " + current.reasonKey());
            test.assertValueEqual(current.stock(), paid, "Travel failures preserve all prepaid materials");
            test.assertValueEqual(current.builders(), List.of(worker.getUUID()), "The project retains its own worker while retrying");
        }).thenExecute(() -> {
            level.setBlockAndUpdate(test.absolutePos(cage.east()), Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(test.absolutePos(cage.east().above()), Blocks.AIR.defaultBlockState());
        }).thenWaitUntil(() -> {
            var current = view(construction, realm, job);
            test.assertTrue(current.status() == BlueprintConstruction.Status.COMPLETE && current.completed() == current.total(),
                    "Opening the route resumes and finishes without a second confirmation, actual "
                            + current.status() + " " + current.completed() + "/" + current.total());
            test.assertTrue(current.stock().isEmpty() && level.getBlockState(obstruction).is(Blocks.COBBLESTONE)
                            && session.warehouse.count(realm, Items.PURPUR_BLOCK) == 1,
                    "The builder spends escrow once and salvages the original obstruction");
        }).thenSucceed();
    }

    @GameTest(structure = ARENA, environment = DAY, maxTicks = 12_000)
    public void oneBuilderBypassesOccupiedTilesAndCompletesAmongFiftyMobs(GameTestHelper test) {
        var yard = paidYard(test);
        var level = test.getLevel();
        var first = builder(test, yard.session(), yard.owner(), new BlockPos(24, 12, 36));
        var second = builder(test, yard.session(), yard.owner(), new BlockPos(34, 12, 36));
        var firstPhase = yard.quote().plan().steps().getFirst().phase();
        var foundation = yard.quote().plan().steps().stream().takeWhile(step -> step.phase() == firstPhase)
                .flatMap(step -> step.cells().stream()).map(cell -> yard.origin().offset(cell.offset())).toList();
        test.assertTrue(foundation.size() > 32, "The fixture has reachable same-phase alternatives beyond the old scan window");
        var occupied = foundation.subList(0, 32);
        // Armor stands are physical, non-pushable occupants. The 50 animals remain present when the path opens.
        var blockers = new ArrayList<Entity>();
        for (BlockPos pos : occupied) {
            var blocker = EntityTypes.ARMOR_STAND.create(level, EntitySpawnReason.COMMAND);
            if (blocker == null) throw test.assertionException("Could not create a physical blocker");
            blocker.snapTo(Vec3.atBottomCenterOf(pos));
            blocker.setNoGravity(true);
            test.assertTrue(level.addFreshEntity(blocker), "The expected world cell receives its blocker");
            blockers.add(blocker);
        }
        var crowd = new ArrayList<Entity>();
        for (int index = 0; index < 50; index++) {
            int x = 20 + index % 10 * 2;
            int z = 38 + index / 10 * 2;
            var animal = EntityTypes.PIG.create(level, EntitySpawnReason.COMMAND);
            if (animal == null) throw test.assertionException("Could not create a crowd animal");
            animal.snapTo(Vec3.atBottomCenterOf(test.absolutePos(new BlockPos(x, 12, z))));
            animal.setNoAi(true);
            test.assertTrue(level.addFreshEntity(animal), "An animal joins the construction-site crowd");
            crowd.add(animal);
        }
        test.runBeforeTestEnd(() -> {
            blockers.forEach(Entity::discard);
            crowd.forEach(Entity::discard);
        });
        UUID job = yard.start();
        var assigned = yard.view(job).builders();
        test.assertTrue(assigned.size() == 1 && Set.of(first.getUUID(), second.getUUID()).contains(assigned.getFirst()),
                "Crowds do not cause the scheduler to assign a second worker");
        var worked = new HashSet<UUID>();
        test.onEachTick(() -> {
            for (var worker : List.of(first, second)) {
                var cue = ProfessionActions.cue(worker);
                if (cue != null && cue.action() == ProfessionActions.Action.BUILD_PLACE && cue.prop() != Items.SCAFFOLDING) {
                    worked.add(worker.getUUID());
                }
            }
        });
        test.startSequence().thenWaitUntil(() -> {
            var current = yard.view(job);
            for (int index = 0; index < occupied.size(); index++) {
                BlockPos pos = occupied.get(index);
                Entity blocker = blockers.get(index);
                test.assertTrue(blocker.isAlive() && blocker.getBoundingBox().intersects(new AABB(pos)),
                        "The blocker still physically occupies its original work cell at " + pos);
                test.assertTrue(level.getBlockState(pos).isAir(),
                        "Construction cannot place through the physical occupant at " + pos);
            }
            test.assertTrue(current.completed() >= 4 && assigned.equals(current.builders()),
                    "Physical occupants must not stall all later work in the same phase, actual "
                            + current.completed() + "/" + current.total() + " " + current.reasonKey());
        }).thenExecute(() -> blockers.forEach(Entity::discard)).thenWaitUntil(() -> {
            var current = yard.view(job);
            test.assertTrue(current.status() == BlueprintConstruction.Status.COMPLETE,
                    "The original paid job automatically revisits the skipped tiles and finishes, actual "
                            + current.completed() + "/" + current.total() + " " + current.reasonKey());
        }).thenExecute(() -> {
            test.assertTrue(crowd.stream().allMatch(Entity::isAlive) && worked.equals(Set.copyOf(assigned)),
                    "Only the assigned builder placed authored blocks, with all 50 animals still alive");
            test.assertTrue(occupied.stream().noneMatch(pos -> level.getBlockState(pos).isAir()) && yard.view(job).stock().isEmpty(),
                    "Every skipped tile was revisited, with no second material reserve");
        }).thenSucceed();
    }

    @GameTest(structure = ARENA, environment = DAY, maxTicks = 12_000)
    public void assignedBuilderReturnsWhileTheSecondBuilderHandlesAnIndependentJob(GameTestHelper test) {
        var yard = paidYard(test);
        var level = test.getLevel();
        var first = builder(test, yard.session(), yard.owner(), new BlockPos(24, 12, 34));
        var second = builder(test, yard.session(), yard.owner(), new BlockPos(34, 12, 32));
        var checkpoint = new CompoundTag[1];
        UUID job = yard.start();
        var assigned = yard.view(job).builders();
        test.assertValueEqual(assigned.size(), 1, "The first project mobilizes exactly one builder");
        Villager worker = assigned.contains(first.getUUID()) ? first : second;
        Villager other = worker == first ? second : first;
        var otherSite = yard.origin().west(17);
        clearYard(level, BlueprintCatalog.get(Identifier.parse(WORKSHOP), "plains"), otherSite);
        var otherQuote = yard.session().blueprints.quote(yard.session(), yard.owner(), yard.realm(),
                WORKSHOP, "plains", otherSite, Rotation.NONE, true);
        test.assertTrue(otherQuote.valid() && otherQuote.grading() == 0, "The second project has its own clear pad");
        stock(yard.session(), yard.realm(), otherQuote.required());
        var otherJob = new UUID[1];
        var saved = new BlueprintConstruction.View[1];
        test.startSequence().thenWaitUntil(() -> test.assertTrue(yard.view(job).completed() >= 4,
                "The assigned builder must spend some of the reserve before unloading"))
                .thenExecute(() -> {
                    saved[0] = yard.view(job);
                    var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
                    worker.saveWithoutId(output);
                    checkpoint[0] = output.buildResult();
                    worker.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
                    test.assertTrue(level.getEntity(worker.getUUID()) == null,
                            "The original worker really became absent during chunk-style unload");
                    otherJob[0] = yard.session().blueprints.start(yard.session(), yard.owner(), yard.realm(),
                            WORKSHOP, "plains", otherSite, Rotation.NONE, true);
                    test.assertValueEqual(yard.view(otherJob[0]).builders(), List.of(other.getUUID()),
                            "The second worker receives the independent project");
                }).thenExecuteAfter(340, () -> {
                    var current = yard.view(job);
                    test.assertValueEqual(current.builders(), saved[0].builders(),
                            "The original worker stays assigned while its entity is absent");
                    test.assertValueEqual(current.completed(), saved[0].completed(), "The live job keeps its progress");
                    test.assertValueEqual(current.stock(), saved[0].stock(), "An absent worker must not spend escrow");
                    test.assertTrue(yard.view(otherJob[0]).completed() > 0, "The second worker builds while the first is absent");
                    try {
                        var restored = view(BlueprintConstruction.load(yard.session().blueprints.encode()), yard.realm(), job);
                        test.assertValueEqual(restored.builders(), saved[0].builders(), "Disk data keeps the missing worker UUID");
                        test.assertValueEqual(restored.completed(), saved[0].completed(), "Disk data keeps exact progress");
                        test.assertValueEqual(restored.stock(), saved[0].stock(), "Disk data keeps unspent escrow");
                    } catch (IOException failure) {
                        throw new IllegalStateException("Could not round-trip the interrupted job", failure);
                    }
                    var reloaded = EntityTypes.VILLAGER.create(level, EntitySpawnReason.LOAD);
                    if (reloaded == null) throw test.assertionException("Could not load the saved worker");
                    reloaded.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), checkpoint[0]));
                    test.assertTrue(level.addFreshEntity(reloaded), "The same saved worker returns once to the world");
                    test.runBeforeTestEnd(reloaded::discard);
                }).thenWaitUntil(() -> {
                    var current = yard.view(job);
                    var independent = yard.view(otherJob[0]);
                    test.assertTrue(current.status() == BlueprintConstruction.Status.COMPLETE && current.stock().isEmpty(),
                            "The reattached builder finishes the paid job, actual "
                                    + current.completed() + "/" + current.total() + " " + current.status()
                                    + " " + current.stage() + " " + current.reasonKey());
                    test.assertTrue(independent.status() == BlueprintConstruction.Status.COMPLETE && independent.stock().isEmpty(),
                            "The second builder also completes its independent project, actual "
                                    + independent.completed() + "/" + independent.total() + " " + independent.status());
                }).thenSucceed();
    }

    private record PaidYard(Session session, ServerPlayer owner, BlockPos origin, BlueprintConstruction.Quote quote) {
        UUID realm() { return owner.getUUID(); }
        UUID start() {
            return session.blueprints.start(session, owner, realm(), WORKSHOP, "plains", origin, Rotation.NONE, true);
        }
        BlueprintConstruction.View view(UUID job) { return BlueprintBuilderDispatchSmoke.view(session.blueprints, realm(), job); }
    }

    private static PaidYard paidYard(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        var origin = test.absolutePos(new BlockPos(29, 12, 37));
        var blueprint = BlueprintCatalog.get(Identifier.parse(WORKSHOP), "plains");
        for (int x = 4; x <= 47; x++) {
            for (int z = 22; z <= 47; z++) {
                level.setBlock(test.absolutePos(new BlockPos(x, 11, z)), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        clearYard(level, blueprint, origin);
        var owner = test.makeMockServerPlayerInLevel();
        var realm = owner.getUUID();
        owner.snapTo(Vec3.atBottomCenterOf(origin.south(9)));
        session.territories.found(level, realm, "Recovery" + realm.toString().substring(0, 7), "Recovery test",
                TerritoryBounds.between(level.dimension().identifier(), test.absolutePos(new BlockPos(4, 11, 22)),
                        test.absolutePos(new BlockPos(47, 30, 47)), false), RealmStyle.DEFAULT);
        test.runBeforeTestEnd(() -> {
            session.territories.removeRealm(realm);
            session.kingdoms.disband(realm);
            level.getServer().getPlayerList().remove(owner);
        });
        var quote = session.blueprints.quote(session, owner, realm, WORKSHOP, "plains", origin, Rotation.NONE, true);
        test.assertTrue(quote.valid() && quote.grading() == 0, "The existing workshop design has a clear pad");
        stock(session, realm, quote.required());
        stock(session, realm, Map.of(Items.BREAD, 64));
        return new PaidYard(session, owner, origin, quote);
    }

    private static void clearYard(net.minecraft.server.level.ServerLevel level, Blueprint blueprint, BlockPos origin) {
        for (var cell : blueprint.blocks()) {
            level.setBlockAndUpdate(origin.offset(cell.position()), Blocks.AIR.defaultBlockState());
        }
        for (var cell : blueprint.clearance()) {
            level.setBlockAndUpdate(origin.offset(cell), Blocks.AIR.defaultBlockState());
        }
    }

    private static Villager builder(GameTestHelper test, Session session, ServerPlayer owner, BlockPos relative) {
        var worker = test.spawn(EntityTypes.VILLAGER, relative);
        worker.setAge(0);
        UUID id = worker.getUUID();
        UUID realm = owner.getUUID();
        session.kingdoms.recruit(realm, id);
        session.roster.register(id, null, true);
        session.roster.assign(id, Role.BUILDER);
        session.territories.appoint(realm, realm, id, Rank.COPPER);
        session.loadBadge(worker);
        test.runBeforeTestEnd(worker::discard);
        return worker;
    }

    private static void stock(Session session, UUID realm, Map<Item, Integer> items) {
        items.forEach((item, count) -> {
            int stackSize = new ItemStack(item).getMaxStackSize();
            for (int left = count; left > 0; left -= stackSize) {
                if (!session.warehouse.deposit(realm, new ItemStack(item, Math.min(left, stackSize)))) {
                    throw new IllegalStateException("Test warehouse does not have enough room");
                }
            }
        });
    }

    private static BlueprintConstruction.View view(BlueprintConstruction construction, UUID realm, UUID job) {
        return construction.projects(realm).stream().filter(project -> project.id().equals(job)).findFirst().orElseThrow();
    }
}
