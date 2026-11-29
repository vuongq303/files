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
    private static final int VANILLA_SPACING = 34;
    private static final int VANILLA_SEPARATION = 8;
    private static final int VANILLA_SALT = 10387312;
    private static final int BUFFER = 3;
    private static final int MIN_OFFSET_RANGE = 4;
    private static final RandomSpreadStructurePlacement VANILLA =
            new RandomSpreadStructurePlacement(VANILLA_SPACING, VANILLA_SEPARATION, RandomSpreadType.LINEAR, VANILLA_SALT);
    static final MedievalCityPlacement INSTANCE = new MedievalCityPlacement();
    static final MapCodec<RandomSpreadStructurePlacement> CODEC = MapCodec.unit(INSTANCE);
    private static volatile Grid lastGrid;

    record Section(ChunkPos city, int x, int z, int width, int depth) {}

    private record Grid(int spacing, int blockWidth, RandomSpreadStructurePlacement placement) {}

    private MedievalCityPlacement() {
        super(VANILLA_SPACING, VANILLA_SEPARATION, RandomSpreadType.LINEAR, VANILLA_SALT);
    }

    @Override
    public int spacing() {
        return activeGrid(KingdomOptions.current()).spacing();
    }

    @Override
    public int separation() {
        return activeGrid(KingdomOptions.current()).separation();
    }

    @Override
    public ChunkPos getPotentialStructureChunk(long seed, int x, int z) {
        return activeGrid(KingdomOptions.current()).getPotentialStructureChunk(seed, x, z);
    }

    @Override
    protected boolean isPlacementChunk(ChunkGeneratorStructureState state, int x, int z) {
        var options = KingdomOptions.current();
        return options.replaceVanillaVillages()
                ? section(state.getLevelSeed(), x, z, options, options.profile(options.scale()).width()) != null
                : VANILLA.isStructureChunk(state, x, z);
    }

    static RandomSpreadStructurePlacement activeGrid(KingdomOptions options) {
        return options.replaceVanillaVillages() ? grid(options.citySpacingChunks(), options.profile(options.scale()).width()) : VANILLA;
    }

    static RandomSpreadStructurePlacement grid(int requestedSpacing, int blockWidth) {
        var cached = lastGrid;
        if (cached != null && cached.spacing() == requestedSpacing && cached.blockWidth() == blockWidth) return cached.placement();
        // Neighboring footprints can approach within separation + 1 chunks. Leave two free after the gate apron.
        int separation = blockWidth / 16 + BUFFER - 1;
        int spacing = Math.max(requestedSpacing, separation + MIN_OFFSET_RANGE);
        var placement = new RandomSpreadStructurePlacement(spacing, separation, RandomSpreadType.LINEAR, VANILLA_SALT);
        lastGrid = new Grid(requestedSpacing, blockWidth, placement);
        return placement;
    }

    Section section(long seed, int chunkX, int chunkZ, KingdomOptions options, int blockWidth) {
        var grid = grid(options.citySpacingChunks(), blockWidth);
        int spacing = grid.spacing();
        int width = blockWidth / 16;
        int radius = width / 2;
        for (int regionX = Math.floorDiv(chunkX - radius, spacing);
             regionX <= Math.floorDiv(chunkX + radius, spacing); regionX++) {
            for (int regionZ = Math.floorDiv(chunkZ - radius, spacing);
                 regionZ <= Math.floorDiv(chunkZ + radius, spacing); regionZ++) {
                ChunkPos city = grid.getPotentialStructureChunk(seed, regionX * spacing, regionZ * spacing);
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
