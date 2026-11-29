package dev.kingdomsofmc.fabric.territory.protection.mixin;

import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.protection.TerritoryProtection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemEntity.class)
abstract class ProtectedPickupMixin {
    @Inject(method = "playerTouch", at = @At("HEAD"), cancellable = true)
    private void kingdoms$pickup(Player actor, CallbackInfo callback) {
        ItemEntity item = (ItemEntity) (Object) this;
        if (actor instanceof ServerPlayer player && item.getOwner() != player
                && !TerritoryProtection.mayAct(player.level(), player, item.blockPosition(), Permission.CONTAINER)) {
            callback.cancel();
        }
    }
}
