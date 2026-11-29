package dev.kingdomsofmc.fabric.undead.mixin;

import dev.kingdomsofmc.fabric.undead.UndeadEquipment;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Projectile.class)
abstract class UndeadProjectileMixin {
    @Inject(method = "canHitEntity(Lnet/minecraft/world/entity/Entity;)Z", at = @At("HEAD"), cancellable = true)
    private void kingdoms$avoidFriendlyProjectiles(Entity target, CallbackInfoReturnable<Boolean> callback) {
        var projectile = (Projectile) (Object) this;
        if (UndeadEquipment.appliesTo(target) && UndeadEquipment.appliesTo(projectile.getOwner())) {
            callback.setReturnValue(false);
        }
    }
}
