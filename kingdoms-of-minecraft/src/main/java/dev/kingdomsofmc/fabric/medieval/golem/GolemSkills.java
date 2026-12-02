package dev.kingdomsofmc.fabric.medieval.golem;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

final class GolemSkills {
    private static final double SLAM_RADIUS = 6;
    private static final double GUARDIAN_RADIUS = 12;
    private static final double CHARGE_MAX_RANGE = 12;
    private static final double CHARGE_SPEED = 0.62;
    private static final int MAX_LIST_SIZE = 48;
    private static final int[][] PATROL = {{3, 0}, {0, 3}, {-3, 0}, {0, -3}};

    record Charge(UUID target, Vec3 origin, Vec3 direction, long until, Set<UUID> struck) {}

    private GolemSkills() {}

    static List<LivingEntity> targets(IronGolem golem, double radius, Predicate<LivingEntity> filter) {
        ServerLevel level = (ServerLevel) golem.level();
        List<LivingEntity> collected = new ArrayList<>();
        level.getEntities(EntityTypeTest.forClass(LivingEntity.class), golem.getBoundingBox().inflate(radius),
                target -> target != golem && target.isAlive() && golem.distanceToSqr(target) <= radius * radius
                        && filter.test(target), collected, MAX_LIST_SIZE);
        return collected;
    }

    static boolean canSlam(IronGolem golem, List<LivingEntity> nearby) {
        return golem.onGround() && nearby.stream().filter(entity -> golem.distanceToSqr(entity) <= SLAM_RADIUS * SLAM_RADIUS)
                .filter(golem::hasLineOfSight).limit(2).count() == 2;
    }

