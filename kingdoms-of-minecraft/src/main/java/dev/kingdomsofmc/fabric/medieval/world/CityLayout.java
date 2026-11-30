package dev.kingdomsofmc.fabric.medieval.world;

import dev.kingdomsofmc.fabric.medieval.KingdomOptions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Shared coordinates for city geometry, population posts and the exact generated territory. */
public final class CityLayout {
    public static final int LEGACY_WIDTH = 61;
    public static final int PLOT_SIZE = 32;
    private static final int COMPACT_PLOT_SIZE = 12;
    private static final int COMPACT_LOTS_RADIUS = 48;
    public static final String WIDTH_TAG = "kingdomsofmc.medieval_city.width.";
    public static final String SECTION_TAG = "kingdomsofmc.medieval_city.section";
    public static final String SITE_TAG = "kingdomsofmc.medieval_city.site.";
    public static final String CITY_GATE_TAG = "kingdomsofmc.medieval_station.gate.city";
    public static final String GATE_ALONG_Z_TAG = "kingdomsofmc.medieval_station.gate.along_z";
    public static final String MODERN_TAG = "kingdomsofmc.medieval_city.royal_quarter";
    public static final String HOUSE_VERSION_TAG = "kingdomsofmc.medieval_city.house_version.";
    public static final int HOUSE_VERSION = 2;
    private static final int ORIGINAL_HOUSE_VERSION = 1;
    private static final int HOUSE_WALL_SETBACK = 18;
    private static final int HOUSE_STREET_Z = 45;
    private static final int WEST_HOUSE_PASSAGE = -25;
    private static final int EAST_HOUSE_PASSAGE = 23;
    private static final int HOUSE_PASSAGE_START = 35;
    private static final int GENERATED_LAYOUT_LIMIT = 128;
    private static final LinkedHashMap<GeneratedCity, CityLayout> GENERATED_LAYOUTS = new LinkedHashMap<>(32, 0.75F, true);
    private static final int INNER_SQUADS = 5;
    private static final int PATROL_SQUAD_SIZE = 4;
    private static final int PATROL_STEP = 8;

    public enum District { RESIDENTIAL, CRAFT, MARKET, FARM, MILITARY, WAREHOUSE, FORGE, REPAIR, PARK }
    public enum Job {
        NONE, FARMER, FISHERMAN, SHEPHERD, BUTCHER, LEATHERWORKER, ARMORER, TOOLSMITH, WEAPONSMITH,
        MASON, CARTOGRAPHER, CLERIC, LIBRARIAN, FLETCHER, CARPENTER, MINER, BUILDER, PORTER, MERCHANT,
        HUNTER, RANCHER, COOK, STOREKEEPER, HEALER, SMITH
    }

    private static final List<Job> GENERAL_JOBS = Arrays.stream(Job.values())
            .filter(job -> job != Job.NONE && !forgeJob(job)).toList();

    public record Plot(District district, int x, int z, Job job, boolean compact) {
        public Plot(District district, int x, int z) { this(district, x, z, Job.NONE); }
        public Plot(District district, int x, int z, Job job) { this(district, x, z, job, false); }
        public BlockPos entrance(int y) { return new BlockPos(x, y, z + (compact ? 5 : 12)); }
        public BlockPos workstation(int y) { return new BlockPos(x, y, z + (compact ? 3 : 9)); }
    }

    public record Gate(Direction outward, int x, int z) {
        public BlockPos outsideWall(int y) { return new BlockPos(x, y, z); }
        public BlockPos post(int y) { return outsideWall(y).relative(outward.getOpposite(), 5); }
    }

    private record GeneratedCity(BlockPos center, int width, KingdomOptions.Scale scale, boolean modern, int houseVersion) {}

    record House(int x, int z, int variant) {
        private static final int HALF_WIDTH = 8;
        private static final int BACK = -9;
        private static final int FRONT = 8;
        private static final int ROOF_TOP = 24;

        BoundingBox bounds(int floor) {
            return new BoundingBox(x - HALF_WIDTH, floor + CityHouses.CELLAR_FLOOR, z + BACK,
                    x + HALF_WIDTH, floor + ROOF_TOP, z + FRONT + 1);
        }

        boolean contains(int columnX, int columnZ) {
            return Math.abs(columnX - x) <= HALF_WIDTH && columnZ - z >= BACK && columnZ - z <= FRONT;
        }

