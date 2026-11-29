package dev.kingdomsofmc.fabric.military;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Unit;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.EntityTracker;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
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
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;
import java.util.function.Predicate;

final class GuardCombat {
    private static final double ARROW_GRAVITY = 0.05D;
    private static final double ARROW_AIR_DRAG_LOSS = 0.01D;
    private static final int PATH_RETRY_TICKS = 15;
    private static final double REPLAN_DISTANCE_SQUARED = 4D;

    private UUID targetId;
    private EntityTracker lookTarget;
    private Chase chase;
    private UUID unreachableTarget;
    private long unreachableUntil;
    private long drawStarted = -1;
    private long nextStrike;
    private long nextPath;

    private record Chase(PathNavigation navigation, Path path, BlockPos destination) {}

    boolean targets(LivingEntity victim) {
        return targets(victim.getUUID());
    }

    boolean targets(UUID victim) {
        return victim != null && victim.equals(targetId);
    }

    boolean canPursue(LivingEntity victim, long now) {
        return now >= unreachableUntil || !victim.getUUID().equals(unreachableTarget);
    }

    boolean attack(ServerLevel level, Villager guard, LivingEntity target, VillageDefense.Role role,
                   boolean holdRangedPost, long now, Runnable onHit) {
        return attack(level, guard, target, role, holdRangedPost, now, onHit, null);
    }

