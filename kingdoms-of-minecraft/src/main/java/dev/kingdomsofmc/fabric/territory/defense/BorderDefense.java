package dev.kingdomsofmc.fabric.territory.defense;

import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.Territory;
import dev.kingdomsofmc.fabric.territory.TerritoryService;
import dev.kingdomsofmc.fabric.territory.gate.GateService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

/** Registered physical defenses and the server's local rules for deciding who posted soldiers engage. */
public final class BorderDefense {
    public static final String WALL_MARKER = "kingdomsofmc.border_wall";
    private static final String SPAN_TAG = WALL_MARKER + ".span.";
    private static final String LEGACY_WALL = "kingdomsofmc.medieval_station.wall";
    private static final int MAX_PENDING_MARKERS = 8_192;
    private static final int MARKERS_PER_TICK = 12;
    private static final int MAX_INCIDENTS = 4_096;
    private static final int INCIDENT_TICKS = 240;
    private static final int MAX_FOCUSES = 1_024;
    private static final int FOCUS_TICKS = 30;
    private static final int POST_RANGE = 48;
    private static final int MAX_MANUAL_WALLS = 256;
    private static Function<MinecraftServer, BorderDefense> current = server -> null;

    public record Options(int detectionRange, int chaseRange) {
        public Options {
            if (detectionRange < BorderData.MIN_RANGE || detectionRange > BorderData.MAX_RANGE
                    || chaseRange < 8 || chaseRange > 64) {
                throw new IllegalArgumentException("kingdomsofmc.defense.invalid_range");
            }
        }

        public static Options defaults() {
            return new Options(10, 32);
        }
    }

    public enum PostKind implements StringRepresentable {
        MAIN_GATE, SIDE_GATE, WALL, WATCHTOWER, OUTER_PATROL, CASTLE, SQUARE, RESIDENCE;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }

