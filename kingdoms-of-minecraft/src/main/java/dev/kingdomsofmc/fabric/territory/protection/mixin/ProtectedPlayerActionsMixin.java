package dev.kingdomsofmc.fabric.territory.protection.mixin;

import dev.kingdomsofmc.fabric.territory.protection.FriendlyFire;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Player.class)
abstract class ProtectedPlayerActionsMixin {
    @Inject(method = "attack", at = @At("HEAD"), cancellable = true)
    private void kingdoms$attack(Entity target, CallbackInfo callback) {
        if ((Object) this instanceof ServerPlayer player
                && FriendlyFire.blocks(player.level(), player, target)) {
            callback.cancel();
        }
    }
}
