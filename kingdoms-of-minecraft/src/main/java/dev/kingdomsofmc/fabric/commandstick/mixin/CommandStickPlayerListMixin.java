package dev.kingdomsofmc.fabric.commandstick.mixin;

import dev.kingdomsofmc.fabric.CommandStick;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerList.class)
abstract class CommandStickPlayerListMixin {
    @Inject(method = "remove", at = @At("HEAD"))
    private void kingdomsofmc$saveSticksOnLogout(ServerPlayer player, CallbackInfo callback) {
        CommandStick.saveTransient(player);
    }
}
