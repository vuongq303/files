package dev.kingdomsofmc.fabric.medieval.golem.mixin;

import dev.kingdomsofmc.fabric.medieval.golem.GolemController;
import net.minecraft.world.entity.animal.golem.IronGolem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(IronGolem.class)
abstract class IronGolemDamageMixin {
    @ModifyVariable(method = "hurtServer", at = @At("HEAD"), argsOnly = true)
    private float kingdoms$guardianReduction(float amount) {
        return GolemController.incomingDamage((IronGolem) (Object) this, amount);
    }
}