        boolean forecourt(int columnX, int columnZ) {
            return Math.abs(columnX - x) <= HALF_WIDTH && columnZ == z + FRONT + 1;
        }

        BlockPos entrance(int y) { return new BlockPos(x, y, z + FRONT + 1); }
    }

    static CityLayout generated(BlockPos center, int width, KingdomOptions.Scale scale, boolean modern, int houseVersion) {
        var key = new GeneratedCity(center.immutable(), width, scale, modern, houseVersion);
        synchronized (GENERATED_LAYOUTS) {
            var layout = GENERATED_LAYOUTS.get(key);
            if (layout != null) return layout;
            layout = new CityLayout(key.center(), width, scale, modern, houseVersion);
            GENERATED_LAYOUTS.put(key, layout);
            if (GENERATED_LAYOUTS.size() > GENERATED_LAYOUT_LIMIT) GENERATED_LAYOUTS.pollFirstEntry();
            return layout;
        }
    }

    private final BlockPos center;
    private final int width;
    private final int columns;
    private final boolean compact;
    private final int keepRadius;
    private final boolean modern;
    private final int houseVersion;
    private final List<Plot> plots;
    private final List<Gate> gates;
    private final Map<District, List<BlockPos>> entrances;
    private final List<Plot> professionSites;
    private final List<House> compactHouses;
    private final Map<Plot, House> wideHouses;
    private final List<ChunkPos> residentialChunks;
    private volatile List<List<BlockPos>> innerRoutes;

    public CityLayout(BlockPos center, int width, KingdomOptions.Scale scale) {
        this(center, width, scale, false);
    }

    public CityLayout(BlockPos center, int width, KingdomOptions.Scale scale, boolean modern) {
        this(center, width, scale, modern, 0);
    }

    public CityLayout(BlockPos center, int width, KingdomOptions.Scale scale, boolean modern, int houseVersion) {
        if (width != KingdomOptions.COMPACT_CITY_WIDTH && (width < 192 || width > KingdomOptions.MAX_CITY_WIDTH || width % PLOT_SIZE != 0)) {
            throw new IllegalArgumentException("Invalid city width.");
        }
        this.center = center.immutable();
        this.width = width;
        this.modern = modern;
        this.houseVersion = modern ? houseVersion : 0;
        compact = modern && width == KingdomOptions.COMPACT_CITY_WIDTH;
        columns = compact ? 2 * COMPACT_LOTS_RADIUS / COMPACT_PLOT_SIZE : width / PLOT_SIZE;
        keepRadius = switch (scale) {
            case SMALL -> 26;
            case MEDIUM -> 34;
            case LARGE -> 42;
        };
        var plan = new ArrayList<Plot>(columns * columns);
        int jobIndex = 0;
        for (int row = 0; row < columns; row++) {
            for (int column = 0; column < columns; column++) {
                int x = lotsWest() + column * plotSize() + plotSize() / 2;
                int z = lotsNorth() + row * plotSize() + plotSize() / 2;
                if (compact) {
                    Plot plot = compactPlot(column, row, x, z, jobIndex);
                    plan.add(plot);
                    if (plot.job() != Job.NONE && !forgeJob(plot.job())) jobIndex++;
                    continue;
                }
                if (modern) {
                    Plot plot = modernPlot(column, row, x, z, jobIndex);
                    plan.add(plot);
                    if (plot.job() != Job.NONE && !forgeJob(plot.job())) jobIndex++;
                    continue;
                }
                boolean nearCore = Math.abs(x - center.getX()) <= keepRadius + 14
                        && z >= northKeep() - 14 && z <= center.getZ() + 35;
                District district = nearCore ? District.PARK : district(column, row);
                plan.add(new Plot(district, x, z));
            }
        }
        plots = List.copyOf(plan);
        compactHouses = compact ? compactHousing() : List.of();
        wideHouses = !compact && upgradedHousing() ? wideHousing() : Map.of();
        residentialChunks = planResidentialChunks();
        var primaryWorkshops = new EnumMap<Job, Plot>(Job.class);
        for (Plot plot : plots) if (plot.job() != Job.NONE) primaryWorkshops.putIfAbsent(plot.job(), plot);
        professionSites = List.copyOf(primaryWorkshops.values());
        var indexed = new EnumMap<District, List<BlockPos>>(District.class);
        for (District district : District.values()) {
            indexed.put(district, plots.stream().filter(plot -> plot.district() == district)
                    .map(plot -> plot.entrance(center.getY())).toList());
        }
        if (upgradedHousing()) {
            var homes = compact ? compactHouses : wideHouses.values();
            indexed.put(District.RESIDENTIAL, homes.stream().map(house -> house.entrance(center.getY())).toList());
        }
        entrances = Map.copyOf(indexed);
        var entrances = new ArrayList<Gate>();
        entrances.add(new Gate(Direction.SOUTH, center.getX(), maxZ()));
        if (!modern) {
            entrances.add(new Gate(Direction.NORTH, center.getX(), minZ()));
            if (scale != KingdomOptions.Scale.SMALL) {
                entrances.add(new Gate(Direction.EAST, maxX(), center.getZ()));
                entrances.add(new Gate(Direction.WEST, minX(), center.getZ()));
            }
        }
        gates = List.copyOf(entrances);
    }

