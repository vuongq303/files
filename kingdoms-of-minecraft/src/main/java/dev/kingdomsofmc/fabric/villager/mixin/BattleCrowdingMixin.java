package dev.kingdomsofmc.fabric.villager.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.npc.villager.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
abstract class BattleCrowdingMixin {
    @Inject(method = "doPush", at = @At("HEAD"), cancellable = true)
    private void kingdoms$coalesceCombatPush(Entity other, CallbackInfo callback) {
        var self = (LivingEntity) (Object) this;
        if (self.getId() <= other.getId() || !(self.level() instanceof ServerLevel level)) return;
        boolean selfFighting = self instanceof Villager guard && guard.isAggressive();
        boolean otherFighting = other instanceof Villager guard && guard.isAggressive();
        if (!(selfFighting && (otherFighting || other instanceof Zombie)
                || otherFighting && self instanceof Zombie)) return;

        // A vanilla contact pushes both participants. Let one ticking entity handle each combat pair.
        if (other.isAlive() && !self.isPassenger() && !other.isPassenger() && !self.isVehicle() && !other.isVehicle()
                && level.isPositionEntityTicking(other.blockPosition())) {
            callback.cancel();
        }
    }
}
