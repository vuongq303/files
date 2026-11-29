package dev.kingdomsofmc.fabric.undead.mixin;

import dev.kingdomsofmc.fabric.undead.UndeadEquipment;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Mob.class)
abstract class UndeadMobMixin {
    @ModifyVariable(method = "setTarget", at = @At("HEAD"), argsOnly = true)
    private LivingEntity kingdoms$ignoreUndeadAllies(LivingEntity target) {
        Mob self = (Mob) (Object) this;
        return UndeadEquipment.appliesTo(self) && UndeadEquipment.appliesTo(target) ? null : target;
    }

    @Inject(method = "doHurtTarget", at = @At("HEAD"), cancellable = true)
    private void kingdoms$requireMeleeWeapon(ServerLevel level, Entity target, CallbackInfoReturnable<Boolean> callback) {
        if (!UndeadEquipment.canMelee((Mob) (Object) this, target)) {
            callback.setReturnValue(false);
        }
    }

    @Inject(method = "dropCustomDeathLoot", at = @At("HEAD"))
    private void kingdoms$controlUndeadLoot(ServerLevel level, DamageSource damage, boolean creditedToPlayer, CallbackInfo callback) {
        UndeadEquipment.beforeEquipmentDrops((Mob) (Object) this, level, damage, creditedToPlayer);
    }
}
