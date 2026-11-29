package dev.kingdomsofmc.fabric.medieval.world;

import dev.kingdomsofmc.fabric.medieval.KingdomOptions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Shared geometry and placement contracts for generated and manually founded settlements. */
public final class MedievalVillageWorld {
    static final int WIDTH = 61;
    static final int HEIGHT = 18;
    static final int FOUNDATION_DEPTH = 16;
    static final int CLEARANCE = 16;
    static final int CENTER = WIDTH / 2;
    static final int KEEP_Z = 16;
    static final String CENTER_TAG = "kingdomsofmc.medieval_settlement";
    static final String BIOME_TAG = "kingdomsofmc.medieval_biome.";
    static final String SCALE_TAG = "kingdomsofmc.medieval_scale.";
    static final String KEEP_TAG = "kingdomsofmc.medieval_station.keep";
    static final String UPGRADE_TAG = "kingdomsofmc.medieval_existing_village";

    private static final Set<String> PROVINCES = Set.of("plains", "desert", "taiga", "snow", "savanna", "swamp", "jungle");

    static final StructureType<MedievalVillageStructure> STRUCTURE_TYPE = () -> MedievalVillageStructure.CODEC;
    static final StructurePieceType PIECE_TYPE = MedievalVillagePiece::new;
    static final StructurePieceType CITY_PIECE_TYPE = MedievalCityPiece::new;

    private MedievalVillageWorld() {}

    public static void register() {
        Registry.register(BuiltInRegistries.STRUCTURE_TYPE, id("medieval_village"), STRUCTURE_TYPE);
        Registry.register(BuiltInRegistries.STRUCTURE_PIECE, id("medieval_district"), PIECE_TYPE);
        Registry.register(BuiltInRegistries.STRUCTURE_PIECE, id("medieval_city_section"), CITY_PIECE_TYPE);
        Registry.register(BuiltInRegistries.STRUCTURE_PLACEMENT, id("medieval_city"), MedievalCityPlacement.CODEC);
    }

    public static Set<String> provinces() {
        return PROVINCES;
    }

    public record Site(BlockPos origin, BlockPos min, BlockPos max, BlockPos center, String province,
                       String scale, boolean keepOnly, List<Identifier> districts) {
        public Site {
            districts = List.copyOf(districts);
        }
    }

    /**
     * Full plans are centered on the town square. Compact plans are centered on the keep hall,
     * contain only the keep, and leave settlement activation up to the administrator.
     */
    public static Site preview(ServerLevel level, BlockPos center, String province, boolean keepOnly) {
        KingdomOptions options = KingdomOptions.current();
        String region = normalizeProvince(province);
        if (keepOnly && !options.generateCastles()) {
            throw new IllegalStateException("Keep construction is disabled.");
        }
        String scale = scale(options);
        BlockPos origin = center.offset(-CENTER, -1, keepOnly ? -KEEP_Z : -CENTER);
        BlockPos min = keepOnly ? origin.offset(18, 0, 6) : origin;
        BlockPos max = keepOnly ? origin.offset(42, HEIGHT - 1, 24) : origin.offset(WIDTH - 1, HEIGHT - 1, WIDTH - 1);
        List<Identifier> districts = keepOnly
                ? List.of(template(palette(options, region), "keep_" + scale))
                : districtIds(options, region);
        var site = new Site(origin, min, max, center.immutable(), region, scale, keepOnly, districts);
        validate(level, site);
        return site;
    }

    public static BlockPos place(ServerLevel level, Site site) {
        validate(level, site);
        var loaded = site.districts().stream().map(name -> requiredTemplate(level, name)).toList();
        var siteBounds = new BoundingBox(site.min().getX(), site.min().getY(), site.min().getZ(),
                site.max().getX(), site.max().getY(), site.max().getZ());
        for (StructureTemplate template : loaded) {
            var settings = new StructurePlaceSettings().setBoundingBox(siteBounds).setIgnoreEntities(site.keepOnly());
            if (!template.placeInWorld(level, site.origin(), site.origin(), settings, level.getRandom(), Block.UPDATE_ALL)) {
                throw new IllegalStateException("A medieval district could not be placed.");
            }
        }
        return site.center();
    }

