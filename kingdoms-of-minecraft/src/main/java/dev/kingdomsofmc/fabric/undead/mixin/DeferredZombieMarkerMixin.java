package dev.kingdomsofmc.fabric.undead.mixin;

import dev.kingdomsofmc.fabric.undead.ZombieCycle;
import net.minecraft.world.entity.Marker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Marker.class)
abstract class DeferredZombieMarkerMixin {
    @Inject(method = "tick", at = @At("HEAD"))
    private void kingdoms$fillDeferredGuard(CallbackInfo callback) {
        ZombieCycle.fillCastleGuard((Marker) (Object) this);
    }
}
