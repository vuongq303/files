package dev.kingdomsofmc.fabric.client.chain.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.kingdomsofmc.fabric.client.chain.IronChainRender;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderer.class)
abstract class IronChainRendererMixin {
    @Inject(method = "extractRenderState", at = @At("RETURN"))
    private void kingdoms$extractChain(Entity entity, EntityRenderState state, float frame, CallbackInfo callback) {
        IronChainRender.extract(entity, state, frame);
    }

    @Inject(method = "submit", at = @At("HEAD"))
    private void kingdoms$renderChain(EntityRenderState state, PoseStack poses, SubmitNodeCollector collector,
                                      CameraRenderState camera, CallbackInfo callback) {
        IronChainRender.submit(state, poses, collector);
    }
}