    private List<House> compactHousing() {
        if (!upgradedHousing()) return List.of();
        if (!interiorHousing()) {
            return List.of(new House(center.getX() - 45, center.getZ() + 37, 0),
                    new House(center.getX() + 42, center.getZ() + 21, 1),
                    new House(center.getX() + 37, center.getZ() + 43, 2));
        }
        var random = RandomSource.create(center.asLong() ^ 0x43c4c82411254b7bL);
        var styles = new ArrayList<>(List.of(0, 1, 2));
        var homes = new ArrayList<House>(3);
        var golemPosts = golemPosts();
        // Three residential parcels share a public street south of their entrances.
        // The west and middle parcels leave a three-block passage for the existing golem post.
        for (int[] parcel : new int[][] {{-38, -35}, {-15, -11}, {33, 37}}) {
            int style = styles.remove(random.nextInt(styles.size()));
            var choices = new ArrayList<House>();
            for (int dx = parcel[0]; dx <= parcel[1]; dx++) {
                for (int dz = 33; dz <= 35; dz++) {
                    var house = new House(center.getX() + dx, center.getZ() + dz, style);
                    if (fitsCompactHouse(house, homes, golemPosts)) choices.add(house);
                }
            }
            if (choices.isEmpty()) return List.of();
            homes.add(choices.get(random.nextInt(choices.size())));
        }
        return List.copyOf(homes);
    }

    private boolean fitsCompactHouse(House house, List<House> existing, List<BlockPos> golemPosts) {
        int floor = center.getY() - 1;
        var box = house.bounds(floor);
        if (!contains(box.minX(), box.minZ(), -HOUSE_WALL_SETBACK)
                || !contains(box.maxX(), box.maxZ(), -HOUSE_WALL_SETBACK)) return false;
        int cityX = center.getX();
        int cityZ = center.getZ();
        if (box.intersects(cityX - RoyalCastle.KEEP_HALF_WIDTH, cityZ + RoyalCastle.KEEP_NORTH,
                cityX + RoyalCastle.KEEP_HALF_WIDTH, cityZ + RoyalCastle.KEEP_SOUTH)
                || box.intersects(cityX - 2, cityZ + 5, cityX + 2, maxZ())) return false;
        for (Plot plot : plots) {
            if (plot.district() != District.PARK && plot.district() != District.RESIDENTIAL
                    && box.intersects(plot.x() - 4, plot.z() - 5, plot.x() + 4, plot.z() + 5)) return false;
        }
        for (BlockPos post : golemPosts) {
            if (box.intersects(post.getX() - 1, post.getZ() - 1, post.getX() + 1, post.getZ() + 1)) return false;
        }
        for (House other : existing) {
            if (box.intersects(other.bounds(floor))) return false;
        }
        return true;
    }

    private Map<Plot, House> wideHousing() {
        var homes = new LinkedHashMap<Plot, House>();
        for (Plot plot : plots) {
            int dx = plot.x() - center.getX();
            int dz = plot.z() - center.getZ();
            // The former 192-block layout fills every residential lot with a workshop. Its unused
            // side courtyards can hold the three homes without moving either palace or workstations.
            boolean sideCourt = width == 192 && plot.district() == District.PARK
                    && (Math.abs(dx) == 16 && dz == -48 || dx == -16 && dz == 16);
            if (plot.district() != District.RESIDENTIAL && !sideCourt) continue;
            boolean sideEdge = plot.x() - 16 == minX() || plot.x() + 15 == maxX();
            boolean endEdge = plot.z() - 16 == minZ() || plot.z() + 15 == maxZ();
            if (sideEdge && endEdge) continue; // Keep corner fortifications and their approaches open.
            int x = Math.clamp(plot.x(), minX() + 23, maxX() - 22);
            int z = Math.clamp(plot.z(), minZ() + 23, maxZ() - 22);
            if (Math.abs(dx) <= 13 && z + House.FRONT >= center.getZ()) continue;
            if (Math.abs(dx) <= 24 && z + House.FRONT >= maxZ() - 16) continue;
            homes.put(plot, new House(x, z, homes.size() % 3));
        }
        return Collections.unmodifiableMap(homes);
    }

