package dev.kingdomsofmc.fabric.undead.mixin;

import dev.kingdomsofmc.fabric.undead.ZombieCycle;
import dev.kingdomsofmc.fabric.undead.ZombieTactics;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.level.ServerLevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SpawnPlacements.class)
abstract class ZombieSpawnPlacementMixin {
    @Inject(method = "checkSpawnRules", at = @At("HEAD"), cancellable = true)
    private static void kingdoms$restrictZombiePlacement(EntityType<?> type, ServerLevelAccessor level,
                                                         EntitySpawnReason reason, BlockPos pos, RandomSource random,
                                                         CallbackInfoReturnable<Boolean> callback) {
        if (ZombieCycle.denySpawn(type, level.getLevel(), reason)
                || ZombieTactics.denyNaturalSpawn(type, reason)) callback.setReturnValue(false);
    }
}
