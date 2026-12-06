package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Page;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Request;
import dev.kingdomsofmc.fabric.medieval.world.BlueprintCatalog;
import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.fabric.territory.RealmStyle;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import dev.kingdomsofmc.fabric.medieval.world.BlueprintPlan.Phase;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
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
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class BlueprintUndergroundSmoke {
    private static final String ARENA = "kingdoms_game_test:royal_castle_arena";
    private static final String DAY = "kingdoms_game_test:overworld_blueprint_working_day";
    private static final String DESIGN = "kingdomsofmc:fletcher";
    private static final String ISSUE = "kingdomsofmc.blueprint.issue.";
    private static final BlockPos LOCAL_SITE = new BlockPos(28, 15, 31);
    private static final BlockPos LOCAL_LAUNCH = LOCAL_SITE.south(17).above(9);
    private static final BlockPos SEAM = new BlockPos(0, -3, -5);
    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();

    @GameTest(structure = ARENA, environment = DAY, maxTicks = 800)
    public void rejectsDangerousUndergroundFootingBeforeChargingOrAssigning(GameTestHelper test) {
        var yard = new Yard(test, LOCAL_LAUNCH);
        terrain(yard.level(), yard.origin, true);
        var safe = yard.quote();
        test.assertTrue(safe.valid(), "The structurally sound underground first survey must be valid: " + safe.reasonKey());
        yard.stock(safe.required());
        var before = yard.session.warehouse.blueprintStock(yard.realm);

        hazard(yard, new BlockPos(-3, -6, -8), new BlockPos(3, -3, -3), AIR, "cavity", before);
        hazard(yard, new BlockPos(-3, -5, -8), new BlockPos(3, -3, -3), Blocks.WATER.defaultBlockState(), "water", before);
        hazard(yard, SEAM, SEAM, Blocks.LAVA.defaultBlockState(), "lava", before);
        hazard(yard, new BlockPos(0, -8, -5), new BlockPos(0, -1, -5), AIR, "floor", before);
        yard.level().setBlock(yard.origin.offset(SEAM.below()), AIR, Block.UPDATE_CLIENTS);
        hazard(yard, SEAM, SEAM, Blocks.GRAVEL.defaultBlockState(), "unstable", before);
        yard.level().setBlock(yard.origin.offset(SEAM.below()), STONE, Block.UPDATE_CLIENTS);

        var minorGap = yard.origin.offset(SEAM);
        yard.level().setBlock(minorGap, AIR, Block.UPDATE_CLIENTS);
        var review = yard.session.blueprints.review(yard.session, yard.owner, yard.realm, DESIGN, "plains", yard.origin, Rotation.NONE);
        test.assertTrue(review.pending() && !review.quote().valid(), "The UI preflight first returns a pending survey");
        test.assertValueEqual(review.quote().reasonKey(), ISSUE + "underground_scanning", "Pending exposes the checking status");
        rejects(yard, () -> yard.session.blueprints.startReviewed(yard.session, yard.owner, yard.realm, review),
                ISSUE + "underground_scanning");
        test.onEachTick(() -> review.advance(yard.level(), 64));
        test.startSequence().thenWaitUntil(() -> {
            assertNoCharge(yard, before);
            test.assertTrue(!review.pending(), "The incremental dry survey completes on later server ticks");
        }).thenExecute(() -> {
            var allowed = review.quote();
            test.assertTrue(allowed.valid(), "A small enclosed gap below sound support is admissible: " + allowed.reasonKey());
            UUID project = yard.session.blueprints.startReviewed(yard.session, yard.owner, yard.realm, review);
            var admitted = yard.view(project);
            test.assertValueEqual(admitted.builders(), List.of(yard.worker.getUUID()), "The viable project allocates its real builder");
            test.assertValueEqual(admitted.stock(), allowed.required(), "The viable project reserves exactly its paid material bill");
            test.assertTrue(yard.level().getBlockState(minorGap).isAir(), "Starting does not silently fill the existing minor gap");
            yard.session.blueprints.action(yard.session, yard.owner, yard.realm, project, BlueprintConstruction.Action.CANCEL);
        }).thenSucceed();
    }

    @GameTest(structure = ARENA, environment = DAY, maxTicks = 800)
    public void commandStickRechecksTerrainChangedAfterPreviewBeforeCharging(GameTestHelper test) {
        var yard = new Yard(test, LOCAL_LAUNCH);
        terrain(yard.level(), yard.origin, true);
        var preview = yard.quote();
        test.assertTrue(preview.valid(), "The Command Stick starts with a valid completed preview");
        yard.stock(preview.required());
        var before = yard.session.warehouse.blueprintStock(yard.realm);
        var safePosition = Vec3.atBottomCenterOf(test.absolutePos(LOCAL_LAUNCH.east(5)));
        yard.owner.teleportTo(safePosition.x, safePosition.y, safePosition.z);
        yard.owner.setNoGravity(true);
        yard.owner.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(CommandStick.ITEM));
        var management = yard.session.management;
        var view = management.openView(yard.owner, null, false);
        view.mode = ManagementService.Mode.BLUEPRINT_SITE;
        view.building.blueprint = preview.blueprint();
        view.building.plan = preview.plan();
        view.building.province = "plains";
        view.building.origin = yard.origin;
        view.building.entrance = yard.origin.offset(BlueprintCatalog.frontage(preview.blueprint()).entranceOffset());
        view.building.quote = preview;
        management.update(yard.owner, view, Page.BUILDINGS);
        var hazard = yard.origin.offset(SEAM);
        yard.level().setBlock(hazard, Blocks.LAVA.defaultBlockState(), Block.UPDATE_CLIENTS);
        management.request(yard.owner, new Request(view.token, view.revision, 1, "blueprint_start", "", List.of(), true));
        test.assertTrue(view.building.confirming && view.building.admission != null
                        && view.building.admission.pending(),
                "Confirmation queues a fresh survey despite the earlier valid preview");
        assertNoCharge(yard, before);

        test.startSequence().thenWaitUntil(() -> {
            assertNoCharge(yard, before);
            test.assertTrue(view.building.admission == null && !view.building.confirming,
                    "The Command Stick confirmation reaches a final terrain decision");
            test.assertTrue(view.building.quote != null,
                    "The denied selection remains available while holding the stick: " + CommandStick.held(yard.owner)
                            + ", player health " + yard.owner.getHealth());
            test.assertValueEqual(view.building.quote.reasonKey(), ISSUE + "underground_lava",
                    "Fresh lava is reported on the selected site");
            test.assertTrue(yard.level().getBlockState(hazard).is(Blocks.LAVA),
                    "The denied confirmation leaves the new hazard untouched");
        }).thenSucceed();
    }

    @GameTest(structure = ARENA, environment = DAY, maxTicks = 4_500)
    public void stopsActualUndergroundDigAndWalksBuilderToSafety(GameTestHelper test) {
        var yard = new Yard(test, LOCAL_SITE.above(4));
        terrain(yard.level(), yard.origin, true);
        var initial = yard.quote();
        test.assertTrue(initial.valid() && initial.grading() > 10,
                "The dry underground project quotes genuine digging: " + initial.reasonKey());
        yard.stock(initial.required());
        UUID project = yard.start();
        var travel = new Travel(yard.worker);
        test.onEachTick(travel::sample);
        BlockPos danger = yard.origin.offset(SEAM);
        BlueprintConstruction.View[] checkpoint = new BlueprintConstruction.View[1];
        BlueprintConstruction.View[] stopped = new BlueprintConstruction.View[1];

        test.startSequence().thenWaitUntil(() -> {
            var current = yard.view(project);
            test.assertTrue(current.phase() == Phase.GRADING && current.completed() > 0
                            && current.completed() < initial.grading()
                            && !yard.level().canSeeSky(yard.worker.blockPosition().above()),
                    "The assigned villager physically starts digging under the roof: " + status(current)
                            + " at " + yard.worker.blockPosition());
        }).thenExecute(() -> {
            checkpoint[0] = yard.view(project);
            yard.level().setBlock(danger, Blocks.LAVA.defaultBlockState(), Block.UPDATE_CLIENTS);
        }).thenWaitUntil(() -> {
            var progress = yard.view(project);
            test.assertTrue(progress.status() == BlueprintConstruction.Status.PAUSED
                            && (ISSUE + "underground_lava").equals(progress.reasonKey()),
                    "Fresh lava below the planned floor pauses the paid project: " + status(progress));
            test.assertTrue(progress.completed() < initial.grading(), "The safety stop comes during the existing dig");
            stopped[0] = progress;
        }).thenWaitUntil(() -> {
            test.assertTrue(yard.level().canSeeSky(yard.worker.blockPosition().above()) && yard.worker.onGround(),
                    "The original worker walks back onto a dry, open surface: " + yard.worker.blockPosition());
        }).thenExecute(() -> {
            var paused = yard.view(project);
            test.assertValueEqual(paused.completed(), stopped[0].completed(), "Digging does not progress after detecting danger");
            test.assertTrue(paused.completed() >= checkpoint[0].completed(), "The safety stop preserves earlier paid progress");
            test.assertValueEqual(paused.stock(), checkpoint[0].stock(), "Unused paid materials remain in the stalled project");
            test.assertTrue(yard.worker.isAlive() && yard.worker.getHealth() == yard.worker.getMaxHealth()
                            && travel.largestStep < 1.4D, "The same builder evacuates without damage or teleportation");
            test.assertTrue(yard.level().getBlockState(danger).is(Blocks.LAVA), "Stopping does not remove or replace the hazard");
        }).thenSucceed();
    }

    @GameTest(structure = ARENA, environment = DAY, maxTicks = 4_800)
    public void openSurfaceContinuesUnderTheBlueprintsOwnRoof(GameTestHelper test) {
        var yard = new Yard(test, LOCAL_SITE.south(6));
        terrain(yard.level(), yard.origin, false);
        fill(yard.level(), yard.origin, new BlockPos(-3, -6, -8), new BlockPos(3, -3, -3), AIR);
        var quote = yard.quote();
        test.assertTrue(quote.valid(), "An open surface building still accepts safe topsoil: " + quote.reasonKey());
        yard.stock(quote.required());
        UUID project = yard.start();
        test.startSequence().thenWaitUntil(() -> {
            var current = yard.view(project);
            test.assertTrue(current.status() == BlueprintConstruction.Status.COMPLETE,
                    "Placing the blueprint's own roof does not interrupt its surface project: " + status(current));
        }).thenExecute(() -> {
            test.assertTrue(yard.worker.isAlive(), "The real construction Villager finishes the surface project");
            for (var cell : quote.blueprint().blocks()) {
                BlockPos pos = yard.origin.offset(cell.position());
                test.assertTrue(BlueprintConstruction.matches(yard.level().getBlockState(pos), cell.state()),
                        "The complete surface structure retains the authored state at " + cell.position());
            }
        }).thenSucceed();
    }

    private static void hazard(Yard yard, BlockPos from, BlockPos to, BlockState danger, String issue, Map<Item, Integer> before) {
        fill(yard.level(), yard.origin, from, to, danger);
        var quote = yard.quote();
        yard.test.assertTrue(!quote.valid(), "Preflight rejects underground " + danger);
        yard.test.assertValueEqual(quote.reasonKey(), ISSUE + "underground_" + issue, "Preflight reports the actual terrain issue");
        rejects(yard, yard::start, quote.reasonKey());
        assertNoCharge(yard, before);
        yard.test.assertValueEqual(yard.level().getBlockState(yard.origin.offset(from)), danger,
                "A rejected site leaves the dangerous terrain untouched");
        fill(yard.level(), yard.origin, from, to, STONE);
    }

    private static void rejects(Yard yard, Runnable confirmation, String reason) {
        try {
            confirmation.run();
            yard.test.fail("A survey without approval must not become a paid project");
        } catch (IllegalStateException rejection) {
            yard.test.assertValueEqual(rejection.getMessage(), reason, "Confirmation honors the survey result");
        }
    }

    private static void assertNoCharge(Yard yard, Map<Item, Integer> before) {
        yard.test.assertValueEqual(yard.session.warehouse.blueprintStock(yard.realm), before, "A rejected site spends no materials");
        yard.test.assertValueEqual(yard.session.warehouse.count(yard.realm, Items.BREAD), 64, "A rejected site consumes no meals");
        yard.test.assertTrue(yard.session.blueprints.projects(yard.realm).isEmpty()
                        && !yard.session.blueprints.hasBuilderReservation(yard.worker.getUUID()),
                "A rejected site records no project or builder reservation");
    }

    private static String status(BlueprintConstruction.View view) {
        return view.status() + " " + view.completed() + "/" + view.total() + " " + view.reasonKey();
    }

    private static void terrain(ServerLevel level, BlockPos origin, boolean roofed) {
        fill(level, origin, new BlockPos(-13, -9, -14), new BlockPos(13, -1, 21), STONE);
        fill(level, origin, new BlockPos(-13, 0, -14), new BlockPos(13, 12, 21), AIR);
        if (!roofed) return;
        // Remove the shared arena cap so this fixture's exterior has a real sky-visible plateau.
        fill(level, origin, new BlockPos(-13, 13, -14), new BlockPos(13, 50, 21), AIR);
        fill(level, origin, new BlockPos(-13, 0, -14), new BlockPos(13, 8, 7), STONE);
        fill(level, origin, new BlockPos(0, 4, -1), new BlockPos(0, 5, 7), AIR);
        fill(level, origin, new BlockPos(0, 6, 6), new BlockPos(0, 6, 7), AIR);
        fill(level, origin, new BlockPos(-13, 8, 8), new BlockPos(-3, 8, 21), STONE);
        fill(level, origin, new BlockPos(3, 8, 8), new BlockPos(13, 8, 21), STONE);
        var stair = Blocks.STONE_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH);
        for (int z = 8; z <= 11; z++) {
            int y = z - 4;
            fill(level, origin, new BlockPos(-2, -1, z), new BlockPos(2, y - 1, z), STONE);
            fill(level, origin, new BlockPos(-2, y, z), new BlockPos(2, y, z), stair);
        }
        fill(level, origin, new BlockPos(-2, -1, 12), new BlockPos(2, 8, 21), STONE);
    }

    private static void fill(ServerLevel level, BlockPos origin, BlockPos from, BlockPos to, BlockState state) {
        for (BlockPos position : BlockPos.betweenClosed(origin.offset(from), origin.offset(to))) {
            level.setBlock(position, state, Block.UPDATE_CLIENTS);
        }
    }

    private static final class Yard {
        final GameTestHelper test;
        final Session session;
        final ServerPlayer owner;
        final UUID realm;
        final Villager worker;
        final BlockPos origin;

        Yard(GameTestHelper test, BlockPos workerStart) {
            this.test = test;
            this.session = KingdomsMod.active(test.getLevel().getServer());
            this.owner = test.makeMockServerPlayerInLevel();
            this.realm = owner.getUUID();
            this.origin = test.absolutePos(LOCAL_SITE);
            owner.snapTo(Vec3.atBottomCenterOf(test.absolutePos(LOCAL_LAUNCH.east(5))));
            session.territories.found(level(), realm, "Survey" + realm.toString().substring(0, 7), "Underground survey",
                    TerritoryBounds.between(level().dimension().identifier(), test.absolutePos(new BlockPos(1, 1, 8)),
                            test.absolutePos(new BlockPos(55, 34, 55)), false), RealmStyle.DEFAULT);
            worker = test.spawn(EntityTypes.VILLAGER, workerStart);
            worker.setAge(0);
            session.kingdoms.recruit(realm, worker.getUUID());
            session.roster.register(worker.getUUID(), null, true);
            session.roster.assign(worker.getUUID(), Role.BUILDER);
            session.territories.appoint(realm, realm, worker.getUUID(), Rank.COPPER);
            session.loadBadge(worker);
            stock(Map.of(Items.BREAD, 64));
            test.runBeforeTestEnd(() -> {
                worker.discard();
                session.territories.removeRealm(realm);
                session.kingdoms.disband(realm);
                level().getServer().getPlayerList().remove(owner);
            });
        }

        ServerLevel level() { return test.getLevel(); }

        BlueprintConstruction.Quote quote() {
            return session.blueprints.quote(session, owner, realm, DESIGN, "plains", origin, Rotation.NONE, true);
        }

        UUID start() {
            return session.blueprints.start(session, owner, realm, DESIGN, "plains", origin, Rotation.NONE, true);
        }

        BlueprintConstruction.View view(UUID id) { return session.blueprints.project(realm, id); }

        void stock(Map<Item, Integer> items) {
            items.forEach((item, count) -> {
                int size = new ItemStack(item).getMaxStackSize();
                for (int remaining = count; remaining > 0; remaining -= size) {
                    test.assertTrue(session.warehouse.deposit(realm, new ItemStack(item, Math.min(size, remaining))),
                            "The realm warehouse receives the design materials and worker meals");
                }
            });
        }
    }

    private static final class Travel {
        final Villager worker;
        Vec3 previous;
        double largestStep;

        Travel(Villager worker) {
            this.worker = worker;
            this.previous = worker.position();
        }

        void sample() {
            Vec3 position = worker.position();
            largestStep = Math.max(largestStep, previous.distanceTo(position));
            previous = position;
        }
    }
}
