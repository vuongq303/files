package dev.kingdomsofmc.fabric.medieval.world;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.kingdomsofmc.fabric.medieval.KingdomOptions;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.TerrainAdjustment;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;

import java.util.Arrays;
import java.util.Optional;

final class MedievalVillageStructure extends Structure {
    static final MapCodec<MedievalVillageStructure> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            settingsCodec(instance),
            Codec.STRING.fieldOf("province").forGetter(structure -> structure.province),
            JigsawStructure.CODEC.codec().optionalFieldOf("vanilla").forGetter(structure -> structure.vanilla)
    ).apply(instance, MedievalVillageStructure::new));

    private static final int[] SAMPLE = {-29, -14, 0, 14, 29};
    private static final int MAX_RELIEF = 15;
    private static final int[][] CENTERS = {{0, 0}, {24, 0}, {-24, 0}, {0, 24}, {0, -24}};
    private final String province;
    private final Optional<JigsawStructure> vanilla;

    private MedievalVillageStructure(StructureSettings settings, String province, Optional<JigsawStructure> vanilla) {
        super(settings);
        this.province = MedievalVillageWorld.normalizeProvince(province);
        this.vanilla = vanilla;
    }

    @Override
    protected Optional<GenerationStub> findGenerationPoint(GenerationContext context) {
        KingdomOptions options = KingdomOptions.current();
        if (!options.replaceVanillaVillages()) {
            return vanilla.flatMap(structure -> structure.findGenerationPoint(context));
        }
        if (!context.couldValidBiomeExistOnTopOfChunkCenter()) {
            return Optional.empty();
        }

        BlockPos center = locateSite(context);
        if (center == null) {
            return Optional.empty();
        }
        var templates = MedievalVillageWorld.districtIds(options, province);
        var origin = center.offset(-MedievalVillageWorld.CENTER, -1, -MedievalVillageWorld.CENTER);
        return Optional.of(new GenerationStub(center, pieces -> {
            for (var template : templates) {
                pieces.addPiece(new MedievalVillagePiece(context.structureTemplateManager(), template, origin));
            }
        }));
    }

    private BlockPos locateSite(GenerationContext context) {
        int centerX = context.chunkPos().getMiddleBlockX();
        int centerZ = context.chunkPos().getMiddleBlockZ();
        boolean swamp = province.equals("swamp");
        for (int[] shift : CENTERS) {
            int x = centerX + shift[0];
            int z = centerZ + shift[1];
            if (!context.couldValidBiomeExistInTerrainColumn(x, z)) {
                continue;
            }
            int[] ground = new int[SAMPLE.length * SAMPLE.length];
            int index = 0;
            for (int dx : SAMPLE) {
                for (int dz : SAMPLE) {
                    ground[index++] = terrain(context, x + dx, z + dz, Heightmap.Types.OCEAN_FLOOR_WG);
                }
            }
            Arrays.sort(ground);
            if (ground[ground.length - 1] - ground[0] > MAX_RELIEF) {
                continue;
            }
            int highestWater = swamp ? terrain(context, x, z, Heightmap.Types.WORLD_SURFACE_WG) : Integer.MIN_VALUE;
            // A gently raised build plane keeps the defensive crest above the sampled exterior.
            int elevation = Math.max(Math.max(ground[ground.length / 2], ground[ground.length - 1] - 3), highestWater + 1);
            if (elevation - ground[0] > MedievalVillageWorld.FOUNDATION_DEPTH
                    || elevation < context.heightAccessor().getMinY() + 2
                    || elevation + MedievalVillageWorld.HEIGHT >= context.heightAccessor().getMaxY()) {
                continue;
            }
            if (!swamp && terrain(context, x, z, Heightmap.Types.WORLD_SURFACE_WG) > elevation + 4) {
                continue;
            }
            return new BlockPos(x, elevation, z);
        }
        return null;
    }

    private static int terrain(GenerationContext context, int x, int z, Heightmap.Types map) {
        return context.chunkGenerator().getBaseHeight(x, z, map, context.heightAccessor(), context.randomState());
    }

    @Override
    public TerrainAdjustment terrainAdaptation() {
        if (!KingdomOptions.current().replaceVanillaVillages() && vanilla.isPresent()) {
            return vanilla.get().terrainAdaptation();
        }
        return super.terrainAdaptation();
    }

    @Override
    public StructureType<?> type() {
        return MedievalVillageWorld.STRUCTURE_TYPE;
    }
}