        public static PostKind forRole(VillageDefense.Role role) {
            return switch (role) {
                case GATE_GUARD -> MAIN_GATE;
                case WALL_GUARD, ARCHER, CROSSBOWMAN -> WALL;
                case PATROL, CAVALRY -> OUTER_PATROL;
                case ROYAL_GUARD, GENERAL -> CASTLE;
                case CIVILIAN -> RESIDENCE;
                default -> SQUARE;
            };
        }
    }

    public record Wall(UUID id, String name, Identifier dimension, BlockPos first, BlockPos second,
                       int height, boolean natural, UUID realmId) {}

    private record Incident(Identifier dimension, UUID defender, UUID aggressor) {}

    private record Engagement(UUID guard, boolean ranged, long until) {}

    private record Measurement(Territory owner, WallSpan span) {}

    private final MinecraftServer server;
    private final TerritoryService territories;
    private final Supplier<Options> settings;
    private final BorderData data;
    private final Map<Identifier, Map<Long, List<BorderData.Wall>>> grid = new HashMap<>();
    private final Map<UUID, Marker> markers = new LinkedHashMap<>();
    private final LinkedHashMap<Incident, Long> incidents = new LinkedHashMap<>();
    private final Map<UUID, List<Engagement>> engagements = new HashMap<>();

    public BorderDefense(MinecraftServer server, TerritoryService territories, Supplier<Options> settings) {
        this.server = server;
        this.territories = territories;
        this.settings = settings;
        this.data = server.overworld().getDataStorage().computeIfAbsent(BorderData.TYPE);
        this.data.walls.values().forEach(this::index);
    }

    public static void install(Function<MinecraftServer, BorderDefense> service) {
        current = service;
    }

    public static BorderDefense active(ServerLevel level) {
        return current.apply(level.getServer());
    }

    public int detectionRange(ServerPlayer viewer) {
        return territories.realmOf(viewer).map(this::range).orElseGet(() -> settings.get().detectionRange());
    }

    public void setDetectionRange(ServerPlayer actor, int range) {
        UUID realm = territories.realmOf(actor).orElseThrow(() -> rejected("no_realm"));
        if (!territories.mayRealm(actor.getUUID(), realm, Permission.MANAGE_GATES)) throw rejected("permission");
        if (range < BorderData.MIN_RANGE || range > BorderData.MAX_RANGE) throw rejected("invalid_range");
        if (data.ranges.size() >= BorderData.MAX_RANGES && !data.ranges.containsKey(realm)) throw rejected("limit");
        data.ranges.put(realm, range);
        data.setDirty();
    }

    public List<Wall> walls(ServerPlayer actor) {
        UUID realm = territories.realmOf(actor).orElse(null);
        if (realm == null) return List.of();
        return walls(actor.level(), realm);
    }

    public List<Wall> walls(ServerLevel level, UUID realm) {
        return data.walls.values().stream().filter(wall -> wall.dimension().equals(level.dimension().identifier()))
                .filter(wall -> owner(level, wall).filter(territory -> territory.realmId().equals(realm)).isPresent())
                .map(wall -> view(wall, realm)).toList();
    }

    public Wall register(ServerPlayer actor, String name, BlockPos first, BlockPos second) {
        ServerLevel level = actor.level();
        var span = new WallSpan(first, second, WallSpan.DEFAULT_HEIGHT);
        var measured = measure(actor, span);
        Territory owner = measured.owner();
        long count = data.walls.values().stream().filter(wall -> !wall.natural()
                && wall.dimension().equals(level.dimension().identifier())
                && owner(level, wall).filter(territory -> territory.realmId().equals(owner.realmId())).isPresent()).count();
        if (count >= MAX_MANUAL_WALLS || data.walls.size() >= BorderData.MAX_WALLS) throw rejected("limit");
        var wall = new BorderData.Wall(UUID.randomUUID(), name(name), level.dimension().identifier(), measured.span(), false);
        add(wall);
        return view(wall, owner.realmId());
    }

    public Wall edit(ServerPlayer actor, UUID id, String name, BlockPos first, BlockPos second) {
        var old = requireWall(actor, id);
        var span = new WallSpan(first, second, old.span().height());
        var measured = measure(actor, span);
        var update = new BorderData.Wall(id, name(name), old.dimension(), measured.span(), old.natural());
        if (!update.equals(old)) {
            unindex(old);
            add(update);
        }
        return view(update, measured.owner().realmId());
    }

    public void remove(ServerPlayer actor, UUID id) {
        var wall = requireWall(actor, id);
        if (wall.natural() && data.retiredNatural.size() >= BorderData.MAX_WALLS) throw rejected("limit");
        if (wall.natural()) data.retiredNatural.add(id);
        data.walls.remove(id);
        unindex(wall);
        data.setDirty();
    }

    public void assignPost(ServerPlayer actor, Villager guard, PostKind kind, BlockPos station, List<BlockPos> patrol) {
        Territory owner = requireSoldier(actor, guard);
        ServerLevel level = actor.level();
        var role = VillageDefense.militaryRole(guard);
        if (role == null || !role.military() || guard.isBaby()) throw rejected("soldier");
        if (kind == PostKind.OUTER_PATROL && patrol.size() < 2) throw rejected("patrol");
        if (patrol.size() > 12 || kind != PostKind.OUTER_PATROL && !patrol.isEmpty()) throw rejected("patrol");
        validatePost(level, actor, owner.realmId(), station);
        for (BlockPos point : patrol) {
            if (point.distSqr(station) > chaseRange() * chaseRange()) throw rejected("patrol");
            validatePost(level, actor, owner.realmId(), point);
        }
        VillageDefense.assignGuard(guard, owner.realmId(), role, station, patrol, kind);
    }

    public void clearPost(ServerPlayer actor, Villager guard) {
        requireSoldier(actor, guard);
        if (VillageDefense.assignment(guard) == null) throw rejected("post_missing");
        VillageDefense.clearAssignment(guard);
    }

    private Territory requireSoldier(ServerPlayer actor, Villager guard) {
        ServerLevel level = actor.level();
        UUID realm = territories.realmOf(actor).orElseThrow(() -> rejected("no_realm"));
        if (guard.level() != level || !guard.isAlive() || actor.distanceToSqr(guard) > POST_RANGE * POST_RANGE
                || !territories.realmOf(guard).filter(realm::equals).isPresent()) throw rejected("soldier");
        var gates = GateService.active(level);
        if (gates != null && gates.isPosted(guard.getUUID())) throw rejected("gate_posted");
        Territory owner = territories.at(level, guard.blockPosition()).filter(site -> site.realmId().equals(realm))
                .or(() -> physicalSite(level, realm, guard.position(), range(realm)))
                .orElseThrow(() -> rejected("claimed_post"));
        UUID id = actor.getUUID();
        if (!territories.may(id, owner, Permission.MANAGE_GATES)
                || !(territories.may(id, owner, Permission.COMMAND_ARMY)
                || territories.mayRealm(id, realm, Permission.COMMAND_ARMY, guard.getUUID()))) {
            throw rejected("permission");
        }
        return owner;
    }

    private void validatePost(ServerLevel level, ServerPlayer actor, UUID realm, BlockPos point) {
        if (!loaded(level, point) || !level.isInsideBuildHeight(point.above())
                || actor.distanceToSqr(Vec3.atBottomCenterOf(point)) > POST_RANGE * POST_RANGE
                || !level.getBlockState(point.below()).isFaceSturdy(level, point.below(), Direction.UP)
                || !level.getBlockState(point).getCollisionShape(level, point).isEmpty()
                || !level.getBlockState(point.above()).getCollisionShape(level, point.above()).isEmpty()) {
            throw rejected("physical_post");
        }
        var site = territories.at(level, point).orElse(null);
        if (site != null && !site.realmId().equals(realm)) throw rejected("claimed_post");
        if (site == null && physicalSite(level, realm, Vec3.atBottomCenterOf(point), range(realm)).isEmpty()) {
            throw rejected("claimed_post");
        }
    }

    public int chaseRange() {
        return settings.get().chaseRange();
    }

    public boolean handles(Villager guard) {
        return territories.realmOf(guard).isPresent();
    }

    /** Evaluate a target against live identity and the physical defense at its current location. */
    public boolean shouldEngage(ServerLevel level, Villager guard, VillageDefense.Assignment assignment, LivingEntity target) {
        if (target == null || target == guard || target.level() != level || !target.isAlive() || target.isSpectator()
                || target instanceof Player player && player.isCreative()) return false;
        var realm = territories.realmOf(guard).orElse(null);
        if (realm == null) return false;
        if (recentAggressor(level, realm, target)) return true;
        var aimed = target instanceof Mob mob ? mob.getTarget() : null;
        if (aimed != null && aimed != target && territories.realmOf(aimed).filter(realm::equals).isPresent()) return true;
        boolean hostileMob = target instanceof Enemy && !(target instanceof NeutralMob);
        boolean recognizedMilitary = target instanceof Villager villager && VillageDefense.militaryRole(villager) != null
                || target instanceof IronGolem && territories.realmOf(target).isPresent();
        if (!(target instanceof ServerPlayer) && !hostileMob && !recognizedMilitary) return false;
        var site = territories.at(level, target.blockPosition()).filter(place -> place.realmId().equals(realm))
                .or(() -> physicalSite(level, realm, target.position(), range(realm)));
        if (site.isEmpty() && assignment != null && assignment.kind() == PostKind.WATCHTOWER
                && target.distanceToSqr(Vec3.atCenterOf(assignment.station())) <= range(realm) * range(realm)) {
            site = territories.at(level, assignment.station()).filter(place -> place.realmId().equals(realm));
        }
        if (site.isEmpty()) return false;
        return switch (territories.access(realm, target, site.orElseThrow().id())) {
            case MEMBER, APPROVED, TEMPORARY -> false;
            case UNAUTHORIZED, ENEMY -> true;
        };
    }

    public void onAttack(LivingEntity victim, Entity attacker) {
        if (!(attacker instanceof LivingEntity living) || victim == attacker || attacker.level() != victim.level()
                || !(victim.level() instanceof ServerLevel level) || !living.isAlive() || living.isSpectator()
                || living instanceof Player player && player.isCreative()) return;
        var realm = territories.realmOf(victim).orElse(null);
        if (realm == null) return;
        var incident = new Incident(level.dimension().identifier(), realm, attacker.getUUID());
        incidents.remove(incident);
        if (incidents.size() >= MAX_INCIDENTS) incidents.pollFirstEntry();
        incidents.put(incident, clock() + INCIDENT_TICKS);
    }

    public void onDamage(LivingEntity victim, DamageSource source) {
        onAttack(victim, source.getEntity());
    }

    public void onAttackAttempt(ServerLevel level, Entity attacker, LivingEntity victim) {
        if (victim.level() == level) onAttack(victim, attacker);
    }

    /** Prevent one hostile from pulling every active guard away from its post. */
    public boolean reserve(Villager guard, LivingEntity target, boolean ranged) {
        long now = clock();
        var assigned = engagements.get(target.getUUID());
        if (assigned == null && engagements.size() >= MAX_FOCUSES) return false;
        if (assigned == null) {
            assigned = new ArrayList<>();
            engagements.put(target.getUUID(), assigned);
        }
        UUID id = guard.getUUID();
        boolean already = false;
        int occupied = 0;
        for (int i = assigned.size() - 1; i >= 0; i--) {
            Engagement entry = assigned.get(i);
            if (entry.until() <= now) {
                assigned.remove(i);
            } else if (entry.guard().equals(id)) {
                assigned.remove(i);
                already = true;
            } else if (entry.ranged() == ranged) {
                occupied++;
            }
        }
        int limit = ranged ? 3 : 4;
        if (!already && occupied >= limit) return false;
        assigned.add(new Engagement(id, ranged, now + FOCUS_TICKS));
        return true;
    }

    public void release(Villager guard, UUID target) {
        var assigned = engagements.get(target);
        if (assigned != null) {
            assigned.removeIf(entry -> entry.guard().equals(guard.getUUID()));
            if (assigned.isEmpty()) engagements.remove(target);
        }
    }

    public void discoverLoaded() {
        for (ServerLevel level : server.getAllLevels()) {
            var found = new ArrayList<Marker>();
            level.getEntities(EntityTypes.MARKER, BorderDefense::isWallMarker, found, MAX_PENDING_MARKERS);
            for (Marker marker : found) onLoad(marker, level);
        }
    }

    public void onLoad(Entity entity, ServerLevel level) {
        if (entity instanceof Marker marker && isWallMarker(marker) && markers.size() < MAX_PENDING_MARKERS) {
            markers.putIfAbsent(marker.getUUID(), marker);
        }
    }

    public void onUnload(Entity entity, ServerLevel level) {
        if (entity instanceof Marker marker) markers.remove(marker.getUUID(), marker);
    }

    public void tick(long now) {
        if (now % 20 == 0) {
            incidents.values().removeIf(until -> until <= now);
            engagements.values().removeIf(entries -> allExpired(entries, now));
        }
        if (markers.isEmpty()) return;
        for (Marker marker : markers.values().stream().limit(MARKERS_PER_TICK).toList()) {
            markers.remove(marker.getUUID());
            if (marker.isAlive() && marker.level() instanceof ServerLevel level && !activate(level, marker)) {
                markers.put(marker.getUUID(), marker);
            }
        }
    }

    private static boolean allExpired(List<Engagement> entries, long now) {
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).until() > now) return false;
        }
        return true;
    }

    public Optional<Territory> physicalSite(ServerLevel level, UUID realm, Vec3 subject, int radius) {
        BlockPos at = BlockPos.containing(subject);
        var index = grid.get(level.dimension().identifier());
        double closest = (double) radius * radius;
        Territory best = null;
        if (index != null) {
            for (int x = (at.getX() - radius) >> 4; x <= ((at.getX() + radius) >> 4); x++) {
                for (int z = (at.getZ() - radius) >> 4; z <= ((at.getZ() + radius) >> 4); z++) {
                    for (var wall : index.getOrDefault(ChunkPos.pack(x, z), List.of())) {
                        double distance = wall.span().distanceSquared(subject);
                        if (distance > closest) continue;
                        var site = territories.at(level, wall.span().nearestColumn(subject)).orElse(null);
                        if (site != null && site.realmId().equals(realm)) {
                            best = site;
                            closest = distance;
                        }
                    }
                }
            }
        }
        if (best != null) return Optional.of(best);
        var gates = GateService.active(level);
        return gates == null ? Optional.empty() : gates.defenseSite(level, at, realm, radius);
    }

    private Measurement measure(ServerPlayer actor, WallSpan span) {
        ServerLevel level = actor.level();
        Territory first = territories.at(level, span.first()).orElseThrow(() -> rejected("claimed_wall"));
        if (!territories.may(actor.getUUID(), first, Permission.MANAGE_GATES)) throw rejected("permission");
        if (span.distanceSquared(actor.position()) > POST_RANGE * POST_RANGE) throw rejected("distance");
        int lowestWall = Integer.MAX_VALUE;
        for (int step = 0; step <= span.length(); step++) {
            BlockPos point = span.column(step);
            if (!loaded(level, point)) throw rejected("unloaded");
            var owner = territories.at(level, point).orElseThrow(() -> rejected("claimed_wall"));
            if (!owner.realmId().equals(first.realmId()) || (!owner.legacy() || !first.legacy())
                    && !owner.id().equals(first.id())) throw rejected("claimed_wall");
            if (!material(level, point)) throw rejected("physical_wall");
            if (!level.getBlockState(point).is(BlockTags.FENCE_GATES)) {
                lowestWall = Math.min(lowestWall, wallHeight(level, point));
            }
        }
        int height = lowestWall == Integer.MAX_VALUE ? 1 : lowestWall;
        return new Measurement(first, new WallSpan(span.first(), span.second(), height));
    }

    private static int wallHeight(ServerLevel level, BlockPos base) {
        for (int height = 1; height < 32; height++) {
            BlockPos above = base.above(height);
            if (!level.isInsideBuildHeight(above) || level.getBlockState(above).getCollisionShape(level, above).isEmpty()) {
                return height;
            }
        }
        return 32;
    }

    private BorderData.Wall requireWall(ServerPlayer actor, UUID id) {
        var wall = data.walls.get(id);
        if (wall == null || !wall.dimension().equals(actor.level().dimension().identifier())) throw rejected("unknown_wall");
        Territory owner = owner(actor.level(), wall).orElseThrow(() -> rejected("claimed_wall"));
        if (!territories.may(actor.getUUID(), owner, Permission.MANAGE_GATES)) throw rejected("permission");
        return wall;
    }

    private boolean activate(ServerLevel level, Marker marker) {
        BlockPos point = marker.blockPosition();
        if (territories.at(level, point).isEmpty()) return false;
        if (marker.entityTags().contains(WALL_MARKER)) {
            marker.entityTags().stream().filter(tag -> tag.startsWith(SPAN_TAG)).sorted().findFirst()
                    .flatMap(tag -> markerSpan(point, tag)).ifPresent(span -> {
                        if (material(level, point)) natural(level, span);
                    });
        } else if (material(level, point.below())) {
            legacy(level, point.west(27).below(5));
        }
        return true;
    }

    private void legacy(ServerLevel level, BlockPos center) {
        for (int side : new int[]{-27, 27}) {
            natural(level, new WallSpan(center.offset(side, 0, -27), center.offset(side, 0, 27), 5));
        }
        natural(level, new WallSpan(center.offset(-27, 0, -27), center.offset(27, 0, -27), 5));
        natural(level, new WallSpan(center.offset(-27, 0, 27), center.offset(-3, 0, 27), 5));
        natural(level, new WallSpan(center.offset(3, 0, 27), center.offset(27, 0, 27), 5));
    }

    private void natural(ServerLevel level, WallSpan span) {
        Identifier dimension = level.dimension().identifier();
        String key = dimension + ":" + span.first().asLong() + ":" + span.second().asLong();
        UUID id = UUID.nameUUIDFromBytes(("kingdomsofmc/border/" + key).getBytes(StandardCharsets.UTF_8));
        if (data.walls.size() < BorderData.MAX_WALLS && !data.walls.containsKey(id) && !data.retiredNatural.contains(id)) {
            add(new BorderData.Wall(id, "", dimension, span, true));
        }
    }

    private void add(BorderData.Wall wall) {
        data.walls.put(wall.id(), wall);
        index(wall);
        data.setDirty();
    }

    private void index(BorderData.Wall wall) {
        var dimension = grid.computeIfAbsent(wall.dimension(), ignored -> new HashMap<>());
        for (long key : wall.span().chunks()) dimension.computeIfAbsent(key, ignored -> new ArrayList<>()).add(wall);
    }

    private void unindex(BorderData.Wall wall) {
        var dimension = grid.get(wall.dimension());
        if (dimension == null) return;
        for (long key : wall.span().chunks()) {
            var lines = dimension.get(key);
            if (lines == null) continue;
            lines.remove(wall);
            if (lines.isEmpty()) dimension.remove(key);
        }
        if (dimension.isEmpty()) grid.remove(wall.dimension());
    }

    private Optional<Territory> owner(ServerLevel level, BorderData.Wall wall) {
        return territories.at(level, wall.span().first());
    }

    private static boolean loaded(ServerLevel level, BlockPos point) {
        return level.getChunkSource().getChunkNow(point.getX() >> 4, point.getZ() >> 4) != null;
    }

    private static boolean material(ServerLevel level, BlockPos point) {
        if (!loaded(level, point) || !level.isInsideBuildHeight(point.above())) return false;
        var state = level.getBlockState(point);
        return state.is(BlockTags.WALLS) || state.is(BlockTags.FENCES) || state.is(BlockTags.FENCE_GATES)
                || state.is(Blocks.IRON_BARS) || state.isCollisionShapeFullBlock(level, point)
                && level.getBlockState(point.above()).isCollisionShapeFullBlock(level, point.above());
    }

    private static boolean isWallMarker(Marker marker) {
        return marker.entityTags().contains(WALL_MARKER) || marker.entityTags().contains(LEGACY_WALL);
    }

    private static Optional<WallSpan> markerSpan(BlockPos point, String tag) {
        String[] parts = tag.substring(SPAN_TAG.length()).split("\\.");
        if (parts.length != 3) return Optional.empty();
        Direction direction = switch (parts[0]) {
            case "east" -> Direction.EAST;
            case "south" -> Direction.SOUTH;
            default -> null;
        };
        if (direction == null) return Optional.empty();
        try {
            int length = Integer.parseInt(parts[1]);
            if (length < 2 || length > WallSpan.MAX_SPAN + 1) return Optional.empty();
            return Optional.of(new WallSpan(point, point.relative(direction, length - 1), Integer.parseInt(parts[2])));
        } catch (IllegalArgumentException malformed) {
            return Optional.empty();
        }
    }

    private boolean recentAggressor(ServerLevel level, UUID realm, LivingEntity target) {
        return incidents.getOrDefault(new Incident(level.dimension().identifier(), realm, target.getUUID()), 0L) > clock();
    }

    private int range(UUID realm) {
        return data.ranges.getOrDefault(realm, settings.get().detectionRange());
    }

    private long clock() {
        return server.overworld().getGameTime();
    }

    private static Wall view(BorderData.Wall wall, UUID realm) {
        return new Wall(wall.id(), wall.name(), wall.dimension(), wall.span().first(), wall.span().second(),
                wall.span().height(), wall.natural(), realm);
    }

    private static String name(String name) {
        String trimmed = name.strip();
        if (trimmed.isEmpty() || trimmed.codePointCount(0, trimmed.length()) > 48
                || trimmed.codePoints().anyMatch(Character::isISOControl)) throw rejected("name");
        return trimmed;
    }

    private static IllegalStateException rejected(String translation) {
        return new IllegalStateException("kingdomsofmc.defense." + translation);
    }
}
