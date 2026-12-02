package dev.kingdomsofmc.fabric.military;

import dev.kingdomsofmc.fabric.territory.protection.FriendlyFire;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Unit;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.behavior.EntityTracker;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.animal.equine.Horse;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.ArrowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.UUID;
import java.util.function.Predicate;

final class GuardCombat {
    private static final double ARROW_GRAVITY = 0.05D;
    private static final double ARROW_AIR_DRAG_LOSS = 0.01D;
    private static final int PATH_RETRY_TICKS = 15;
    private static final double REPLAN_DISTANCE_SQUARED = 4D;
    private static final int SIGHT_GRACE_TICKS = 10;
    private static final int BLOCKED_APPROACH_GRACE = 22;
    private static final int[][] APPROACH = {{2, 0}, {2, 1}, {0, 2}, {-1, 2},
            {-2, 0}, {-2, -1}, {0, -2}, {1, -2}};
    private static final int[] LANE_HEIGHTS = {0, 1, -1};
    private static final int LANE_CHOICES = 12;
    private static final int LANE_PATH_BUDGET = 2;

    private UUID targetId;
    private EntityTracker lookTarget;
    private Chase chase;
    private BlockPos firingPost;
    private UUID unreachableTarget;
    private long unreachableUntil;
    private long drawStarted = -1;
    private long nextStrike;
    private long nextPath;
    private long nextFiringLane;
    private int laneCursor;
    private long lastVisibleAt = Long.MIN_VALUE;
    private long outsideReachSince = -1;
    private long blockedApproachSince = -1;
    private boolean holding;
    private boolean seekingLane;
    private ItemStack attackingWith = ItemStack.EMPTY;

    private record Chase(PathNavigation navigation, Path path, BlockPos destination,
                         boolean firingLane, Predicate<BlockPos> area) {}

    boolean engaged() { return targetId != null; }

    boolean holdsFocusThroughCover(LivingEntity target, long now) {
        return targets(target) && (lastVisibleAt + SIGHT_GRACE_TICKS >= now
                || chase != null && chase.firingLane() && chase.navigation().isInProgress());
    }

    boolean targets(LivingEntity victim) {
        return targets(victim.getUUID());
    }

    boolean targets(UUID victim) {
        return victim != null && victim.equals(targetId);
    }

    boolean canPursue(LivingEntity victim, long now) {
        return now >= unreachableUntil || !victim.getUUID().equals(unreachableTarget);
    }

