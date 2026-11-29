package dev.kingdomsofmc.fabric.medieval.world;

import dev.kingdomsofmc.fabric.medieval.KingdomOptions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

import java.util.ArrayList;
import java.util.EnumMap;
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

    public enum District { RESIDENTIAL, CRAFT, MARKET, FARM, MILITARY, WAREHOUSE, FORGE, REPAIR, PARK }

    public record Plot(District district, int x, int z) {
        public BlockPos entrance(int y) { return new BlockPos(x, y, z + 12); }
    }

    public record Gate(Direction outward, int x, int z) {
        public BlockPos outsideWall(int y) { return new BlockPos(x, y, z); }
        public BlockPos post(int y) { return outsideWall(y).relative(outward.getOpposite(), 5); }
    }

    private final BlockPos center;
    private final int width;
    private final int columns;
    private final int keepRadius;
    private final List<Plot> plots;
    private final List<Gate> gates;
    private final Map<District, List<BlockPos>> entrances;

    public CityLayout(BlockPos center, int width, KingdomOptions.Scale scale) {
        if (width < KingdomOptions.MIN_CITY_WIDTH || width > KingdomOptions.MAX_CITY_WIDTH || width % PLOT_SIZE != 0) {
            throw new IllegalArgumentException("Invalid city width.");
        }
        this.center = center.immutable();
        this.width = width;
        columns = width / PLOT_SIZE;
        keepRadius = switch (scale) {
            case SMALL -> 26;
            case MEDIUM -> 34;
            case LARGE -> 42;
        };
        var plan = new ArrayList<Plot>(columns * columns);
        for (int row = 0; row < columns; row++) {
            for (int column = 0; column < columns; column++) {
                int x = minX() + column * PLOT_SIZE + PLOT_SIZE / 2;
                int z = minZ() + row * PLOT_SIZE + PLOT_SIZE / 2;
                boolean nearCore = Math.abs(x - center.getX()) <= keepRadius + 14
                        && z >= northKeep() - 14 && z <= center.getZ() + 35;
                District district = nearCore ? District.PARK : district(column, row);
                plan.add(new Plot(district, x, z));
            }
        }
        plots = List.copyOf(plan);
        var indexed = new EnumMap<District, List<BlockPos>>(District.class);
        for (District district : District.values()) {
            indexed.put(district, plots.stream().filter(plot -> plot.district() == district)
                    .map(plot -> plot.entrance(center.getY())).toList());
        }
        entrances = Map.copyOf(indexed);
        var entrances = new ArrayList<Gate>();
        entrances.add(new Gate(Direction.SOUTH, center.getX(), maxZ()));
        entrances.add(new Gate(Direction.NORTH, center.getX(), minZ()));
        if (scale != KingdomOptions.Scale.SMALL) {
            entrances.add(new Gate(Direction.EAST, maxX(), center.getZ()));
            entrances.add(new Gate(Direction.WEST, minX(), center.getZ()));
        }
        gates = List.copyOf(entrances);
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
    public int minX() { return center.getX() - width / 2; }
    public int maxX() { return minX() + width - 1; }
    public int minZ() { return center.getZ() - width / 2; }
    public int maxZ() { return minZ() + width - 1; }
    public int keepRadius() { return keepRadius; }
    public int northKeep() { return center.getZ() - keepRadius * 2 - 4; }
    public int southKeep() { return center.getZ() - 4; }
    public BlockPos throne() { return center.north(keepRadius + 7); }
    public List<Plot> plots() { return plots; }
    public List<Gate> gates() { return gates; }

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
