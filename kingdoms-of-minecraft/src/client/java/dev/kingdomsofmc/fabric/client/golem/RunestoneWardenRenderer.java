package dev.kingdomsofmc.fabric.client.golem;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import dev.kingdomsofmc.fabric.medieval.golem.WardenGolem;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.IronGolemRenderer;
import net.minecraft.client.renderer.entity.state.IronGolemRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.phys.AABB;

import java.io.IOException;

/** Supplies a Warden model only when the server marks an owned iron golem as a warden. */
public final class RunestoneWardenRenderer extends IronGolemRenderer {
    private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("kingdomsofmc", "textures/entity/runestone_warden.png");
    private final RunestoneWardenModel warden;

    public RunestoneWardenRenderer(EntityRendererProvider.Context context) {
        super(context);
        RunestoneWardenModel model;
        try {
            if (context.getResourceManager().getResource(TEXTURE).isEmpty()) throw new IOException("Runestone Warden texture is missing");
            model = RunestoneWardenModel.load(context.getResourceManager());
        } catch (IOException | RuntimeException failure) {
            LogUtils.getLogger().warn("Unable to load the Runestone Warden model", failure);
            model = null;
        }
        warden = model;
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(IronGolem golem, IronGolemRenderState generic, float partialTick) {
        super.extractRenderState(golem, generic, partialTick);
        var state = (State) generic;
        state.warden = warden != null && WardenGolem.isWarden(golem);
        var cue = state.warden ? WardenGolem.animation(golem) : null;
        state.animation = cue == null ? null : cue.animation();
        state.actionSeconds = cue == null ? 0 : Math.max(0, golem.level().getGameTime() - cue.startedAt() + partialTick) / 20.0F;
        state.recoil = state.warden && golem.hurtTime > 0 && state.deathTime == 0
                ? Mth.sin(Mth.PI * Mth.clamp((golem.hurtDuration - golem.hurtTime + partialTick) / 10.0F, 0, 1)) : 0;
        if (state.warden && state.deathTime > 0) state.hasRedOverlay = false;
    }

    @Override
    protected RenderType getRenderType(IronGolemRenderState state, boolean visible, boolean ghost, boolean outlined) {
        return ((State) state).warden ? null : super.getRenderType(state, visible, ghost, outlined);
    }

    @Override
    public void submit(IronGolemRenderState basicState, PoseStack stack, SubmitNodeCollector output, CameraRenderState camera) {
        var state = (State) basicState;
        if (state.warden) {
            boolean visible = isBodyVisible(state);
            boolean ghost = !visible && !state.isInvisibleToPlayer;
            if (visible || ghost || state.outlineColor != 0) {
                var motion = new RunestoneWardenModel.Motion(state.ageInTicks, state.walkAnimationPos,
                        state.walkAnimationSpeed, state.deathTime, state.animation, state.actionSeconds,
                        state.xRot, state.yRot, state.recoil);
                int overlay = getOverlayCoords(state, getWhiteOverlayProgress(state));
                stack.pushPose();
                stack.scale(state.scale, state.scale, state.scale);
                stack.rotateDegrees(Axis.YP, 180 - state.bodyRot);
                if (visible || ghost) {
                    var type = ghost ? RenderTypes.entityTranslucentCull(TEXTURE) : RenderTypes.entityCutout(TEXTURE);
                    int tint = ARGB.multiply(ghost ? 0x26ffffff : 0xffffffff, getModelTint(state));
                    output.submitCustomGeometry(stack, type, warden.draw(motion, state.lightCoords, overlay, tint));
                }
                if (state.outlineColor != 0) {
                    output.submitCustomGeometry(stack, RenderTypes.outline(TEXTURE),
                            warden.draw(motion, state.lightCoords, overlay, state.outlineColor));
                }
                stack.popPose();
            }
        }
        // Vanilla still handles tethers and names. Its default body is submitted only for ordinary iron golems.
        super.submit(state, stack, output, camera);
    }

    @Override
    protected boolean shouldRenderLayers(IronGolemRenderState state) {
        return !((State) state).warden && super.shouldRenderLayers(state);
    }

    @Override
    protected AABB getBoundingBoxForCulling(IronGolem golem, float partialTick) {
        AABB box = super.getBoundingBoxForCulling(golem, partialTick);
        return warden != null && WardenGolem.isWarden(golem) ? box.inflate(1.1, 0.4, 1.1) : box;
    }

    static final class State extends IronGolemRenderState {
        boolean warden;
        WardenGolem.Animation animation;
        float actionSeconds;
        float recoil;
    }
}
