package dev.kingdomsofmc.fabric;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.phys.AABB;

import java.util.Comparator;
import java.util.List;

/** Verifies old village starts and residents without requesting new or unloaded chunks. */
final class LegacyVillageUpgrade {
    record Village(long startChunk, List<Villager> residents) { }

    private LegacyVillageUpgrade() { }

    static Village inspect(ServerLevel level, BlockPos player) {
        var chunkSource = level.getChunkSource();
        var playerChunk = chunkSource.getChunkNow(player.getX() >> 4, player.getZ() >> 4);
        if (playerChunk == null) {
            throw new IllegalStateException("Stand inside a loaded original village to preview an upgrade.");
        }
        var structures = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        for (var reference : playerChunk.getAllReferences().entrySet()) {
            var structure = reference.getKey();
            var id = structures.getKey(structure);
            if (id == null || !id.getNamespace().equals("minecraft") || !id.getPath().startsWith("village_")) {
                continue;
            }
            for (long packed : reference.getValue()) {
                var startChunk = chunkSource.getChunkNow(ChunkPos.getX(packed), ChunkPos.getZ(packed));
                if (startChunk == null) {
                    continue;
                }
                var start = startChunk.getStartForStructure(structure);
                if (isOriginalVillage(start, player)) {
                    return new Village(packed, residents(level, start));
                }
            }
        }
        throw new IllegalStateException("No loaded original village was found at your position.");
    }

    private static boolean isOriginalVillage(StructureStart start, BlockPos player) {
        if (start == null || !start.isValid() || !start.getBoundingBox().inflatedBy(5).isInside(player)) {
            return false;
        }
        return start.getPieces().stream().allMatch(PoolElementStructurePiece.class::isInstance);
    }

    private static List<Villager> residents(ServerLevel level, StructureStart start) {
        var bounds = start.getBoundingBox().inflatedBy(6);
        if (bounds.getXSpan() > 224 || bounds.getZSpan() > 224) {
            throw new IllegalStateException("The original village exceeds the maximum upgrade survey area.");
        }
        if (!bounds.intersectingChunks().allMatch(chunk -> level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) != null
                && level.areEntitiesLoaded(chunk.pack()))) {
            throw new IllegalStateException("Load the whole village before previewing its residents.");
        }
        return level.getEntitiesOfClass(Villager.class, AABB.of(bounds), Villager::isAlive).stream()
                .sorted(Comparator.comparing(Villager::getUUID)).toList();
    }
}
