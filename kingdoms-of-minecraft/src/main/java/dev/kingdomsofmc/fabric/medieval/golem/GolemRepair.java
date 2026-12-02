package dev.kingdomsofmc.fabric.medieval.golem;

import dev.kingdomsofmc.fabric.villager.ProfessionActions;
import dev.kingdomsofmc.fabric.villager.ProfessionActions.Action;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class GolemRepair {
    private static final double STATION_DISTANCE = 2.4;
    private static final double SMITH_DISTANCE = 2.8;
    private static final long RETRY_STATION = 60;
    private static final long STATION_TIMEOUT = 400;
    private final Map<UUID, UUID> smithLocks = new HashMap<>();
    private final Map<GlobalPos, UUID> stationLocks = new HashMap<>();

    void tick(GolemController.Watch watch, GolemOptions options, GolemSupport support, long now) {
        IronGolem golem = watch.golem;
        ServerLevel level = (ServerLevel) golem.level();
        golem.setTarget(null);
        if (golem.getHealth() >= golem.getMaxHealth()) {
            recover(watch, support, now);
            return;
        }
        List<LivingEntity> nearby = GolemSkills.targets(golem, 12,
                target -> GolemController.hostile(support, golem, target));
        if (!options.autoRepairEnabled()) {
            fallback(watch, support, nearby, now);
            if (recovered(golem, options)) {
                recover(watch, support, now);
            }
            return;
        }

        if (watch.repairSite == null && now >= watch.stationRetry) {
            watch.stationRetry = now + RETRY_STATION;
            var offered = support.findForge(golem).orElse(null);
            if (offered != null && loaded(level, offered.station()) && smith(level, offered) != null
                    && reserve(watch, level, offered, now)) {
                watch.nextPath = now;
                watch.nextSmithPath = now;
                watch.nextRepair = now;
            }
        }
        GolemSupport.RepairSite site = watch.repairSite;
        if (site == null) {
            if (recovered(golem, options)) {
                recover(watch, support, now);
            } else {
                fallback(watch, support, nearby, now);
            }
            return;
        }

        Villager worker = smith(level, site);
        if (!loaded(level, site.station()) || worker == null || now - watch.stationSince >= STATION_TIMEOUT) {
            release(watch);
            watch.stationRetry = now + RETRY_STATION;
            fallback(watch, support, nearby, now);
            return;
        }
        if (golem.distanceToSqr(Vec3.atBottomCenterOf(site.station())) > STATION_DISTANCE * STATION_DISTANCE) {
            GolemController.change(watch, GolemController.State.RETREATING, support);
            if (watch.movementReady && now >= watch.nextPath) {
                watch.nextPath = now + 35;
                if (navigatingTo(golem, site.station()) && safePath(golem.getNavigation().getPath(), nearby)) {
                    return;
                }
                if (!walkSafely(golem, support.repairPath(golem, site.station()), nearby)) {
                    release(watch);
                    watch.stationRetry = now + RETRY_STATION;
                    fallback(watch, support, nearby, now);
                }
            }
            return;
        }

        if (!golem.getNavigation().isDone()) golem.getNavigation().stop();
        if (nearby.stream().anyMatch(entity -> golem.distanceToSqr(entity) < 6 * 6 && golem.hasLineOfSight(entity))) {
            GolemController.change(watch, GolemController.State.WAITING_REPAIR, support);
            protectSelf(watch, support, now);
            return;
        }
        if (worker.distanceToSqr(golem) > SMITH_DISTANCE * SMITH_DISTANCE || !worker.hasLineOfSight(golem)) {
            GolemController.change(watch, GolemController.State.WAITING_REPAIR, support);
            if (now >= watch.nextSmithPath) {
                watch.nextSmithPath = now + 35;
                worker.getNavigation().moveTo(golem, 0.9);
            }
            return;
        }
        if (now < watch.nextRepair) {
            return;
        }

        watch.nextRepair = now + options.repairIntervalSeconds() * 20L;
        if (support.findForge(golem).filter(site::equals).isEmpty()) {
            release(watch);
            watch.stationRetry = now + RETRY_STATION;
            return;
        }
        if (options.repairRequiresResources() && !support.payIron(site.settlementId(), 1)) {
            GolemController.change(watch, GolemController.State.WAITING_REPAIR, support);
            support.report(golem, "NEEDS_IRON");
            if (recovered(golem, options)) {
                recover(watch, support, now);
            }
            return;
        }
        worker.getNavigation().stop();
        worker.getLookControl().setLookAt(golem);
        worker.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT);
        golem.heal((float) options.repairHealthPerIronIngot());
        ProfessionActions.play(worker, Action.SMITH, 24);
        golem.playSound(SoundEvents.IRON_GOLEM_REPAIR, 0.9F, 1.15F);
        level.sendParticles(ParticleTypes.WAX_ON, golem.getX(), golem.getY() + 1, golem.getZ(),
                13, 0.43, 0.65, 0.43, 0.035);
        watch.stationSince = now;
        GolemController.change(watch, GolemController.State.REPAIRING, support);
        if (golem.getHealth() >= golem.getMaxHealth()) {
            recover(watch, support, now);
        }
    }

    boolean returnToDuty(GolemController.Watch watch, GolemSupport support, long now) {
        IronGolem golem = watch.golem;
        BlockPos assignedPost = support.dutyPosition(golem).orElse(null);
        BlockPos post = assignedPost == null ? watch.rally : assignedPost;
        boolean timedOut = now >= watch.returnUntil;
        if (post == null || timedOut || golem.distanceToSqr(Vec3.atBottomCenterOf(post)) <= 3.5 * 3.5) {
            if (assignedPost == null || timedOut) golem.getNavigation().stop();
            watch.rally = null;
            return false;
        }
        if (watch.movementReady && now >= watch.nextPath && !navigatingTo(golem, post)) {
            watch.nextPath = now + 35;
            walkTo(golem, post, 1.0);
        }
        return true;
    }

    void release(GolemController.Watch watch) {
        if (watch.repairSite == null) {
            return;
        }
        UUID golem = watch.golem.getUUID();
        smithLocks.remove(watch.repairSite.smith(), golem);
        stationLocks.remove(watch.reservation, golem);
        watch.reservation = null;
        watch.repairSite = null;
    }

    private boolean reserve(GolemController.Watch watch, ServerLevel level, GolemSupport.RepairSite site, long now) {
        GlobalPos pos = GlobalPos.of(level.dimension(), site.station());
        if (smithLocks.containsKey(site.smith()) || stationLocks.containsKey(pos)) {
            return false;
        }
        UUID golem = watch.golem.getUUID();
        smithLocks.put(site.smith(), golem);
        stationLocks.put(pos, golem);
        watch.reservation = pos;
        watch.repairSite = site;
        watch.stationSince = now;
        return true;
    }

    private void recover(GolemController.Watch watch, GolemSupport support, long now) {
        release(watch);
        GolemController.update(watch.golem, GolemController.memory(watch.golem).retreat(false));
        GolemController.change(watch, GolemController.State.RETURNING, support);
        watch.returnUntil = now + 200;
        watch.nextPath = now;
        watch.fallback = null;
    }

    private static boolean recovered(IronGolem golem, GolemOptions options) {
        return golem.getHealth() / golem.getMaxHealth() * 100 >= options.returnToCombatHealthPercent();
    }

    private static Villager smith(ServerLevel level, GolemSupport.RepairSite site) {
        return level.getEntity(site.smith()) instanceof Villager villager && !villager.isSleeping()
                && GolemSupport.isRepairSmith(villager) ? villager : null;
    }

    private static void fallback(GolemController.Watch watch, GolemSupport support,
                                 List<LivingEntity> targets, long now) {
        GolemController.change(watch, GolemController.State.WAITING_REPAIR, support);
        protectSelf(watch, support, now);
        if (!watch.movementReady || now < watch.nextPath) {
            return;
        }
        watch.nextPath = now + 60;
        IronGolem golem = watch.golem;
        BlockPos home = support.dutyPosition(golem).orElse(null);
        if (home != null && golem.distanceToSqr(Vec3.atBottomCenterOf(home)) > 4
                && targets.stream().noneMatch(target -> target.distanceToSqr(Vec3.atBottomCenterOf(home)) < 8 * 8)
                && walkSafely(golem, home, targets)) {
            return;
        }
        LivingEntity threat = targets.stream().min(java.util.Comparator.comparingDouble(golem::distanceToSqr)).orElse(null);
        if (threat == null) {
            return;
        }
        Vec3 away = golem.position().subtract(threat.position()).multiply(1, 0, 1).normalize().scale(8);
        BlockPos retreat = BlockPos.containing(golem.position().add(away));
        if (!retreat.equals(watch.fallback) || golem.getNavigation().isDone()) {
            watch.fallback = retreat;
            walkSafely(golem, retreat, targets);
        }
    }

    private static void protectSelf(GolemController.Watch watch, GolemSupport support, long now) {
        var golem = watch.golem;
        LivingEntity attacker = golem.getLastHurtByMob();
        if (now >= watch.nextSelfDefense && attacker != null && GolemController.hostile(support, golem, attacker)
                && golem.distanceToSqr(attacker) <= 3.25 * 3.25 && golem.hasLineOfSight(attacker)
                && golem.tickCount - golem.getLastHurtByMobTimestamp() <= 50) {
            watch.nextSelfDefense = now + 25;
            golem.doHurtTarget((ServerLevel) golem.level(), attacker);
        }
    }

    static boolean walkTo(IronGolem golem, BlockPos post, double speed) {
        if (!loaded((ServerLevel) golem.level(), post)) {
            return false;
        }
        var path = golem.getNavigation().createPath(post, 1);
        return path != null && path.canReach() && golem.getNavigation().moveTo(path, speed);
    }

    private static boolean walkSafely(IronGolem golem, BlockPos post, List<LivingEntity> threats) {
        if (!loaded((ServerLevel) golem.level(), post)) {
            return false;
        }
        if (navigatingTo(golem, post) && safePath(golem.getNavigation().getPath(), threats)) {
            return true;
        }
        return walkSafely(golem, golem.getNavigation().createPath(post, 1), threats);
    }

    private static boolean walkSafely(IronGolem golem, Path path, List<LivingEntity> threats) {
        return safePath(path, threats) && golem.getNavigation().moveTo(path, 1.2);
    }

    private static boolean safePath(Path path, List<LivingEntity> threats) {
        if (path == null || !path.canReach()) {
            return false;
        }
        if (threats.isEmpty()) return true;
        for (int index = Math.max(4, path.getNextNodeIndex()); index < path.getNodeCount(); index += 3) {
            var point = Vec3.atBottomCenterOf(path.getNodePos(index));
            if (threats.stream().filter(threat -> threat.distanceToSqr(point) <= 4 * 4).limit(2).count() >= 2) {
                return false;
            }
        }
        return true;
    }

    private static boolean navigatingTo(IronGolem golem, BlockPos position) {
        var navigation = golem.getNavigation();
        return !navigation.isDone() && position.equals(navigation.getTargetPos());
    }

    static boolean loaded(ServerLevel level, BlockPos position) {
        return level.isInsideBuildHeight(position.getY())
                && level.getChunkSource().getChunkNow(position.getX() >> 4, position.getZ() >> 4) != null;
    }
}