    private Plot compactPlot(int column, int row, int x, int z, int jobIndex) {
        int dx = x - center.getX();
        int dz = z - center.getZ();
        if (Math.abs(dx) - 4 <= RoyalCastle.KEEP_HALF_WIDTH && dz + 4 >= RoyalCastle.KEEP_NORTH
                && dz - 4 <= RoyalCastle.KEEP_SOUTH) return new Plot(District.PARK, x, z, Job.NONE, true);
        if ((row == 2 || row == 5) && (column == 1 || column == 6)) {
            return new Plot(District.MILITARY, x, z, Job.NONE, true);
        }
        if (row == 4 && column == 1) return new Plot(District.FORGE, x, z, Job.ARMORER, true);
        if (row == 4 && column == 6) return new Plot(District.REPAIR, x, z, Job.TOOLSMITH, true);
        // Transfer one forge to an unused lot so all three full-size homes can clear the fortifications.
        if (interiorHousing() && row == 5 && column == 7
                || !interiorHousing() && row == 6 && column == 2) {
            return new Plot(District.FORGE, x, z, Job.WEAPONSMITH, true);
        }
        if (interiorHousing() && row == 6 && column == 2) return new Plot(District.RESIDENTIAL, x, z, Job.NONE, true);
        if (row == 6 && column == 5) return new Plot(District.FORGE, x, z, Job.SMITH, true);
        if (jobIndex < GENERAL_JOBS.size()) {
            Job job = GENERAL_JOBS.get(jobIndex);
            District district = switch (job) {
                case FARMER, FISHERMAN, SHEPHERD, RANCHER -> District.FARM;
                case MERCHANT -> District.MARKET;
                case PORTER, STOREKEEPER -> District.WAREHOUSE;
                default -> District.CRAFT;
            };
            return new Plot(district, x, z, job, true);
        }
        return new Plot(District.RESIDENTIAL, x, z, Job.NONE, true);
    }

    private Plot modernPlot(int column, int row, int x, int z, int jobIndex) {
        int dx = x - center.getX();
        int dz = z - center.getZ();
        int middle = columns / 2;
        if (row == columns - 2 && column == middle) return new Plot(District.FORGE, x, z, Job.SMITH);
        if (row == middle && column == middle - 2) return new Plot(District.FORGE, x, z, Job.ARMORER);
        if (row == middle && column == middle + 1) return new Plot(District.REPAIR, x, z, Job.TOOLSMITH);
        if (row == middle + 1 && column == middle - 1) return new Plot(District.FORGE, x, z, Job.WEAPONSMITH);
        if (Math.abs(dx) <= 38 && dz >= -62 && dz <= 18) return new Plot(District.PARK, x, z);
        if ((row == 1 || row == columns - 2) && (column == 1 || column == columns - 2)) {
            return new Plot(District.MILITARY, x, z);
        }
        if (row == columns - 1 && Math.abs(dx) <= 48) return new Plot(District.FARM, x, z);
        if (jobIndex < GENERAL_JOBS.size()) {
            Job job = GENERAL_JOBS.get(jobIndex);
            District district = switch (job) {
                case FARMER, RANCHER -> District.FARM;
                case MERCHANT -> District.MARKET;
                case PORTER, STOREKEEPER -> District.WAREHOUSE;
                default -> District.CRAFT;
            };
            return new Plot(district, x, z, job);
        }
        District district = switch (Math.floorMod(column + row * 3, 8)) {
            case 0 -> District.FARM;
            case 1 -> District.MARKET;
            case 2 -> District.WAREHOUSE;
            default -> District.RESIDENTIAL;
        };
        return new Plot(district, x, z);
    }