    static void slam(IronGolem golem, GolemOptions options, GolemSupport support, long now) {
        GolemController.update(golem, GolemController.memory(golem).slam(now + 12 * 20));
        WardenGolem.special(golem);
        ServerLevel level = (ServerLevel) golem.level();
        level.broadcastEntityEvent(golem, (byte) 4);
        golem.playSound(SoundEvents.IRON_GOLEM_ATTACK, 1.6F, 0.62F);
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.DIRT.defaultBlockState()),
                golem.getX(), golem.getY() + 0.15, golem.getZ(), 40, 2.5, 0.22, 2.5, 0.12);
        level.sendParticles(ParticleTypes.CLOUD, golem.getX(), golem.getY() + 0.2, golem.getZ(),
                16, 2.4, 0.12, 2.4, 0.04);
        for (LivingEntity target : targets(golem, SLAM_RADIUS, target -> golem.hasLineOfSight(target)
                && (options.friendlyFire() || GolemController.hostile(support, golem, target)))) {
            if (target.hurtServer(level, level.damageSources().mobAttack(golem), 24.0F)) {
                Vec3 away = horizontal(golem.position(), target.position());
                target.push(away.x * 0.65, 0.85 + golem.getRandom().nextDouble() * 0.12, away.z * 0.65);
                target.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, 60, 1), golem);
            }
        }
        if (options.allowSkillBlockDestruction()) {
            clearFragileGroundCover(golem, level);
        }
    }

    static boolean startCharge(GolemController.Watch watch, LivingEntity primary, long now) {
        IronGolem golem = watch.golem;
        ServerLevel level = (ServerLevel) golem.level();
        double range = Math.sqrt(golem.distanceToSqr(primary));
        if (!golem.onGround() || range < 4 || range > CHARGE_MAX_RANGE
                || Math.abs(golem.getY() - primary.getY()) > 0.65) {
            return false;
        }
        Vec3 start = golem.position();
        Vec3 direction = horizontal(start, primary.position());
        int samples = (int) Math.ceil(range / 0.65);
        for (int i = 1; i <= samples; i++) {
            if (!clearStep(golem, level, direction.scale(range * i / samples))) {
                return false;
            }
        }
        GolemController.update(golem, GolemController.memory(golem).charge(now + 18 * 20));
        WardenGolem.special(golem);
        golem.getNavigation().stop();
        watch.charge = new Charge(primary.getUUID(), start, direction, now + 25, new HashSet<>());
        advanceCharge(golem, direction.scale(CHARGE_SPEED));
        level.broadcastEntityEvent(golem, (byte) 4);
        golem.playSound(SoundEvents.IRON_GOLEM_STEP, 1.6F, 0.58F);
        return true;
    }

    static boolean tickCharge(GolemController.Watch watch, GolemOptions options, GolemSupport support, long now) {
        IronGolem golem = watch.golem;
        ServerLevel level = (ServerLevel) golem.level();
        Charge charge = watch.charge;
        double remaining = CHARGE_MAX_RANGE - charge.origin().distanceTo(golem.position());
        if (now >= charge.until() || remaining <= 0.1
                || !golem.onGround() && !clearStep(golem, level, Vec3.ZERO)) {
            return false;
        }
        boolean impact = false;
        for (LivingEntity living : targets(golem, 2.1, target -> Math.abs(target.getY() - golem.getY()) < 1.4
                && golem.hasLineOfSight(target)
                && (options.friendlyFire() || GolemController.hostile(support, golem, target))
                && chargeContactIsClear(level, golem, target))) {
            if (!charge.struck().add(living.getUUID())) {
                continue;
            }
            boolean main = charge.target().equals(living.getUUID());
            if (living.hurtServer(level, level.damageSources().mobAttack(golem), main ? 32 : 16)) {
                Vec3 away = horizontal(golem.position(), living.position());
                double cross = away.x * charge.direction().z - away.z * charge.direction().x;
                double side = cross >= 0 ? 1 : -1;
                living.push(charge.direction().z * side, 0.26, -charge.direction().x * side);
            }
            impact |= main;
        }
        if (impact) {
            golem.playSound(SoundEvents.IRON_GOLEM_ATTACK, 1.5F, 0.8F);
            level.broadcastEntityEvent(golem, (byte) 4);
            return false;
        }
        Vec3 step = charge.direction().scale(Math.min(CHARGE_SPEED, remaining));
        if (golem.horizontalCollision || !clearStep(golem, level, step)) {
            return false;
        }
        advanceCharge(golem, step);
        if (now % 4 == 0) {
            level.sendParticles(ParticleTypes.POOF, golem.getX(), golem.getY() + 0.15, golem.getZ(),
                    5, 0.5, 0.12, 0.5, 0.03);
        }
        return true;
    }

    private static void advanceCharge(IronGolem golem, Vec3 step) {
        // Keep the normal downward ground check while applying the horizontal charge.
        golem.setDeltaMovement(step.x, Math.min(golem.getDeltaMovement().y, -0.08D), step.z);
    }

    private static boolean chargeContactIsClear(ServerLevel level, IronGolem golem, LivingEntity target) {
        double height = Math.min(0.75D, target.getBbHeight() * 0.5D);
        Vec3 from = golem.position().add(0, height, 0);
        Vec3 to = target.position().add(0, height, 0);
        return level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, golem))
                .getType() == HitResult.Type.MISS;
    }

    static void stopCharge(GolemController.Watch watch) {
        if (watch.charge != null) {
            watch.charge = null;
            watch.golem.setDeltaMovement(0, watch.golem.getDeltaMovement().y, 0);
        }
    }

    static boolean guardianNeeded(IronGolem golem, List<LivingEntity> nearby) {
        int attackers = 0;
        for (LivingEntity living : nearby) {
            if (golem.distanceToSqr(living) > GUARDIAN_RADIUS * GUARDIAN_RADIUS || !golem.hasLineOfSight(living)) {
                continue;
            }
            if (living instanceof Mob hostile && hostile.getTarget() instanceof Villager) {
                return true;
            }
            if (++attackers >= 2) {
                return true;
            }
        }
        return false;
    }

    static void startGuardian(IronGolem golem, GolemSupport support, long now) {
        GolemController.update(golem, GolemController.memory(golem).guardian(now + 45 * 20, now + 10 * 20));
        WardenGolem.special(golem);
        golem.playSound(SoundEvents.IRON_GOLEM_REPAIR, 1.4F, 0.72F);
        guardianTick(golem, support);
    }

    static void guardianTick(IronGolem golem, GolemSupport support) {
        guardianParticles(golem);
        for (LivingEntity living : targets(golem, GUARDIAN_RADIUS, target -> target instanceof Mob mob
                && GolemController.hostile(support, golem, mob) && golem.hasLineOfSight(mob))) {
            Mob hostile = (Mob) living;
            if (hostile.canAttack(golem)
                    && (hostile.getTarget() == null || hostile.getTarget() instanceof Villager
                        || support.friendOf(golem, hostile.getTarget()))) {
                hostile.setTarget(golem);
            }
        }
    }

    static void guardianParticles(IronGolem golem) {
        ServerLevel level = (ServerLevel) golem.level();
        level.sendParticles(ParticleTypes.WAX_ON, golem.getX(), golem.getY() + 1.3, golem.getZ(),
                10, 0.65, 0.85, 0.65, 0.03);
    }

    static void patrol(GolemController.Watch watch, BlockPos duty, GolemSupport support, long now) {
        IronGolem golem = watch.golem;
        if (!watch.movementReady) return;
        if (!duty.equals(watch.patrolDuty)) {
            watch.patrolDuty = duty;
            watch.patrolPost = null;
            watch.nextPath = now;
        }
        if (now < watch.nextPath || watch.patrolPost != null && !golem.getNavigation().isDone()
                && golem.distanceToSqr(Vec3.atBottomCenterOf(watch.patrolPost)) > 1.21) {
            return;
        }
        int[] offset = PATROL[watch.patrolPoint];
        watch.patrolPoint = (watch.patrolPoint + 1) % PATROL.length;
        BlockPos post = duty.offset(offset[0], 0, offset[1]);
        if (GolemRepair.walkTo(golem, post, 0.8)) {
            watch.patrolPost = post;
            GolemController.change(watch, GolemController.State.PATROLLING, support);
        } else {
            watch.patrolPost = null;
            watch.nextPath = now + 20;
            GolemController.change(watch, GolemController.State.GUARDING, support);
        }
    }

    private static boolean clearStep(IronGolem golem, ServerLevel level, Vec3 offset) {
        Vec3 next = golem.position().add(offset);
        BlockPos floor = BlockPos.containing(next.x, next.y - 0.08, next.z);
        if (!GolemRepair.loaded(level, floor) || !level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP)) {
            return false;
        }
        return !level.getBlockCollisions(golem, golem.getBoundingBox().move(offset.x, 0, offset.z)
                .deflate(0.02)).iterator().hasNext();
    }

    private static Vec3 horizontal(Vec3 from, Vec3 to) {
        return new Vec3(to.x - from.x, 0, to.z - from.z).normalize();
    }

    private static void clearFragileGroundCover(IronGolem golem, ServerLevel level) {
        BlockPos at = golem.blockPosition();
        for (BlockPos pos : BlockPos.betweenClosed(at.offset(-2, 0, -2), at.offset(2, 0, 2))) {
            if (!GolemRepair.loaded(level, pos)) {
                continue;
            }
            var state = level.getBlockState(pos);
            if (state.is(Blocks.SHORT_GRASS) || state.is(Blocks.FERN) || state.is(Blocks.DEAD_BUSH)
                    || state.is(Blocks.SNOW)) {
                level.destroyBlock(pos, false, golem);
            }
        }
    }
}
