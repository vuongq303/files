package dev.kingdomsofmc.fabric.undead;

import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Unit;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ChargedProjectiles;

import java.util.EnumSet;

/** Adds bow and crossbow use when the vanilla entity lacks that weapon's goal. */
final class UndeadRangedGoal extends Goal {
    private final Mob mob;
    private int windup;
    private int cooldown;
    private int pathUpdate;

    UndeadRangedGoal(Mob mob) {
        this.mob = mob;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        var weapon = mob.getMainHandItem();
        return UndeadEquipment.appliesTo(mob) && validTarget(mob.getTarget())
                && (weapon.is(Items.CROSSBOW) || weapon.is(Items.BOW) && !(mob instanceof AbstractSkeleton));
    }

    private static boolean validTarget(LivingEntity target) {
        return target != null && target.isAlive() && !UndeadEquipment.appliesTo(target);
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void start() {
        pathUpdate = 0;
        mob.setAggressive(true);
    }

    @Override
    public void stop() {
        mob.setAggressive(false);
        stopDrawing();
    }

    @Override
    public void tick() {
        LivingEntity target = mob.getTarget();
        if (!validTarget(target) || !(mob.level() instanceof ServerLevel level)) {
            return;
        }

        mob.getLookControl().setLookAt(target, 30.0F, 30.0F);
        if (cooldown > 0) {
            cooldown--;
        }
        ItemStack weapon = mob.getMainHandItem();
        boolean crossbow = weapon.is(Items.CROSSBOW);
        double range = crossbow ? 16.0 : 14.0;
        if (mob.distanceToSqr(target) > range * range || !mob.getSensing().hasLineOfSight(target)) {
            stopDrawing();
            if (--pathUpdate <= 0) {
                mob.getNavigation().moveTo(target, 1.0);
                pathUpdate = 10;
            }
            return;
        }

        mob.getNavigation().stop();
        if (cooldown > 0 || mob.isUsingItem() && mob.getUsedItemHand() != InteractionHand.MAIN_HAND) {
            return;
        }
        if (windup == 0) {
            mob.startUsingItem(InteractionHand.MAIN_HAND);
        }
        int drawTime = crossbow ? Math.max(6, CrossbowItem.getChargeDuration(weapon, mob)) : 20;
        if (++windup < drawTime) {
            return;
        }

        stopDrawing();
        float inaccuracy = 14.0F - level.getDifficulty().getId() * 4.0F;
        ItemStack ammunition = new ItemStack(Items.ARROW);
        ammunition.set(DataComponents.INTANGIBLE_PROJECTILE, Unit.INSTANCE);
        if (crossbow && weapon.getItem() instanceof CrossbowItem item) {
            weapon.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(ItemStackTemplate.fromNonEmptyStack(ammunition)));
            item.performShooting(level, mob, InteractionHand.MAIN_HAND, weapon, 3.15F, inaccuracy, target);
        } else if (weapon.is(Items.BOW)) {
            shootBow(level, target, weapon, ammunition, inaccuracy);
        }
        cooldown = crossbow ? 40 : 30;
    }

    private void shootBow(ServerLevel level, LivingEntity target, ItemStack weapon, ItemStack ammunition, float inaccuracy) {
        AbstractArrow arrow = ProjectileUtil.getMobArrow(mob, ammunition, 1.0F, weapon);
        arrow.pickup = AbstractArrow.Pickup.DISALLOWED;
        double x = target.getX() - mob.getX();
        double z = target.getZ() - mob.getZ();
        double y = target.getY(1.0 / 3.0) - arrow.getY() + Math.hypot(x, z) * 0.2;
        Projectile.spawnProjectileUsingShoot(arrow, level, weapon, x, y, z, 1.6F, inaccuracy);
        mob.playSound(SoundEvents.SKELETON_SHOOT, 1.0F, 0.9F);
    }

    private void stopDrawing() {
        if (mob.isUsingItem() && mob.getUsedItemHand() == InteractionHand.MAIN_HAND) {
            mob.stopUsingItem();
        }
        windup = 0;
    }
}
