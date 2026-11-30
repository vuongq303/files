package dev.kingdomsofmc.fabric.chain.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.kingdomsofmc.fabric.IronChains;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.pathfinder.Path;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

@Mixin(PathNavigation.class)
abstract class ChainNavigationMixin {
    @Shadow @Final protected Mob mob;

    @WrapMethod(method = "tick")
    private void kingdoms$tickChainPath(Operation<Void> original) {
        if (IronChains.isLinked(mob)) IronChains.navigationTick(mob, original::call);
        else original.call();
    }

    @Inject(method = "createPath(Ljava/util/Set;IZIF)Lnet/minecraft/world/level/pathfinder/Path;",
            at = @At("HEAD"), cancellable = true)
    private void kingdoms$reserveChainSearch(Set<BlockPos> targets, int margin, boolean above, int accuracy, float range,
                                            CallbackInfoReturnable<Path> callback) {
        if (!IronChains.permitsNavigation(mob)) callback.setReturnValue(null);
    }

    @Inject(method = "moveTo(Lnet/minecraft/world/level/pathfinder/Path;D)Z", at = @At("HEAD"), cancellable = true)
    private void kingdoms$reserveChainRoute(Path path, double speed, CallbackInfoReturnable<Boolean> callback) {
        if (!IronChains.permitsNavigation(mob)) callback.setReturnValue(false);
    }

    @Inject(method = "stop", at = @At("HEAD"), cancellable = true)
    private void kingdoms$reserveChainStop(CallbackInfo callback) {
        if (!IronChains.permitsNavigation(mob)) callback.cancel();
    }
}
