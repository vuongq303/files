package dev.kingdomsofmc.fabric.medieval.settlement;

import dev.kingdomsofmc.fabric.medieval.KingdomOptions;
import dev.kingdomsofmc.fabric.medieval.world.CityFortifications;
import dev.kingdomsofmc.fabric.medieval.world.CityLayout;
import dev.kingdomsofmc.fabric.medieval.world.RoyalCastle;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.territory.defense.BorderDefense.PostKind;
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
    static final int WALL_GUARDS = 20;
    static final int GATE_GUARDS = 8;
    static final int ROYAL_GUARDS = 12;
    static final int INNER_GUARDS = 20;
    static final int QUARTER_GUARDS = 20;
    private static final int MOBILE_GOLEM = 7;
    private static final List<Duty> INNER = List.of(Duty.INFANTRY, Duty.SHIELD_GUARD, Duty.PATROL, Duty.COMMANDER, Duty.GENERAL);
    private static final List<Duty> QUARTER = List.of(Duty.INFANTRY, Duty.ARCHER, Duty.CROSSBOWMAN, Duty.CAVALRY, Duty.CAPTAIN);

    record Order(String key, int index, Duty duty, BlockPos station, boolean followTerrain,
                 List<BlockPos> patrol, boolean mobile, PostKind postKind) {}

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
            orders.addLast(new Order(Integer.toString(index), index, duty,
                    post(city, posts, duty, ordinal, totals.get(duty)), !palaceDuty(duty), List.of(), false, null));
        }
    }

    CityPopulation(CityLayout city, SettlementData.Formation formation, KingdomOptions options) {
        orders = new ArrayDeque<>(formation.civilians() + formation.guards() + formation.golems() + 1);
        int y = city.center().getY();
        if (options.generateKing()) {
            BlockPos king = options.generateCastles() ? city.throne() : position(city, city.innerPosts(), 0);
            add("king", 0, Duty.KING, king, !options.generateCastles(), List.of(), false);
        }
        var workplaces = options.generateProfessionBuildings() ? city.professionSites().stream()
                .filter(plot -> plot.job() != CityLayout.Job.NONE)
                .filter(plot -> options.generateBlacksmith() || plot.job() != CityLayout.Job.SMITH)
                .toList() : List.<CityLayout.Plot>of();
        var homes = city.entrances(District.RESIDENTIAL);
        for (int index = 0; index < formation.civilians(); index++) {
            if (index < workplaces.size()) {
                var plot = workplaces.get(index);
                add("civilian", index, Duty.valueOf(plot.job().name()), plot.entrance(y), true, List.of(), false);
            } else {
                add("civilian", index, Duty.CIVILIAN, position(city, homes, index), true, List.of(), false);
            }
        }

        // Geometry-backed cohorts keep their own ID sequences, independent of civilian configuration.
        int remainingGuards = formation.guards();
        var walls = options.generateCityWalls() ? CityFortifications.wallPosts(city) : List.<BlockPos>of();
        int wallCount = Math.min(WALL_GUARDS, remainingGuards);
        for (int i = 0; i < wallCount; i++) {
            boolean deck = i < walls.size();
            Duty weapon = switch (i % 4) {
                case 0 -> Duty.CROSSBOWMAN;
                case 1 -> Duty.ARCHER;
                default -> Duty.WALL_GUARD;
            };
            BlockPos station = deck ? walls.get(i) : position(city, city.quarterPosts(), i);
            add("wall", i, weapon, station, !deck, deck ? List.of(station) : List.of(), false);
        }
        remainingGuards -= wallCount;
        var gate = options.generateCityWalls() ? CityFortifications.gatePosts(city) : List.<BlockPos>of();
        int gateCount = Math.min(GATE_GUARDS, remainingGuards);
        for (int i = 0; i < gateCount; i++) {
            boolean stationed = i < gate.size();
            add("gate", i, Duty.GATE_GUARD, stationed ? gate.get(i) : position(city, city.innerPosts(), i),
                    !stationed, List.of(), false);
        }
        remainingGuards -= gateCount;
        var royal = options.generateCastles() ? RoyalCastle.royalPosts(city) : List.<BlockPos>of();
        int royalCount = Math.min(ROYAL_GUARDS, remainingGuards);
        for (int i = 0; i < royalCount; i++) {
            boolean inPalace = i < royal.size();
            add("royal", i, VillageDefense.royalGuardEnabled() ? Duty.ROYAL_GUARD : Duty.INFANTRY,
                    inPalace ? royal.get(i) : position(city, city.innerPosts(), i), !inPalace, List.of(), false);
        }
        remainingGuards -= royalCount;
        int innerCount = Math.min(INNER_GUARDS, remainingGuards);
        for (int i = 0; i < innerCount; i++) {
            BlockPos station = city.innerPatrol(i).getFirst();
            add("inner", i, INNER.get(i % INNER.size()), station, true, List.of(station), false);
        }
        remainingGuards -= innerCount;
        for (int i = 0; i < remainingGuards; i++) {
            add("quarter", i, QUARTER.get(i % QUARTER.size()), position(city, city.quarterPosts(), i), true, List.of(), false);
        }
        for (int i = 0; i < formation.golems(); i++) {
            add("golem", i, Duty.GOLEM, position(city, city.golemPosts(), i), true, List.of(), i == MOBILE_GOLEM);
        }
    }

    private void add(String cohort, int slot, Duty duty, BlockPos station, boolean terrain,
                     List<BlockPos> patrol, boolean mobile) {
        PostKind kind = switch (cohort) {
            case "wall" -> terrain ? PostKind.SQUARE : PostKind.WALL;
            case "gate" -> PostKind.MAIN_GATE;
            case "royal" -> PostKind.CASTLE;
            case "inner", "quarter" -> PostKind.SQUARE;
            default -> null;
        };
        orders.addLast(new Order(formationKey(cohort, slot), orders.size(), duty, station,
                terrain, List.copyOf(patrol), mobile, kind));
    }

    static String formationKey(String cohort, int slot) {
        return "v2." + cohort + "." + slot;
    }

    private static BlockPos position(CityLayout city, List<BlockPos> posts, int index) {
        return posts.isEmpty() ? city.center() : posts.get(index % posts.size());
    }

    static CityLayout.Plot occupation(CityLayout city, Duty duty) {
        return city.professionSites().stream().filter(plot -> plot.job().name().equals(duty.name())).findFirst().orElse(null);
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
