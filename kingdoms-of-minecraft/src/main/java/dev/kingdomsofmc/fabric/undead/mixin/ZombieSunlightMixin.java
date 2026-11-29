package dev.kingdomsofmc.fabric.undead.mixin;

import dev.kingdomsofmc.fabric.undead.ZombieCycle;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
abstract class ZombieSunlightMixin {
    @Inject(method = "tick", at = @At("HEAD"))
    private void kingdoms$applyDirectSunlight(CallbackInfo callback) {
        ZombieCycle.killInSunlight((LivingEntity) (Object) this);
    }
}
