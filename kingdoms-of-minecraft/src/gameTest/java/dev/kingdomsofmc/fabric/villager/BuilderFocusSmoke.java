package dev.kingdomsofmc.fabric.villager;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.behavior.EntityTracker;
import net.minecraft.world.entity.ai.behavior.LookAtTargetSink;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.phys.Vec3;

public final class BuilderFocusSmoke {
    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 40)
    public void workAimOverridesNearbyPlayersAndOtherLookRequests(GameTestHelper test) {
        var level = test.getLevel();
        var origin = new BlockPos(7, 12, 10);
        var worker = test.spawn(EntityTypes.VILLAGER, origin);
        worker.setNoAi(true);
        VillagerPresentation.setProfessionLook(worker, VillagerPresentation.ProfessionLook.BUILDER);

        var observer = test.makeMockServerPlayerInLevel();
        observer.setPos(Vec3.atBottomCenterOf(test.absolutePos(origin.east())));
        var look = worker.getLookControl();
        look.setLookAt(observer, 30, 30);
        test.assertTrue(!look.isLookingAtTarget(), "An idle builder ignores proximity look goals for players");

        var brainLook = new LookMemory();
        var brain = worker.getBrain();
        brain.setMemory(MemoryModuleType.LOOK_TARGET, new EntityTracker(observer, true));
        brainLook.update(level, worker);
        test.assertTrue(!brain.hasMemoryValue(MemoryModuleType.LOOK_TARGET) && !look.isLookingAtTarget(),
                "An idle builder discards a player's Vanilla Brain look request");

        BlockPos work = test.absolutePos(origin.west(2).above());
        worker.setYHeadRot(-90);
        worker.setYRot(-90);
        worker.setYBodyRot(-90);
        BuilderFocus.lookAt(worker, work);
        for (int tick = 0; tick < 7; tick++) {
            float oldHead = worker.getYHeadRot();
            look.setLookAt(observer);
            look.setLookAt(observer.getEyePosition());
            look.tick();
            test.assertTrue(Math.abs(Mth.wrapDegrees(worker.getYHeadRot() - oldHead)) <= 30.01,
                    "Builder head rotation uses a bounded step");
        }
        test.assertTrue(work.equals(BuilderFocus.target(worker)) && BuilderFocus.facing(worker, work)
                        && Math.abs(Mth.wrapDegrees(worker.getYRot() - worker.getYHeadRot())) < 10,
                "Active work holds gaze and body on the block despite a player on the opposite side");

        BuilderFocus.clear(worker);
        look.tick();
        test.assertTrue(BuilderFocus.target(worker) == null && !look.isLookingAtTarget(),
                "Finishing the job releases the look target");
        VillagerPresentation.setProfessionLook(worker, VillagerPresentation.ProfessionLook.FARMER);
        brain.setMemory(MemoryModuleType.LOOK_TARGET, new EntityTracker(observer, true));
        brainLook.update(level, worker);
        test.assertTrue(brain.hasMemoryValue(MemoryModuleType.LOOK_TARGET) && look.isLookingAtTarget(),
                "The nearby-player behavior still applies to other villagers");
        test.succeed();
    }

    private static final class LookMemory extends LookAtTargetSink {
        private LookMemory() {
            super(45, 90);
        }

        private void update(ServerLevel level, Villager worker) {
            tick(level, worker, level.getGameTime());
        }
    }
}