    // VillageDefense checks the target's life, dimension and kingdom before each attack update.
    boolean attack(ServerLevel level, Villager guard, LivingEntity target, boolean holdRangedPost,
                   long now, Runnable onHit, Predicate<BlockPos> chaseArea) {
        if (!targets(target)) {
            stopUsing(guard);
            clearChase();
            holding = false;
            seekingLane = false;
            outsideReachSince = -1;
            blockedApproachSince = -1;
            nextFiringLane = 0;
            laneCursor = 0;
            lastVisibleAt = Long.MIN_VALUE;
            firingPost = holdRangedPost ? guard.blockPosition() : null;
            targetId = target.getUUID();
        }
        if (lookTarget == null || lookTarget.getEntity() != target) {
            lookTarget = new EntityTracker(target, true);
        }
        if (guard.isSleeping()) {
            guard.stopSleeping();
        }
        if (!guard.isAggressive()) guard.setAggressive(true);
        if (guard.getBrain().getMemory(MemoryModuleType.LOOK_TARGET).orElse(null) != lookTarget) {
            guard.getBrain().setMemory(MemoryModuleType.LOOK_TARGET, lookTarget);
        }
        ItemStack weapon = guard.getMainHandItem();
        if (attackingWith != weapon) {
            attackingWith = weapon;
            stopUsing(guard);
            if (chase != null && chase.firingLane()) clearChase();
            firingPost = holdRangedPost ? guard.blockPosition() : null;
            seekingLane = false;
        }
        if (GuardEquipment.ranged(weapon)) {
            return shoot(level, guard, target, weapon, weapon.is(Items.CROSSBOW), holdRangedPost, now, chaseArea);
        }
        var attackRange = weapon.get(DataComponents.ATTACK_RANGE);
        double reach = attackRange == null ? 3.25D : attackRange.effectiveMaxRange(guard);
        double distance = guard.distanceToSqr(target);
        boolean visible = distance <= (reach + 0.5D) * (reach + 0.5D) && guard.getSensing().hasLineOfSight(target);
        if (distance > reach * reach || !visible) {
            if (visible && waitAtReach(now, distance, reach)) return true;
            stopUsing(guard);
            holding = false;
            return chase(level, guard, target, now, chaseArea, reach, distance);
        }
        outsideReachSince = -1;
        holdPosition(guard);
        if (now < nextStrike) {
            if (guard.getOffhandItem().is(Items.SHIELD) && !guard.isUsingItem()) {
                guard.startUsingItem(InteractionHand.OFF_HAND);
            }
            return true;
        }
        stopUsing(guard);
        var source = weapon.getDamageSource(guard);
        float baseDamage = (float) GuardEquipment.attribute(weapon, Attributes.ATTACK_DAMAGE, 1, EquipmentSlot.MAINHAND);
        float damage = EnchantmentHelper.modifyDamage(level, weapon, target, source, baseDamage);
        damage += weapon.getItem().getAttackDamageBonus(target, damage, source);
        Vec3 previousMovement = target.getDeltaMovement();
        guard.swingForAttack(InteractionHand.MAIN_HAND);
        if (target.hurtServer(level, source, damage)) {
            float baseKnockback = (float) GuardEquipment.attribute(weapon, Attributes.ATTACK_KNOCKBACK, 0, EquipmentSlot.MAINHAND);
            float knockback = EnchantmentHelper.modifyKnockback(level, weapon, target, source, baseKnockback);
            guard.causeExtraKnockback(target, knockback, previousMovement, source, damage, true);
            weapon.hurtEnemy(target, guard);
            EnchantmentHelper.doPostAttackEffectsWithItemSource(level, target, source, weapon);
            weapon.postHurtEnemy(target, guard);
            guard.setLastHurtMob(target);
            if (onHit != null) {
                onHit.run();
            }
        }
        nextStrike = now + (weapon.is(ItemTags.AXES) ? 26 : 18);
        return true;
    }

    private boolean shoot(ServerLevel level, Villager guard, LivingEntity target, ItemStack weapon,
                          boolean crossbow, boolean holdPost, long now, Predicate<BlockPos> chaseArea) {
        double range = holdPost ? 27D : 18D;
        float velocity = crossbow ? 3.15F : 1.7F;
        double distance = guard.distanceToSqr(target);
        boolean visible = guard.getSensing().hasLineOfSight(target);
        if (visible) lastVisibleAt = now;
        if (chase != null && chase.firingLane() && followPath(level, guard, chaseArea)) return true;
        if (distance > range * range || !visible) {
            if (visible && waitAtReach(now, distance, range)) return true;
            if (!visible && distance <= range * range && lastVisibleAt + SIGHT_GRACE_TICKS >= now) return true;
            stopUsing(guard);
            holding = false;
            return !holdPost && chase(level, guard, target, now, chaseArea, 0, distance);
        }
        outsideReachSince = -1;
        if (seekingLane) {
            if (now < nextFiringLane) return true;
            if (allyBlocksShot(level, guard, target, arrowOrigin(guard), velocity)) {
                seekFiringLane(level, guard, target, now, range, velocity, chaseArea);
                return true;
            }
            seekingLane = false;
        }
        holdPosition(guard);
        if (now < nextStrike) {
            if (guard.getOffhandItem().is(Items.SHIELD) && !guard.isUsingItem()) {
                guard.startUsingItem(InteractionHand.OFF_HAND);
            }
            return true;
        }
        if (drawStarted < 0) {
            stopUsing(guard);
            guard.startUsingItem(InteractionHand.MAIN_HAND);
            drawStarted = now;
        }
        boolean loadedCrossbow = crossbow && CrossbowItem.isCharged(weapon);
        int drawTime = crossbow ? loadedCrossbow ? 1 : Math.max(8, CrossbowItem.getChargeDuration(weapon, guard)) : 20;
        if (now - drawStarted < drawTime) {
            return true;
        }

        stopUsing(guard);
        if (allyBlocksShot(level, guard, target, arrowOrigin(guard), velocity)) {
            seekingLane = true;
            seekFiringLane(level, guard, target, now, range, velocity, chaseArea);
            return true;
        }
        if (loadedCrossbow) {
            ((CrossbowItem) weapon.getItem()).performShooting(level, guard, InteractionHand.MAIN_HAND, weapon, velocity, 0F, target);
        } else {
            int arrows = Math.clamp(EnchantmentHelper.processProjectileCount(level, weapon, guard, 1), 1, 8);
            float spread = EnchantmentHelper.processProjectileSpread(level, weapon, guard, 0);
            for (int index = 0; index < arrows; index++) {
                var ammunition = new ItemStack(Items.ARROW);
                ammunition.set(DataComponents.INTANGIBLE_PROJECTILE, Unit.INSTANCE);
                AbstractArrow arrow = crossbow
                        ? ((ArrowItem) ammunition.getItem()).createArrow(level, ammunition, guard, weapon)
                        : ProjectileUtil.getMobArrow(guard, ammunition, 1F, weapon);
                arrow.pickup = AbstractArrow.Pickup.DISALLOWED;
                Vec3 aim = aimAtTarget(arrow.position(), target, velocity);
                if (index > 0) {
                    float angle = (float) Math.toRadians(spread * ((index + 1) / 2) * (index % 2 == 0 ? 1 : -1));
                    aim = aim.yRot(angle);
                    if (allyBlocksShot(level, guard, target, arrow.position(), aim, velocity)) continue;
                }
                Projectile.spawnProjectileUsingShoot(arrow, level, weapon, aim.x, aim.y, aim.z, velocity, 0F);
            }
            guard.playSound(crossbow ? SoundEvents.CROSSBOW_SHOOT : SoundEvents.SKELETON_SHOOT, 1F, 1F);
            weapon.hurtAndBreak(1, guard, EquipmentSlot.MAINHAND);
        }
        nextStrike = now + (crossbow ? 30 : 22);
        return true;
    }

