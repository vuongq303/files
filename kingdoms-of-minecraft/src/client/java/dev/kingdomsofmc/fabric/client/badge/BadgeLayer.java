package dev.kingdomsofmc.fabric.client.badge;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.kingdomsofmc.fabric.badge.BadgePresentation;
import it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityRenderLayerRegistrationCallback;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.Items;
import org.joml.Quaternionfc;
import org.jspecify.annotations.Nullable;

public final class BadgeLayer<S extends LivingEntityRenderState, M extends EntityModel<? super S>>
        extends RenderLayer<S, M> {
    public static final RenderStateDataKey<BadgePresentation.Appearance> DISPLAY =
            RenderStateDataKey.create(() -> "kingdomsofmc:badge_display");

    private static final Quaternionfc MODEL_UPRIGHT = Axis.ZP.rotationDegrees(180);
    private static final double MAX_VISIBLE_DISTANCE_SQUARED = 48 * 48;
    private static final int MAX_CACHED_TINTS = 32;

    private enum Placement {
        HUMANOID(1.75F, 2.35F, -2.27F, 0.27F),
        ROBE(-2.7F, 1.15F, -3.53F, 0.22F),
        GOLEM(3.9F, 2.0F, -6.03F, 0.43F);

        private final float x;
        private final float y;
        private final float z;
        private final float size;

        Placement(float x, float y, float z, float size) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.size = size;
        }
    }

    private final Placement placement;
    private @Nullable M torsoModel;
    private @Nullable ModelPart torso;
    private final Int2ObjectLinkedOpenHashMap<int[]> tints = new Int2ObjectLinkedOpenHashMap<>();

    private BadgeLayer(RenderLayerParent<S, M> renderer, Placement placement) {
        super(renderer);
        this.placement = placement;
    }

    public static void register() {
        BadgeModels.register();
        LivingEntityRenderLayerRegistrationCallback.EVENT.register((type, renderer, helper, context) -> {
            if (type == EntityTypes.PLAYER || type == EntityTypes.VILLAGER) {
                attach(renderer, helper, renderer.getModel() instanceof HumanoidModel<?> ? Placement.HUMANOID : Placement.ROBE);
            } else if (type == EntityTypes.IRON_GOLEM) {
                attach(renderer, helper, Placement.GOLEM);
            }
        });
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void attach(LivingEntityRenderer<?, ?, ?> renderer,
                               LivingEntityRenderLayerRegistrationCallback.RegistrationHelper helper, Placement placement) {
        // The callback erases the renderer's state type. The layer only reads base living state and the torso pose.
        helper.register(new BadgeLayer(renderer, placement));
    }

    public static boolean canShowBadge(LivingEntityRenderState state) {
        return !state.isInvisible && state.distanceToCameraSq <= MAX_VISIBLE_DISTANCE_SQUARED;
    }

    @Override
    public void submit(PoseStack poses, SubmitNodeCollector output, int light, S state, float yaw, float pitch) {
        BadgePresentation.Appearance appearance = ((FabricRenderState) state).getData(DISPLAY);
        if (appearance == null) {
            return;
        }
        M model = getParentModel();
        if (torsoModel != model) {
            torsoModel = model;
            var root = model.root();
            torso = root.hasChild("body") ? root.getChild("body") : null;
        }
        if (torso == null || !torso.visible) {
            return;
        }
        var parts = BadgeModels.parts(appearance.rank(), appearance.icon());
        if (parts.isEmpty()) {
            return;
        }

        float surface = placement.z;
        if (state instanceof HumanoidRenderState humanoid && !humanoid.chestEquipment.isEmpty()
                && !humanoid.chestEquipment.is(Items.ELYTRA)) {
            surface = -3.03F;
        }

        poses.pushPose();
        torso.translateAndRotate(poses);
        poses.translate(placement.x / 16, placement.y / 16, surface / 16);
        poses.rotate(MODEL_UPRIGHT);
        poses.scale(placement.size, placement.size, placement.size);
        poses.translate(-0.5F, -0.5F, -0.5F);
        output.order(1).submitBlockModel(poses, Sheets.cutoutBlockItemSheet(), parts, tint(appearance.tint()),
                light, LivingEntityRenderer.getOverlayCoords(state, 0), state.outlineColor);
        poses.popPose();
    }

    private int[] tint(int color) {
        int[] cached = tints.getAndMoveToFirst(color);
        if (cached != null) return cached;
        // Queued draw calls retain the array, so each color needs immutable storage.
        var stored = new int[] {color};
        tints.putAndMoveToFirst(color, stored);
        if (tints.size() > MAX_CACHED_TINTS) tints.removeLast();
        return stored;
    }
}
