package dev.kingdomsofmc.fabric.villager.mixin;

import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.npc.villager.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Villager.class)
abstract class VillagerStatureMixin {
    @Inject(method = "getDefaultDimensions(Lnet/minecraft/world/entity/Pose;)Lnet/minecraft/world/entity/EntityDimensions;",
            at = @At("RETURN"), cancellable = true)
    private void kingdoms$setAdultEyeHeight(Pose pose, CallbackInfoReturnable<EntityDimensions> result) {
        Villager villager = (Villager) (Object) this;
        if (!villager.isBaby()) {
            EntityDimensions original = result.getReturnValue();
            // getDimensions applies the synced entity scale after this callback.
            result.setReturnValue(original.withEyeHeight(original.height() * (1.62F / 1.85F)));
        }
    }
}
