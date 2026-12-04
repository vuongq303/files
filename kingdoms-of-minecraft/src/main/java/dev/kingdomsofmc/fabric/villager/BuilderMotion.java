package dev.kingdomsofmc.fabric.villager;

import com.mojang.logging.LogUtils;
import dev.kingdomsofmc.fabric.medieval.world.BuilderScaffolding;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

/** A temporary movement command executed by the villager's normal collision tick. */
public final class BuilderMotion {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final double HORIZONTAL_SPEED = .14D;
    private static final double CLIMB_SPEED = .25D;
    private static final double DESCENT_SPEED = .11D;
    private static final double STEP_EPSILON = 1.0E-6D;
    private static final long RENEWAL_TICKS = 2;
    private static final double SWIM_SPEED = .16D;

    public interface Carrier {
        BuilderMotion kingdoms$getBuilderMotion();
        void kingdoms$setBuilderMotion(BuilderMotion motion);
    }

    private Vec3 target;
    private BlockPos support;
    private String phase;
    private long expiresAt;
    private long nextDiagnostic;
    private long nextWarning;
    private int stalledMoves;
    private Vec3 previousEnd;
    private Swim swim;

    private record Swim(Vec3 target, boolean working, long expiresAt) {}

    public static void move(Villager actor, Vec3 target, BlockPos support, String phase) {
        if (!(actor.level() instanceof ServerLevel level) || !(actor instanceof Carrier carrier)) return;
        BuilderMotion motion = carrier.kingdoms$getBuilderMotion();
        if (motion == null) {
            motion = new BuilderMotion();
            carrier.kingdoms$setBuilderMotion(motion);
        }
        motion.swim = null;
        if (motion.target == null) {
            actor.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            actor.getNavigation().stop();
            motion.previousEnd = null;
        }
        if (!target.equals(motion.target)) motion.stalledMoves = 0;
        motion.target = target;
        motion.support = support.immutable();
        motion.phase = phase;
        motion.expiresAt = level.getGameTime() + RENEWAL_TICKS;
    }

    public static boolean controlling(Villager actor) {
        if (!(actor instanceof Carrier carrier) || !(actor.level() instanceof ServerLevel level)) return false;
        BuilderMotion motion = carrier.kingdoms$getBuilderMotion();
        return motion != null && (motion.target != null && level.getGameTime() <= motion.expiresAt
                || motion.swim != null && level.getGameTime() <= motion.swim.expiresAt());
    }

    public static void swim(Villager actor, Vec3 target, boolean working) {
        if (!(actor.level() instanceof ServerLevel level) || !(actor instanceof Carrier carrier)) return;
        BuilderMotion motion = carrier.kingdoms$getBuilderMotion();
        if (motion == null) {
            motion = new BuilderMotion();
            carrier.kingdoms$setBuilderMotion(motion);
        }
        if (motion.swim == null) {
            motion.finish(actor);
            actor.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            actor.getNavigation().stop();
        }
        motion.swim = new Swim(target, working, level.getGameTime() + RENEWAL_TICKS);
    }

    public static boolean aquaticWorking(Villager actor) {
        if (!(actor instanceof Carrier carrier) || !(actor.level() instanceof ServerLevel level)) return false;
        BuilderMotion motion = carrier.kingdoms$getBuilderMotion();
        Swim command = motion == null ? null : motion.swim;
        return command != null && command.working() && level.getGameTime() <= command.expiresAt()
                && actor.isInWater() && actor.position().distanceToSqr(command.target()) <= .09D
                && actor.getAirSupply() >= 75;
    }

    public static void releaseSwim(Villager actor) {
        if (actor instanceof Carrier carrier && carrier.kingdoms$getBuilderMotion() != null) {
            carrier.kingdoms$getBuilderMotion().swim = null;
        }
    }

    public static void release(Villager actor) {
        if (!(actor instanceof Carrier carrier)) return;
        BuilderMotion motion = carrier.kingdoms$getBuilderMotion();
        if (motion != null) motion.finish(actor);
    }

    public static Vec3 boundedStep(Vec3 offset) {
        return new Vec3(Mth.clamp(offset.x, -HORIZONTAL_SPEED, HORIZONTAL_SPEED),
                Mth.clamp(offset.y, -DESCENT_SPEED, CLIMB_SPEED),
                Mth.clamp(offset.z, -HORIZONTAL_SPEED, HORIZONTAL_SPEED));
    }

