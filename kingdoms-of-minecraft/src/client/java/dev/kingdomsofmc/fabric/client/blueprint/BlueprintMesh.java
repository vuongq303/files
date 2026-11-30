package dev.kingdomsofmc.fabric.client.blueprint;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.block.FluidStateModelSet;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Bakes visible model faces in bounded batches without accessing or modifying live blocks. */
final class BlueprintMesh {
    private static final int BLOCKS_PER_FRAME = 768;
    private static final int FLOATS_PER_VERTEX = 5;
    private static final float FACE_OFFSET = 0.002F;
    private static final Direction[] DIRECTIONS = Direction.values();
    private static final AABB SECTION_BOUNDS = new AABB(-1, -1, -1, 17, 17, 17);
    private static final int[][] BOX_FACES = {
            {0, 4, 5, 1}, {2, 3, 7, 6}, {0, 2, 6, 4}, {1, 5, 7, 3}, {0, 1, 3, 2}, {4, 6, 7, 5}
    };

    private final PreviewBlocks blocks;
    private final Iterator<Map.Entry<BlockPos, BlockState>> remaining;
    private final BlockStateModelSet models;
    private final FluidRenderer fluidRenderer;
    private final Map<SectionPos, SectionBuilder> sections = new LinkedHashMap<>();
    private final RandomSource random = RandomSource.create(0);
    private final List<BlockStateModelPart> parts = new ArrayList<>();

    BlueprintMesh(Map<BlockPos, BlockState> blocks, BlockStateModelSet models, FluidStateModelSet fluids) {
        this.blocks = new PreviewBlocks(blocks);
        remaining = blocks.entrySet().iterator();
        this.models = models;
        fluidRenderer = new FluidRenderer(fluids);
    }

    boolean advance() {
        for (int i = 0; i < BLOCKS_PER_FRAME && remaining.hasNext(); i++) {
            var placement = remaining.next();
            if (!placement.getValue().isAir()) {
                bake(placement.getKey(), placement.getValue());
            }
        }
        return !remaining.hasNext();
    }

    List<Section> finish() {
        return sections.values().stream().filter(section -> !section.quads.isEmpty() || !section.extras.isEmpty())
                .map(section -> new Section(section.origin, SECTION_BOUNDS, List.copyOf(section.quads),
                        section.extras.toFloatArray()))
                .toList();
    }

    private void bake(BlockPos position, BlockState state) {
        SectionBuilder section = sections.computeIfAbsent(SectionPos.of(position),
                key -> new SectionBuilder(key.origin()));
        int x = SectionPos.sectionRelative(position.getX());
        int y = SectionPos.sectionRelative(position.getY());
        int z = SectionPos.sectionRelative(position.getZ());
        var model = models.get(state);
        random.setSeed(state.getSeed(position));
        parts.clear();
        model.collectParts(random, parts);
        var offset = state.getOffset(position);
        int exposedFaces = 0;
        for (Direction direction : DIRECTIONS) {
            if (Block.shouldRenderFace(state, blocks.getBlockState(position.relative(direction)), direction)) {
                exposedFaces |= 1 << direction.ordinal();
            }
        }
        boolean hasModelFaces = false;
        for (BlockStateModelPart part : parts) {
            var unculled = part.getQuads(null);
            hasModelFaces |= !unculled.isEmpty();
            section.add(unculled, x + (float) offset.x, y + (float) offset.y, z + (float) offset.z);
            for (Direction direction : DIRECTIONS) {
                var face = part.getQuads(direction);
                hasModelFaces |= !face.isEmpty();
                if ((exposedFaces & 1 << direction.ordinal()) != 0) {
                    section.add(face, x + (float) offset.x, y + (float) offset.y, z + (float) offset.z);
                }
            }
        }
        FluidState fluid = state.getFluidState();
        if (!fluid.isEmpty()) {
            fluidRenderer.tesselate(blocks, position, layer -> section.fluidVertices, state, fluid);
        }
        if (!hasModelFaces && fluid.isEmpty()) {
            // Chests, signs and similar blocks have a separate block-entity renderer.
            // Display their actual outline here without constructing or ticking a client block entity.
            var sprite = model.particleMaterial().sprite();
            state.getShape(blocks, position).forAllBoxes((minX, minY, minZ, maxX, maxY, maxZ) ->
                    section.addBox(x + minX, y + minY, z + minZ, x + maxX, y + maxY, z + maxZ, sprite));
        }
    }

