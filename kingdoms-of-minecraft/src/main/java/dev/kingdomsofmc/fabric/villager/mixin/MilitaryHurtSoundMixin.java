package dev.kingdomsofmc.fabric.villager.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.kingdomsofmc.fabric.military.MilitaryImpactSounds;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.npc.villager.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntity.class)
abstract class MilitaryHurtSoundMixin {
    @WrapOperation(method = "hurtServer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/LivingEntity;playHurtSound(Lnet/minecraft/world/damagesource/DamageSource;)V"))
    private void kingdoms$replaceSoldierHurtSound(LivingEntity entity, DamageSource source, Operation<Void> original,
                                                  @Local(argsOnly = true) ServerLevel level, @Local(argsOnly = true) float damage) {
        if (entity instanceof Villager soldier && VillageDefense.militaryRole(soldier) != null) {
            // The live damage argument here has already been reduced by any shield block.
            if (damage > 0) MilitaryImpactSounds.play(level, soldier);
        } else {
            original.call(entity, source);
        }
    }
}
