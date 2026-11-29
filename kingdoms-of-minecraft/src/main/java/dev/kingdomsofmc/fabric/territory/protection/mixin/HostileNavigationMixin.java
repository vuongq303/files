package dev.kingdomsofmc.fabric.territory.protection.mixin;

import dev.kingdomsofmc.fabric.territory.protection.TerritoryProtection;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PathNavigation.class)
abstract class HostileNavigationMixin {
    @Shadow @Final protected Mob mob;
    @Shadow @Final protected Level level;

    @Inject(method = "moveTo(Lnet/minecraft/world/level/pathfinder/Path;D)Z", at = @At("HEAD"), cancellable = true)
    private void kingdoms$path(Path path, double speed, CallbackInfoReturnable<Boolean> callback) {
        if (path != null && level instanceof ServerLevel serverLevel
                && !TerritoryProtection.mayPathfind(serverLevel, mob, path.getTarget())) {
            callback.setReturnValue(false);
        }
    }
}
