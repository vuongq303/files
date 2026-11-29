package dev.kingdomsofmc.fabric.medieval.golem.mixin;

import dev.kingdomsofmc.fabric.medieval.golem.GolemController;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.golem.IronGolem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Mob.class)
abstract class IronGolemTargetMixin {
    @Inject(method = "setTarget", at = @At("HEAD"), cancellable = true)
    private void kingdoms$golemTarget(LivingEntity target, CallbackInfo callback) {
        if (target != null && (Object) this instanceof IronGolem golem
                && GolemController.blocksVanillaTarget(golem, target)) {
            callback.cancel();
        }
    }
}
