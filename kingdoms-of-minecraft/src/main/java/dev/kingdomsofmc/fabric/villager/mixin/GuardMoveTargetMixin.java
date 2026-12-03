package dev.kingdomsofmc.fabric.villager.mixin;

import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.villager.BuilderMotion;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.behavior.MoveToTargetSink;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.npc.villager.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MoveToTargetSink.class)
abstract class GuardMoveTargetMixin {
    @Inject(method = "checkExtraStartConditions(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Mob;)Z",
            at = @At("HEAD"), cancellable = true)
    private void kingdoms$useMilitaryNavigation(ServerLevel level, Mob actor, CallbackInfoReturnable<Boolean> callback) {
        if (VillageDefense.controlsMovement(actor) || actor instanceof Villager builder && BuilderMotion.controlling(builder)) {
            callback.setReturnValue(false);
        }
    }

    @Inject(method = "canStillUse(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Mob;J)Z",
            at = @At("HEAD"), cancellable = true)
    private void kingdoms$finishCivilianNavigation(ServerLevel level, Mob actor, long now, CallbackInfoReturnable<Boolean> callback) {
        if (VillageDefense.controlsMovement(actor) || actor instanceof Villager builder && BuilderMotion.controlling(builder)) {
            callback.setReturnValue(false);
        }
    }

    @Redirect(method = "stop(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Mob;J)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/ai/navigation/PathNavigation;stop()V"))
    private void kingdoms$keepMilitaryPath(PathNavigation navigation, ServerLevel level, Mob actor, long now) {
        if (!VillageDefense.controlsMovement(actor)) navigation.stop();
    }
}
