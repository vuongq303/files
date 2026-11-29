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

import java.util.Optional;

final class MedievalVillageStructure extends Structure {
    static final MapCodec<MedievalVillageStructure> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            settingsCodec(instance),
            Codec.STRING.fieldOf("province").forGetter(structure -> structure.province),
            JigsawStructure.CODEC.codec().optionalFieldOf("vanilla").forGetter(structure -> structure.vanilla)
    ).apply(instance, MedievalVillageStructure::new));

    private static final int[] SAMPLE = {-24, 0, 24};
    private static final int MAX_CORE_RELIEF = 22;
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
        int width = options.profile(options.scale()).width();
        var section = MedievalCityPlacement.INSTANCE.section(context.seed(), context.chunkPos().x(), context.chunkPos().z(), width);
        if (section == null) return Optional.empty();
        BlockPos center = locateSite(context, section);
        if (center == null) return Optional.empty();
        var layout = new CityLayout(center, width, options.scale());
        return Optional.of(new GenerationStub(center, pieces ->
                pieces.addPiece(new MedievalCityPiece(context, section, layout, province, options))));
    }

    private BlockPos locateSite(GenerationContext context, MedievalCityPlacement.Section section) {
        int x = section.city().getMinBlockX();
        int z = section.city().getMinBlockZ();
        if (!context.couldValidBiomeExistInTerrainColumn(x, z)) return null;
        int elevation = terrain(context, x, z, Heightmap.Types.WORLD_SURFACE_WG);
        int lowest = elevation;
        int highest = elevation;
        for (int dx : SAMPLE) {
            for (int dz : SAMPLE) {
                int grade = terrain(context, x + dx, z + dz, Heightmap.Types.WORLD_SURFACE_WG);
                lowest = Math.min(grade, lowest);
                highest = Math.max(grade, highest);
            }
        }
        if (highest - lowest > MAX_CORE_RELIEF || elevation - lowest > 12
                || elevation < context.heightAccessor().getMinY() + 2
                || elevation + MedievalVillageWorld.HEIGHT >= context.heightAccessor().getMaxY()) return null;
        if (!province.equals("swamp") && elevation - terrain(context, x, z, Heightmap.Types.OCEAN_FLOOR_WG) > 4) return null;
        return new BlockPos(x, elevation, z);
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
