package dev.kingdomsofmc.fabric.territory.protection.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.kingdomsofmc.fabric.territory.protection.FriendlyFire;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ServerExplosion;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

@Mixin(ServerExplosion.class)
abstract class ExplosionProtectionMixin {
    @Shadow @Final private ServerLevel level;
    @Shadow @Final private DamageSource damageSource;

    @ModifyExpressionValue(method = "hurtEntities", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"))
    private List<Entity> kingdoms$entities(List<Entity> victims) {
        victims.removeIf(victim -> FriendlyFire.blocks(level, damageSource, victim));
        return victims;
    }
}