    boolean attack(ServerLevel level, Villager guard, LivingEntity target, VillageDefense.Role role,
                   boolean holdRangedPost, long now, Runnable onHit, Predicate<BlockPos> chaseArea) {
        if (!targets(target)) {
            stopUsing(guard);
            clearChase();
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
        boolean bow = weapon.is(Items.BOW);
        boolean crossbow = weapon.is(Items.CROSSBOW);
        if (bow || crossbow) {
            return shoot(level, guard, target, weapon, crossbow, holdRangedPost, now, chaseArea);
        }
        double reach = role.weapon() == GuardEquipment.Weapon.SPEAR ? 4.5D : 3.25D;
        if (guard.distanceToSqr(target) > reach * reach || !guard.getSensing().hasLineOfSight(target)) {
            stopUsing(guard);
            return chase(level, guard, target, now, chaseArea);
        }
        holdPosition(guard);
        if (now < nextStrike) {
            if (guard.getOffhandItem().is(Items.SHIELD) && !guard.isUsingItem()) {
                guard.startUsingItem(InteractionHand.OFF_HAND);
            }
            return true;
        }
        stopUsing(guard);
        var source = guard.damageSources().mobAttack(guard);
        float damage = role.weapon().damage + (weapon.is(role.weapon().netherite) ? 1F : 0F);
        guard.swingForAttack(InteractionHand.MAIN_HAND);
        if (target.hurtServer(level, source, EnchantmentHelper.modifyDamage(level, weapon, target, source, damage))) {
            EnchantmentHelper.doPostAttackEffectsWithItemSource(level, target, source, weapon);
            weapon.hurtAndBreak(1, guard, EquipmentSlot.MAINHAND);
            guard.setLastHurtMob(target);
            if (onHit != null) {
                onHit.run();
            }
        }
        nextStrike = now + (role.weapon() == GuardEquipment.Weapon.AXE ? 26 : 18);
        return true;
    }

    private boolean shoot(ServerLevel level, Villager guard, LivingEntity target, ItemStack weapon,
                          boolean crossbow, boolean holdPost, long now, Predicate<BlockPos> chaseArea) {
        double range = holdPost ? 27D : 18D;
        if (guard.distanceToSqr(target) > range * range || !guard.getSensing().hasLineOfSight(target)) {
            stopUsing(guard);
            return !holdPost && chase(level, guard, target, now, chaseArea);
        }
        holdPosition(guard);
        if (now < nextStrike) {
            return true;
        }
        if (drawStarted < 0) {
            guard.startUsingItem(InteractionHand.MAIN_HAND);
            drawStarted = now;
        }
        int drawTime = crossbow ? Math.max(8, CrossbowItem.getChargeDuration(weapon, guard)) : 20;
        if (now - drawStarted < drawTime) {
            return true;
        }

        stopUsing(guard);
        ItemStack ammunition = new ItemStack(Items.ARROW);
        ammunition.set(DataComponents.INTANGIBLE_PROJECTILE, Unit.INSTANCE);
        // A crossbow creates a single ordinary arrow. Aim the shot independently of the visible body rotation.
        if (crossbow) weapon.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.EMPTY);
        AbstractArrow arrow = crossbow
                ? ((ArrowItem) ammunition.getItem()).createArrow(level, ammunition, guard, weapon)
                : ProjectileUtil.getMobArrow(guard, ammunition, 1F, weapon);
        if (!crossbow) arrow.pickup = AbstractArrow.Pickup.DISALLOWED;
        float velocity = crossbow ? 3.15F : 1.7F;
        Vec3 aim = aimAtTarget(arrow.position(), target, velocity);
        Projectile.spawnProjectileUsingShoot(arrow, level, crossbow ? ammunition : weapon, aim.x, aim.y, aim.z, velocity, 0F);
        if (crossbow) guard.playSound(SoundEvents.CROSSBOW_SHOOT, 1F, 1F);
        else guard.playSound(SoundEvents.SKELETON_SHOOT, 0.9F, 1.08F);
        weapon.hurtAndBreak(1, guard, EquipmentSlot.MAINHAND);
        nextStrike = now + (crossbow ? 30 : 22);
        return true;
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

    private boolean chase(ServerLevel level, Villager guard, LivingEntity target, long now, Predicate<BlockPos> area) {
        BlockPos destination = target.blockPosition();
        PathNavigation navigation = navigation(guard);
        boolean active = chase != null && chase.navigation() == navigation && chase.path() == navigation.getPath()
                && navigation.isInProgress() && !navigation.isStuck();
        if (active && chase.destination().distSqr(destination) < REPLAN_DISTANCE_SQUARED) return true;
        if (now < nextPath) return active || canPursue(target, now);
        nextPath = now + PATH_RETRY_TICKS;
        if (!level.hasChunkAt(destination)) return pathUnavailable(target, now, active);

        var route = navigation.createPath(destination, 1);
        if (route == null || route.getNodeCount() == 0 || area != null && !route.canReach()) {
            return pathUnavailable(target, now, active);
        }
        for (int step = route.getNextNodeIndex(); step < route.getNodeCount(); step++) {
            var point = route.getNodePos(step);
            if (!level.hasChunkAt(point) || area != null && !area.test(point)) {
                return pathUnavailable(target, now, active);
            }
        }
        guard.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        if (!navigation.moveTo(route, 1.1F) || navigation.isDone()) return pathUnavailable(target, now, false);
        chase = new Chase(navigation, navigation.getPath(), destination);
        return true;
    }

    private boolean pathUnavailable(LivingEntity target, long now, boolean stillMoving) {
        if (!stillMoving) {
            unreachableTarget = target.getUUID();
            unreachableUntil = now + PATH_RETRY_TICKS;
        }
        return stillMoving;
    }

    private void clearChase() {
        if (chase != null && chase.navigation().getPath() == chase.path()) chase.navigation().stop();
        chase = null;
    }

    private void holdPosition(Villager guard) {
        clearChase();
        if (navigation(guard).isInProgress() || guard.getBrain().hasMemoryValue(MemoryModuleType.WALK_TARGET)) {
            stopMovement(guard);
        }
    }

    private static PathNavigation navigation(Villager guard) {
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
            stopMovement(guard);
        }
    }

    private void stopUsing(Villager guard) {
        if (guard.isUsingItem()) {
            guard.stopUsingItem();
        }
        drawStarted = -1;
    }

    static void goTo(Villager guard, BlockPos destination, float speed) {
        if (guard.getVehicle() instanceof Horse horse) {
            horse.getNavigation().moveTo(destination.getX() + 0.5, destination.getY(), destination.getZ() + 0.5, speed);
        } else {
            guard.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(destination, speed, 1));
            guard.getNavigation().moveTo(destination.getX() + 0.5, destination.getY(), destination.getZ() + 0.5, speed);
        }
    }

    static void stopMovement(Villager guard) {
        if (guard.getVehicle() instanceof Horse horse) {
            horse.getNavigation().stop();
        }
        guard.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        guard.getNavigation().stop();
    }
}
