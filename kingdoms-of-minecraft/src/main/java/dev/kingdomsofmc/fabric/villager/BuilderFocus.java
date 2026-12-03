package dev.kingdomsofmc.fabric.villager;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.control.LookControl;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** A builder's short-lived aim belongs to its current block operation. */
public final class BuilderFocus extends LookControl {
    private static final int AIM_TIMEOUT = 20;
    private static final float TURN_STEP = 30;
    private static final double ACCEPTED_ALIGNMENT = 0.95;

    private final Villager villager;
    private BlockPos work;
    private long expiresAt;
    private boolean relaxingPitch;

    public BuilderFocus(Villager villager) {
        super(villager);
        this.villager = villager;
    }

    public static void lookAt(Villager villager, BlockPos block) {
        if (villager.level() instanceof ServerLevel level && villager.getLookControl() instanceof BuilderFocus control) {
            control.work = block.immutable();
            control.expiresAt = level.getGameTime() + AIM_TIMEOUT;
            control.relaxingPitch = false;
        }
    }

    public static void clear(Villager villager) {
        if (villager.getLookControl() instanceof BuilderFocus control) control.releaseWork();
    }

    public static BlockPos target(Villager villager) {
        return villager.getLookControl() instanceof BuilderFocus control && control.aiming() ? control.work : null;
    }

    public static boolean facing(Villager villager, BlockPos block) {
        Vec3 toward = Vec3.atCenterOf(block).subtract(villager.getEyePosition()).normalize();
        Vec3 look = Vec3.directionFromRotation(villager.getXRot(), villager.getYHeadRot());
        return toward.dot(look) >= ACCEPTED_ALIGNMENT;
    }

    public static boolean ignoresPlayer(Villager villager, Entity entity) {
        return entity instanceof Player && (target(villager) != null
                || VillagerPresentation.professionLook(villager) == VillagerPresentation.ProfessionLook.BUILDER
                && entity != villager.getTradingPlayer());
    }

    @Override
    public void setLookAt(Entity entity) {
        if (!ignoresPlayer(villager, entity)) super.setLookAt(entity);
    }

    @Override
    public void setLookAt(Entity entity, float yaw, float pitch) {
        if (!ignoresPlayer(villager, entity)) super.setLookAt(entity, yaw, pitch);
    }

    @Override
    public void setLookAt(double x, double y, double z, float yaw, float pitch) {
        if (aiming()) return;
        releaseWork();
        super.setLookAt(x, y, z, yaw, pitch);
    }

    @Override
    protected boolean resetXRotOnTick() {
        return work == null && !relaxingPitch;
    }

    @Override
    public void tick() {
        if (aiming()) {
            super.setLookAt(work.getX() + 0.5, work.getY() + 0.5, work.getZ() + 0.5, TURN_STEP, TURN_STEP);
            getYRotD().ifPresent(yaw -> {
                float body = Mth.approachDegrees(villager.getYRot(), yaw, TURN_STEP);
                villager.setYRot(body);
                villager.setYBodyRot(body);
            });
        } else releaseWork();
        super.tick();
        if (relaxingPitch && !isLookingAtTarget()) {
            float pitch = Mth.approachDegrees(villager.getXRot(), 0, TURN_STEP);
            villager.setXRot(pitch);
            relaxingPitch = pitch != 0;
        }
    }

    private boolean aiming() {
        return work != null && villager.level().getGameTime() < expiresAt && !villager.isSleeping();
    }

    private void releaseWork() {
        if (work == null) return;
        work = null;
        lookAtCooldown = 0;
        relaxingPitch = !villager.isSleeping();
    }
}