    private static boolean forgeJob(Job job) {
        return switch (job) {
            case SMITH, ARMORER, TOOLSMITH, WEAPONSMITH -> true;
            default -> false;
        };
    }

    private District district(int column, int row) {
        if ((column == 0 || row == 0 || column == columns - 1 || row == columns - 1)
                && (column + row) % 4 == 0) return District.MILITARY;
        if (row >= columns * 3 / 4 && (column / 2 + row) % 3 != 0) return District.FARM;
        return switch (Math.floorMod(column / 2 + row / 2 * 3, 10)) {
            case 0, 1, 7 -> District.RESIDENTIAL;
            case 2 -> District.CRAFT;
            case 3 -> District.MARKET;
            case 4 -> District.FARM;
            case 5 -> District.WAREHOUSE;
            case 6 -> District.FORGE;
            case 8 -> District.MILITARY;
            default -> District.REPAIR;
        };
    }

    public BlockPos center() { return center; }
    public int width() { return width; }
    public boolean modern() { return modern; }
    public boolean compact() { return compact; }
    public int houseVersion() { return houseVersion; }
    boolean upgradedHousing() { return houseVersion >= ORIGINAL_HOUSE_VERSION; }
    private boolean interiorHousing() { return houseVersion >= HOUSE_VERSION; }

    boolean compactHousesFitHeight(int minY, int maxY) {
        if (!compact || !interiorHousing()) return true;
        int floor = center.getY() - 1;
        return compactHouses.size() == 3 && compactHouses.stream().allMatch(house -> {
            var box = house.bounds(floor);
            return box.minY() >= minY && box.maxY() <= maxY;
        });
    }

    House compactHouse(int x, int z) {
        for (House house : compactHouses) {
            if (house.contains(x, z) || house.forecourt(x, z)) return house;
        }
        return null;
    }

    House wideHouse(Plot plot) { return wideHouses.get(plot); }

    List<House> houses() { return compact ? compactHouses : List.copyOf(wideHouses.values()); }

    /** Chunks that contain space for beds in the saved residential layout. */
    public List<ChunkPos> residentialChunks() { return residentialChunks; }

    /** Interior footprint of a three-design house, one block inside its walls. */
    public boolean insideResidence(BlockPos entrance, BlockPos position) {
        return Math.abs(entrance.getX() - position.getX()) <= 5
                && position.getZ() >= entrance.getZ() - 14 && position.getZ() <= entrance.getZ() - 4
                && position.getY() >= entrance.getY() && position.getY() <= entrance.getY() + 11;
    }

    public BlockPos residentialEntrance(BlockPos bed) {
        int x = bed.getX();
        int z = bed.getZ();
        if (!contains(x, z, 0)) return null;
        if (upgradedHousing()) {
            House house = compact ? compactHouse(x, z) : wideHouse(plot(x, z));
            return house != null && Math.abs(x - house.x()) <= 5 && Math.abs(z - house.z()) <= 5
                    ? house.entrance(center.getY()) : null;
        }
        var plot = plot(x, z);
        int extent = compact ? 4 : 12;
        return plot.district() == District.RESIDENTIAL && Math.abs(x - plot.x()) <= extent && Math.abs(z - plot.z()) <= extent
                ? plot.entrance(center.getY()) : null;
    }

    private List<ChunkPos> planResidentialChunks() {
        var chunks = new LinkedHashSet<ChunkPos>();
        if (upgradedHousing()) {
            for (var house : houses()) addResidentialChunks(chunks, house.x(), house.z(), 5);
        } else {
            for (var plot : plots) {
                if (plot.district() == District.RESIDENTIAL) addResidentialChunks(chunks, plot.x(), plot.z(), compact ? 4 : 12);
            }
        }
        return List.copyOf(chunks);
    }

    private static void addResidentialChunks(Set<ChunkPos> chunks, int x, int z, int extent) {
        for (int chunkZ = (z - extent) >> 4; chunkZ <= (z + extent) >> 4; chunkZ++) {
            for (int chunkX = (x - extent) >> 4; chunkX <= (x + extent) >> 4; chunkX++) {
                chunks.add(new ChunkPos(chunkX, chunkZ));
            }
        }
    }
    public int minX() { return center.getX() - width / 2; }
    public int maxX() { return minX() + width - 1; }
    public int minZ() { return center.getZ() - width / 2; }
    public int maxZ() { return minZ() + width - 1; }
    public int keepRadius() { return keepRadius; }
    public int northKeep() { return center.getZ() - keepRadius * 2 - 4; }
    public int southKeep() { return center.getZ() - 4; }
    public BlockPos throne() { return modern ? center.offset(0, 9, -28) : center.north(keepRadius + 7); }
    public List<Plot> plots() { return plots; }
    public List<Gate> gates() { return gates; }
    public List<Plot> professionSites() { return professionSites; }

