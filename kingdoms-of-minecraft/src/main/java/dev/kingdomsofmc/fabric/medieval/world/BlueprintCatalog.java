package dev.kingdomsofmc.fabric.medieval.world;

import dev.kingdomsofmc.fabric.castle.Castles;
import dev.kingdomsofmc.fabric.medieval.KingdomOptions;
import dev.kingdomsofmc.fabric.medieval.world.CityFortifications.BlueprintPart;
import dev.kingdomsofmc.fabric.medieval.world.CityLayout.District;
import dev.kingdomsofmc.fabric.medieval.world.CityLayout.Job;
import dev.kingdomsofmc.fabric.medieval.world.MedievalCityPiece.BuildColumns;
import dev.kingdomsofmc.fabric.medieval.world.MedievalCityPiece.Palette;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** The player catalog records the same column builders used by generated NPC cities. */
public final class BlueprintCatalog {
    private static final int CACHE_LIMIT = 32;
    private static final Map<Identifier, Design> DESIGNS = designs();
    private static final List<Definition> DEFINITIONS = DESIGNS.values().stream().map(Design::definition).toList();
    private static final LinkedHashMap<CacheKey, Blueprint> CACHE = new LinkedHashMap<>(16, 0.75F, true);

    public record Definition(Identifier id, String category, String translationKey) { }

    public record Frontage(Direction facing, BlockPos entranceOffset) { }

    private record Design(Definition definition, Generator generator) { }
    private record CacheKey(Identifier id, String province) { }

    @FunctionalInterface
    private interface Generator {
        BlockPos generate(Recorder columns, Palette palette);
    }

    private BlueprintCatalog() { }

    public static List<Definition> definitions() { return DEFINITIONS; }

    public static Frontage frontage(Blueprint blueprint) {
        // Retain the original pivots in saved projects. These designs have their
        // principal opening on a different edge from that pivot.
        return switch (blueprint.id().getPath()) {
            case "undead_castle", "watchtower" ->
                    new Frontage(Direction.NORTH, new BlockPos(0, 0, blueprint.bounds().minZ()));
            case "corner_tower" -> new Frontage(Direction.NORTH, new BlockPos(2, 0, blueprint.bounds().minZ()));
            default -> new Frontage(Direction.SOUTH, BlockPos.ZERO);
        };
    }

    public static Blueprint get(Identifier id, String province) {
        Design design = DESIGNS.get(id);
        if (design == null) return null;
        String district = district(province);
        var key = new CacheKey(id, district);
        synchronized (CACHE) {
            var saved = CACHE.get(key);
            if (saved != null) return saved;
            var recorder = new Recorder();
            var origin = design.generator().generate(recorder, Palette.forProvince(district));
            var plan = recorder.blueprint(id, origin);
            CACHE.put(key, plan);
            if (CACHE.size() > CACHE_LIMIT) CACHE.pollFirstEntry();
            return plan;
        }
    }

    private static String district(String province) {
        if (province == null) return "plains";
        try {
            return MedievalVillageWorld.normalizeProvince(province);
        } catch (IllegalArgumentException unknown) {
            return "plains";
        }
    }

