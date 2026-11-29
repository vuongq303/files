package dev.kingdomsofmc.fabric.medieval.world;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.TemplateStructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

final class MedievalVillagePiece extends TemplateStructurePiece {
    MedievalVillagePiece(StructureTemplateManager templates, Identifier template, BlockPos origin) {
        super(MedievalVillageWorld.PIECE_TYPE, 0, templates, template, template.toString(),
                new StructurePlaceSettings(), origin);
    }

    MedievalVillagePiece(StructurePieceSerializationContext context, CompoundTag data) {
        super(MedievalVillageWorld.PIECE_TYPE, data, context.structureTemplateManager(), ignored -> new StructurePlaceSettings());
    }

    @Override
    public void postProcess(WorldGenLevel level, StructureManager structures, ChunkGenerator generator,
                            RandomSource random, BoundingBox clip, ChunkPos chunk, BlockPos pivot) {
        if (templateName.endsWith("/ground")) {
            prepareFoundation(level, clip);
        }
        super.postProcess(level, structures, generator, random, clip, chunk, pivot);
    }

    private void prepareFoundation(WorldGenLevel level, BoundingBox clip) {
        int base = templatePosition.getY();
        int x0 = Math.max(templatePosition.getX(), clip.minX());
        int z0 = Math.max(templatePosition.getZ(), clip.minZ());
        int x1 = Math.min(templatePosition.getX() + MedievalVillageWorld.WIDTH - 1, clip.maxX());
        int z1 = Math.min(templatePosition.getZ() + MedievalVillageWorld.WIDTH - 1, clip.maxZ());
        boolean swamp = templateName.contains("/swamp/");
        var support = swamp ? Blocks.MUD_BRICKS.defaultBlockState()
                : templateName.contains("/desert/") ? Blocks.SANDSTONE.defaultBlockState()
                : Blocks.COBBLESTONE.defaultBlockState();
        var cursor = new BlockPos.MutableBlockPos();
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                int surface = level.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x, z);
                int highest = Math.min(base + MedievalVillageWorld.CLEARANCE, surface);
                for (int y = base + 1; y <= highest; y++) {
                    cursor.set(x, y, z);
                    if (!level.getBlockState(cursor).isAir()) {
                        level.setBlock(cursor, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                    }
                }
                int lower = Math.max(level.getMinY(), base - MedievalVillageWorld.FOUNDATION_DEPTH);
                int localX = x - templatePosition.getX();
                int localZ = z - templatePosition.getZ();
                boolean foundationBand = localX < 6 || localX > 54 || localZ < 6 || localZ > 54
                        || localX >= 18 && localX <= 42 && localZ <= 24;
                if (swamp && !foundationBand && (localX % 4 != 1 || localZ % 4 != 1)
                        && !level.getBlockState(cursor.set(x, base - 2, z)).getFluidState().isEmpty()) {
                    // Leave water under the interior boardwalks between structural pier columns.
                    continue;
                }
                for (int y = base - 1; y >= lower; y--) {
                    cursor.set(x, y, z);
                    var found = level.getBlockState(cursor);
                    if (found.isCollisionShapeFullBlock(level, cursor) && found.getFluidState().isEmpty()) {
                        break;
                    }
                    level.setBlock(cursor, support, Block.UPDATE_CLIENTS);
                }
            }
        }
    }

    @Override
    protected void handleDataMarker(String name, BlockPos position, ServerLevelAccessor level, RandomSource random,
                                    BoundingBox clip) {
        // This template stores its vanilla Marker entities directly in the entity section.
    }
}
