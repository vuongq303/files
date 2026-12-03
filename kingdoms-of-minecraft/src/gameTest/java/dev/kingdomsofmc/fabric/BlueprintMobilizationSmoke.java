package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.fabric.territory.RealmStyle;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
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

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class BlueprintMobilizationSmoke {
    private static final String WORKSHOP = "kingdomsofmc:fletcher";
    private static final String ARENA = "kingdoms_game_test:royal_castle_arena";
    private static final String DAY = "kingdoms_game_test:overworld_blueprint_working_day";

    @GameTest(structure = ARENA, environment = DAY)
    public void confirmationReservesOnlyAvailableCrewBeforePaying(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        var construction = session.blueprints;
        var firstSite = test.absolutePos(new BlockPos(17, 12, 33));
        var secondSite = firstSite.east(16);
        ServerPlayer owner = test.makeMockServerPlayerInLevel();
        UUID realm = owner.getUUID();
        owner.snapTo(Vec3.atBottomCenterOf(firstSite.south(8)));
        session.territories.found(level, realm, "Crew" + realm.toString().substring(0, 7), "Crew mobilization",
                TerritoryBounds.between(level.dimension().identifier(), test.absolutePos(new BlockPos(1, 11, 18)),
                        test.absolutePos(new BlockPos(54, 30, 48)), false), RealmStyle.DEFAULT);
        test.runBeforeTestEnd(() -> {
            session.territories.removeRealm(realm);
            session.kingdoms.disband(realm);
            level.getServer().getPlayerList().remove(owner);
        });
        for (int x = 1; x <= 54; x++) {
            for (int z = 26; z <= 45; z++) {
                level.setBlock(test.absolutePos(new BlockPos(x, 11, z)), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        var quote = construction.quote(session, owner, realm, WORKSHOP, "plains", firstSite, Rotation.NONE, true);
        test.assertTrue(quote.valid(), "Admission fixture must have a valid site");
        stock(session, realm, quote.required());
        var materials = session.warehouse.blueprintStock(realm);
        rejects(test, () -> start(construction, session, owner, firstSite), "no_builders");
        assertNoCharge(test, session, realm, materials, 0);

        Villager first = builder(test, session, realm, new BlockPos(9, 12, 39));
        first.setNoAi(true);
        rejects(test, () -> start(construction, session, owner, firstSite), "builders_unavailable");
        assertNoCharge(test, session, realm, materials, 0);
        first.setNoAi(false);

        rejects(test, () -> start(construction, session, owner, firstSite), "food");
        assertNoCharge(test, session, realm, materials, 0);
        stock(session, realm, Map.of(Items.BREAD, 16));
        UUID solo = start(construction, session, owner, firstSite);
        var soloView = construction.projects(realm).getFirst();
        test.assertTrue(soloView.id().equals(solo) && soloView.builders().equals(List.of(first.getUUID()))
                        && soloView.stock().equals(materials),
                "One idle builder and their actual material reserve are attached immediately");

        var afterSolo = session.warehouse.blueprintStock(realm);
        rejects(test, () -> start(construction, session, owner, secondSite), "builders_busy");
        assertNoCharge(test, session, realm, afterSolo, 1);
        try {
            var restored = BlueprintConstruction.load(construction.encode());
            rejects(test, () -> start(restored, session, owner, secondSite), "builders_busy");
            test.assertValueEqual(restored.projects(realm).getFirst().builders(), soloView.builders(),
                    "A restored project reserves its crew before the first scheduler tick");
        } catch (IOException problem) {
            throw new IllegalStateException("Could not round-trip construction data", problem);
        }
        Villager second = builder(test, session, realm, new BlockPos(24, 12, 39));
        stock(session, realm, materials);
        UUID another = start(construction, session, owner, secondSite);
        test.assertValueEqual(construction.projects(realm).getLast().builders(), List.of(second.getUUID()),
                "A free builder is dispatched while the first remains busy");
        rejects(test, () -> start(construction, session, owner, secondSite.east(16)), "builders_busy");
        assertNoCharge(test, session, realm, afterSolo, 2);
        test.assertTrue(construction.action(session, owner, realm, solo, BlueprintConstruction.Action.CANCEL)
                        && construction.action(session, owner, realm, another, BlueprintConstruction.Action.CANCEL),
                "Cancellation releases both builders and returns unused materials");

        UUID reopened = start(construction, session, owner, secondSite);
        var reopenedView = construction.project(realm, reopened);
        test.assertTrue(reopenedView.builderLimit() == 1 && reopenedView.builders().size() == 1,
                "A project enlists exactly one builder even with both idle");
        test.assertValueEqual(BuildMaterials.totals(reopenedView.stock()), BuildMaterials.totals(materials),
                "Admission reserves exactly one grouped material bill");
        UUID parallel = start(construction, session, owner, firstSite);
        var parallelView = construction.project(realm, parallel);
        test.assertTrue(parallelView.builderLimit() == 1 && parallelView.builders().size() == 1
                        && !parallelView.builders().equals(reopenedView.builders()),
                "The second project immediately reserves the other builder");
        test.assertValueEqual(Set.of(reopenedView.builders().getFirst(), parallelView.builders().getFirst()),
                Set.of(first.getUUID(), second.getUUID()), "The realm can run both separate projects");
        test.assertValueEqual(session.warehouse.count(realm, Items.BREAD), 16,
                "Admission leaves worker meals in the warehouse until actual work");
        construction.action(session, owner, realm, reopened, BlueprintConstruction.Action.CANCEL);
        construction.action(session, owner, realm, parallel, BlueprintConstruction.Action.CANCEL);
        test.succeed();
    }

    @GameTest
    public void failedInitializerDoesNotApplyStagedWarehouseChanges(GameTestHelper test) {
        var session = KingdomsMod.active(test.getLevel().getServer());
        var warehouse = session.warehouse;
        UUID owner = UUID.randomUUID();
        test.runBeforeTestEnd(() -> {
            warehouse.consume(owner, Map.of(Items.COBBLESTONE, 8));
            warehouse.discardEmpty(owner);
        });
        stock(session, owner, Map.of(Items.COBBLESTONE, 8));
        var failure = new IllegalStateException("Fixture initialization error");
        try {
            warehouse.reserveBlueprint(owner, Map.of(Items.COBBLESTONE, 7), ignored -> { throw failure; });
            test.fail("A failed initializer must not commit payment");
        } catch (IllegalStateException rejected) {
            test.assertTrue(rejected == failure, "The original initialization error is propagated");
        }
        test.assertValueEqual(warehouse.count(owner, Items.COBBLESTONE), 8, "All staged material is still in the warehouse");
        test.succeed();
    }

    private static UUID start(BlueprintConstruction construction, Session session, ServerPlayer actor, BlockPos site) {
        return construction.start(session, actor, actor.getUUID(), WORKSHOP, "plains", site, Rotation.NONE, true);
    }

    private static Villager builder(GameTestHelper test, Session session, UUID realm, BlockPos position) {
        var worker = test.spawn(EntityTypes.VILLAGER, position);
        worker.setAge(0);
        UUID id = worker.getUUID();
        session.kingdoms.recruit(realm, id);
        session.roster.register(id, null, true);
        session.roster.assign(id, Role.BUILDER);
        session.territories.appoint(realm, realm, id, Rank.COPPER);
        session.loadBadge(worker);
        test.runBeforeTestEnd(worker::discard);
        return worker;
    }

    private static void stock(Session session, UUID realm, Map<Item, Integer> counts) {
        counts.forEach((item, count) -> {
            int stackSize = new ItemStack(item).getMaxStackSize();
            for (int remaining = count; remaining > 0; remaining -= stackSize) {
                if (!session.warehouse.deposit(realm, new ItemStack(item, Math.min(remaining, stackSize)))) {
                    throw new IllegalStateException("Admission test warehouse does not have enough room");
                }
            }
        });
    }

    private static void rejects(GameTestHelper test, Runnable request, String reason) {
        try {
            request.run();
            test.fail("Expected admission to be rejected for " + reason);
        } catch (IllegalStateException refused) {
            test.assertValueEqual(refused.getMessage(), "kingdomsofmc.blueprint.issue." + reason,
                    "Admission reports the actual reason");
        }
    }

    private static void assertNoCharge(GameTestHelper test, Session session, UUID realm,
                                       Map<Item, Integer> expected, int projects) {
        test.assertValueEqual(session.warehouse.blueprintStock(realm), expected, "Failed confirmation never debits stock");
        test.assertValueEqual(session.blueprints.projects(realm).size(), projects, "Failed confirmation never publishes a project");
    }
}
