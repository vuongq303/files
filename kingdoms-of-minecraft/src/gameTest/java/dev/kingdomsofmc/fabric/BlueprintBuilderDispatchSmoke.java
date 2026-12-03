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
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;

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
    public void distantBuildersCompleteTheirPaidJobWithoutAnAssignedBed(GameTestHelper test) {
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
        Set<UUID> expectedBuilders = Set.of(first.getUUID(), second.getUUID());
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
            test.assertTrue(view.status() != BlueprintConstruction.Status.COMPLETE && placed.containsAll(expectedBuilders)
                            && expectedBuilders.equals(new HashSet<>(view.builders())) && cleared[0],
                    "Both builders walk to the paid job, clear it and place blocks (status " + view.status()
                            + ", progress " + view.completed() + ", reason " + view.reasonKey() + ")");
        }).thenExecute(() -> {
            progressBeforePause[0] = view(construction, realm, job).completed();
            test.assertTrue(construction.action(session, owner, realm, job, BlueprintConstruction.Action.PAUSE),
                    "Pause the active project after seeing both workers");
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