    private boolean waitAtReach(long now, double distance, double reach) {
        if (!holding || distance > (reach + 0.5D) * (reach + 0.5D)) return false;
        if (outsideReachSince < 0) outsideReachSince = now;
        return now - outsideReachSince < 5;
    }

    private static Vec3 arrowOrigin(Villager guard) {
        return new Vec3(guard.getX(), guard.getEyeY() - 0.1D, guard.getZ());
    }

    private static boolean allyBlocksShot(ServerLevel level, Villager guard, LivingEntity target,
                                          Vec3 origin, float speed) {
        return allyBlocksShot(level, guard, target, origin, aimAtTarget(origin, target, speed), speed);
    }

    private static boolean allyBlocksShot(ServerLevel level, Villager guard, LivingEntity target,
                                          Vec3 origin, Vec3 aim, float speed) {
        Vec3 destination = target.getBoundingBox().getCenter();
        var allies = level.getEntitiesOfClass(LivingEntity.class, new AABB(origin, destination).inflate(0.75D, 3.5D, 0.75D),
                entity -> entity != guard && entity != target && entity.isAlive() && FriendlyFire.blocks(level, guard, entity));
        if (allies.isEmpty()) return false;
        var allyBoxes = new AABB[allies.size()];
        for (int index = 0; index < allyBoxes.length; index++) {
            allyBoxes[index] = allies.get(index).getBoundingBox().inflate(0.3D);
        }
        Vec3 movement = aim.normalize().scale(speed);
        var targetBox = target.getBoundingBox().inflate(0.3D);
        Vec3 position = origin;
        double maxDistance = origin.distanceToSqr(destination) + 16D;
        for (int tick = 0; tick < 24 && origin.distanceToSqr(position) <= maxDistance; tick++) {
            Vec3 next = position.add(movement);
            var enemyHit = targetBox.clip(position, next);
            double limit = enemyHit.isPresent() ? position.distanceToSqr(enemyHit.get()) : Double.POSITIVE_INFINITY;
            for (AABB box : allyBoxes) {
                var hit = box.clip(position, next);
                if (box.contains(position) || hit.isPresent() && position.distanceToSqr(hit.get()) < limit) return true;
            }
            if (enemyHit.isPresent()) break;
            position = next;
            movement = movement.scale(1 - ARROW_AIR_DRAG_LOSS).subtract(0, ARROW_GRAVITY, 0);
        }
        return false;
    }

