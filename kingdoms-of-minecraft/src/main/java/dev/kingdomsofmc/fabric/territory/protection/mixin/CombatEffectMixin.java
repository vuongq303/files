package dev.kingdomsofmc.fabric.territory.protection.mixin;

import dev.kingdomsofmc.fabric.territory.protection.FriendlyFire;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
abstract class CombatEffectMixin {
    @Inject(method = "addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z",
            at = @At("HEAD"), cancellable = true)
    private void kingdoms$blockFriendlyDebuff(MobEffectInstance effect, Entity source,
                                             CallbackInfoReturnable<Boolean> callback) {
        var recipient = (LivingEntity) (Object) this;
        if (source != null && recipient.level() instanceof ServerLevel level
                && effect.getEffect().value().getCategory() == MobEffectCategory.HARMFUL
                && FriendlyFire.blocks(level, source, recipient)) {
            callback.setReturnValue(false);
        }
    }
}
