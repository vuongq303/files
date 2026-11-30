package dev.kingdomsofmc.fabric.medieval.golem.mixin;

import dev.kingdomsofmc.fabric.medieval.golem.WardenGolem;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.golem.IronGolem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin(LivingEntity.class)
abstract class WardenGolemDeathMixin {
    @ModifyConstant(method = "tickDeath", constant = @Constant(intValue = 20))
    private int kingdoms$finishWardenDeathAnimation(int minimum) {
        return (Object) this instanceof IronGolem golem && WardenGolem.isWarden(golem) ? WardenGolem.DEATH_TICKS : minimum;
    }
}
