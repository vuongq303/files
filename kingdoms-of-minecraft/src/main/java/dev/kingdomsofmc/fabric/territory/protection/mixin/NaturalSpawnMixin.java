package dev.kingdomsofmc.fabric.territory.protection.mixin;

import dev.kingdomsofmc.fabric.territory.protection.TerritoryProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(NaturalSpawner.class)
abstract class NaturalSpawnMixin {
    @Inject(method = "isValidSpawnPostitionForType", at = @At("HEAD"), cancellable = true)
    private static void kingdoms$spawn(ServerLevel level, MobCategory category, StructureManager structures,
                                       ChunkGenerator generator, MobSpawnSettings.SpawnerData spawn,
                                       BlockPos.MutableBlockPos at, double distance,
                                       CallbackInfoReturnable<Boolean> callback) {
        if (TerritoryProtection.denyNaturalSpawn(level, category, at)) {
            callback.setReturnValue(false);
        }
    }
}
