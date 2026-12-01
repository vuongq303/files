package dev.kingdomsofmc.fabric.medieval.settlement;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

public final class CivilianScheduleSmoke {
    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 120)
    public void civilianFollowsDayWorkAndNightBedInsteadOfRandomRoutes(GameTestHelper test) {
        var level = test.getLevel();
        var data = SettlementData.TYPE.constructor().get();
        var schedule = new CivilianSchedule(data, (realm, lostPosition) -> false);
        var group = UUID.randomUUID();
        var worker = villager(test, new BlockPos(6, 12, 10));
        worker.setNoAi(true);
        var bed = bedAndRoof(test, new BlockPos(8, 12, 10));
        var localStation = new BlockPos(16, 12, 10);
        test.setBlock(localStation, Blocks.LECTERN);
        for (var direction : Direction.Plane.HORIZONTAL) test.setBlock(localStation.relative(direction).below(), Blocks.STONE);
        var station = test.absolutePos(localStation);
        whenCovered(test, () -> {
            long originalTime = level.getDefaultClockTime();
            long now = level.getGameTime();
            try {
                test.setTime(6_000);
                schedule.update(worker, group, null, bed, pos -> true, now, false, false, false, station);
                var brain = worker.getBrain();
                var destination = brain.getMemory(MemoryModuleType.WALK_TARGET).orElseThrow()
                        .getTarget().currentBlockPosition();
                test.assertTrue(destination.distManhattan(station) == 1,
                        "The civilian walks toward a standable waypoint beside its fixed workstation");
                worker.snapTo(Vec3.atBottomCenterOf(destination));
                schedule.update(worker, group, null, bed, pos -> true, now + 1, false, false, false, station);
                test.assertTrue(CivilianSchedule.permitsNativeWork(worker) && !brain.hasMemoryValue(MemoryModuleType.WALK_TARGET),
                        "The work goal yields to actual vanilla duties on arrival");
                test.setTime(18_000);
                schedule.update(worker, group, null, bed, pos -> true, now + 2, false, false, false, station);
                test.assertTrue(!CivilianSchedule.permitsNativeWork(worker)
                                && brain.getMemory(MemoryModuleType.WALK_TARGET).filter(target ->
                                target.getTarget().currentBlockPosition().distManhattan(bed) <= 2).isPresent(),
                        "Dusk replaces the daytime commute with a home route");
                worker.snapTo(Vec3.atBottomCenterOf(bed.south()));
                schedule.update(worker, group, null, bed, pos -> true, now + 3, false, false, false, station);
                test.assertTrue(worker.isSleeping(), "The civilian sleeps in the assigned bed");

                var escortTarget = new WalkTarget(station, 0.6F, 2);
                brain.setMemory(MemoryModuleType.WALK_TARGET, escortTarget);
                schedule.update(worker, group, null, bed, pos -> true, now + 4, true, true, false, station);
                test.assertTrue(!worker.isSleeping() && CivilianSchedule.blocksNativeSleep(worker)
                                && brain.getMemory(MemoryModuleType.WALK_TARGET).orElse(null) == escortTarget,
                        "The explicit escort wakes the civilian and retains its route even at night during an alert");
                worker.snapTo(Vec3.atBottomCenterOf(bed.south()));
                schedule.update(worker, group, null, bed, pos -> true, now + 5, false, false, false, station);
                test.assertTrue(worker.isSleeping() && data.homes.get(worker.getUUID()).bed().equals(bed),
                        "The original assigned bed becomes active when escort ends");
            } finally {
                test.setTime(originalTime);
            }
            test.succeed();
        }, bed.above());
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 120)
    public void unassignedVanillaVillagerStaysAtItsWaitPoint(GameTestHelper test) {
        BlockPos position = new BlockPos(7, 12, 8);
        test.setBlock(position.below(), Blocks.STONE);
        var resident = villager(test, position);
        Vec3 initial = resident.position();
        test.runAfterDelay(100, () -> {
            test.assertTrue(resident.distanceToSqr(initial) < 0.25
                            && !resident.getBrain().hasMemoryValue(MemoryModuleType.WALK_TARGET),
                    "An independent villager with no nearby home or workstation does not follow a random walk target");
            test.succeed();
        });
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 120)
    public void residentCanSleepFromTheAccessibleFootOfItsAssignedBed(GameTestHelper test) {
        var level = test.getLevel();
        var schedule = new CivilianSchedule(SettlementData.TYPE.constructor().get(), (realm, lostPosition) -> false);
        var group = UUID.randomUUID();
        var bed = bedAndRoof(test, new BlockPos(8, 12, 10));
        var resident = villager(test, new BlockPos(8, 12, 12));
        resident.setNoAi(true);
        resident.snapTo(Vec3.atBottomCenterOf(bed.south(2)).add(0, 0, 0.35));
        whenCovered(test, () -> {
            long originalTime = level.getDefaultClockTime();
            try {
                test.setTime(18_000);
                test.assertTrue(!bed.closerToCenterThan(resident.position(), 2.15)
                                && bed.south().closerToCenterThan(resident.position(), 2.15),
                        "The bedroom walkway reaches the paired bed foot while the head is outside interaction range");
                schedule.update(resident, group, null, bed, pos -> pos.equals(bed), level.getGameTime(), false);
                test.assertTrue(resident.isSleeping() && resident.getSleepingPos().filter(bed::equals).isPresent()
                                && level.getBlockState(bed).getValue(BedBlock.OCCUPIED),
                        "The resident using the accessible foot sleeps at the canonical assigned bed head");
            } finally {
                test.setTime(originalTime);
            }
            test.succeed();
        }, bed.above());
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 120)
    public void bedsAreExclusivePersistentAndDriveNativeSleep(GameTestHelper test) {
        var level = test.getLevel();
        var data = SettlementData.TYPE.constructor().get();
        var schedule = new CivilianSchedule(data, (realm, lostPosition) -> false);
        var group = UUID.randomUUID();
        var first = villager(test, new BlockPos(7, 12, 10));
        var second = villager(test, new BlockPos(10, 12, 10));
        var third = villager(test, new BlockPos(15, 12, 10));
        first.setNoAi(true);
        second.setNoAi(true);
        third.setNoAi(true);
        var bed = bedAndRoof(test, new BlockPos(8, 12, 10));
        var another = bedAndRoof(test, new BlockPos(12, 12, 10));
        whenCovered(test, () -> {
            long originalTime = level.getDefaultClockTime();
            long now = level.getGameTime();
            try {
                test.setTime(6_000);
                schedule.update(first, group, null, bed, pos -> pos.equals(bed) || pos.equals(another), now, false);
                schedule.update(second, group, null, another, pos -> pos.equals(bed) || pos.equals(another), now, false);
                test.assertTrue(data.homes.get(first.getUUID()).bed().equals(bed), "The first resident claims the closest bed");
                test.assertTrue(data.homes.get(second.getUUID()).bed().equals(another), "Two residents cannot claim the same bed");
                test.assertTrue(first.getBrain().getMemory(MemoryModuleType.HOME).orElseThrow().pos().equals(bed),
                        "Saved assignment is linked to the villager's native HOME POI");
                test.assertTrue(!first.isSleeping() && schedule.shortage(group) == 0, "An assigned home is available during the day");
                schedule.update(third, group, null, bed, pos -> pos.equals(bed), now, false);
                test.assertTrue(schedule.lackingHome(third), "A third resident cannot reserve another civilian's bed");

                var reloaded = new CivilianSchedule(data, (realm, lostPosition) -> false);
                first.snapTo(Vec3.atBottomCenterOf(bed.south(4)));
                test.setTime(18_000);
                reloaded.update(first, group, null, bed, pos -> pos.equals(bed), now + 1, false);
                test.assertTrue(first.getBrain().getMemory(MemoryModuleType.WALK_TARGET).isPresent(),
                        "Dusk gives the villager a native path target instead of teleporting to its bed");
                first.snapTo(Vec3.atBottomCenterOf(bed.south()));
                reloaded.update(first, group, null, bed, pos -> pos.equals(bed), now + 2, false);
                test.assertTrue(first.isSleeping() && first.getPose() == Pose.SLEEPING
                                && first.getSleepingPos().orElseThrow().equals(bed)
                                && level.getBlockState(bed).getValue(BedBlock.OCCUPIED),
                        "The villager actually lies down in its reserved native bed");
                test.setTime(1_000);
                reloaded.update(first, group, null, bed, pos -> pos.equals(bed), now + 3, false);
                test.assertTrue(!first.isSleeping() && !level.getBlockState(bed).getValue(BedBlock.OCCUPIED)
                                && data.homes.get(first.getUUID()).bed().equals(bed),
                        "Sunrise wakes the resident and retains its address for the next night");
                reloaded.forget(first);
                test.assertTrue(!data.homes.containsKey(first.getUUID()), "Leaving civilian duty releases the stored address");
            } finally {
                test.setTime(originalTime);
            }
            test.succeed();
        }, bed.above(), another.above());
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 120)
    public void shortagesSeekShelterAndAlertsInterruptSleep(GameTestHelper test) {
        var level = test.getLevel();
        var data = SettlementData.TYPE.constructor().get();
        var schedule = new CivilianSchedule(data, (realm, lostPosition) -> false);
        var group = UUID.randomUUID();
        var resident = villager(test, new BlockPos(8, 12, 10));
        var sleeper = villager(test, new BlockPos(18, 12, 10));
        resident.setNoAi(true);
        sleeper.setNoAi(true);
        var bed = bedAndRoof(test, new BlockPos(20, 12, 10));
        var shelterRelative = new BlockPos(8, 12, 9);
        var shelter = test.absolutePos(shelterRelative);
        test.setBlock(shelterRelative.below(), Blocks.STONE);
        test.setBlock(shelterRelative.above(2), Blocks.STONE);
        whenCovered(test, () -> {
            long originalTime = level.getDefaultClockTime();
            long now = level.getGameTime();
            try {
                test.setTime(18_000);
                schedule.update(resident, group, null, resident.blockPosition(), pos -> pos.equals(shelter), now, false);
                test.assertTrue(schedule.lackingHome(resident) && schedule.shortage(group) == 1
                                && resident.getBrain().getMemory(MemoryModuleType.WALK_TARGET)
                                .filter(target -> target.getTarget().currentBlockPosition().equals(shelter)).isPresent(),
                        "No admissible bed generates a shortage and a walking route to nearby owned shelter");
                sleeper.snapTo(Vec3.atBottomCenterOf(bed.south()));
                schedule.update(sleeper, group, null, bed, pos -> pos.equals(bed), now + 1, false);
                test.assertTrue(sleeper.isSleeping(), "A civilian with a free private bed sleeps during a quiet night");
                schedule.update(sleeper, group, null, bed, pos -> pos.equals(bed), now + 2, true);
                test.assertTrue(!sleeper.isSleeping() && CivilianSchedule.blocksNativeSleep(sleeper)
                                && data.homes.containsKey(sleeper.getUUID()),
                        "An alert wakes residents without losing their home or allowing immediate vanilla sleep");
                schedule.unload(resident);
                test.assertTrue(schedule.shortage(group) == 0, "The active counter is pruned when a resident unloads");
            } finally {
                test.setTime(originalTime);
            }
            test.succeed();
        }, bed.above(), shelter);
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 120)
    public void designatedBedsUseEitherHalfAndKeepTheOldHomeIfOccupied(GameTestHelper test) {
        var level = test.getLevel();
        var data = SettlementData.TYPE.constructor().get();
        var schedule = new CivilianSchedule(data, (realm, lostPosition) -> false);
        var group = UUID.randomUUID();
        var first = villager(test, new BlockPos(7, 12, 10));
        var second = villager(test, new BlockPos(11, 12, 10));
        first.setNoAi(true);
        second.setNoAi(true);
        var firstBed = bedAndRoof(test, new BlockPos(8, 12, 10));
        var secondBed = bedAndRoof(test, new BlockPos(12, 12, 10));
        whenCovered(test, () -> {
            schedule.designateHome(level, first, group, null, firstBed.south(), pos -> true);
            schedule.designateHome(level, second, group, null, secondBed, pos -> true);
            test.assertTrue(data.homes.get(first.getUUID()).designated()
                            && data.homes.get(first.getUUID()).bed().equals(firstBed),
                    "Selecting the bed foot persists an explicit assignment to its native home POI");
            try {
                schedule.designateHome(level, first, group, null, secondBed, pos -> true);
                throw test.assertionException("An occupied bed was reassigned");
            } catch (IllegalStateException expected) {
                test.assertTrue(expected.getMessage().equals("kingdomsofmc.recruitment.home_occupied"),
                        "Concurrent housemates cannot receive the same bed");
            }
            test.assertTrue(data.homes.get(first.getUUID()).bed().equals(firstBed)
                            && first.getBrain().getMemory(MemoryModuleType.HOME).orElseThrow().pos().equals(firstBed),
                    "Failed reassignment preserves the previous home and native ticket");
            var reloaded = new CivilianSchedule(data, (realm, lostPosition) -> false);
            reloaded.update(first, group, null, secondBed, pos -> true, level.getGameTime(), false);
            test.assertTrue(data.homes.get(first.getUUID()).bed().equals(firstBed), "The assigned bed survives schedule rebuild");
            test.succeed();
        }, firstBed.above(), secondBed.above());
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 120)
    public void aBrokenAssignedBedRequiresManagerReplacementInsteadOfClaimingAnother(GameTestHelper test) {
        var level = test.getLevel();
        var data = SettlementData.TYPE.constructor().get();
        var group = UUID.randomUUID();
        var resident = villager(test, new BlockPos(8, 12, 12));
        resident.setNoAi(true);
        var firstBed = bedAndRoof(test, new BlockPos(8, 12, 10));
        var spareBed = bedAndRoof(test, new BlockPos(12, 12, 10));
        test.setBlock(new BlockPos(12, 11, 12), Blocks.STONE);
        var notices = new java.util.ArrayList<BlockPos>();
        var schedule = new CivilianSchedule(data, (realm, bed) -> {
            test.assertValueEqual(realm, group, "The notice goes to the bed's resident kingdom");
            notices.add(bed);
            return true;
        });
        whenCovered(test, () -> {
            long previousTime = level.getDefaultClockTime();
            long now = level.getGameTime();
            try {
                schedule.designateHome(level, resident, group, null, firstBed, pos -> true);
                test.setTime(18_000);
                schedule.update(resident, group, null, firstBed, pos -> true, now, false);
                test.assertTrue(resident.getSleepingPos().filter(firstBed::equals).isPresent(),
                        "The assigned villager is lying down in their own bed");
                level.removeBlock(firstBed, false);
                schedule.update(resident, group, null, spareBed, pos -> true, now + 1, false);
                schedule.update(resident, group, null, spareBed, pos -> true, now + 2, false);
                test.assertTrue(schedule.lackingHome(resident) && !resident.isSleeping()
                                && resident.getBrain().getMemory(MemoryModuleType.HOME).isEmpty()
                                && data.homes.get(resident.getUUID()).bed().equals(firstBed),
                        "The resident wakes and waits, even with a complete free bed nearby");
                test.assertValueEqual(notices, java.util.List.of(firstBed), "The destroyed assignment sends one reminder");
                schedule.designateHome(level, resident, group, null, spareBed.south(), pos -> true);
                resident.snapTo(Vec3.atBottomCenterOf(spareBed.south()));
                schedule.update(resident, group, null, spareBed, pos -> true, now + 3, false);
                test.assertTrue(!schedule.lackingHome(resident) && resident.getSleepingPos().filter(spareBed::equals).isPresent(),
                        "The manager can reassign the resident to either half of the new bed");
            } finally {
                test.setTime(previousTime);
            }
            test.succeed();
        }, firstBed.above(), spareBed.above());
    }

    private static void whenCovered(GameTestHelper test, Runnable checks, BlockPos... positions) {
        test.startSequence().thenWaitUntil(() -> {
            for (var position : positions) {
                test.assertTrue(!test.getLevel().canSeeSky(position), "Fixture roof light has settled at " + position);
            }
        }).thenExecute(checks);
    }

    private static Villager villager(GameTestHelper test, BlockPos relative) {
        test.setBlock(relative.below(), Blocks.STONE);
        return test.spawn(EntityTypes.VILLAGER, relative);
    }

    private static BlockPos bedAndRoof(GameTestHelper test, BlockPos relative) {
        var level = test.getLevel();
        test.setBlock(relative.above(2), Blocks.STONE);
        test.setBlock(relative.below(), Blocks.STONE);
        test.setBlock(relative.south().below(), Blocks.STONE);
        var bed = test.absolutePos(relative);
        var color = Blocks.BED.white().defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH);
        level.setBlock(bed.south(), color.setValue(BedBlock.PART, BedPart.FOOT), Block.UPDATE_CLIENTS);
        level.setBlock(bed, color.setValue(BedBlock.PART, BedPart.HEAD), Block.UPDATE_CLIENTS);
        return bed;
    }
}
