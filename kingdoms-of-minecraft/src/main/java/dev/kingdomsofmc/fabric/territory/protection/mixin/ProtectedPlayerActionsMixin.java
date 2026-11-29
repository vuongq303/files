package dev.kingdomsofmc.fabric.territory.protection.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.kingdomsofmc.fabric.territory.protection.TerritoryProtection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Player.class)
abstract class ProtectedPlayerActionsMixin {
    @WrapMethod(method = "interactOn")
    private InteractionResult kingdoms$interact(Entity target, InteractionHand hand, Vec3 interaction,
                                                Operation<InteractionResult> original) {
        if (!((Object) this instanceof ServerPlayer actor)) {
            return original.call(target, hand, interaction);
        }
        if (!TerritoryProtection.mayUseEntity(actor.level(), actor, target)) {
            return InteractionResult.FAIL;
        }
        var previous = actor.containerMenu;
        InteractionResult result = original.call(target, hand, interaction);
        TerritoryProtection.trackMenu(actor, previous, target.blockPosition(), TerritoryProtection.usePermission(target));
        return result;
    }

    @Inject(method = "attack", at = @At("HEAD"), cancellable = true)
    private void kingdoms$attack(Entity target, CallbackInfo callback) {
        if ((Object) this instanceof ServerPlayer player
                && !TerritoryProtection.mayAttackEntity(player.level(), player, target)) {
            callback.cancel();
        }
    }
}
