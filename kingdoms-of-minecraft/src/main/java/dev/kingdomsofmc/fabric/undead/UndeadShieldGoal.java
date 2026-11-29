package dev.kingdomsofmc.fabric.undead;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.item.Items;

import java.util.EnumSet;

/** Short defense windows leave time to approach and attack between blocks. */
final class UndeadShieldGoal extends Goal {
    private final Mob mob;
    private int guardTicks;
    private int readyAt;

    UndeadShieldGoal(Mob mob) {
        this.mob = mob;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        var target = mob.getTarget();
        return mob.tickCount >= readyAt && UndeadEquipment.appliesTo(mob) && !mob.isUsingItem()
                && mob.getOffhandItem().is(Items.SHIELD) && target != null && target.isAlive()
                && !UndeadEquipment.appliesTo(target) && mob.distanceToSqr(target) <= 25.0;
    }

    @Override
    public boolean canContinueToUse() {
        var target = mob.getTarget();
        return guardTicks > 0 && mob.isUsingItem() && target != null && target.isAlive()
                && mob.distanceToSqr(target) <= 36.0;
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void start() {
        guardTicks = 12;
        mob.getNavigation().stop();
        mob.startUsingItem(InteractionHand.OFF_HAND);
    }

    @Override
    public void tick() {
        guardTicks--;
        var target = mob.getTarget();
        if (target != null) {
            mob.getLookControl().setLookAt(target, 30.0F, 30.0F);
        }
    }

    @Override
    public void stop() {
        if (mob.isUsingItem() && mob.getUsedItemHand() == InteractionHand.OFF_HAND) {
            mob.stopUsingItem();
        }
        readyAt = mob.tickCount + 50 + mob.getRandom().nextInt(21);
    }
}
