package dev.kingdomsofmc.fabric.commandstick.mixin;

import dev.kingdomsofmc.fabric.CommandStick;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayer.class)
abstract class CommandStickPlayerMixin {
    @Inject(method = "drop(Z)V", at = @At("HEAD"), cancellable = true)
    private void kingdomsofmc$keepSelectedStick(boolean wholeStack, CallbackInfo callback) {
        var player = (ServerPlayer) (Object) this;
        if (CommandStick.isStick(player.getInventory().getSelectedItem())) {
            player.containerMenu.broadcastFullState();
            callback.cancel();
        }
    }

    @Inject(method = "die", at = @At("HEAD"))
    private void kingdomsofmc$retainSticksBeforeDeathLoot(DamageSource source, CallbackInfo callback) {
        CommandStick.beforeDeath((ServerPlayer) (Object) this);
    }

    @Inject(method = "restoreFrom", at = @At("TAIL"))
    private void kingdomsofmc$restoreSticks(ServerPlayer oldPlayer, boolean keepEverything, CallbackInfo callback) {
        CommandStick.restore(oldPlayer, (ServerPlayer) (Object) this);
    }
}
