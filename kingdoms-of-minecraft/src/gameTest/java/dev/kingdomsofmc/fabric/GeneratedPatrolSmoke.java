package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.medieval.KingdomOptions;
import dev.kingdomsofmc.fabric.medieval.world.CityLayout;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.military.VillageDefense.Assignment;
import dev.kingdomsofmc.fabric.military.VillageDefense.GeneratedPatrol;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import dev.kingdomsofmc.fabric.territory.protection.FriendlyFire;
import dev.kingdomsofmc.simulation.NpcRoster;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;

import java.util.List;
import java.util.UUID;
import java.util.function.BiFunction;

public final class GeneratedPatrolSmoke {
    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 450)
    public void orderedWallGuardClimbsAndWalksAnOwnedDeck(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        for (int x = 1; x <= 15; x++) for (int z = 5; z <= 12; z++) {
            test.setBlock(x, 0, z, Blocks.STONE);
            for (int y = 1; y <= 8; y++) test.setBlock(x, y, z, Blocks.AIR);
        }
        for (int x = 7; x <= 14; x++) for (int z = 8; z <= 10; z++) {
            for (int y = 1; y <= 5; y++) test.setBlock(x, y, z, Blocks.STONE_BRICKS);
        }
        var stairs = Blocks.STONE_BRICK_STAIRS.defaultBlockState()
                .setValue(net.minecraft.world.level.block.StairBlock.FACING, Direction.EAST);
        for (int step = 1; step <= 5; step++) {
            for (int z = 8; z <= 10; z++) {
                for (int y = 1; y < step; y++) test.setBlock(step + 1, y, z, Blocks.STONE_BRICKS);
                level.setBlockAndUpdate(test.absolutePos(new BlockPos(step + 1, step, z)), stairs);
            }
        }
        var owner = test.makeMockServerPlayerInLevel();
        UUID realm = owner.getUUID();
        var bottom = test.absolutePos(new BlockPos(1, 1, 9));
        var first = test.absolutePos(new BlockPos(7, 1, 9));
        var last = test.absolutePos(new BlockPos(14, 1, 9));
        owner.snapTo(Vec3.atBottomCenterOf(first.north(3)));
        session.kingdoms.create(realm, "Deck" + realm.toString().substring(0, 7));
        session.territories.claim(level, realm, realm, "Wall territory", TerritoryBounds.between(
                level.dimension().identifier(), test.absolutePos(new BlockPos(1, 1, 3)),
                test.absolutePos(new BlockPos(15, 1, 13)), false));
        var wall = session.defense.register(owner, "East deck", first, last);
        var guard = spawnAt(test, bottom);
        train(session, realm, guard);
        VillageDefense.registerUnissuedService(guard);
        test.runBeforeTestEnd(() -> {
            session.defense.remove(owner, wall.id());
            session.army.remove(realm);
            session.territories.removeRealm(realm);
            session.kingdoms.disband(realm);
            session.roster.remove(guard.getUUID());
            guard.discard();
            level.getServer().getPlayerList().remove(owner);
        });
        session.army.issue(session, owner, realm, ArmyOrders.Mode.GUARD_WALL, first, guard.getUUID());
        test.startSequence().thenWaitUntil(() -> test.assertTrue(near(guard, first.above(5)),
                "The guard reaches one end of the deck via the physical stairs"))
                .thenWaitUntil(() -> test.assertTrue(near(guard, last.above(5)),
                        "The guard patrols the far end on top of the wall"))
                .thenSucceed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 190)
    public void guardKeepsItsAssignedWalkWhenCommanderTurns(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        if (session == null) throw test.assertionException("Kingdoms session is inactive");
        for (int x = 1; x <= 15; x++) {
            for (int z = 1; z <= 15; z++) test.setBlock(x, 0, z, Blocks.STONE);
        }
        // The only open crossing in this partition is an ordinary two-block wooden door.
        for (int z = 0; z <= 16; z++) {
            for (int y = z == 7 ? 3 : 1; y <= 4; y++) test.setBlock(7, y, z, Blocks.STONE);
        }
        var door = test.absolutePos(new BlockPos(7, 1, 7));
        var oak = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.EAST);
        level.setBlock(door, oak.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER), Block.UPDATE_CLIENTS);
        level.setBlock(door.above(), oak.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), Block.UPDATE_CLIENTS);
        var owner = test.makeMockServerPlayerInLevel();
        owner.snapTo(Vec3.atBottomCenterOf(test.absolutePos(new BlockPos(2, 1, 2))));
        owner.setYRot(0);
        UUID realm = owner.getUUID();
        var station = test.absolutePos(new BlockPos(3, 1, 7));
        var guard = spawnAt(test, station);
        test.runBeforeTestEnd(() -> {
            session.army.remove(realm);
            session.territories.removeRealm(realm);
            session.roster.remove(guard.getUUID());
            guard.discard();
            if (session.kingdoms.hasRealm(realm)) session.kingdoms.disband(realm);
            level.getServer().getPlayerList().remove(owner);
        });
        session.kingdoms.create(realm, "March" + realm.toString().substring(0, 8));
        var bounds = TerritoryBounds.between(level.dimension().identifier(), test.absolutePos(new BlockPos(1, 1, 1)),
                test.absolutePos(new BlockPos(15, 1, 15)), false);
        session.territories.claim(level, realm, realm, "Gate territory", bounds);
        var ordered = test.absolutePos(new BlockPos(13, 1, 9));
        var first = ordered.north();
        var lastGate = ordered.south();
        var gate = Blocks.OAK_FENCE_GATE.defaultBlockState()
                .setValue(net.minecraft.world.level.block.FenceGateBlock.FACING, Direction.EAST);
        for (BlockPos fence : BlockPos.betweenClosed(first, lastGate)) level.setBlockAndUpdate(fence, gate);
        owner.snapTo(Vec3.atBottomCenterOf(ordered.west(2)));
        session.gates.register(owner, "Test gate", first, lastGate);
        owner.snapTo(Vec3.atBottomCenterOf(test.absolutePos(new BlockPos(2, 1, 2))));
        train(session, realm, guard);
        // A large realm has citizens outside the loaded area. Its nearby soldier receives the group order.
        for (int index = 0; index < 128; index++) {
            session.kingdoms.recruit(realm, new UUID(realm.getMostSignificantBits(), index));
        }
        VillageDefense.assignGuard(guard, realm, VillageDefense.Role.INFANTRY, station, List.of());
        BlockPos expected = session.gates.orderedGuardPost(level, realm, ordered, realm.hashCode())
                .orElseThrow(() -> test.assertionException("A walkable guard slot is present behind the physical gate"));
        session.army.issue(session, owner, realm, ArmyOrders.Mode.GUARD_GATE, ordered, null);

        boolean[] opened = {false};
        int[] activeSamples = {0};
        Vec3[] last = {guard.position()};
        test.onEachTick(() -> {
            if (level.getBlockState(door).getValue(DoorBlock.OPEN)) opened[0] = true;
            var navigation = guard.getNavigation();
            if (navigation.isInProgress() && guard.getBrain().getMemory(MemoryModuleType.PATH).orElse(null) == navigation.getPath()) {
                activeSamples[0]++;
            }
            test.assertTrue(guard.position().distanceToSqr(last[0]) < 0.8D,
                    "Absolute motion is continuous while the military route is active");
            last[0] = guard.position();
        });
        test.startSequence().thenWaitUntil(() -> test.assertTrue(guard.distanceToSqr(Vec3.atBottomCenterOf(station)) > 1D,
                "The soldier leaves its assigned post under the real gate guard order. Position " + guard.position()))
                .thenExecute(() -> owner.setYRot(180))
                .thenWaitUntil(() -> test.assertTrue(near(guard, expected), "The guard reaches its fixed gate post past the door at "
                        + expected + ". Position " + guard.position() + ", door opened " + opened[0]))
                .thenIdle(30).thenExecute(() -> {
                    test.assertTrue(opened[0], "The guard opened an ordinary wooden door along its military route");
                    test.assertTrue(activeSamples[0] > 4, "Vanilla behaviors observe the active military route on repeated samples");
                    test.assertTrue(near(guard, expected), "The soldier holds the fixed slot through subsequent command updates");
                }).thenSucceed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 220)
    public void archerChangesLaneBeforeShootingPastAnAlly(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        if (session == null) throw test.assertionException("Kingdoms session is inactive");
        for (int x = 1; x <= 15; x++) {
            for (int z = 1; z <= 15; z++) test.setBlock(x, 0, z, Blocks.STONE);
        }
        var owner = test.makeMockServerPlayerInLevel();
        owner.snapTo(Vec3.atBottomCenterOf(test.absolutePos(new BlockPos(1, 1, 8))));
        UUID realm = owner.getUUID();
        UUID enemy = UUID.randomUUID();
        String realmName = "Laned" + realm.toString().substring(0, 8);
        String enemyName = "LaneE" + enemy.toString().substring(0, 8);
        var guard = spawnAt(test, test.absolutePos(new BlockPos(3, 1, 8)));
        var blocker = spawnAt(test, test.absolutePos(new BlockPos(5, 1, 8)));
        var target = spawnAt(test, test.absolutePos(new BlockPos(11, 1, 8)));
        blocker.setNoAi(true);
        target.setNoAi(true);
        target.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200);
        target.setHealth(target.getMaxHealth());
        test.runBeforeTestEnd(() -> {
            session.army.remove(realm);
            for (Villager soldier : List.of(guard, blocker, target)) {
                session.roster.remove(soldier.getUUID());
                soldier.discard();
            }
            for (UUID member : List.of(realm, enemy)) {
                if (session.kingdoms.hasRealm(member)) session.kingdoms.disband(member);
            }
            level.getServer().getPlayerList().remove(owner);
        });
        session.kingdoms.create(realm, realmName);
        session.kingdoms.create(enemy, enemyName);
        train(session, realm, guard);
        train(session, enemy, target);
        session.kingdoms.recruit(realm, blocker.getUUID());
        VillageDefense.assignGuard(guard, realm, VillageDefense.Role.ARCHER, guard.blockPosition(), List.of());
        // Vanilla trade display normally clears the actor's main hand when a nearby player presents no held item.
        guard.getBrain().setMemory(MemoryModuleType.INTERACTION_TARGET, owner);
        test.assertTrue(FriendlyFire.blocks(level, guard, blocker), "The blocker belongs to the archer’s own kingdom");
        test.onEachTick(() -> VillageDefense.attackOrdered(guard, target, null));

        var startingLine = guard.position();
        var axis = target.position().subtract(startingLine).normalize();
        var side = new Vec3(-axis.z, 0, axis.x);
        var battlefield = new AABB(startingLine, target.position()).inflate(6);
        float health = blocker.getHealth();
        test.onEachTick(() -> {
            double lateral = Math.abs(guard.position().subtract(startingLine).dot(side));
            if (lateral < 0.75D) {
                test.assertTrue(level.getEntitiesOfClass(AbstractArrow.class, battlefield, arrow -> arrow.getOwner() == guard).isEmpty(),
                        "The archer does not release an arrow while lined up directly behind a friendly unit");
            }
            test.assertTrue(blocker.getHealth() == health && blocker.getLastHurtByMob() == null,
                    "The allied blocker receives no damage or retaliation state");
        });
        test.startSequence().thenWaitUntil(() -> test.assertTrue(target.getHealth() < target.getMaxHealth()
                        && target.getLastDamageSource() != null
                        && target.getLastDamageSource().getDirectEntity() instanceof AbstractArrow arrow
                        && arrow.getOwner() == guard, "A real arrow damages the same legal target from a new lane"))
                .thenExecute(() -> {
                    test.assertTrue(Math.abs(guard.position().subtract(startingLine).dot(side)) >= 1D,
                            "The archer actively paths sideways around the ally");
                    test.assertTrue(guard.getMainHandItem().is(Items.BOW),
                            "The archer keeps its bow instead of displaying trades for a nearby player");
                })
                .thenSucceed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 180)
    public void archerKeepsDrawingThroughBriefCover(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        if (session == null) throw test.assertionException("Kingdoms session is inactive");
        for (int x = 1; x <= 15; x++) {
            for (int z = 1; z <= 15; z++) test.setBlock(x, 0, z, Blocks.STONE);
        }
        var owner = test.makeMockServerPlayerInLevel();
        owner.snapTo(Vec3.atBottomCenterOf(test.absolutePos(new BlockPos(2, 1, 2))));
        UUID kingdom = owner.getUUID();
        UUID rival = UUID.randomUUID();
        String rivalName = "CoverFoe" + rival.toString().substring(0, 8);
        var guard = spawnAt(test, test.absolutePos(new BlockPos(3, 1, 8)));
        var target = spawnAt(test, test.absolutePos(new BlockPos(11, 1, 8)));
        target.setNoAi(true);
        target.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200);
        target.setHealth(target.getMaxHealth());
        test.runBeforeTestEnd(() -> {
            session.army.remove(kingdom);
            for (Villager soldier : List.of(guard, target)) {
                session.roster.remove(soldier.getUUID());
                soldier.discard();
            }
            if (session.kingdoms.hasRealm(kingdom)) session.kingdoms.disband(kingdom);
            if (session.kingdoms.hasRealm(rival)) session.kingdoms.disband(rival);
            level.getServer().getPlayerList().remove(owner);
        });
        session.kingdoms.create(kingdom, "Cover" + kingdom.toString().substring(0, 8));
        session.kingdoms.create(rival, rivalName);
        train(session, kingdom, guard);
        train(session, rival, target);
        VillageDefense.assignGuard(guard, kingdom, VillageDefense.Role.ARCHER, guard.blockPosition(), List.of());
        test.onEachTick(() -> VillageDefense.attackOrdered(guard, target, null));
        test.startSequence().thenWaitUntil(() -> test.assertTrue(guard.isUsingItem() && guard.getMainHandItem().is(Items.BOW),
                        "The archer starts drawing at a visible defense opponent"))
                .thenExecute(() -> {
                    test.setBlock(7, 1, 8, Blocks.STONE);
                    test.setBlock(7, 2, 8, Blocks.STONE);
                }).thenIdle(7).thenExecute(() -> {
                    test.assertTrue(!guard.getSensing().hasLineOfSight(target), "The temporary wall blocks the native line of sight");
                    test.assertTrue(guard.isUsingItem(), "A short obstruction does not make the archer stutter or drop the drawn bow");
                    test.assertTrue(target.getHealth() == target.getMaxHealth(), "The archer does not fire while the target is hidden");
                    test.setBlock(7, 1, 8, Blocks.AIR);
                    test.setBlock(7, 2, 8, Blocks.AIR);
                }).thenWaitUntil(() -> test.assertTrue(target.getHealth() < target.getMaxHealth(),
                        "The archer resumes the shot against the same target when cover clears"))
                .thenSucceed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 220)
    public void orderedSoldierKeepsLegalTargetThroughCrossing(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        if (session == null) throw test.assertionException("Kingdoms session is inactive");
        for (int x = 1; x <= 15; x++) {
            for (int z = 1; z <= 15; z++) test.setBlock(x, 0, z, Blocks.STONE);
        }
        var owner = test.makeMockServerPlayerInLevel();
        owner.snapTo(Vec3.atBottomCenterOf(test.absolutePos(new BlockPos(9, 1, 9))));
        UUID friendly = owner.getUUID();
        var guard = spawnAt(test, test.absolutePos(new BlockPos(3, 1, 8)));
        var first = test.spawn(EntityTypes.CREEPER, new BlockPos(5, 1, 8));
        var second = test.spawn(EntityTypes.CREEPER, new BlockPos(6, 1, 8));
        guard.setNoAi(true);
        test.runBeforeTestEnd(() -> {
            session.army.remove(friendly);
            session.roster.remove(guard.getUUID());
            guard.discard();
            first.discard();
            second.discard();
            if (session.kingdoms.hasRealm(friendly)) session.kingdoms.disband(friendly);
            level.getServer().getPlayerList().remove(owner);
        });
        session.kingdoms.create(friendly, "Order" + friendly.toString().substring(0, 8));
        train(session, friendly, guard);
        for (var enemy : List.of(first, second)) {
            enemy.setNoAi(true);
            enemy.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200);
            enemy.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
            enemy.setHealth(enemy.getMaxHealth());
        }
        session.army.issue(session, owner, friendly, ArmyOrders.Mode.ESCORT, owner.blockPosition(), guard.getUUID());

        float[] initialHit = new float[1];
        test.startSequence().thenWaitUntil(() -> test.assertTrue(first.getHealth() < first.getMaxHealth(),
                        "The protective order initially strikes the nearer enemy"))
                .thenExecute(() -> {
                    initialHit[0] = first.getHealth();
                    second.snapTo(Vec3.atBottomCenterOf(test.absolutePos(new BlockPos(3, 1, 7))));
                }).thenIdle(45).thenExecute(() -> {
                    test.assertTrue(first.getHealth() < initialHit[0], "The soldier keeps attacking the legal target");
                    test.assertTrue(second.getHealth() == second.getMaxHealth(), "A nearer enemy does not interrupt the attack");
                    first.discard();
                }).thenWaitUntil(() -> test.assertTrue(second.getHealth() < second.getMaxHealth(),
                        "The protective order switches when the current enemy leaves"))
                .thenSucceed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 1_600)
    public void districtPatrolDetoursAndResumesAfterThreatEnds(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        if (session == null) throw test.assertionException("Kingdoms session is inactive");

        for (int x = 1; x <= 15; x++) {
            for (int z = 1; z <= 15; z++) {
                test.setBlock(x, 0, z, Blocks.STONE);
                // The GameTest arena has a barrier ceiling one level above the template.
                test.setBlock(x, 9, z, Blocks.AIR);
            }
        }
        var route = routeAroundGeneratedTurn(test);
        var station = route.getFirst();
        var checkpoint = route.get(1);
        var blocked = route.get(2);
        var alternate = route.getLast();
        for (var waypoint : route) {
            test.assertValueEqual(level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    waypoint.getX(), waypoint.getZ()), waypoint.getY(), "Road height matches the planned patrol waypoint");
        }
        for (int x = -2; x <= 2; x++) {
            for (int z = -2; z <= 2; z++) {
                for (int y = 0; y <= 3; y++) {
                    level.setBlockAndUpdate(blocked.offset(x, y, z), Blocks.STONE.defaultBlockState());
                }
            }
        }

        Villager guard = spawnAt(test, station);
        var owner = test.makeMockServerPlayerInLevel();
        owner.snapTo(Vec3.atBottomCenterOf(test.absolutePos(new BlockPos(15, 1, 15))));
        UUID friendly = owner.getUUID();
        UUID rival = UUID.randomUUID();
        String friendlyName = "Patrol" + friendly.toString().substring(0, 6);
        String rivalName = "Rival" + rival.toString().substring(0, 6);
        var enemy = new Villager[1];
        test.runBeforeTestEnd(() -> {
            session.army.remove(friendly);
            session.roster.remove(guard.getUUID());
            guard.discard();
            if (enemy[0] != null) {
                session.roster.remove(enemy[0].getUUID());
                enemy[0].discard();
            }
            if (session.kingdoms.hasRealm(friendly)) session.kingdoms.disband(friendly);
            if (session.kingdoms.hasRealm(rival)) session.kingdoms.disband(rival);
            level.getServer().getPlayerList().remove(owner);
        });
        session.kingdoms.create(friendly, friendlyName);
        session.kingdoms.create(rival, rivalName);
        train(session, friendly, guard);
        useRouteForFixtureGuard(test, guard, new GeneratedPatrol(route, false, List.of()));
        VillageDefense.assignGuard(guard, friendly, VillageDefense.Role.PATROL, station, List.of());

        test.startSequence().thenWaitUntil(() ->
                test.assertTrue(near(guard, checkpoint), "Native movement reaches the first district checkpoint"))
                .thenWaitUntil(() -> test.assertTrue(near(guard, alternate),
                        "The patrol reaches the alternate checkpoint with its usual waypoint blocked"))
                .thenExecute(() -> {
                    test.assertTrue(level.getBlockState(blocked).is(Blocks.STONE), "The obstruction is still in place");
                    enemy[0] = spawnAt(test, checkpoint);
                    enemy[0].setNoAi(true);
                    enemy[0].getAttribute(Attributes.MAX_HEALTH).setBaseValue(100.0);
                    enemy[0].setHealth(enemy[0].getMaxHealth());
                    train(session, rival, enemy[0]);
                    session.defense.onAttack(guard, enemy[0]);
                }).thenWaitUntil(() -> test.assertTrue(guard.isAggressive() && guard.distanceToSqr(enemy[0]) < 25,
                        "An attack draws the patrol guard to the opponent"))
                .thenExecute(() -> {
                    enemy[0].discard();
                }).thenWaitUntil(() -> test.assertTrue(!guard.isAggressive() && (near(guard, alternate) || near(guard, station)),
                        "The guard leaves combat and physically rejoins its district patrol after the threat ends"))
                .thenSucceed();
    }

    private static void train(Session session, UUID owner, Villager guard) {
        session.kingdoms.recruit(owner, guard.getUUID());
        session.roster.register(guard.getUUID(), null, true);
        session.roster.commission(guard.getUUID(), NpcRoster.Role.INFANTRY);
    }

    private static Villager spawnAt(GameTestHelper test, BlockPos position) {
        var level = test.getLevel();
        var villager = EntityTypes.VILLAGER.create(level, EntitySpawnReason.COMMAND);
        if (villager == null) throw test.assertionException("Could not create a patrol fixture villager");
        villager.snapTo(Vec3.atBottomCenterOf(position));
        test.assertTrue(level.addFreshEntity(villager), "Villager enters the patrol arena");
        return villager;
    }

    private static boolean near(Villager guard, BlockPos point) {
        return guard.distanceToSqr(Vec3.atBottomCenterOf(point)) <= 4;
    }

    private static List<BlockPos> routeAroundGeneratedTurn(GameTestHelper test) {
        var layout = new CityLayout(BlockPos.ZERO, 256, KingdomOptions.Scale.SMALL, true);
        for (int group = 0; group < 20; group++) {
            var route = layout.innerPatrol(group);
            for (int index = 0; index + 2 < route.size(); index++) {
                var first = route.get(index);
                var second = route.get(index + 1);
                var third = route.get(index + 2);
                if (first.distSqr(second) != 64 || second.distSqr(third) != 64
                        || first.getX() == third.getX() || first.getZ() == third.getZ()) continue;
                var fourth = first.offset(third.getX() - second.getX(), 0, third.getZ() - second.getZ());
                int west = Math.min(first.getX(), third.getX());
                int north = Math.min(first.getZ(), third.getZ());
                return List.of(first, second, third, fourth).stream()
                        .map(point -> test.absolutePos(new BlockPos(3 + point.getX() - west, 1, 3 + point.getZ() - north)))
                        .toList();
            }
        }
        throw test.assertionException("Expected a generated patrol turn with two eight-block road segments");
    }

    @SuppressWarnings("unchecked")
    private static void useRouteForFixtureGuard(GameTestHelper test, Villager guard, GeneratedPatrol route) {
        try {
            // No extra generated territory is needed inside the shared GameTest world.
            var resolver = VillageDefense.class.getDeclaredField("configuredPatrol");
            resolver.setAccessible(true);
            var original = (BiFunction<Villager, Assignment, GeneratedPatrol>) resolver.get(null);
            resolver.set(null, (BiFunction<Villager, Assignment, GeneratedPatrol>)
                    (actor, assignment) -> actor == guard ? route : original.apply(actor, assignment));
            test.runBeforeTestEnd(() -> {
                try {
                    resolver.set(null, original);
                } catch (IllegalAccessException failure) {
                    throw new IllegalStateException("Could not restore the native patrol resolver", failure);
                }
            });
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Could not install the test guard's generated route", failure);
        }
    }
}
