package dev.kingdomsofmc.fabric.medieval.world;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.kingdomsofmc.fabric.medieval.KingdomOptions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.TerrainAdjustment;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;

import java.util.LinkedHashMap;
import java.util.Optional;

final class MedievalVillageStructure extends Structure {
    static final MapCodec<MedievalVillageStructure> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            settingsCodec(instance),
            Codec.STRING.fieldOf("province").forGetter(structure -> structure.province),
            JigsawStructure.CODEC.codec().optionalFieldOf("vanilla").forGetter(structure -> structure.vanilla)
    ).apply(instance, MedievalVillageStructure::new));

    private static final int[] CORE_SAMPLE = {-24, 0, 24};
    private static final int CASTLE_BASEMENT_DEPTH = 9;
    private static final int CASTLE_ROOF_CLEARANCE = 39;
    private static final int TERRAIN_CACHE_LIMIT = 128;
    private static final LinkedHashMap<SiteKey, Boolean> TERRAIN_CACHE = new LinkedHashMap<>(32, 0.75f, true);
    private final String province;
    private final Optional<JigsawStructure> vanilla;

    private record SiteKey(ChunkGenerator generator, RandomState state, long seed, int minY, int maxY,
                           BlockPos center, int width, int relief, boolean wetland) {}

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
        var section = MedievalCityPlacement.INSTANCE.section(context.seed(), context.chunkPos().x(), context.chunkPos().z(), options, width);
        if (section == null) return Optional.empty();
        BlockPos center = locateSite(context, section, width, options.cityMaxTerrainRelief());
        if (center == null) return Optional.empty();
        var layout = CityLayout.generated(center, width, options.scale(), true, CityLayout.HOUSE_VERSION);
        if (!layout.compactHousesFitHeight(context.heightAccessor().getMinY(), context.heightAccessor().getMaxY())) {
            return Optional.empty();
        }
        return Optional.of(new GenerationStub(center, pieces ->
                pieces.addPiece(new MedievalCityPiece(context, section, layout, province, options))));
    }

    private BlockPos locateSite(GenerationContext context, MedievalCityPlacement.Section section, int width, int maxRelief) {
        int x = section.city().getMinBlockX();
        int z = section.city().getMinBlockZ();
        int elevation = surface(context, x, z);
        if (!context.validBiome().test(context.biomeResolver().getNoiseBiome(QuartPos.fromBlock(x),
                QuartPos.fromBlock(elevation), QuartPos.fromBlock(z)))) return null;
        var center = new BlockPos(x, elevation, z);
        var key = new SiteKey(context.chunkGenerator(), context.randomState(), context.seed(), context.heightAccessor().getMinY(),
                context.heightAccessor().getMaxY(), center, MedievalCityPlacement.placementEnvelope(width), maxRelief, province.equals("swamp"));
        Boolean viable;
        synchronized (TERRAIN_CACHE) {
            viable = TERRAIN_CACHE.get(key);
        }
        if (viable == null) {
            viable = suitableTerrain(context, key);
            synchronized (TERRAIN_CACHE) {
                TERRAIN_CACHE.put(key, viable);
                if (TERRAIN_CACHE.size() > TERRAIN_CACHE_LIMIT) TERRAIN_CACHE.pollFirstEntry();
            }
        }
        return viable ? center : null;
    }

    private static boolean suitableTerrain(GenerationContext context, SiteKey site) {
        int x = site.center().getX();
        int z = site.center().getZ();
        int elevation = site.center().getY();
        if (elevation - CASTLE_BASEMENT_DEPTH < site.minY() || elevation + CASTLE_ROOF_CLEARANCE > site.maxY()
                || waterDepth(context, x, z, elevation) > (site.wetland() ? 3 : 1)) return false;
        int lowest = elevation;
        int highest = elevation;
        for (int dx : CORE_SAMPLE) {
            for (int dz : CORE_SAMPLE) {
                if (dx == 0 && dz == 0) continue;
                int grade = surface(context, x + dx, z + dz);
                lowest = Math.min(grade, lowest);
                highest = Math.max(grade, highest);
            }
        }
        if (highest - lowest > site.relief() || elevation - lowest > Math.min(12, site.relief())) return false;

        int half = site.width() / 2;
        int[] offsets = {-half, -half / 2, 0, half / 2, half - 1};
        // Districts terrace along a gentle overall slope, but the keep needs a much flatter core.
        int maxFootprintRelief = site.relief() + site.width() / 8;
        for (int dx : offsets) {
            for (int dz : offsets) {
                if (dx == 0 && dz == 0) continue;
                int grade = surface(context, x + dx, z + dz);
                if (!withinBuildHeight(site, grade)) return false;
                lowest = Math.min(grade, lowest);
                highest = Math.max(grade, highest);
                if (highest - lowest > maxFootprintRelief) return false;
            }
        }
        int water = site.wetland() ? 6 : 4;
        int gateApproach = surface(context, x, z + half - 1 + MedievalCityPiece.GATE_APPROACH);
        return Math.abs(elevation - gateApproach) <= MedievalCityPiece.GATE_APPROACH - 4
                && approach(context, x, z + half - 1, 0, 4, water);
    }

    private static boolean withinBuildHeight(SiteKey site, int surface) {
        return surface >= site.minY() + 2 && surface + MedievalVillageWorld.HEIGHT <= site.maxY();
    }

    private static boolean approach(GenerationContext context, int x, int z, int dx, int dz, int maxWater) {
        int near = surface(context, x, z);
        int outside = surface(context, x + dx, z + dz);
        return Math.abs(near - outside) <= 5 && waterDepth(context, x + dx, z + dz, outside) <= maxWater;
    }

    private static int surface(GenerationContext context, int x, int z) {
        return terrain(context, x, z, Heightmap.Types.WORLD_SURFACE_WG);
    }

    private static int waterDepth(GenerationContext context, int x, int z, int surface) {
        return surface - terrain(context, x, z, Heightmap.Types.OCEAN_FLOOR_WG);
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
