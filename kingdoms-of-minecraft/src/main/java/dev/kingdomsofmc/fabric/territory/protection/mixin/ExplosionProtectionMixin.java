package dev.kingdomsofmc.fabric.territory.protection.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.kingdomsofmc.fabric.territory.protection.TerritoryProtection;
import net.minecraft.core.BlockPos;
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

    @ModifyExpressionValue(method = "explode", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/ServerExplosion;calculateExplodedPositions()Ljava/util/List;"))
    private List<BlockPos> kingdoms$blocks(List<BlockPos> positions) {
        Entity actor = damageSource.getEntity();
        positions.removeIf(pos -> !TerritoryProtection.mayExplodeBlock(level, actor, pos));
        return positions;
    }

    @ModifyExpressionValue(method = "hurtEntities", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"))
    private List<Entity> kingdoms$entities(List<Entity> victims) {
        victims.removeIf(victim -> !TerritoryProtection.mayDamage(level, victim, damageSource));
        return victims;
    }
}
