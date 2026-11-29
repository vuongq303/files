package dev.kingdomsofmc.fabric.medieval.world;

import dev.kingdomsofmc.fabric.medieval.KingdomOptions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Shared coordinates for city geometry, population posts and the exact generated territory. */
public final class CityLayout {
    public static final int LEGACY_WIDTH = 61;
    public static final int PLOT_SIZE = 32;
    public static final String WIDTH_TAG = "kingdomsofmc.medieval_city.width.";
    public static final String SECTION_TAG = "kingdomsofmc.medieval_city.section";
    public static final String SITE_TAG = "kingdomsofmc.medieval_city.site.";
    public static final String CITY_GATE_TAG = "kingdomsofmc.medieval_station.gate.city";
    public static final String GATE_ALONG_Z_TAG = "kingdomsofmc.medieval_station.gate.along_z";
    public static final String MODERN_TAG = "kingdomsofmc.medieval_city.royal_quarter";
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

    public record Plot(District district, int x, int z, Job job) {
        public Plot(District district, int x, int z) { this(district, x, z, Job.NONE); }
        public BlockPos entrance(int y) { return new BlockPos(x, y, z + 12); }
        public BlockPos workstation(int y) { return new BlockPos(x, y, z + 9); }
    }

    public record Gate(Direction outward, int x, int z) {
        public BlockPos outsideWall(int y) { return new BlockPos(x, y, z); }
        public BlockPos post(int y) { return outsideWall(y).relative(outward.getOpposite(), 5); }
    }

    private final BlockPos center;
    private final int width;
    private final int columns;
    private final int keepRadius;
    private final boolean modern;
    private final List<Plot> plots;
    private final List<Gate> gates;
    private final Map<District, List<BlockPos>> entrances;
    private final List<Plot> professionSites;
    private volatile List<List<BlockPos>> innerRoutes;

    public CityLayout(BlockPos center, int width, KingdomOptions.Scale scale) {
        this(center, width, scale, false);
    }

    public CityLayout(BlockPos center, int width, KingdomOptions.Scale scale, boolean modern) {
        if (width < KingdomOptions.MIN_CITY_WIDTH || width > KingdomOptions.MAX_CITY_WIDTH || width % PLOT_SIZE != 0) {
            throw new IllegalArgumentException("Invalid city width.");
        }
        this.center = center.immutable();
        this.width = width;
        this.modern = modern;
        columns = width / PLOT_SIZE;
        keepRadius = switch (scale) {
            case SMALL -> 26;
            case MEDIUM -> 34;
            case LARGE -> 42;
        };
        var plan = new ArrayList<Plot>(columns * columns);
        int jobIndex = 0;
        for (int row = 0; row < columns; row++) {
            for (int column = 0; column < columns; column++) {
                int x = minX() + column * PLOT_SIZE + PLOT_SIZE / 2;
                int z = minZ() + row * PLOT_SIZE + PLOT_SIZE / 2;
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
        var primaryWorkshops = new EnumMap<Job, Plot>(Job.class);
        for (Plot plot : plots) if (plot.job() != Job.NONE) primaryWorkshops.putIfAbsent(plot.job(), plot);
        professionSites = List.copyOf(primaryWorkshops.values());
        var indexed = new EnumMap<District, List<BlockPos>>(District.class);
        for (District district : District.values()) {
            indexed.put(district, plots.stream().filter(plot -> plot.district() == district)
                    .map(plot -> plot.entrance(center.getY())).toList());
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
        int gate = maxZ() - center.getZ();
        int housingRoad = minZ() + (columns / 2 + 1) * PLOT_SIZE - center.getZ() - 1;
        return List.of(center.offset(-3, 0, gate - 19), center.offset(3, 0, gate - 19),
                center.offset(-48, 0, housingRoad), center.offset(48, 0, housingRoad),
                center.offset(-13, 0, 5), center.offset(13, 0, 5),
                center.offset(-32, 0, housingRoad + PLOT_SIZE), center.offset(32, 0, housingRoad + PLOT_SIZE));
    }

    public List<BlockPos> innerPosts() {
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
                if (column > 1) connectStreet(streets, junction.west(PLOT_SIZE), junction);
                if (row > 1) connectStreet(streets, junction.north(PLOT_SIZE), junction);
            }
        }
        int plazaRow = (center.getZ() + 6 - minZ()) / PLOT_SIZE + 1;
        connectAvenue(streets, plazaRow, center.south(5));
        connectAvenue(streets, columns - 1, new BlockPos(center.getX(), center.getY(), maxZ() - 20));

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
        return new BlockPos(minX() + column * PLOT_SIZE - 1, center.getY(), minZ() + row * PLOT_SIZE - 1);
    }

    private void connectStreet(Map<BlockPos, List<BlockPos>> streets, BlockPos from, BlockPos to) {
        if (Math.max(from.getX(), to.getX()) >= center.getX() - 25 && Math.min(from.getX(), to.getX()) <= center.getX() + 25
                && Math.max(from.getZ(), to.getZ()) >= center.getZ() - 53 && Math.min(from.getZ(), to.getZ()) < center.getZ() + 5) return;
        streets.computeIfAbsent(from, ignored -> new ArrayList<>()).add(to);
        streets.computeIfAbsent(to, ignored -> new ArrayList<>()).add(from);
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
            for (int dx = -8; dx <= 8; dx += 4) posts.add(plot.entrance(center.getY()).offset(dx, 0, 0));
        }
        return List.copyOf(posts);
    }

    public Plot plot(int x, int z) {
        return plots.get((z - minZ()) / PLOT_SIZE * columns + (x - minX()) / PLOT_SIZE);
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
