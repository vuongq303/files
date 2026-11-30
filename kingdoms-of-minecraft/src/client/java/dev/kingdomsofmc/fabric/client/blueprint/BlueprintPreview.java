package dev.kingdomsofmc.fabric.client.blueprint;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.FabricRenderState;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;

/** A client-only view of the server's current, already rotated construction plan. */
public final class BlueprintPreview {
    private static final int VALID_TINT = 0x8052ff71;
    private static final int INVALID_TINT = 0x8cff4949;
    private static final RenderStateDataKey<Frame> FRAME =
            RenderStateDataKey.create(() -> "kingdomsofmc:blueprint_preview");

    private static @Nullable Site site;
    private static @Nullable BlockStateModelSet models;
    private static @Nullable BlueprintMesh baking;
    private static @Nullable List<BlueprintMesh.Section> sections;
    private static @Nullable Frame placedFrame;

    private BlueprintPreview() {}

    public static void register() {
        LevelExtractionEvents.END_EXTRACTION.register(BlueprintPreview::extract);
        LevelRenderEvents.COLLECT_SUBMITS.register(BlueprintPreview::submit);
        ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> clear());
    }

    public static void show(ClientLevel level, BlockPos origin, Map<BlockPos, BlockState> relativeBlocks, boolean valid) {
        if (relativeBlocks.isEmpty()) {
            clear();
            return;
        }
        if (site == null || site.level() != level || !site.blocks().equals(relativeBlocks)) {
            resetGeometry();
        } else if (site.origin().equals(origin) && site.valid() == valid) {
            return;
        }
        placedFrame = null;
        site = new Site(level, origin.immutable(), Map.copyOf(relativeBlocks), valid);
    }

    public static void clear() {
        site = null;
        resetGeometry();
    }

    private static void resetGeometry() {
        models = null;
        baking = null;
        sections = null;
        placedFrame = null;
    }

    private static void extract(LevelExtractionContext context) {
        if (site == null) {
            return;
        }
        if (site.level() != context.level()) {
            clear();
            return;
        }
        var modelManager = Minecraft.getInstance().getModelManager();
        var liveModels = modelManager.getBlockStateModelSet();
        if (models != liveModels) {
            models = liveModels;
            baking = new BlueprintMesh(site.blocks(), liveModels, modelManager.getFluidStateModelSet());
            sections = null;
            placedFrame = null;
        }
        if (baking != null) {
            if (!baking.advance()) {
                return;
            }
            sections = baking.finish();
            baking = null;
        }
        if (sections != null && placedFrame == null) {
            int tint = site.valid() ? VALID_TINT : INVALID_TINT;
            BlockPos origin = site.origin();
            var placedSections = sections.stream().map(section -> {
                BlockPos offset = section.origin();
                double x = (double) origin.getX() + offset.getX();
                double y = (double) origin.getY() + offset.getY();
                double z = (double) origin.getZ() + offset.getZ();
                return new PlacedSection(section, x, y, z, section.bounds().move(x, y, z), tint);
            }).toList();
            placedFrame = new Frame(placedSections);
        }
        if (placedFrame != null) {
            ((FabricRenderState) context.levelState()).setData(FRAME, placedFrame);
        }
    }

    private static void submit(LevelRenderContext context) {
        Frame frame = ((FabricRenderState) context.levelState()).getData(FRAME);
        if (frame == null) {
            return;
        }
        var camera = context.levelState().cameraRenderState;
        var poseStack = context.poseStack();
        for (PlacedSection section : frame.sections()) {
            if (camera.cullFrustum != null && !camera.cullFrustum.isVisible(section.bounds())) {
                continue;
            }
            poseStack.pushPose();
            poseStack.translate(section.x() - camera.pos.x, section.y() - camera.pos.y, section.z() - camera.pos.z);
            context.submitNodeCollector().submitCustomGeometry(poseStack, RenderTypes.translucentMovingBlock(),
                    section);
            poseStack.popPose();
        }
    }

    private record Site(ClientLevel level, BlockPos origin, Map<BlockPos, BlockState> blocks, boolean valid) {}

    private record Frame(List<PlacedSection> sections) {}

    private record PlacedSection(BlueprintMesh.Section geometry, double x, double y, double z, AABB bounds, int tint)
            implements SubmitNodeCollector.CustomGeometryRenderer {
        @Override
        public void render(PoseStack.Pose pose, VertexConsumer output) {
            geometry.draw(pose, output, tint);
        }
    }
}