    private static Map<Identifier, Design> designs() {
        var entries = new LinkedHashMap<Identifier, Design>();
        add(entries, "house_terrace", "houses", (columns, material) -> house(columns, material, 0));
        add(entries, "house_chalet", "houses", (columns, material) -> house(columns, material, 1));
        add(entries, "house_classic", "houses", (columns, material) -> lot(columns, material, District.RESIDENTIAL, Job.NONE, true));
        add(entries, "villa_copper", "villas", (columns, material) -> house(columns, material, 2));
        for (Job job : Job.values()) {
            if (job == Job.NONE) continue;
            add(entries, job.name().toLowerCase(Locale.ROOT), "jobs", (columns, material) ->
                    lot(columns, material, District.CRAFT, job, true));
        }
        add(entries, "barracks", "barracks", (columns, material) -> lot(columns, material, District.MILITARY, Job.NONE, true));
        add(entries, "barracks_wide", "barracks", (columns, material) -> lot(columns, material, District.MILITARY, Job.NONE, false));
        add(entries, "castle", "castles", (columns, material) -> castle(columns, material, RoyalCastle.KEEP_VERSION));
        add(entries, "castle_ornate", "castles", (columns, material) -> castle(columns, material, RoyalCastle.ORNATE_VERSION));
        add(entries, "undead_castle", "castles", (columns, material) -> undeadCastle(columns));
        add(entries, "warehouse", "warehouses", (columns, material) -> lot(columns, material, District.WAREHOUSE, Job.NONE, false));
        add(entries, "farm", "farms", (columns, material) -> lot(columns, material, District.FARM, Job.NONE, false));
        add(entries, KingdomMine.ID, "jobs", KingdomMine::generate);
        add(entries, "market", "jobs", (columns, material) -> lot(columns, material, District.MARKET, Job.NONE, false));
        fortification(entries, "wall", "walls", BlueprintPart.WALL);
        fortification(entries, "wall_stairs", "walls", BlueprintPart.STAIR_WALL);
        fortification(entries, "gate", "gates", BlueprintPart.GATE);
        fortification(entries, "gate_fence", "gates", BlueprintPart.FENCE_GATE);
        fortification(entries, "watchtower", "watchtowers", BlueprintPart.TOWER);
        fortification(entries, "corner_tower", "watchtowers", BlueprintPart.CORNER);
        return Collections.unmodifiableMap(entries);
    }

    private static void add(Map<Identifier, Design> entries, String path, String category, Generator generator) {
        var id = Identifier.fromNamespaceAndPath("kingdomsofmc", path);
        entries.put(id, new Design(new Definition(id, category, "blueprint.kingdomsofmc." + path), generator));
    }

    private static void fortification(Map<Identifier, Design> entries, String path, String category, BlueprintPart part) {
        add(entries, path, category, (columns, material) -> CityFortifications.blueprint(columns, material, part));
    }

    private static BlockPos house(Recorder columns, Palette material, int variant) {
        var source = new CityLayout.House(0, 0, variant);
        var box = source.bounds(0);
        for (int z = box.minZ(); z <= box.maxZ(); z++) {
            for (int x = box.minX(); x <= box.maxX(); x++) {
                columns.x = x;
                columns.z = z;
                if (source.forecourt(x, z)) columns.pad(0, material.road(), 4);
                else CityHouses.place(columns, material, 0, x, z, variant);
            }
        }
        return source.entrance(0);
    }

    private static BlockPos lot(Recorder columns, Palette material, District district, Job job, boolean compact) {
        var city = CityLayout.generated(BlockPos.ZERO.above(), 128, KingdomOptions.Scale.MEDIUM, true, CityLayout.HOUSE_VERSION);
        var plot = new CityLayout.Plot(district, 0, 0, job, compact);
        int edge = compact ? 4 : CityLayout.PLOT_SIZE / 2 - 4;
        for (int z = compact ? -5 : -edge; z <= edge; z++) {
            for (int x = -edge; x <= edge; x++) {
                columns.x = x;
                columns.z = z;
                CityBuildings.place(columns, city, plot, material, 0);
            }
        }
        return plot.entrance(0);
    }

    private static BlockPos castle(Recorder columns, Palette material, int version) {
        var city = CityLayout.generated(BlockPos.ZERO.above(), 128, KingdomOptions.Scale.MEDIUM, true, CityLayout.HOUSE_VERSION);
        boolean current = version == RoyalCastle.KEEP_VERSION;
        int radius = current ? RoyalCastle.KEEP_HALF_WIDTH : 23;
        int front = current ? RoyalCastle.KEEP_SOUTH : 6;
        for (int z = current ? RoyalCastle.KEEP_NORTH : -51; z <= front; z++) {
            for (int x = -radius; x <= radius; x++) {
                columns.x = x;
                columns.z = z;
                RoyalCastle.place(columns, city, material, KingdomOptions.DEFAULT_TREASURE_CHESTS, version);
            }
        }
        return new BlockPos(0, 0, front);
    }

