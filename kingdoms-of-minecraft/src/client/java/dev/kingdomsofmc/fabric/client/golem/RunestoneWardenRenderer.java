package dev.kingdomsofmc.fabric.client.golem;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import dev.kingdomsofmc.fabric.medieval.golem.WardenGolem;
import net.minecraft.client.model.animal.golem.IronGolemModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.IronGolemRenderer;
import net.minecraft.client.renderer.entity.state.IronGolemRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.phys.AABB;

import java.io.IOException;

/** Supplies a Warden model only when the server marks an owned iron golem as a warden. */
public final class RunestoneWardenRenderer extends IronGolemRenderer {
    private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("kingdomsofmc", "textures/entity/runestone_warden.png");
    private final IronGolemModel vanilla;
    private final RunestoneWardenModel warden;

    public RunestoneWardenRenderer(EntityRendererProvider.Context context) {
        super(context);
        vanilla = model;
        RunestoneWardenModel model;
        try {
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
    public Identifier getTextureLocation(IronGolemRenderState state) {
        return ((State) state).warden ? TEXTURE : super.getTextureLocation(state);
    }

    @Override
    public void submit(IronGolemRenderState state, PoseStack stack, SubmitNodeCollector output, CameraRenderState camera) {
        if (!((State) state).warden) {
            super.submit(state, stack, output, camera);
            return;
        }
        // Keep the native opacity, hurt overlay, selection glow, name tag and tether submission.
        model = warden;
        try {
            super.submit(state, stack, output, camera);
        } finally {
            model = vanilla;
        }
    }

    @Override
    protected boolean shouldRenderLayers(IronGolemRenderState state) {
        return !((State) state).warden && super.shouldRenderLayers(state);
    }

    @Override
    protected void setupRotations(IronGolemRenderState state, PoseStack stack, float yaw, float scale) {
        if (((State) state).warden) {
            // The authored death and walking clips already contain all body rotations.
            stack.rotateDegrees(Axis.YP, 180 - yaw);
        } else {
            super.setupRotations(state, stack, yaw, scale);
        }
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