    /** Activate a compact keep after the caller has preserved and selected the old village residents. */
    public static void activate(ServerLevel level, Site site) {
        if (!site.keepOnly()) {
            throw new IllegalArgumentException("A full settlement already has its own activation and station markers.");
        }
        var exactSite = AABB.encapsulatingFullBlocks(site.center(), site.center()).inflate(0.01);
        if (!level.getEntitiesOfClass(net.minecraft.world.entity.Marker.class, exactSite,
                marker -> marker.blockPosition().equals(site.center()) && marker.entityTags().contains(CENTER_TAG)).isEmpty()) {
            throw new IllegalStateException("This keep already belongs to an active settlement.");
        }
        spawnMarker(level, site.center(), KEEP_TAG, BIOME_TAG + site.province());
        spawnMarker(level, site.center(), CENTER_TAG, BIOME_TAG + site.province(), SCALE_TAG + site.scale(), UPGRADE_TAG);
    }

    private static void spawnMarker(ServerLevel level, BlockPos pos, String... tags) {
        var marker = EntityTypes.MARKER.create(level, EntitySpawnReason.COMMAND);
        if (marker == null) {
            throw new IllegalStateException("The world could not create a settlement marker.");
        }
        marker.snapTo(Vec3.atBottomCenterOf(pos));
        for (String tag : tags) {
            marker.addTag(tag);
        }
        if (!level.addFreshEntity(marker)) {
            throw new IllegalStateException("The world refused the settlement marker.");
        }
    }

    private static void validate(ServerLevel level, Site site) {
        BlockPos min = site.min();
        BlockPos max = site.max();
        var volume = AABB.encapsulatingFullBlocks(min, max);
        if (!level.isInsideBuildHeight(min.below()) || !level.isInsideBuildHeight(max)
                || !level.getWorldBorder().isWithinBounds(volume)) {
            throw new IllegalStateException("The medieval settlement must fit inside the build height and world border.");
        }
        for (int x = min.getX() >> 4; x <= max.getX() >> 4; x++) {
            for (int z = min.getZ() >> 4; z <= max.getZ() >> 4; z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) {
                    throw new IllegalStateException("Every chunk in the preview area needs to be loaded.");
                }
            }
        }
        if (!level.getEntities((Entity) null, volume).isEmpty()) {
            throw new IllegalStateException("Move all entities out of the preview area before placement.");
        }
        int floor = min.getY();
        for (var pos : BlockPos.betweenClosed(min, max)) {
            var state = level.getBlockState(pos);
            if (!state.isAir()) {
                throw new IllegalStateException("The preview must be unobstructed at " + pos.toShortString() + ".");
            }
            if (pos.getY() == floor) {
                BlockPos below = pos.below();
                var support = level.getBlockState(below);
                if (!support.isCollisionShapeFullBlock(level, below) || !support.getFluidState().isEmpty()) {
                    throw new IllegalStateException("A flat, solid foundation is required beneath the preview.");
                }
            }
        }
        for (Identifier district : site.districts()) {
            requiredTemplate(level, district);
        }
    }

    private static StructureTemplate requiredTemplate(ServerLevel level, Identifier name) {
        return level.getStructureTemplateManager().get(name).orElseThrow(() ->
                new IllegalStateException("Missing medieval district template " + name));
    }

    static List<Identifier> districtIds(KingdomOptions options, String province) {
        String scale = scale(options);
        String palette = palette(options, province);
        List<Identifier> districts = new ArrayList<>();
        districts.add(template(palette, "ground"));
        if (options.generateCastles()) districts.add(template(palette, "keep_" + scale));
        if (options.generateCityWalls()) districts.add(template(palette, "wall"));
        if (options.generateResidentialArea()) districts.add(template(palette, "homes"));
        if (options.generateProfessionBuildings()) {
            districts.add(template(palette, "craft"));
            districts.add(template(palette, "farms"));
        }
        if (options.generateBlacksmith()) districts.add(template(palette, "forge"));
        if (options.generateMilitaryDistrict()) districts.add(template(palette, "barracks"));
        districts.add(template(province, "center_" + scale));
        return List.copyOf(districts);
    }

    private static String palette(KingdomOptions options, String province) {
        return options.biomeSpecificArchitecture() ? province : "plains";
    }

    static String normalizeProvince(String province) {
        String name = province.toLowerCase(Locale.ROOT);
        if (!PROVINCES.contains(name)) {
            throw new IllegalArgumentException("Select a biome district: plains, desert, taiga, snow, savanna, swamp, jungle.");
        }
        return name;
    }

    private static String scale(KingdomOptions options) {
        return options.scale().name().toLowerCase(Locale.ROOT);
    }

    private static Identifier template(String province, String district) {
        return id("medieval/" + province + "/" + district);
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("kingdomsofmc", path);
    }
}
