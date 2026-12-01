package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.medieval.world.BlueprintCatalog;
import dev.kingdomsofmc.fabric.military.VillageDefense.GeneratedPatrol;
import dev.kingdomsofmc.fabric.territory.Territory;
import dev.kingdomsofmc.fabric.territory.defense.BorderDefense.Wall;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Route selection runs when a duty is assigned. Native navigation follows only loaded physical paths. */
final class ArmyPatrolRoutes {
    private static final Set<String> WALL_DESIGNS = Set.of("wall", "wall_stairs", "watchtower", "corner_tower");
    private static final int ROAD_STEP = 13;
    private static final int DECK_STEP = 7;

    private ArmyPatrolRoutes() { }

    static Optional<GeneratedPatrol> streets(Session session, ServerLevel level, UUID realm, UUID soldier, BlockPos selected) {
        BlockPos start = soldier == null || level.getEntity(soldier) == null ? selected : level.getEntity(soldier).blockPosition();
        Territory territory = session.territories.at(level, start).filter(site -> site.realmId().equals(realm))
                .or(() -> session.territories.at(level, selected).filter(site -> site.realmId().equals(realm)))
                .or(() -> session.territories.list(realm).stream().filter(site ->
                        site.capital() && site.bounds().dimension().equals(level.dimension().identifier())).findFirst())
                .orElse(null);
        if (territory == null) return Optional.empty();
        var bounds = territory.bounds();
        int middleX = (bounds.minX() + bounds.maxX()) / 2;
        int middleZ = (bounds.minZ() + bounds.maxZ()) / 2;
        BlockPos reference = bounds.contains(start) ? start : new BlockPos(middleX, selected.getY(), middleZ);
        var authored = session.settlements.commandPatrol(level, realm, reference, soldier == null ? realm : soldier, false);
        if (authored.isPresent()) return authored;

        int insetX = Math.min(4, (bounds.maxX() - bounds.minX()) / 4);
        int insetZ = Math.min(4, (bounds.maxZ() - bounds.minZ()) / 4);
        var rows = coordinates(bounds.minZ() + insetZ, bounds.maxZ() - insetZ, ROAD_STEP, 19);
        var columns = coordinates(bounds.minX() + insetX, bounds.maxX() - insetX, ROAD_STEP, 19);
        var route = new ArrayList<BlockPos>();
        int loaded = 0;
        for (int row = 0; row < rows.size(); row++) {
            int z = rows.get(row);
            for (int column = 0; column < columns.size(); column++) {
                int x = columns.get(row % 2 == 0 ? column : columns.size() - 1 - column);
                BlockPos point = new BlockPos(x, reference.getY(), z);
                if (level.hasChunkAt(point)) {
                    point = point.atY(level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z));
                    if (!walkable(level, point) || !bounds.contains(point)) continue;
                    loaded++;
                }
                route.add(point);
            }
        }
        return loaded >= 2 ? Optional.of(new GeneratedPatrol(route, false, List.of())) : Optional.empty();
    }

    static Optional<GeneratedPatrol> wall(Session session, ServerLevel level, UUID realm, UUID soldier, BlockPos selected) {
        var city = session.settlements.commandPatrol(level, realm, selected, soldier, true);
        if (city.isPresent()) return city;
        var registered = session.defense.walls(level, realm).stream().filter(span -> closeTo(span, selected))
                .sorted(Comparator.comparingDouble(span -> horizontalDistance(span, selected)))
                .map(span -> registeredDeck(session, level, realm, span)).flatMap(Optional::stream).findFirst();
        if (registered.isPresent()) return registered;
        return session.blueprints.projects(realm).stream().filter(view -> view.status() == BlueprintConstruction.Status.COMPLETE
                        && view.site().dimension().equals(level.dimension()) && WALL_DESIGNS.contains(view.blueprint().getPath())
                        && view.origin().distSqr(selected) <= 100 * 100)
                .map(view -> {
                    var blueprint = BlueprintCatalog.get(view.blueprint(), view.province());
                    if (blueprint == null) return Optional.<GeneratedPatrol>empty();
                    var bounds = blueprint.rotated(view.rotation()).bounds();
                    var origin = view.origin();
                    var world = new BoundingBox(bounds.minX() + origin.getX(), bounds.minY() + origin.getY(), bounds.minZ() + origin.getZ(),
                            bounds.maxX() + origin.getX(), bounds.maxY() + origin.getY(), bounds.maxZ() + origin.getZ());
                    return blueprintDeck(session, level, realm, world, selected);
                }).flatMap(Optional::stream).findFirst();
    }

    private static boolean closeTo(Wall span, BlockPos selected) {
        return Math.abs(selected.getY() - span.first().getY()) <= span.height() + 4
                && horizontalDistance(span, selected) <= 5 * 5;
    }

    private static double horizontalDistance(Wall span, BlockPos point) {
        double dx = span.second().getX() - span.first().getX();
        double dz = span.second().getZ() - span.first().getZ();
        double x = point.getX() - span.first().getX();
        double z = point.getZ() - span.first().getZ();
        double projection = Math.clamp((x * dx + z * dz) / (dx * dx + dz * dz), 0D, 1D);
        return Math.pow(x - dx * projection, 2) + Math.pow(z - dz * projection, 2);
    }

    private static Optional<GeneratedPatrol> registeredDeck(Session session, ServerLevel level, UUID realm, Wall wall) {
        if (wall.height() < 3) return Optional.empty();
        int dx = wall.second().getX() - wall.first().getX();
        int dz = wall.second().getZ() - wall.first().getZ();
        int length = Math.max(Math.abs(dx), Math.abs(dz));
        int y = wall.first().getY() + wall.height();
        var route = new ArrayList<BlockPos>();
        for (int step : coordinates(0, length, DECK_STEP, 150)) {
            int x = wall.first().getX() + (int) Math.round(step * (double) dx / length);
            int z = wall.first().getZ() + (int) Math.round(step * (double) dz / length);
            for (int offset : new int[]{0, -1, 1, -2, 2}) {
                BlockPos point = Math.abs(dx) >= Math.abs(dz) ? new BlockPos(x, y, z + offset) : new BlockPos(x + offset, y, z);
                if (walkable(level, point) && session.territories.owns(level, point, realm)) {
                    route.add(point);
                    break;
                }
            }
        }
        return elevatedCircuit(route);
    }

    private static Optional<GeneratedPatrol> blueprintDeck(Session session, ServerLevel level, UUID realm,
                                                           BoundingBox bounds, BlockPos selected) {
        if (selected.getX() < bounds.minX() - 3 || selected.getX() > bounds.maxX() + 3
                || selected.getZ() < bounds.minZ() - 3 || selected.getZ() > bounds.maxZ() + 3
                || selected.getY() < bounds.minY() - 2 || selected.getY() > bounds.maxY() + 2) return Optional.empty();
        boolean alongX = bounds.getXSpan() >= bounds.getZSpan();
        int middle = alongX ? (bounds.minZ() + bounds.maxZ()) / 2 : (bounds.minX() + bounds.maxX()) / 2;
        int low = alongX ? bounds.minX() + 1 : bounds.minZ() + 1;
        int high = alongX ? bounds.maxX() - 1 : bounds.maxZ() - 1;
        int preferredY = Math.clamp(selected.getY() + 1, bounds.minY() + 3, bounds.maxY() + 1);
        for (int offset = 0; offset <= 2 * bounds.getYSpan(); offset++) {
            int y = preferredY + (offset % 2 == 0 ? offset / 2 : -(offset + 1) / 2);
            if (y < bounds.minY() + 3 || y > bounds.maxY() + 1) continue;
            var route = new ArrayList<BlockPos>();
            for (int coordinate : coordinates(low, high, 4, 70)) {
                for (int side : new int[]{0, -1, 1, -2, 2}) {
                    BlockPos point = alongX ? new BlockPos(coordinate, y, middle + side) : new BlockPos(middle + side, y, coordinate);
                    if (walkable(level, point) && session.territories.owns(level, point, realm)) {
                        route.add(point);
                        break;
                    }
                }
            }
            if (route.size() >= 2) return elevatedCircuit(route);
        }
        return Optional.empty();
    }

    private static Optional<GeneratedPatrol> elevatedCircuit(List<BlockPos> route) {
        if (route.size() < 2) return Optional.empty();
        var loop = new ArrayList<>(route);
        for (int i = route.size() - 2; i > 0; i--) loop.add(route.get(i));
        return Optional.of(new GeneratedPatrol(loop, true, List.of()));
    }

    private static List<Integer> coordinates(int low, int high, int approximateStep, int maximum) {
        if (high <= low) return List.of(low);
        int steps = Math.clamp(Math.ceilDiv(high - low, approximateStep), 1, maximum - 1);
        var result = new ArrayList<Integer>(steps + 1);
        for (int i = 0; i <= steps; i++) result.add(low + i * (high - low) / steps);
        return result;
    }

    private static boolean walkable(ServerLevel level, BlockPos point) {
        return level.hasChunkAt(point) && level.isInsideBuildHeight(point.above()) && level.isInsideBuildHeight(point.below())
                && level.getFluidState(point).isEmpty() && level.getBlockState(point).getCollisionShape(level, point).isEmpty()
                && level.getBlockState(point.above()).getCollisionShape(level, point.above()).isEmpty()
                && !level.getBlockState(point.below()).getCollisionShape(level, point.below()).isEmpty();
    }
}