    public boolean travel(Villager actor) {
        if (swim != null) return travelWater(actor);
        if (target == null || !(actor.level() instanceof ServerLevel level)) return false;
        long now = level.getGameTime();
        Vec3 current = actor.position();
        if (now > expiresAt || !actor.isAlive() || actor.isSleeping() || actor.isPassenger()) {
            finish(actor);
            return false;
        }
        String invalidSupport = invalidSupport(level, current);
        if (invalidSupport != null) {
            logFailure(actor, now, invalidSupport);
            finish(actor);
            return false;
        }
        if (previousEnd != null && current.y < previousEnd.y - .35D && target.y >= previousEnd.y - .12D) {
            logFailure(actor, now, "unplanned descent between movement ticks");
        }

        Vec3 offset = target.subtract(current);
        BlockPos feet = actor.blockPosition();
        boolean descending = offset.y < -STEP_EPSILON && feet.getX() == support.getX() && feet.getZ() == support.getZ();
        actor.setShiftKeyDown(descending);
        // A rung can lift the villager onto its own top, no farther. The next command
        // must name the next real rung to continue upward.
        Vec3 step = boundedStep(offset);
        double dy = step.y <= 0 ? step.y : Math.min(step.y, Math.max(0D, support.getY() + 1D - current.y));
        double heightAboveRung = current.y - support.getY() - 1D;
        if (!descending && Math.abs(offset.y) <= STEP_EPSILON && heightAboveRung >= -STEP_EPSILON
                && heightAboveRung <= .025D
                && (!actor.onGround() || step.horizontalDistanceSqr() > STEP_EPSILON)
                && BuilderScaffolding.isScaffold(level.getBlockState(support))) {
            // A horizontal collision move with zero Y clears vanilla's onGround flag.
            // Let the platform collision confirm footing without crouching through it.
            dy = -.025D;
        }
        Vec3 motion = new Vec3(step.x, dy, step.z);
        if (insideSupport(feet, level)) actor.resetFallDistance();
        actor.setDeltaMovement(motion);
        if (motion.lengthSqr() > STEP_EPSILON) actor.move(MoverType.SELF, motion);
        previousEnd = actor.position();
        Vec3 actual = previousEnd.subtract(current);
        actor.setDeltaMovement(actual);
        if (motion.lengthSqr() > .005D && actual.lengthSqr() < .0005D) {
            if (++stalledMoves == 14) logFailure(actor, now,
                    actor.horizontalCollision || actor.verticalCollision ? "collision stalled climb" : "movement stalled");
        } else stalledMoves = 0;
        if (LOGGER.isDebugEnabled() && now >= nextDiagnostic) {
            nextDiagnostic = now + 40;
            LOGGER.debug("Builder {} {} pos={} velocity={} target={} support={}",
                    actor.getUUID(), phase, previousEnd, actor.getDeltaMovement(), target, support);
        }
        return true;
    }

    private boolean travelWater(Villager actor) {
        if (!(actor.level() instanceof ServerLevel level) || level.getGameTime() > swim.expiresAt()
                || !actor.isAlive() || actor.isSleeping() || actor.isPassenger()) {
            swim = null;
            return false;
        }
        BlockPos origin = actor.blockPosition();
        BlockPos targetCell = BlockPos.containing(swim.target());
        if (!level.isPositionEntityTicking(origin) || !level.isPositionEntityTicking(targetCell)) {
            swim = null;
            return false;
        }
        // A shore step can leave the fluid before the move finishes. Once the actor is dry
        // and standing on land, the temporary command must no longer hold them there.
        boolean wet = actor.isInWater() || level.getFluidState(origin).is(FluidTags.WATER)
                || level.getFluidState(origin.below()).is(FluidTags.WATER)
                || level.getFluidState(targetCell).is(FluidTags.WATER)
                || level.getFluidState(targetCell.below()).is(FluidTags.WATER);
        if (!wet && actor.onGround()) {
            swim = null;
            return false;
        }
        Vec3 current = actor.position();
        Vec3 offset = swim.target().subtract(current);
        double distance = offset.length();
        Vec3 step = distance > SWIM_SPEED ? offset.scale(SWIM_SPEED / distance) : offset;
        var body = actor.getBoundingBox();
        var end = body.move(step);
        var swept = body.minmax(end);
        Vec3 next = current.add(step);
        if (distance > STEP_EPSILON && level.noBlockCollision(actor, swept) && level.noBorderCollision(actor, swept)
                && !level.hasEntities(EntityTypeTest.forClass(LivingEntity.class), end,
                other -> other != actor && other.isAlive() && !other.isSpectator()
                        && (!other.getBoundingBox().intersects(body) || other.distanceToSqr(next) < other.distanceToSqr(current)))) {
            actor.move(MoverType.SELF, step);
        }
        actor.setDeltaMovement(actor.position().subtract(current));
        return true;
    }

    private String invalidSupport(ServerLevel level, Vec3 current) {
        if (!level.hasChunkAt(support)) return "support chunk unloaded";
        if (!level.getBlockState(support).is(BlockTags.CLIMBABLE)) return "support block broken";
        double dx = current.x - support.getX() - .5D;
        double dz = current.z - support.getZ() - .5D;
        return dx * dx + dz * dz > 1.45D * 1.45D
                || current.y < support.getY() - .15D || current.y > support.getY() + 1.15D ? "worker left support" : null;
    }

    private boolean insideSupport(BlockPos feet, ServerLevel level) {
        return feet.getX() == support.getX() && feet.getZ() == support.getZ() && level.hasChunkAt(feet)
                && level.getBlockState(feet).is(BlockTags.CLIMBABLE);
    }

    private void logFailure(Villager actor, long now, String cause) {
        if (now < nextWarning) return;
        nextWarning = now + 80;
        LOGGER.warn("Builder {} {} {} pos={} velocity={} target={} support={}",
                actor.getUUID(), phase, cause, actor.position(), actor.getDeltaMovement(), target, support);
    }

    private void finish(Villager actor) {
        swim = null;
        if (target == null) return;
        target = null;
        support = null;
        previousEnd = null;
        actor.setShiftKeyDown(false);
    }
}
