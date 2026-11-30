package dev.kingdomsofmc.fabric.territory.protection.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityReference;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownLingeringPotion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(ThrownLingeringPotion.class)
abstract class LingeringPotionOwnerMixin {
    @ModifyArg(method = "onHitAsPotion", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"))
    private Entity kingdoms$keepCloudOrigin(Entity cloud) {
        var origin = ((CombatOwnerAccessor) this).kingdoms$ownerReference();
        if (origin != null && cloud instanceof CombatOwnerAccessor owner && owner.kingdoms$ownerReference() == null) {
            owner.kingdoms$ownerReference(EntityReference.of(origin.getUUID()));
        }
        return cloud;
    }
}
