package dev.kingdomsofmc.fabric.villager.mixin.client;

import dev.kingdomsofmc.fabric.villager.VillagerPresentation;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.villager.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Suppresses both target and persistent labels, including with the optional vanilla villager model. */
@Mixin(EntityRenderer.class)
abstract class VillagerNameRendererMixin {
    @Inject(method = "extractNameTags(Lnet/minecraft/world/entity/Entity;"
            + "Lnet/minecraft/client/renderer/entity/state/EntityRenderState;FDD)V",
            at = @At("TAIL"))
    private void kingdoms$hideNames(Entity entity, EntityRenderState state, float partialTick,
                                    double nameDistance, double scoreDistance, CallbackInfo callback) {
        if (entity instanceof Villager villager && !VillagerPresentation.showName(villager)) {
            state.nameTag = null;
            state.scoreText = null;
            state.nameTagAttachment = null;
        }
    }
}
