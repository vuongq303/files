package dev.kingdomsofmc.fabric.medieval.world;

import com.mojang.serialization.MapCodec;
import dev.kingdomsofmc.fabric.medieval.KingdomOptions;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadType;

/** One locate position per city, with native section starts within the vanilla reference radius. */
final class MedievalCityPlacement extends RandomSpreadStructurePlacement {
    static final int SECTION = 8;
    private static final int SPACING = 88;
    private static final int SEPARATION = 46;
    private static final int SALT = 18234173;
    private static final int MAX_RADIUS = KingdomOptions.MAX_CITY_WIDTH / 32;
    private static final RandomSpreadStructurePlacement LEGACY =
            new RandomSpreadStructurePlacement(34, 8, RandomSpreadType.LINEAR, 10387312);
    static final MedievalCityPlacement INSTANCE = new MedievalCityPlacement();
    static final MapCodec<RandomSpreadStructurePlacement> CODEC = MapCodec.unit(INSTANCE);

    record Section(ChunkPos city, int x, int z, int width, int depth) {}

    private MedievalCityPlacement() {
        super(SPACING, SEPARATION, RandomSpreadType.LINEAR, SALT);
    }

    @Override
    public int spacing() {
        return KingdomOptions.current().replaceVanillaVillages() ? SPACING : LEGACY.spacing();
    }

    @Override
    public ChunkPos getPotentialStructureChunk(long seed, int x, int z) {
        return KingdomOptions.current().replaceVanillaVillages() ? super.getPotentialStructureChunk(seed, x, z)
                : LEGACY.getPotentialStructureChunk(seed, x, z);
    }

    @Override
    protected boolean isPlacementChunk(ChunkGeneratorStructureState state, int x, int z) {
        var options = KingdomOptions.current();
        return options.replaceVanillaVillages()
                ? section(state.getLevelSeed(), x, z, options.profile(options.scale()).width()) != null
                : LEGACY.isStructureChunk(state, x, z);
    }

    Section section(long seed, int chunkX, int chunkZ, int blockWidth) {
        int width = blockWidth / 16;
        for (int regionX = Math.floorDiv(chunkX - MAX_RADIUS, SPACING);
             regionX <= Math.floorDiv(chunkX + MAX_RADIUS, SPACING); regionX++) {
            for (int regionZ = Math.floorDiv(chunkZ - MAX_RADIUS, SPACING);
                 regionZ <= Math.floorDiv(chunkZ + MAX_RADIUS, SPACING); regionZ++) {
                ChunkPos city = super.getPotentialStructureChunk(seed, regionX * SPACING, regionZ * SPACING);
                int west = city.x() - width / 2;
                int north = city.z() - width / 2;
                int offsetX = chunkX - west;
                int offsetZ = chunkZ - north;
                if (offsetX < 0 || offsetX >= width || offsetZ < 0 || offsetZ >= width) continue;
                int firstX = west + offsetX / SECTION * SECTION;
                int firstZ = north + offsetZ / SECTION * SECTION;
                int countX = Math.min(SECTION, west + width - firstX);
                int countZ = Math.min(SECTION, north + width - firstZ);
                boolean containsCenter = city.x() >= firstX && city.x() < firstX + countX
                        && city.z() >= firstZ && city.z() < firstZ + countZ;
                int anchorX = containsCenter ? city.x() : firstX + countX / 2;
                int anchorZ = containsCenter ? city.z() : firstZ + countZ / 2;
                if (chunkX == anchorX && chunkZ == anchorZ) {
                    return new Section(city, firstX, firstZ, countX, countZ);
                }
            }
        }
        return null;
    }

    @Override
    public MapCodec<RandomSpreadStructurePlacement> codec() {
        return CODEC;
    }
}
