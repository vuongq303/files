package dev.kingdomsofmc.fabric.territory.protection.mixin;

import dev.kingdomsofmc.fabric.territory.protection.TerritoryProtection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayer.class)
abstract class PlayerTeleportMixin {
    @Inject(method = "teleport(Lnet/minecraft/world/level/portal/TeleportTransition;)Lnet/minecraft/server/level/ServerPlayer;",
            at = @At("HEAD"), cancellable = true)
    private void kingdoms$portal(TeleportTransition transition, CallbackInfoReturnable<ServerPlayer> callback) {
        if (!TerritoryProtection.allowsTeleport((ServerPlayer) (Object) this, transition)) {
            callback.setReturnValue(null);
        }
    }

    @Inject(method = "teleportTo(DDD)V", at = @At("HEAD"), cancellable = true)
    private void kingdoms$teleport(double x, double y, double z, CallbackInfo callback) {
        ServerPlayer player = (ServerPlayer) (Object) this;
        if (!TerritoryProtection.allowsTeleport(player.level(), player, new Vec3(x, y, z))) {
            callback.cancel();
        }
    }

    @Inject(method = "teleportRelative", at = @At("HEAD"), cancellable = true)
    private void kingdoms$relative(double x, double y, double z, CallbackInfo callback) {
        ServerPlayer player = (ServerPlayer) (Object) this;
        if (!TerritoryProtection.allowsTeleport(player.level(), player, player.position().add(x, y, z))) {
            callback.cancel();
        }
    }

    @Inject(method = "setCamera", at = @At("HEAD"), cancellable = true)
    private void kingdoms$spectate(Entity target, CallbackInfo callback) {
        ServerPlayer player = (ServerPlayer) (Object) this;
        if (target != null && target != player && !TerritoryProtection.allowsTeleport(
                player.level(), player, target.position())) {
            callback.cancel();
        }
    }
}
