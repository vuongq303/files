package dev.kingdomsofmc.fabric.medieval.world;

import dev.kingdomsofmc.fabric.medieval.KingdomOptions;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.WallBannerBlock;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.HashSet;
import java.util.List;

public final class CityFortificationSmoke {
    @GameTest(structure = "kingdoms_game_test:royal_castle_arena", maxTicks = 150)
    public void portcullisGatehouseKeepsTheLiftAndNavigationClear(GameTestHelper test) {
        var level = test.getLevel();
        var gate = test.absolutePos(new BlockPos(29, 6, 38));
        var layout = new CityLayout(gate.north(63), KingdomOptions.COMPACT_CITY_WIDTH, KingdomOptions.Scale.SMALL, true);
        var material = MedievalCityPiece.Palette.forProvince("plains");
        var column = columns(test, layout, CityFortifications.PORTCULLIS_GATEHOUSE);
        for (int x = -16; x <= 16; x++) {
            column.x = gate.getX() + x;
            for (int inside = 0; inside <= 16; inside++) {
                column.z = gate.getZ() - inside;
                test.assertTrue(CityFortifications.place(column, layout, material, CityFortifications.PORTCULLIS_GATEHOUSE),
                        "The original gatehouse plot owns the new architecture");
            }
            for (int outside = 1; outside <= 4; outside++) {
                column.z = gate.getZ() + outside;
                CityFortifications.portcullisBridge(column, material, gate.getY() - 1, outside, x);
            }
        }

        int height = CityFortifications.PORTCULLIS_HEIGHT;
        int sweep = height + CityFortifications.PORTCULLIS_LIFT;
        for (int x = -5; x <= 5; x++) {
            for (int dy = 0; dy < sweep; dy++) {
                var at = gate.offset(x, dy, 0);
                test.assertTrue(level.getBlockState(at).isAir(), "The entire vertical lift track has no architectural block");
                test.assertTrue(open(test, at.north()) == (dy < height) && open(test, at.south()) == (dy < height),
                        "The matching lintels keep the lower opening clear and seal off any path over the closed panel");
            }
            for (int lane = 1; lane <= 4; lane++) {
                walkable(test, gate.offset(x, CityFortifications.WALL_HEIGHT, -lane), "Four old wallwalk lanes connect across the new gatehouse");
            }
        }

        for (int side : new int[]{-1, 1}) {
            int tower = 11 * side;
            test.assertTrue(level.getBlockState(gate.offset(tower, 4, 0)).isAir()
                            && level.getBlockState(gate.offset(tower, 4, -1)).is(Blocks.LANTERN)
                            && level.getBlockState(gate.offset(tower, 4, -2)).is(Blocks.DEEPSLATE_BRICKS)
                            && level.getBlockState(gate.offset(tower, 18, -1)).is(Blocks.LANTERN),
                    "Both tall tower bays recess twin lights against dark stone");
            test.assertTrue(level.getBlockState(gate.offset(12 * side, 24, 0)).is(Blocks.STRIPPED_SPRUCE_LOG)
                            && level.getBlockState(gate.offset(tower, 37, -8)).is(Blocks.DEEPSLATE_TILE_SLAB),
                    "Each stone tower has a timber lookout and a steep native hipped roof");
            var eye = Vec3.atBottomCenterOf(gate.offset(3 * side, CityFortifications.WALL_HEIGHT, -1)).add(0, 1.62, 0);
            var aim = Vec3.atBottomCenterOf(gate.offset(3 * side, 0, 20)).add(0, 1.62, 0);
            var line = new ClipContext(eye, eye.lerp(aim, 0.23), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                    CollisionContext.empty());
            test.assertTrue(level.clip(line).getType() == HitResult.Type.MISS, "The side firing slit clears the arch and the bridge canopy");
        }
        test.assertTrue(level.getBlockState(gate.offset(0, 11, 2)).is(Blocks.CHISELED_STONE_BRICKS)
                        && level.getBlockState(gate.offset(0, 18, 3)).is(Blocks.DEEPSLATE_TILE_SLAB)
                        && level.getBlockState(gate.offset(0, -1, 3)).is(Blocks.OAK_PLANKS)
                        && level.getBlockState(gate.offset(6, 1, 4)).is(Blocks.LANTERN),
                "The outer bridge keeps a layered pale arch, dark pitched canopy, wooden deck and low lanterns");
        for (var post : CityFortifications.gatePosts(layout)) walkable(test, post, "The eight old gate stations remain safe");

        // Model the raised panel volume. The gate runtime has separate movement and obstruction tests.
        for (int x = -5; x <= 5; x++) {
            for (int row = 0; row < height; row++) {
                level.setBlock(gate.offset(x, CityFortifications.PORTCULLIS_LIFT + row, 0), Blocks.IRON_BARS.defaultBlockState(), 2);
            }
        }
        var golem = EntityTypes.IRON_GOLEM.create(level, EntitySpawnReason.COMMAND);
        if (golem == null) throw test.assertionException("Could not create the native Iron Golem");
        try {
            var from = gate.south(3);
            var to = gate.north(7);
            golem.snapTo(Vec3.atBottomCenterOf(from));
            golem.setOnGround(true);
            var route = golem.getNavigation().createPath(to, 0);
            test.assertTrue(route != null && route.canReach(), "A native Iron Golem beneath the raised panel can walk from the bridge into the city");
        } finally {
            golem.discard();
        }
        test.succeed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 150)
    public void grandGateUsesRealElevenWideOpeningAndConnectedWallWalk(GameTestHelper test) {
        BlockPos anchor = test.absolutePos(new BlockPos(8, 1, 12));
        BlockPos target = (anchor.getX() & 1) == 0 ? anchor : anchor.east();
        var layout = layout(target.north(127));
        var columns = columns(test, layout);
        var material = MedievalCityPiece.Palette.forProvince("plains");
        for (int x = -7; x <= 7; x++) {
            for (int inlet = 0; inlet <= 9; inlet++) paint(test, columns, layout, material, target.offset(x, 0, -inlet));
        }
        for (int slit : new int[]{-3, 3}) {
            var firingPost = target.offset(slit, 0, -1).atY(CityFortifications.wallWalkY(layout));
            var exterior = target.offset(slit, 0, 9);
            var eye = Vec3.atBottomCenterOf(firingPost).add(0, 1.62, 0);
            var aim = Vec3.atBottomCenterOf(exterior).add(0, 1.62, 0);
            // Preserve the line toward the attacker, stopping past the wall and before the arena barrier.
            var lineOfSight = new ClipContext(eye, eye.lerp(aim, 0.24), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                    CollisionContext.empty());
            var shot = test.getLevel().clip(lineOfSight);
            test.assertTrue(shot.getType() == HitResult.Type.MISS,
                    "The railing has a clear downward firing line. Collision was "
                            + test.getLevel().getBlockState(shot.getBlockPos()) + " at " + shot.getBlockPos());
        }
        for (int x = -5; x <= 5; x++) {
            var at = target.offset(x, 0, 0);
            var gate = test.getLevel().getBlockState(at);
            test.assertTrue(gate.getBlock() instanceof FenceGateBlock
                    && gate.getValue(FenceGateBlock.FACING) == Direction.SOUTH
                    && !gate.getValue(FenceGateBlock.OPEN), "All eleven physical gate leaves start closed and face outward");
            for (int height = 1; height < CityFortifications.GATE_CLEARANCE; height++) {
                test.assertTrue(open(test, at.above(height)), "Twelve-block-high gate aperture at the exterior plane");
                test.assertTrue(open(test, at.north(4).above(height)), "The inner gate passage has the same clear height");
            }
        }
        for (int x = -7; x <= 7; x++) {
            for (int lane = 1; lane <= 4; lane++) {
                var walk = target.offset(x, 0, -lane).atY(CityFortifications.wallWalkY(layout));
                walkable(test, walk, "Four connected three-block-clear lanes across both gatehouse towers");
            }
        }
        var keystone = target.above(19);
        test.assertTrue(test.getLevel().getBlockState(keystone).is(Blocks.CHISELED_STONE_BRICKS)
                && open(test, keystone.below())
                && !open(test, target.offset(5, 17, 0)) && !open(test, target.offset(6, 17, 0)),
                "Raised masonry arch has connected shoulders and an open curve beneath its keystone");
        var towerFront = target.east(11);
        paint(test, columns, layout, material, towerFront.north());
        paint(test, columns, layout, material, towerFront);
        test.assertTrue(open(test, towerFront.above(17))
                && test.getLevel().getBlockState(towerFront.north().above(17)).is(Blocks.IRON_BARS)
                && test.getLevel().getBlockState(towerFront.above(8)).getBlock() instanceof WallBannerBlock,
                "Tower window and banner sit within a recessed outer face");
        test.assertValueEqual(new HashSet<>(CityFortifications.wallPosts(layout)).size(), 20, "Twenty distinct firing posts");
        var posts = CityFortifications.gatePosts(layout);
        test.assertValueEqual(new HashSet<>(posts).size(), 8, "Eight distinct gatehouse posts");
        test.assertTrue(posts.stream().allMatch(post -> layout.contains(post.getX(), post.getZ(), 0)
                && post.getZ() < layout.maxZ()), "Every gate post is behind the wall plane");
        test.assertTrue(posts.contains(target.offset(4, 0, -5)) && posts.contains(target.offset(-4, 0, -5)),
                "Two ground sentries face the gate from inside the passage");
        for (var post : posts) {
            paint(test, columns, layout, material, post);
            walkable(test, post, "The claimed gate guard station is physically walkable");
        }
        for (var lamp : List.of(target.offset(-6, 2, -2), target.offset(6, 2, -7), target.offset(6, 2, -12),
                target.offset(15, 13, -5), target.offset(8, 17, -9), target.offset(13, 23, -3))) {
            paint(test, columns, layout, material, lamp);
            test.assertTrue(test.getLevel().getBlockState(lamp).is(Blocks.LANTERN),
                    "Gate passage, deck, stair rails and tower roof have native light fixtures at " + lamp);
        }
        var chest = target.offset(14, 0, -9);
        paint(test, columns, layout, material, chest);
        test.assertTrue(test.getLevel().getBlockEntity(chest) instanceof RandomizableContainer loot
                && loot.getLootTable() != null
                && loot.getLootTable().identifier().toString().equals("kingdomsofmc:chests/gatehouse"),
                "The gatehouse chest receives its actual loot table");
        test.succeed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 80)
    public void wallCircuitPathCrossesAllCornersTowersStairsAndGate(GameTestHelper test) {
        var anchor = test.absolutePos(new BlockPos(8, 1, 8));
        var layout = layout(new BlockPos(0, anchor.getY(), 0));
        for (int width : new int[]{KingdomOptions.MIN_CITY_WIDTH, layout.width(), KingdomOptions.MAX_CITY_WIDTH}) {
            var sized = new CityLayout(layout.center(), width, KingdomOptions.Scale.SMALL, true);
            var route = CityFortifications.wallCircuit(sized);
            test.assertValueEqual(new HashSet<>(route).size(), route.size(), "Every circuit waypoint is distinct");
            int length = 0;
            for (int i = 0; i < route.size(); i++) {
                BlockPos from = route.get(i);
                BlockPos to = route.get((i + 1) % route.size());
                int dx = Math.abs(from.getX() - to.getX());
                int dz = Math.abs(from.getZ() - to.getZ());
                test.assertTrue(from.getY() == CityFortifications.wallWalkY(sized) && (dx == 0 || dz == 0)
                                && dx + dz > 0 && dx + dz <= 8,
                        "Every step, including the final return, stays on the deck within native navigation range");
                length += dx + dz;
            }
            test.assertValueEqual(length, 4 * (width - 5), "The route covers the full length of all four walls");
        }

        int y = CityFortifications.wallWalkY(layout);
        int west = layout.minX() + 2;
        int east = layout.maxX() - 2;
        int north = layout.minZ() + 2;
        int south = layout.maxZ() - 2;
        for (int x : new int[]{west, east}) {
            for (int z : new int[]{north, south}) {
                var corner = new BlockPos(x, y, z);
                verifyDeckSection(test, layout, anchor, corner.offset(0, 0, z == north ? 5 : -5), corner,
                        corner.offset(x == west ? 5 : -5, 0, 0));
            }
        }
        var landing = CityFortifications.wallStairWaypoint(layout, 0);
        var tower = new BlockPos(landing.getX() - 7, y, north);
        verifyDeckSection(test, layout, anchor, tower.west(10), tower);
        verifyDeckSection(test, layout, anchor, tower, tower.east(10));
        var stairBypass = new BlockPos(landing.getX(), y, north);
        verifyDeckSection(test, layout, anchor, stairBypass.west(4), stairBypass.east(4));
        var bridge = new BlockPos(layout.center().getX(), y, south);
        for (int x = -24; x < 24; x += 8) {
            verifyDeckSection(test, layout, anchor, bridge.east(x), bridge.east(x + 8));
        }
        test.succeed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 180)
    public void villagerTakesPhysicalStairsFromPatrolRoadToDeck(GameTestHelper test) {
        BlockPos desired = test.absolutePos(new BlockPos(2, 1, 8));
        var relative = layout(new BlockPos(0, desired.getY(), 0));
        var offset = CityFortifications.wallStairWaypoint(relative, 0);
        var layout = layout(new BlockPos(desired.getX() - offset.getX(), desired.getY(), desired.getZ() - offset.getZ()));
        var stair = CityFortifications.wallStairRoute(layout, 0);
        var landing = stair.getLast();
        var columns = columns(test, layout);
        var material = MedievalCityPiece.Palette.forProvince("plains");
        for (int x = -1; x <= CityFortifications.WALL_HEIGHT + 3; x++) {
            for (int z = -6; z <= 4; z++) paint(test, columns, layout, material, landing.offset(x, 0, z));
        }
        var from = stair.getFirst();
        var midpoint = stair.get(1);
        var deck = landing.north(3);
        walkable(test, from, "Road reaches the foot of the stair");
        walkable(test, midpoint, "The staircase has a full-height middle landing");
        walkable(test, landing, "The staircase has a full-height top landing");
        walkable(test, deck, "Wallwalk is accessible from the top landing");
        // The top landing opens the parapet at its own column and the next two columns.
        int firstLamp = landing.getX() + 3;
        firstLamp += Math.floorMod(-firstLamp, 8);
        for (int x : new int[]{firstLamp, firstLamp + 8}) {
            var wallLamp = new BlockPos(x, landing.getY() + 1, layout.minZ() + 5);
            var roadLamp = new BlockPos(x, from.getY(), layout.minZ() + 10);
            paint(test, columns, layout, material, wallLamp);
            paint(test, columns, layout, material, roadLamp);
            var parapet = test.getLevel().getBlockState(wallLamp);
            var road = test.getLevel().getBlockState(roadLamp);
            test.assertTrue(parapet.is(Blocks.LANTERN) && road.is(Blocks.TORCH),
                    "Expected lights eight blocks apart beyond the top landing. Parapet at " + wallLamp + " has "
                            + parapet + " and road at " + roadLamp + " has " + road);
        }
        var stairLamp = landing.offset(1, 1, 3);
        test.assertTrue(test.getLevel().getBlockState(stairLamp).is(Blocks.LANTERN),
                "The physical ground-to-deck stair has raised stone-rail lanterns");

        var villager = EntityTypes.VILLAGER.create(test.getLevel(), EntitySpawnReason.COMMAND);
        if (villager == null) throw test.assertionException("Could not create the pathfinding villager");
        villager.snapTo(Vec3.atBottomCenterOf(from));
        test.assertTrue(test.getLevel().addFreshEntity(villager), "Villager joins the fortification fixture");
        var goal = new BlockPos[1];
        test.onEachTick(() -> {
            if (goal[0] != null && test.getTick() % 12 == 0 && villager.onGround()
                    && villager.getNavigation().isDone() && villager.distanceToSqr(Vec3.atBottomCenterOf(goal[0])) > 2) {
                walkTo(test, villager, goal[0]);
            }
        });
        test.startSequence().thenWaitUntil(() -> test.assertTrue(villager.onGround(), "Villager settles on the patrol road"))
                .thenExecute(() -> walkTo(test, villager, goal[0] = midpoint))
                .thenWaitUntil(() -> test.assertTrue(villager.onGround()
                        && villager.distanceToSqr(Vec3.atBottomCenterOf(midpoint)) <= 2,
                        "Villager reaches the middle landing from " + villager.position() + " toward " + midpoint))
                .thenExecute(() -> walkTo(test, villager, goal[0] = deck)).thenWaitUntil(() -> test.assertTrue(
                villager.distanceToSqr(Vec3.atBottomCenterOf(deck)) <= 4,
                            "Villager completes the actual stair path from " + villager.position() + " toward " + deck))
                .thenExecute(villager::discard).thenSucceed();
    }

