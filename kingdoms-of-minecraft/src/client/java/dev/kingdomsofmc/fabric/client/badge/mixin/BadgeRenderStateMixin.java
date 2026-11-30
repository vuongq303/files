package dev.kingdomsofmc.fabric.client.badge.mixin;

import dev.kingdomsofmc.fabric.badge.BadgePresentation;
import dev.kingdomsofmc.fabric.client.badge.BadgeLayer;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntityRenderer.class)
abstract class BadgeRenderStateMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V",
            at = @At("TAIL"))
    private void extractBadge(LivingEntity entity, LivingEntityRenderState state, float partialTick, CallbackInfo callback) {
        if (BadgeLayer.canShowBadge(state) && BadgePresentation.supports(entity)) {
            BadgePresentation.Appearance appearance = BadgePresentation.display(entity);
            if (appearance != null) {
                ((FabricRenderState) state).setData(BadgeLayer.DISPLAY, appearance);
            }
        }
    }
}