    public List<BlockPos> golemPosts() {
        if (compact) {
            return List.of(center.offset(-1, 0, 43), center.offset(1, 0, 45),
                    center.offset(-46, 0, 11), center.offset(46, 0, 11),
                    center.offset(-9, 0, 11), center.offset(9, 0, 11),
                    center.offset(-25, 0, 35), center.offset(23, 0, 35));
        }
        int gate = maxZ() - center.getZ();
        int housingRoad = minZ() + (columns / 2 + 1) * PLOT_SIZE - center.getZ() - 1;
        return List.of(center.offset(-3, 0, gate - 19), center.offset(3, 0, gate - 19),
                center.offset(-48, 0, housingRoad), center.offset(48, 0, housingRoad),
                center.offset(-13, 0, 5), center.offset(13, 0, 5),
                center.offset(-32, 0, housingRoad + PLOT_SIZE), center.offset(32, 0, housingRoad + PLOT_SIZE));
    }

    public List<BlockPos> innerPosts() {
        if (compact) {
            var posts = new ArrayList<BlockPos>(INNER_SQUADS * PATROL_SQUAD_SIZE);
            for (int i = 0; i < INNER_SQUADS * PATROL_SQUAD_SIZE; i++) posts.add(innerPatrol(i).getFirst());
            return List.copyOf(posts);
        }
        var posts = new ArrayList<BlockPos>(20);
        int baseZ = minZ() + columns / 2 * PLOT_SIZE;
        for (int z : new int[] {baseZ - 64, baseZ + 32, baseZ + 64, baseZ + 96}) {
            for (int dx : new int[] {-63, -31, 0, 31, 63}) posts.add(new BlockPos(center.getX() + dx, center.getY(), z));
        }
        return List.copyOf(posts);
    }

    public List<BlockPos> innerPatrol(int postIndex) {
        if (!modern) {
            BlockPos station = innerPosts().get(postIndex);
            return List.of(station.west(7), station, station.east(7));
        }
        var routes = innerRoutes;
        if (routes == null) {
            routes = planInnerPatrols();
            innerRoutes = routes;
        }
        return routes.get(postIndex);
    }

    private List<List<BlockPos>> planInnerPatrols() {
        var streets = new LinkedHashMap<BlockPos, List<BlockPos>>();
        for (int row = 1; row < columns; row++) {
            for (int column = 1; column < columns; column++) {
                BlockPos junction = streetJunction(column, row);
                if (column > 1) connectStreet(streets, junction.west(plotSize()), junction);
                if (row > 1) connectStreet(streets, junction.north(plotSize()), junction);
            }
        }
        int plazaRow = (center.getZ() + 6 - lotsNorth()) / plotSize() + 1;
        connectAvenue(streets, plazaRow, center.south(5));
        if (compact && interiorHousing() && !compactHouses.isEmpty()) {
            connectHousingStreets(streets, plazaRow);
        } else {
            connectAvenue(streets, columns - 1, new BlockPos(center.getX(), center.getY(), maxZ() - 20));
        }

        // Travel each connected street in both directions and divide that walk among the existing squads.
        var pending = new HashMap<BlockPos, ArrayDeque<BlockPos>>();
        streets.forEach((junction, exits) -> pending.put(junction, new ArrayDeque<>(exits)));
        var walk = new ArrayDeque<BlockPos>();
        var circuit = new ArrayList<BlockPos>();
        walk.push(streets.firstEntry().getKey());
        while (!walk.isEmpty()) {
            var next = pending.get(walk.peek()).pollFirst();
            if (next == null) circuit.add(walk.pop());
            else walk.push(next);
        }
        var ordered = circuit.reversed();
        var routes = new ArrayList<List<BlockPos>>(INNER_SQUADS * PATROL_SQUAD_SIZE);
        var assignedPosts = new HashSet<BlockPos>();
        for (int squad = 0; squad < INNER_SQUADS; squad++) {
            int start = squad * (ordered.size() - 1) / INNER_SQUADS;
            int end = (squad + 1) * (ordered.size() - 1) / INNER_SQUADS;
            var junctions = new ArrayList<>(ordered.subList(start, end + 1));
            junctions.addAll(returnStreets(streets, junctions.getLast(), junctions.getFirst()));
            var points = patrolSteps(junctions);
            for (int member = 0; member < PATROL_SQUAD_SIZE; member++) {
                int post = points.size() * member / PATROL_SQUAD_SIZE;
                for (int shift = 0; shift < points.size(); shift++) {
                    int candidate = (post + shift) % points.size();
                    if (assignedPosts.add(points.get(candidate))) {
                        post = candidate;
                        break;
                    }
                }
                var route = new ArrayList<>(points.subList(post, points.size()));
                route.addAll(points.subList(0, post));
                routes.add(List.copyOf(route));
            }
        }
        return List.copyOf(routes);
    }

