package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.territory.RealmStyle;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import com.mojang.serialization.JsonOps;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import dev.kingdomsofmc.fabric.villager.VillagerPresentation;
import dev.kingdomsofmc.fabric.wanderer.Wanderers;
import dev.kingdomsofmc.fabric.wanderer.Wanderers.Career;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;

public final class RecruitmentOrdersSmoke {
    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 180)
    public void residentCareersRequireIntactWorkplacesAndTheBuilderCap(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        var player = test.makeMockServerPlayerInLevel();
        var owner = player.getUUID();
        player.setGameMode(GameType.SURVIVAL);
        BlockPos center = test.absolutePos(new BlockPos(8, 1, 8)).offset(6_000, 60, 12_000);
        player.snapTo(Vec3.atBottomCenterOf(center));
        var touchedChunks = new HashSet<ChunkPos>();
        for (int x : new int[]{-4, 4}) for (int z : new int[]{-4, 4}) {
            var chunk = ChunkPos.containing(center.offset(x, 0, z));
            if (level.setChunkForced(chunk.x(), chunk.z(), true)) touchedChunks.add(chunk);
        }
        test.runBeforeTestEnd(() -> touchedChunks.forEach(chunk -> level.setChunkForced(chunk.x(), chunk.z(), false)));
        for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++) {
            level.setBlockAndUpdate(center.offset(x, -1, z), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(center.offset(x, 4, z), Blocks.STONE.defaultBlockState());
        }
        session.territories.found(level, owner, "Careers" + owner.toString().substring(0, 6), "Careers",
                TerritoryBounds.between(level.dimension().identifier(), center.offset(-4, -1, -4),
                        center.offset(4, 4, 4), false), RealmStyle.DEFAULT);
        var workers = new ArrayList<Villager>();
        test.runBeforeTestEnd(() -> {
            for (var worker : workers) {
                session.settlements.onReleased(worker);
                session.wanderers.onUnload(worker);
                session.roster.remove(worker.getUUID());
                worker.discard();
            }
            if (session.kingdoms.hasRealm(owner)) TestManagement.dissolve(player);
            level.getServer().getPlayerList().remove(player);
        });
        for (int index = 0; index < 3; index++) {
            var worker = EntityTypes.VILLAGER.create(level, EntitySpawnReason.COMMAND);
            if (worker == null) throw test.assertionException("A native villager is needed for the career test");
            worker.snapTo(Vec3.atBottomCenterOf(center.offset(index - 2, 0, 1)));
            test.assertTrue(level.addFreshEntity(worker), "The career test adds a native villager");
            workers.add(worker);
            TestManagement.recruit(player, worker);
            if (index == 0) {
                var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
                worker.saveWithoutId(output);
                var stored = output.buildResult();
                var attachments = stored.getCompound("fabric:attachments").orElseGet(CompoundTag::new);
                attachments.putString("kingdomsofmc:resident_career", "civilian");
                stored.put("fabric:attachments", attachments);
                worker.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), stored));
            } else {
                session.wanderers.receiveDirectCivilian(worker);
            }
            var head = center.offset(index * 2 - 2, 0, -3);
            var bed = Blocks.BED.red().defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH);
            level.setBlockAndUpdate(head, bed.setValue(BedBlock.PART, BedPart.HEAD));
            level.setBlockAndUpdate(head.south(), bed.setValue(BedBlock.PART, BedPart.FOOT));
            session.settlements.designateHome(player, worker, head);
        }
        var first = workers.getFirst();
        test.assertTrue(Wanderers.selectedCareer(first) == Career.CIVILIAN && session.actions.career(first) == null,
                "The previously saved Civilian is still unskilled and may make the first occupation choice");
        test.assertTrue(Wanderers.careerPending(workers.get(1)) && session.actions.career(workers.get(1)) == null,
                "A newly recruited resident is also eligible to make the first occupation choice");
        level.setBlockAndUpdate(center.south(2), Blocks.IRON_ORE.defaultBlockState());
        level.setBlockAndUpdate(center.offset(1, 0, 2), Blocks.LECTERN.defaultBlockState());
        for (Career unavailable : List.of(Career.MINER, Career.LIBRARIAN, Career.INFANTRY)) {
            test.assertValueEqual(session.actions.careerLock(player, owner, first, unavailable), "profession.need_structure",
                    "Loose ore or a table cannot replace a completed career blueprint");
            rejectCareer(test, () -> session.actions.changeCareer(player, first, unavailable));
        }
        session.actions.changeCareer(player, first, Career.BUILDER);
        session.actions.changeCareer(player, workers.get(1), Career.BUILDER);
        test.assertValueEqual(session.actions.careerLock(player, owner, workers.get(2), Career.BUILDER),
                "profession.builder_cap", "At most two residents in the realm may become builders");
        rejectCareer(test, () -> session.actions.changeCareer(player, workers.get(2), Career.BUILDER));
        session.wanderers.onUnload(first);
        session.wanderers.onLoad(first);
        test.assertValueEqual(session.actions.career(first), Career.BUILDER, "The UUID keeps its assigned career when loaded");
        test.assertValueEqual(VillagerPresentation.professionLook(first), VillagerPresentation.ProfessionLook.BUILDER,
                "The builder outfit synchronizes without actual equipment");
        test.assertTrue(first.getMainHandItem().isEmpty(), "The visual hammer never produces a free item");
        test.assertValueEqual(session.actions.careerLock(player, owner, first, Career.SMITH), "profession.fixed",
                "A builder keeps their career even if a different one is requested");
        rejectCareer(test, () -> session.actions.changeCareer(player, first, Career.SMITH));
        test.startSequence().thenWaitUntil(() -> test.assertTrue(level.getEntity(first.getUUID()) == first,
                "The forced test chunk finishes entity registration and finds the original NPC")).thenSucceed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 180)
    public void legacyBuilderCapKeepsTheOriginalResidentsAndCareerRecords(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        var player = test.makeMockServerPlayerInLevel();
        var owner = player.getUUID();
        var center = test.absolutePos(new BlockPos(8, 3, 8));
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) {
            level.setBlockAndUpdate(center.offset(x, -1, z), Blocks.STONE.defaultBlockState());
            for (int y = 0; y < 3; y++) {
                level.setBlockAndUpdate(center.offset(x, y, z), Blocks.AIR.defaultBlockState());
            }
            level.setBlockAndUpdate(center.offset(x, 3, z), Blocks.STONE.defaultBlockState());
        }
        player.snapTo(Vec3.atBottomCenterOf(center));
        session.territories.found(level, owner, "Legacy" + owner.toString().substring(0, 6), "Legacy Builders",
                TerritoryBounds.between(level.dimension().identifier(), center.offset(-3, -1, -3),
                        center.offset(3, 3, 3), false), RealmStyle.DEFAULT);

        UUID retainedFirst = new UUID(Long.MIN_VALUE, UUID.randomUUID().getLeastSignificantBits());
        UUID retainedSecond = new UUID(Long.MIN_VALUE, UUID.randomUUID().getLeastSignificantBits());
        UUID loadedId = UUID.randomUUID();
        UUID unloadedId = new UUID(Long.MAX_VALUE, UUID.randomUUID().getLeastSignificantBits());
        for (UUID id : List.of(retainedFirst, retainedSecond, loadedId, unloadedId)) {
            session.kingdoms.recruit(owner, id);
            session.roster.register(id, null, true);
            session.roster.assign(id, Role.BUILDER);
        }
        session.roster.addExperience(loadedId, 15);
        session.roster.addExperience(unloadedId, 27);
        var demoted = legacyBuilder(test, loadedId, center.offset(-1, 0, 1));
        var late = legacyBuilder(test, unloadedId, center.offset(2, 0, 1));
        test.runBeforeTestEnd(() -> {
            for (var worker : List.of(demoted, late)) {
                session.settlements.onReleased(worker);
                worker.discard();
            }
            if (session.kingdoms.hasRealm(owner)) TestManagement.dissolve(player);
            level.getServer().getPlayerList().remove(player);
        });
        test.assertTrue(level.addFreshEntity(demoted), "An old builder loads under the original UUID");
        var head = center.north(3);
        var bed = Blocks.BED.red().defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH);
        level.setBlockAndUpdate(head, bed.setValue(BedBlock.PART, BedPart.HEAD));
        level.setBlockAndUpdate(head.south(), bed.setValue(BedBlock.PART, BedPart.FOOT));
        test.startSequence().thenWaitUntil(() -> test.assertTrue(level.getEntity(loadedId) == demoted,
                "The old resident reaches the entity registry")).thenExecute(() -> {
            session.settlements.designateHome(player, demoted, head);
            session.reconcileBuilderLimit(owner);
            for (UUID retained : List.of(retainedFirst, retainedSecond)) {
                test.assertValueEqual(session.roster.find(retained).orElseThrow().role(), Role.BUILDER,
                        "The same two builder slots are retained deterministically");
            }
            test.assertTrue(demoted.isAlive() && level.getEntity(loadedId) == demoted
                            && session.kingdoms.citizenOwner(loadedId).filter(owner::equals).isPresent(),
                    "A migrated builder remains the same living resident");
            test.assertTrue(session.settlements.hasAssignedHome(demoted), "Migration keeps the existing home");
            test.assertTrue(session.actions.career(demoted) == null
                            && session.roster.find(loadedId).orElseThrow().experience() == 15,
                    "A migrated resident may choose a different career and keeps their experience");
            test.assertTrue(session.roster.find(unloadedId).filter(profile -> profile.role() == Role.CIVILIAN
                            && profile.experience() == 27).isPresent(),
                    "An unloaded resident can be demoted without losing their existing profile");
            test.assertTrue(level.addFreshEntity(late), "The unloaded resident keeps the original UUID");
        }).thenWaitUntil(() -> {
            test.assertTrue(level.getEntity(unloadedId) == late, "The old resident has reached the entity registry");
            test.assertTrue(session.actions.career(late) == null && Wanderers.selectedCareer(late) == Career.CIVILIAN
                            && VillagerPresentation.professionLook(late) == VillagerPresentation.ProfessionLook.CIVILIAN,
                    "An old builder attachment cannot undo the saved demotion when its chunk loads");
        }).thenSucceed();
    }

    private static Villager legacyBuilder(GameTestHelper test, UUID id, BlockPos position) {
        var level = test.getLevel();
        var late = EntityTypes.VILLAGER.create(level, EntitySpawnReason.LOAD);
        if (late == null) throw test.assertionException("A native villager is needed for the migrated career");
        var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        late.saveWithoutId(output);
        var stored = output.buildResult();
        var attachments = new CompoundTag();
        attachments.putString("kingdomsofmc:resident_career", "builder");
        stored.put("fabric:attachments", attachments);
        late.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), stored));
        late.setUUID(id);
        late.snapTo(Vec3.atBottomCenterOf(position));
        return late;
    }

    private static void rejectCareer(GameTestHelper test, Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException | IllegalStateException expected) {
            return;
        }
        throw test.assertionException("The locked profession was accepted");
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 350)
    public void unassignedSoldierWaitsAndPatrolOrderRoundTrips(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        var player = test.makeMockServerPlayerInLevel();
        var owner = player.getUUID();
        var center = test.absolutePos(new BlockPos(8, 1, 8));
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-7, -1, -7), center.offset(7, -1, 7))) {
            level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
        }
        player.setGameMode(GameType.SURVIVAL);
        player.snapTo(Vec3.atBottomCenterOf(center));
        player.setYRot(0);
        session.kingdoms.create(owner, "Patrol" + owner.toString().substring(0, 6));
        test.runBeforeTestEnd(() -> {
            session.army.remove(owner);
            session.territories.removeRealm(owner);
            session.kingdoms.disband(owner);
            level.getServer().getPlayerList().remove(player);
        });
        var bounds = TerritoryBounds.between(level.dimension().identifier(), center.offset(-6, 0, -6),
                center.offset(6, 0, 6), false);
        session.territories.claim(level, owner, owner, "Patrol territory", bounds);
        var soldier = test.spawn(EntityTypes.VILLAGER, new BlockPos(6, 1, 8));
        var id = soldier.getUUID();
        session.kingdoms.recruit(owner, id);
        session.roster.register(id, null, true);
        session.roster.commission(id, Role.INFANTRY);
        VillageDefense.registerUnissuedService(soldier);
        for (int x = 1; x <= 15; x++) for (int z = 1; z <= 15; z++) test.setBlock(x, 9, z, Blocks.AIR);
        var standby = soldier.position();
        test.runBeforeTestEnd(() -> {
            session.roster.remove(id);
            soldier.discard();
        });
        test.startSequence().thenIdle(90).thenExecute(() -> {
            test.assertTrue(soldier.distanceToSqr(standby) <= 2.25, "The unassigned soldier stays at its standby post");
            session.army.issue(session, player, owner, ArmyOrders.Mode.PATROL, center, id);
            var codec = ArmyOrders.TYPE.codec();
            var saved = codec.encodeStart(JsonOps.INSTANCE, session.army).getOrThrow();
            var restored = codec.parse(JsonOps.INSTANCE, saved).getOrThrow();
            test.assertValueEqual(codec.encodeStart(JsonOps.INSTANCE, restored).getOrThrow(), saved,
                    "The native saved order retains its route, soldier and destination");
        }).thenWaitUntil(() -> test.assertTrue(soldier.distanceToSqr(standby) > 3 * 3,
                "A soldier actually walks on its new assigned patrol route from " + standby
                        + " to " + soldier.position())).thenSucceed();
    }
}
