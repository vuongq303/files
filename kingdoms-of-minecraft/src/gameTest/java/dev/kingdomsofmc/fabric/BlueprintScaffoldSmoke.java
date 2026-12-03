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
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.Vec3;

import java.util.HashSet;
import java.util.List;
import java.util.stream.Collectors;

public final class BlueprintScaffoldSmoke {
    private static final String ARENA = "kingdoms_game_test:royal_castle_arena";
    private static final String DAY = "kingdoms_game_test:overworld_blueprint_working_day";

    @GameTest(structure = ARENA, environment = DAY, maxTicks = 36_000)
    public void buildersReachTheWatchtowerAndRemoveTemporaryScaffolds(GameTestHelper test) {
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

        var witnessed = new HashSet<BlockPos>();
        var climbed = new boolean[1];
        test.onEachTick(() -> {
            for (var actor : List.of(first, second)) {
                var cue = ProfessionActions.cue(actor);
                if (cue != null && cue.prop() == Items.SCAFFOLDING && cue.target() != null
                        && BuilderScaffolding.isScaffold(level.getBlockState(cue.target()))) {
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
                    "Workers complete the paid high work using physical access, actual " + view.status() + " "
                            + view.completed() + "/" + view.total() + " " + view.reasonKey() + ", scaffold cells "
                            + witnessed.size() + ", crew " + first.blockPosition() + " / " + second.blockPosition());
            test.assertTrue(view.stock().isEmpty(), "Exactly the original bill is consumed");
            test.assertTrue(witnessed.size() >= 3 && climbed[0], "Workers actually place and ascend a temporary scaffold");
            test.assertTrue(witnessed.stream().noneMatch(pos -> BuilderScaffolding.isScaffold(level.getBlockState(pos))),
                    "Completion removes each witnessed temporary segment");
            test.assertTrue(List.of(first, second).stream().allMatch(actor -> actor.isAlive()
                            && actor.getHealth() == actor.getMaxHealth()),
                    "Both builders reach the work and leave it without taking fall damage");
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