    private BlockPos streetJunction(int column, int row) {
        return new BlockPos(lotsWest() + column * plotSize() - 1, center.getY(), lotsNorth() + row * plotSize() - 1);
    }

    private void connectStreet(Map<BlockPos, List<BlockPos>> streets, BlockPos from, BlockPos to) {
        int half = compact ? RoyalCastle.KEEP_HALF_WIDTH : 25;
        int north = compact ? -RoyalCastle.KEEP_NORTH : 53;
        if (Math.max(from.getX(), to.getX()) >= center.getX() - half && Math.min(from.getX(), to.getX()) <= center.getX() + half
                && Math.max(from.getZ(), to.getZ()) >= center.getZ() - north && Math.min(from.getZ(), to.getZ()) < center.getZ() + 5) return;
        if (compact && interiorHousing()) {
            int minX = Math.min(from.getX(), to.getX());
            int maxX = Math.max(from.getX(), to.getX());
            int minZ = Math.min(from.getZ(), to.getZ());
            int maxZ = Math.max(from.getZ(), to.getZ());
            for (House home : compactHouses) {
                if (minX <= home.x() + House.HALF_WIDTH && maxX >= home.x() - House.HALF_WIDTH
                        && minZ <= home.z() + House.FRONT && maxZ >= home.z() + House.BACK) return;
            }
        }
        streets.computeIfAbsent(from, ignored -> new ArrayList<>()).add(to);
        streets.computeIfAbsent(to, ignored -> new ArrayList<>()).add(from);
    }

    private void connectHousingStreets(Map<BlockPos, List<BlockPos>> streets, int plazaRow) {
        int cityX = center.getX();
        var avenue = center.south(HOUSE_STREET_Z);
        var crossing = streetJunction(columns / 2, plazaRow).east();
        connectStreet(streets, crossing, avenue);
        var previous = center.offset(compactHouses.getFirst().x() - cityX, 0, HOUSE_STREET_Z);
        for (int x : new int[] {cityX + WEST_HOUSE_PASSAGE, compactHouses.get(1).x(), cityX,
                cityX + EAST_HOUSE_PASSAGE, compactHouses.getLast().x()}) {
            var next = new BlockPos(x, center.getY(), avenue.getZ());
            connectStreet(streets, previous, next);
            previous = next;
        }
        for (int passage : new int[] {WEST_HOUSE_PASSAGE, EAST_HOUSE_PASSAGE}) {
            connectStreet(streets, center.offset(passage, 0, HOUSE_PASSAGE_START), center.offset(passage, 0, HOUSE_STREET_Z));
        }
        for (House home : compactHouses) {
            int y = center.getY();
            connectStreet(streets, home.entrance(y), new BlockPos(home.x(), y, avenue.getZ()));
        }
    }

    private void connectAvenue(Map<BlockPos, List<BlockPos>> streets, int row, BlockPos landmark) {
        var street = streetJunction(columns / 2, row);
        var crossing = new BlockPos(center.getX(), center.getY(), street.getZ());
        connectStreet(streets, street, crossing);
        connectStreet(streets, crossing, landmark);
    }

    /** Join the ends of a patrol with nearby connected roads, including around the palace. */
    private static List<BlockPos> returnStreets(Map<BlockPos, List<BlockPos>> streets, BlockPos from, BlockPos to) {
        if (from.equals(to)) return List.of();
        var frontier = new ArrayDeque<BlockPos>();
        var previous = new HashMap<BlockPos, BlockPos>();
        frontier.add(from);
        previous.put(from, from);
        while (!frontier.isEmpty() && !previous.containsKey(to)) {
            var junction = frontier.removeFirst();
            for (var neighbor : streets.get(junction)) {
                if (previous.putIfAbsent(neighbor, junction) == null) frontier.addLast(neighbor);
            }
        }
        var route = new ArrayList<BlockPos>();
        for (var junction = to; !junction.equals(from); junction = previous.get(junction)) route.add(junction);
        return route.reversed();
    }