    record Section(BlockPos origin, AABB bounds, List<ModelQuad> quads, float[] extras) {
        void draw(PoseStack.Pose pose, VertexConsumer output, int tint) {
            Matrix4fc matrix = pose.pose();
            Vector3f transformed = new Vector3f();
            for (ModelQuad placement : quads) {
                BakedQuad quad = placement.quad();
                for (int index = 0; index < BakedQuad.VERTEX_COUNT; index++) {
                    var vertex = quad.position(index);
                    long uv = quad.packedUV(index);
                    matrix.transformPosition(placement.x() + vertex.x(), placement.y() + vertex.y(),
                            placement.z() + vertex.z(), transformed);
                    put(output, transformed, UVPair.unpackU(uv), UVPair.unpackV(uv), tint);
                }
            }
            for (int i = 0; i < extras.length; i += FLOATS_PER_VERTEX) {
                matrix.transformPosition(extras[i], extras[i + 1], extras[i + 2], transformed);
                put(output, transformed, extras[i + 3], extras[i + 4], tint);
            }
        }

        private static void put(VertexConsumer output, Vector3f point, float u, float v, int tint) {
            output.addVertex(point.x, point.y, point.z).setColor(tint).setUv(u, v).setLight(LightCoordsUtil.FULL_BRIGHT);
        }
    }

    private record ModelQuad(BakedQuad quad, float x, float y, float z) {}

    private static final class SectionBuilder {
        private final BlockPos origin;
        private final List<ModelQuad> quads = new ArrayList<>();
        private final FloatArrayList extras = new FloatArrayList();
        private final FluidVertices fluidVertices = new FluidVertices(extras);

        SectionBuilder(BlockPos origin) {
            this.origin = origin;
        }

        void add(List<BakedQuad> faces, float x, float y, float z) {
            for (BakedQuad quad : faces) {
                Direction direction = quad.direction();
                quads.add(new ModelQuad(quad, x + direction.getStepX() * FACE_OFFSET,
                        y + direction.getStepY() * FACE_OFFSET, z + direction.getStepZ() * FACE_OFFSET));
            }
        }

        void addBox(double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
                    TextureAtlasSprite sprite) {
            for (int[] face : BOX_FACES) {
                for (int index = 0; index < face.length; index++) {
                    int corner = face[index];
                    float x = (float) ((corner & 4) == 0 ? minX - FACE_OFFSET : maxX + FACE_OFFSET);
                    float y = (float) ((corner & 2) == 0 ? minY - FACE_OFFSET : maxY + FACE_OFFSET);
                    float z = (float) ((corner & 1) == 0 ? minZ - FACE_OFFSET : maxZ + FACE_OFFSET);
                    float u = index == 0 || index == 3 ? sprite.getU0() : sprite.getU1();
                    float v = index < 2 ? sprite.getV1() : sprite.getV0();
                    addVertex(extras, x, y, z, u, v);
                }
            }
        }
    }

    private static void addVertex(FloatArrayList list, float x, float y, float z, float u, float v) {
        list.add(x);
        list.add(y);
        list.add(z);
        list.add(u);
        list.add(v);
    }

    /** Retains fluid geometry and atlas UVs while the preview supplies its own color and light. */
    private static final class FluidVertices implements VertexConsumer {
        private final FloatArrayList vertices;
        private float x;
        private float y;
        private float z;

        FluidVertices(FloatArrayList vertices) {
            this.vertices = vertices;
        }

        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            this.x = x;
            this.y = y;
            this.z = z;
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            BlueprintMesh.addVertex(vertices, x, y, z, u, v);
            return this;
        }

        @Override public VertexConsumer setColor(int r, int g, int b, int a) { return this; }
        @Override public VertexConsumer setColor(int color) { return this; }
        @Override public VertexConsumer setUv1(int u, int v) { return this; }
        @Override public VertexConsumer setUv2(int u, int v) { return this; }
        @Override public VertexConsumer setUv3(float u, float v) { return this; }
        @Override public VertexConsumer setNormal(float x, float y, float z) { return this; }
        @Override public VertexConsumer setLineWidth(float width) { return this; }
    }

    private record PreviewBlocks(Map<BlockPos, BlockState> blocks) implements BlockAndTintGetter {
        @Override public BlockState getBlockState(BlockPos pos) { return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState()); }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public @Nullable BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public LevelLightEngine getLightEngine() { return LevelLightEngine.EMPTY; }
        @Override public CardinalLighting cardinalLighting() { return CardinalLighting.DEFAULT; }
        @Override public int getBlockTint(BlockPos pos, ColorResolver resolver) { return 0xffffff; }
        @Override public int getHeight() { return BlockAndTintGetter.EMPTY.getHeight(); }
        @Override public int getMinY() { return BlockAndTintGetter.EMPTY.getMinY(); }
    }
}