    private void seekFiringLane(ServerLevel level, Villager guard, LivingEntity target, long now,
                                double range, float velocity, Predicate<BlockPos> area) {
        int phase = Math.floorMod(guard.getUUID().hashCode(), 5);
        nextFiringLane = now + 12 + phase;
        Vec3 towards = target.position().subtract(guard.position());
        Vec3 sideways = new Vec3(-towards.z, 0, towards.x).normalize();
        if (sideways.lengthSqr() == 0) return;
        PathNavigation navigation = navigation(guard);
        int firstSide = (phase & 1) == 0 ? 1 : -1;
        int paths = 0;
        for (int inspected = 0; inspected < LANE_CHOICES && paths < LANE_PATH_BUDGET; inspected++) {
            int lane = laneCursor;
            laneCursor = (laneCursor + 1) % LANE_CHOICES;
            int radius = 2 + lane / 6;
            int side = lane % 6 < 3 ? firstSide : -firstSide;
            var point = BlockPos.containing(guard.position().add(sideways.scale(side * radius)))
                    .above(LANE_HEIGHTS[lane % 3]);
            if (!level.hasChunkAt(point) || area != null && !area.test(point)
                    || firingPost != null && firingPost.distSqr(point) > 36D
                    || level.getBlockState(point.below()).getCollisionShape(level, point.below()).isEmpty()) continue;
            Vec3 position = Vec3.atBottomCenterOf(point);
            if (position.distanceToSqr(target.position()) > range * range) continue;
            var body = guard.getBoundingBox().move(position.subtract(guard.position()));
            if (!level.noCollision(guard, body) || !level.getEntitiesOfClass(LivingEntity.class, body.inflate(0.1D),
                    other -> other != guard && other.isAlive() && FriendlyFire.blocks(level, guard, other)).isEmpty()) continue;
            Vec3 eye = position.add(0, guard.getEyeHeight(), 0);
            var visual = new ClipContext(eye, target.getEyePosition(), ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, CollisionContext.of(guard));
            if (level.clip(visual).getType() != HitResult.Type.MISS
                    || allyBlocksShot(level, guard, target, eye.subtract(0, 0.1D, 0), velocity)) continue;
            paths++;
            var route = navigation.createPath(point, 0);
            if (route == null || !route.canReach() || !validPath(level, route, area)) continue;
            guard.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            if (navigation.moveTo(route, 0.9F) && navigation.isInProgress()) {
                chase = new Chase(navigation, navigation.getPath(), point, true, area);
                holding = false;
                return;
            }
        }
    }

    private static Vec3 aimAtTarget(Vec3 origin, LivingEntity target, float velocity) {
        Vec3 offset = new Vec3(target.getX(), target.getY(0.5D), target.getZ()).subtract(origin);
        double height = offset.y;
        // Air drag reduces the distance traveled each tick. Recalculate flight time as the aim rises to offset gravity.
        for (int attempt = 0; attempt < 3; attempt++) {
            double effectiveTicks = Math.sqrt(offset.horizontalDistanceSqr() + height * height) / velocity;
            double flightTicks = Math.log1p(-ARROW_AIR_DRAG_LOSS * effectiveTicks) / Math.log1p(-ARROW_AIR_DRAG_LOSS);
            double drop = ARROW_GRAVITY * (flightTicks - effectiveTicks) / ARROW_AIR_DRAG_LOSS;
            height = offset.y + Math.max(0D, drop);
        }
        return new Vec3(offset.x, height, offset.z);
    }