    private static List<BlockPos> patrolSteps(List<BlockPos> junctions) {
        var route = new ArrayList<BlockPos>();
        for (int index = 0; index + 1 < junctions.size(); index++) {
            var from = junctions.get(index);
            var to = junctions.get(index + 1);
            int dx = to.getX() - from.getX();
            int dz = to.getZ() - from.getZ();
            for (int step = 0; step < Math.abs(dx) + Math.abs(dz); step += PATROL_STEP) {
                route.add(from.offset(Integer.signum(dx) * step, 0, Integer.signum(dz) * step));
            }
        }
        return List.copyOf(route);
    }

    public List<BlockPos> quarterPosts() {
        var posts = new ArrayList<BlockPos>(20);
        for (Plot plot : plots) {
            if (plot.district() != District.MILITARY) continue;
            int step = compact ? 2 : 4;
            for (int dx = -2 * step; dx <= 2 * step; dx += step) posts.add(plot.entrance(center.getY()).offset(dx, 0, 0));
        }
        return List.copyOf(posts);
    }

    public Plot plot(int x, int z) {
        if (compact && !insideCompactLots(x, z)) return new Plot(District.PARK, x, z, Job.NONE, true);
        return plots.get((z - lotsNorth()) / plotSize() * columns + (x - lotsWest()) / plotSize());
    }

    private int plotSize() { return compact ? COMPACT_PLOT_SIZE : PLOT_SIZE; }

    private int lotsWest() { return compact ? center.getX() - COMPACT_LOTS_RADIUS : minX(); }

    private int lotsNorth() { return compact ? center.getZ() - COMPACT_LOTS_RADIUS : minZ(); }

    boolean insideCompactLots(int x, int z) {
        return x >= lotsWest() && x < lotsWest() + 2 * COMPACT_LOTS_RADIUS
                && z >= lotsNorth() && z < lotsNorth() + 2 * COMPACT_LOTS_RADIUS;
    }

    boolean compactRoad(int x, int z) {
        if (Math.abs(x - center.getX()) <= 2 && z >= center.getZ() + 5) return true;
        if (!insideCompactLots(x, z)) return false;
        var plot = plot(x, z);
        return Math.abs(x - plot.x()) >= 5 || Math.abs(z - plot.z()) >= 5;
    }

    boolean compactHousingRoad(int x, int z) {
        if (!interiorHousing() || compactHouses.isEmpty()) return false;
        int dz = z - center.getZ();
        if (dz < HOUSE_PASSAGE_START || dz > HOUSE_STREET_Z + 1) return false;
        if (Math.abs(dz - HOUSE_STREET_Z) <= 1) {
            return x >= compactHouses.getFirst().x() - 1 && x <= compactHouses.getLast().x() + 1;
        }
        int dx = x - center.getX();
        if (Math.abs(dx - WEST_HOUSE_PASSAGE) <= 1 || Math.abs(dx - EAST_HOUSE_PASSAGE) <= 1) return true;
        for (House home : compactHouses) {
            if (Math.abs(x - home.x()) <= 1 && z > home.z() + House.FRONT) return true;
        }
        return false;
    }

    public List<BlockPos> entrances(District district) { return entrances.get(district); }

    public boolean contains(int x, int z, int margin) {
        return x >= minX() - margin && x <= maxX() + margin && z >= minZ() - margin && z <= maxZ() + margin;
    }

    public String siteTag() {
        return SITE_TAG + center.getX() + "." + center.getY() + "." + center.getZ();
    }

    public static BlockPos readSiteTag(String tag) {
        if (!tag.startsWith(SITE_TAG)) return null;
        String[] coordinates = tag.substring(SITE_TAG.length()).split("\\.");
        if (coordinates.length != 3) return null;
        try {
            return new BlockPos(Integer.parseInt(coordinates[0]), Integer.parseInt(coordinates[1]),
                    Integer.parseInt(coordinates[2]));
        } catch (NumberFormatException invalid) {
            return null;
        }
    }
}