    private static void walkTo(GameTestHelper test, net.minecraft.world.entity.npc.villager.Villager villager,
                               BlockPos target) {
        var route = villager.getNavigation().createPath(target, 0);
        test.assertTrue(route != null && route.canReach(), "Vanilla villager can find the next landing " + target
                + ". Closest point: " + (route == null ? "none" : route.getEndNode().asBlockPos()));
        villager.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(target, 1.0F, 1));
        test.assertTrue(villager.getNavigation().moveTo(route, 1.0), "Actual villager follows the planned route");
    }

    private static void verifyDeckSection(GameTestHelper test, CityLayout canonical, BlockPos anchor, BlockPos... route) {
        var first = route[0];
        var last = route[route.length - 1];
        int minX = Math.min(first.getX(), last.getX());
        int minZ = Math.min(first.getZ(), last.getZ());
        int width = Math.abs(last.getX() - first.getX());
        int depth = Math.abs(last.getZ() - first.getZ());
        var shift = new BlockPos(anchor.getX() - minX - width / 2, 0, anchor.getZ() - minZ - depth / 2);
        var localized = layout(canonical.center().offset(shift));
        var columns = columns(test, localized);
        var palette = MedievalCityPiece.Palette.forProvince("plains");
        for (int x = -2; x <= width + 2; x++) {
            for (int z = -2; z <= depth + 2; z++) {
                columns.x = minX + shift.getX() + x;
                columns.z = minZ + shift.getZ() + z;
                CityFortifications.place(columns, localized, palette, CityFortifications.FENCE_GATEHOUSE);
            }
        }
        var guard = EntityTypes.VILLAGER.create(test.getLevel(), EntitySpawnReason.COMMAND);
        if (guard == null) throw test.assertionException("Could not create the pathfinding guard");
        for (int i = 0; i + 1 < route.length; i++) {
            var from = route[i].offset(shift);
            var to = route[i + 1].offset(shift);
            int dx = to.getX() - from.getX();
            int dz = to.getZ() - from.getZ();
            for (int step = 0; step <= Math.abs(dx) + Math.abs(dz); step++) {
                var at = from.offset(Integer.signum(dx) * step, 0, Integer.signum(dz) * step);
                walkable(test, at, "Continuous three-block-clear physical deck at " + at);
            }
            guard.snapTo(Vec3.atBottomCenterOf(from));
            guard.setOnGround(true);
            var path = guard.getNavigation().createPath(to, 0);
            test.assertTrue(path != null && path.canReach(), "Native path can cross deck section " + route[i]
                    + " to " + route[i + 1]);
            for (int node = 0; node < path.getNodeCount(); node++) {
                test.assertTrue(path.getNode(node).asBlockPos().getY() == from.getY(),
                        "Native path crosses the fortification without leaving the deck");
            }
        }
    }

    private static CityLayout layout(BlockPos center) {
        return new CityLayout(center, 256, KingdomOptions.Scale.SMALL, true);
    }

    private static MedievalCityPiece.Columns columns(GameTestHelper test, CityLayout layout) {
        return columns(test, layout, CityFortifications.FENCE_GATEHOUSE);
    }

    private static MedievalCityPiece.Columns columns(GameTestHelper test, CityLayout layout, int gatehouseVersion) {
        var section = new CompoundTag();
        var box = new BoundingBox(layout.minX(), test.getLevel().getMinY(), layout.minZ(),
                layout.minX() + 15, test.getLevel().getMaxY() - 1, layout.minZ() + 15);
        section.store("BB", BoundingBox.CODEC, box);
        section.putInt("O", -1);
        section.putString("Scale", "SMALL");
        section.putInt("LayoutVersion", 2);
        if (gatehouseVersion > CityFortifications.FENCE_GATEHOUSE) section.putInt("GatehouseVersion", gatehouseVersion);
        section.putInt("Width", layout.width());
        section.putInt("X", layout.center().getX());
        section.putInt("Y", layout.center().getY());
        section.putInt("Z", layout.center().getZ());
        section.putIntArray("Grades", new int[]{layout.center().getY() - 1, layout.center().getY() - 1,
                layout.center().getY() - 1, layout.center().getY() - 1});
        var context = StructurePieceSerializationContext.fromLevel(test.getLevel());
        var piece = new MedievalCityPiece(context, section);
        test.assertValueEqual(piece.createTag(context).getIntOr("GatehouseVersion", 0), gatehouseVersion,
                "The gatehouse geometry version persists in native structure data");
        return piece.new Columns(test.getLevel(), List.of());
    }

    private static void paint(GameTestHelper test, MedievalCityPiece.Columns column, CityLayout layout,
                              MedievalCityPiece.Palette material, BlockPos point) {
        column.x = point.getX();
        column.z = point.getZ();
        test.assertTrue(CityFortifications.place(column, layout, material, CityFortifications.FENCE_GATEHOUSE),
                "The original fortification builder owns this column");
    }

    private static boolean open(GameTestHelper test, BlockPos at) {
        return test.getLevel().getBlockState(at).getCollisionShape(test.getLevel(), at).isEmpty();
    }

    private static void walkable(GameTestHelper test, BlockPos at, String message) {
        test.assertTrue(test.getLevel().getBlockState(at.below()).isFaceSturdy(test.getLevel(), at.below(), Direction.UP)
                && open(test, at) && open(test, at.above()) && open(test, at.above(2)), message);
    }
}