    private boolean chase(ServerLevel level, Villager guard, LivingEntity target, long now, Predicate<BlockPos> area,
                          double reach, double distance) {
        BlockPos destination = target.blockPosition();
        PathNavigation navigation = navigation(guard);
        boolean active = chase != null && !chase.firingLane() && followPath(level, guard, area);
        // Ease the last part of a melee approach on the active route without restarting it.
        double slowdownRange = reach + 2.5D;
        double speed = reach > 0 && distance < slowdownRange * slowdownRange && guard.getSensing().hasLineOfSight(target)
                ? 0.8 + 0.3 * Math.clamp((Math.sqrt(distance) - reach) / 2.5D, 0, 1) : 1.1;
        if (active) {
            blockedApproachSince = -1;
            navigation.setSpeedModifier(speed);
        }
        if (active && chase.destination().distSqr(destination) < REPLAN_DISTANCE_SQUARED) return true;
        if (now < nextPath) return active || canPursue(target, now);
        nextPath = now + PATH_RETRY_TICKS + Math.floorMod(guard.getUUID().hashCode(), 5);
        if (!level.hasChunkAt(destination)) return pathUnavailable(target, now, active);

        boolean visibleMelee = reach > 0 && guard.getSensing().hasLineOfSight(target);
        if (active && visibleMelee && flankStillUseful(level, guard, target, reach)) return true;
        BlockPos approach = visibleMelee && guard.getVehicle() == null ? chooseApproach(level, guard, target, reach, area) : null;
        var route = approach == null ? null : navigation.createPath(approach, 0);
        if (route == null || !route.canReach() || !validPath(level, route, area)) {
            route = navigation.createPath(destination, 1);
            if (route == null || area != null && !route.canReach() || !validPath(level, route, area)) {
                return pathUnavailable(target, now, active);
            }
        }
        guard.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        if (!navigation.moveTo(route, speed) || navigation.isDone()) return pathUnavailable(target, now, false);
        chase = new Chase(navigation, navigation.getPath(), destination, false, area);
        blockedApproachSince = -1;
        return true;
    }

    private boolean flankStillUseful(ServerLevel level, Villager guard, LivingEntity target, double reach) {
        var end = chase.path().getEndNode();
        if (end == null || target.distanceToSqr(end.x + 0.5D, end.y, end.z + 0.5D) > reach * reach) return false;
        var eye = new Vec3(end.x + 0.5D, end.y + guard.getEyeHeight(), end.z + 0.5D);
        return hasClearSight(level, guard, target, eye);
    }

    private static BlockPos chooseApproach(ServerLevel level, Villager guard, LivingEntity target,
                                           double reach, Predicate<BlockPos> area) {
        Vec3 incoming = guard.position().subtract(target.position());
        if (incoming.horizontalDistanceSqr() < reach * reach) return null;
        int near = Math.floorMod((int) Math.round(Math.atan2(incoming.z, incoming.x) / (Math.PI / 4)), APPROACH.length);
        int spread = (guard.getUUID().hashCode() & 1) == 0 ? 1 : -1;
        BlockPos origin = target.blockPosition();
        for (int step = 0; step < 2; step++) {
            int[] offset = APPROACH[Math.floorMod(near + (step == 0 ? spread : 0), APPROACH.length)];
            BlockPos point = origin.offset(offset[0], 0, offset[1]);
            if (!level.hasChunkAt(point) || area != null && !area.test(point)
                    || !level.getFluidState(point).isEmpty()
                    || level.getBlockState(point.below()).getCollisionShape(level, point.below()).isEmpty()) continue;
            Vec3 position = Vec3.atBottomCenterOf(point);
            if (position.distanceToSqr(target.position()) > reach * reach
                    || !level.noCollision(guard, guard.getBoundingBox().move(position.subtract(guard.position())))) continue;
            if (hasClearSight(level, guard, target, position.add(0, guard.getEyeHeight(), 0))) return point;
        }
        return null;
    }

    private static boolean hasClearSight(ServerLevel level, Villager guard, LivingEntity target, Vec3 eye) {
        var sight = new ClipContext(eye, target.getEyePosition(), ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, CollisionContext.of(guard));
        return level.clip(sight).getType() == HitResult.Type.MISS;
    }

    private boolean followPath(ServerLevel level, Villager guard, Predicate<BlockPos> area) {
        PathNavigation navigation = navigation(guard);
        if (chase.navigation() != navigation || navigation.isDone() || navigation.isStuck()) return false;
        Path current = navigation.getPath();
        if (current == chase.path() && area == chase.area()) return true;
        if (current == null || !current.getTarget().equals(chase.path().getTarget())) return false;
        if (!validPath(level, current, area)) {
            navigation.stop();
            return false;
        }
        chase = new Chase(navigation, current, chase.destination(), chase.firingLane(), area);
        return true;
    }

