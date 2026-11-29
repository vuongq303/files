package dev.kingdomsofmc.fabric.medieval.settlement;

import dev.kingdomsofmc.fabric.medieval.world.CityLayout;
import dev.kingdomsofmc.fabric.medieval.world.CityLayout.District;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** District-based founder positions with no dependency on remote chunks being loaded. */
final class CityPopulation {
    record Order(int index, Duty duty, BlockPos station, boolean followTerrain) {}

    private final ArrayDeque<Order> orders;

    CityPopulation(CityLayout city, List<Duty> duties) {
        orders = new ArrayDeque<>(duties.size());
        var slots = new EnumMap<Duty, Integer>(Duty.class);
        var totals = new EnumMap<Duty, Integer>(Duty.class);
        for (Duty duty : duties) totals.merge(duty, 1, Integer::sum);
        var posts = new EnumMap<District, List<BlockPos>>(District.class);
        for (District district : District.values()) posts.put(district, city.entrances(district));
        for (int index = 0; index < duties.size(); index++) {
            Duty duty = duties.get(index);
            int ordinal = slots.merge(duty, 1, Integer::sum) - 1;
            orders.addLast(new Order(index, duty, post(city, posts, duty, ordinal, totals.get(duty)), !palaceDuty(duty)));
        }
    }

    ArrayDeque<Order> orders() { return orders; }

    static boolean palaceDuty(Duty duty) {
        return duty == Duty.KING || duty == Duty.ROYAL_GUARD || duty == Duty.GENERAL;
    }

    private static BlockPos post(CityLayout city, Map<District, List<BlockPos>> posts, Duty duty, int ordinal, int total) {
        int y = city.center().getY();
        return switch (duty) {
            case KING -> city.throne();
            case ROYAL_GUARD -> city.throne().offset(4 + ordinal % 4, 0, 4 + ordinal / 4 * 3);
            case GENERAL -> city.throne().offset(-4 - ordinal % 4, 0, 4 + ordinal / 4 * 3);
            case GATE_GUARD -> {
                var gate = city.gates().get(ordinal / 2 % city.gates().size());
                Direction across = gate.outward().getClockWise();
                yield gate.post(y).relative(across, ordinal % 2 == 0 ? -2 : 2);
            }
            case ARCHER, CROSSBOWMAN, WALL_GUARD -> lookout(city, (ordinal * 3 + duty.ordinal()) % 12);
            case COMMANDER, SHIELD_GUARD -> city.center().offset(ordinal * 2 - 5, 0, 4);
            case FARMER -> distributed(city, posts.get(District.FARM), duty, ordinal, total);
            case SMITH -> distributed(city, posts.get(ordinal % 2 == 0 ? District.FORGE : District.REPAIR), duty,
                    ordinal / 2, (total + 1 - ordinal % 2) / 2);
            case MERCHANT -> distributed(city, posts.get(District.MARKET), duty, ordinal, total);
            case PORTER -> distributed(city, posts.get(District.WAREHOUSE), duty, ordinal, total);
            case BUILDER, CARPENTER, MINER -> distributed(city, posts.get(District.CRAFT), duty, ordinal, total);
            case CAPTAIN, CAVALRY, INFANTRY -> distributed(city, posts.get(District.MILITARY), duty, ordinal, total);
            case GOLEM -> distributed(city, posts.get(District.REPAIR), duty, ordinal, total);
            case PATROL -> city.gates().get(ordinal % city.gates().size()).post(y).offset(ordinal * 2 - 4, 0, 2);
            default -> distributed(city, posts.get(District.RESIDENTIAL), duty, ordinal, total);
        };
    }

    private static BlockPos lookout(CityLayout city, int number) {
        int y = city.center().getY();
        int offset = (number % 3 + 1) * city.width() / 4 + 12;
        return switch (number / 3) {
            case 0 -> new BlockPos(city.minX() + offset, y, city.minZ() + 1);
            case 1 -> new BlockPos(city.maxX() - 1, y, city.minZ() + offset);
            case 2 -> new BlockPos(city.minX() + offset, y, city.maxZ() - 1);
            default -> new BlockPos(city.minX() + 1, y, city.minZ() + offset);
        };
    }

    private static BlockPos distributed(CityLayout city, List<BlockPos> stations, Duty duty, int ordinal, int total) {
        if (stations.isEmpty()) return city.center();
        int index = ordinal * stations.size() / total + duty.ordinal() * 3;
        return stations.get(Math.floorMod(index, stations.size()));
    }

    static BlockPos closest(CityLayout city, District district, BlockPos position) {
        return city.entrances(district).stream().min(Comparator.comparingDouble(position::distSqr)).orElse(city.center());
    }

    static BlockPos forge(CityLayout city, BlockPos position) {
        BlockPos repair = closest(city, District.REPAIR, position);
        BlockPos forge = closest(city, District.FORGE, position);
        return repair.distSqr(position) <= forge.distSqr(position) ? repair : forge;
    }

    static BlockPos surface(ServerLevel level, BlockPos station) {
        if (!SettlementService.loaded(level, station)) return station;
        return station.atY(level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, station.getX(), station.getZ()));
    }
}