    private static BlockPos undeadCastle(Recorder columns) {
        var template = Castles.TEMPLATE;
        String resource = "/data/" + template.getNamespace() + "/structure/" + template.getPath() + ".nbt";
        try (var stream = BlueprintCatalog.class.getResourceAsStream(resource)) {
            if (stream == null) throw new IllegalStateException("Undead castle template is missing from the mod jar.");
            var source = NbtIo.readCompressed(stream, NbtAccounter.create(8_000_000));
            var size = source.getListOrEmpty("size");
            var palette = source.getListOrEmpty("palette").stream().map(tag ->
                    NbtUtils.readBlockState(BuiltInRegistries.BLOCK, (net.minecraft.nbt.CompoundTag) tag)).toList();
            var entries = source.getListOrEmpty("blocks");
            for (int index = 0; index < entries.size(); index++) {
                var cell = entries.getCompoundOrEmpty(index);
                var position = cell.getListOrEmpty("pos");
                columns.x = position.getIntOr(0, 0);
                columns.z = position.getIntOr(2, 0);
                columns.put(position.getIntOr(1, 0), palette.get(cell.getIntOr("state", 0)));
            }
            // The existing template supplies only the blocks. Loot, garrison and control markers remain native-world features.
            return new BlockPos(size.getIntOr(0, 1) / 2, 0, size.getIntOr(2, 1) - 1);
        } catch (IOException failure) {
            throw new IllegalStateException("Could not read the mod's undead castle blueprint.", failure);
        }
    }

    private static final class Recorder extends BuildColumns {
        private final Map<BlockPos, Blueprint.Block> solid = new LinkedHashMap<>();
        private final Set<BlockPos> air = new HashSet<>();

        @Override int grade(int x, int z) { return 0; }

        @Override BlockState state(int y) {
            var block = solid.get(position(y));
            return block == null ? Blocks.AIR.defaultBlockState() : block.state();
        }

        @Override void put(int y, BlockState state) {
            var at = position(y);
            if (state.isAir()) {
                solid.remove(at);
                air.add(at);
            } else {
                solid.put(at, new Blueprint.Block(at, state, List.of()));
                air.remove(at);
            }
        }

        @Override void fill(int bottom, int top, BlockState state) {
            for (int y = bottom; y <= top; y++) put(y, state);
        }

        @Override void pad(int floor, BlockState surface, int clearance) {
            put(floor, surface);
            fill(floor + 1, floor + clearance, Blocks.AIR.defaultBlockState());
        }

        @Override void tradePad(int floor, BlockState surface, boolean clearUnevenTerrain) {
            // Native compact cities clear the existing terrain before laying out each shop.
            // Collection below clips those cleared cells to the height of the recorded architecture.
            pad(floor, surface, 12);
        }

        @Override void loot(int y, BlockState material, String table) {
            if (!state(y).is(material.getBlock())) put(y, material);
        }

        @Override void display(int y, BlockState state, Item... items) {
            var at = position(y);
            if (!state(y).is(state.getBlock())) solid.put(at, new Blueprint.Block(at, state, List.of(items)));
            air.remove(at);
        }

        private BlockPos position(int y) { return new BlockPos(x, y, z); }

        Blueprint blueprint(Identifier id, BlockPos origin) {
            var relative = new ArrayList<Blueprint.Block>(solid.size());
            int beds = 0;
            int workplaces = 0;
            var workBlocks = Arrays.stream(Job.values()).filter(job -> job != Job.NONE)
                    .map(job -> CityBuildings.workplace(job).getBlock()).collect(java.util.stream.Collectors.toSet());
            for (var block : solid.values()) {
                var state = block.state();
                if (state.getBlock() instanceof BedBlock && state.getValue(BedBlock.PART) == BedPart.HEAD) beds++;
                if (workBlocks.contains(state.getBlock())) workplaces++;
                relative.add(new Blueprint.Block(block.position().subtract(origin), state, block.shelfItems()));
            }
            int roof = relative.stream().mapToInt(block -> block.position().getY()).max().orElseThrow();
            var clearance = air.stream().map(position -> position.subtract(origin))
                    .filter(position -> position.getY() <= roof).sorted().toList();
            return new Blueprint(id, relative, Blueprint.bounds(relative, clearance), clearance, beds, workplaces);
        }
    }
}