    private static boolean validPath(ServerLevel level, Path route, Predicate<BlockPos> area) {
        if (route.getNodeCount() == 0) return false;
        int chunkX = Integer.MAX_VALUE;
        int chunkZ = Integer.MAX_VALUE;
        var point = new BlockPos.MutableBlockPos();
        for (int step = route.getNextNodeIndex(); step < route.getNodeCount(); step++) {
            var node = route.getNode(step);
            point.set(node.x, node.y, node.z);
            int nextChunkX = node.x >> 4;
            int nextChunkZ = node.z >> 4;
            if (nextChunkX != chunkX || nextChunkZ != chunkZ) {
                if (!level.hasChunkAt(point)) return false;
                chunkX = nextChunkX;
                chunkZ = nextChunkZ;
            }
            if (area != null && !area.test(point)) return false;
        }
        return true;
    }

    private boolean pathUnavailable(LivingEntity target, long now, boolean stillMoving) {
        if (stillMoving) return true;
        // A door, moving target or crowded corner can make a single path search fail.
        // Hold the combat assignment through the retry instead of starting patrol and then switching back.
        if (blockedApproachSince < 0) blockedApproachSince = now;
        if (now - blockedApproachSince < BLOCKED_APPROACH_GRACE) return true;
        unreachableTarget = target.getUUID();
        unreachableUntil = now + PATH_RETRY_TICKS;
        return false;
    }

    private void clearChase() {
        if (chase != null) {
            var current = chase.navigation().getPath();
            if (current != null && (current == chase.path() || current.getTarget().equals(chase.path().getTarget()))) {
                chase.navigation().stop();
            }
        }
        chase = null;
    }

    private void holdPosition(Villager guard) {
        if (holding) return;
        clearChase();
        if (navigation(guard).isInProgress() || guard.getBrain().hasMemoryValue(MemoryModuleType.WALK_TARGET)) {
            stopMovement(guard);
        }
        holding = true;
        blockedApproachSince = -1;
    }

    static PathNavigation navigation(Villager guard) {
        return guard.getVehicle() instanceof Horse horse ? horse.getNavigation() : guard.getNavigation();
    }

    void disengage(Villager guard) {
        if (targetId != null) {
            targetId = null;
            guard.setAggressive(false);
            stopUsing(guard);
            if (guard.getBrain().getMemory(MemoryModuleType.LOOK_TARGET).orElse(null) == lookTarget) {
                guard.getBrain().eraseMemory(MemoryModuleType.LOOK_TARGET);
            }
            lookTarget = null;
            clearChase();
            holding = false;
            seekingLane = false;
        }
    }

    private void stopUsing(Villager guard) {
        if (guard.isUsingItem()) {
            guard.stopUsingItem();
        }
        drawStarted = -1;
    }

    static void goTo(Villager guard, BlockPos destination, float speed) {
        goTo(guard, Vec3.atBottomCenterOf(destination), speed);
    }

    static void goTo(Villager guard, Vec3 destination, float speed) {
        var navigation = navigation(guard);
        BlockPos goal = BlockPos.containing(destination);
        Path active = navigation.isInProgress() && !navigation.isStuck() ? navigation.getPath() : null;
        if (active != null && active.getTarget().distSqr(goal) < REPLAN_DISTANCE_SQUARED) {
            navigation.setSpeedModifier(speed);
            return;
        }
        // moveTo(null, speed) discards the current route. Search first so an unreachable
        // formation slot cannot stop an already moving guard.
        Path candidate = navigation.createPath(destination.x, destination.y, destination.z, 1);
        if (candidate == null || candidate.isDone() || candidate.getNodeCount() == 0) return;
        if (active != null && candidate.sameAs(active)) {
            navigation.setSpeedModifier(speed);
            return;
        }
        guard.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        navigation.moveTo(candidate, speed);
    }

    static void stopMovement(Villager guard) {
        if (guard.getVehicle() instanceof Horse horse) {
            horse.getNavigation().stop();
        }
        guard.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        guard.getNavigation().stop();
    }
}
