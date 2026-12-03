package dev.kingdomsofmc.fabric.medieval.settlement;

import dev.kingdomsofmc.fabric.IronChains;
import dev.kingdomsofmc.fabric.medieval.world.CityLayout;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.behavior.Behavior;
import net.minecraft.world.entity.ai.behavior.BehaviorControl;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiRecord;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

/** Persistent living quarters and the loaded civilian's route to them. */
public final class CivilianSchedule {
    private static final long BED_LOOKUP_INTERVAL = 40;
    private static final long BED_CACHE_LIFETIME = 100;
    private static final long ROUTE_RETRY = 48;
    private static final long ROUTE_TIMEOUT = 220;
    private static final long SHELTER_RETRY = 64;
    private static final int SHELTER_SAMPLE = 24;
    private static final int MAX_CACHED_CHUNKS = 256;
    private static final int PLAYER_HOME_RADIUS = 2;
    private static final AttachmentType<Boolean> ALLOW_SLEEP = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "civilian_sleep_allowed"));
    private static final AttachmentType<Boolean> AT_WORK = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "civilian_at_work"));
    private final SettlementData data;
    private final BiPredicate<UUID, BlockPos> notifyBedLoss;
    private final Map<BedKey, UUID> claims = new HashMap<>();
    private final Map<UUID, Resident> loaded = new HashMap<>();
    private final Map<UUID, Integer> shortages = new HashMap<>();
    private final LinkedHashMap<ChunkKey, CachedBeds> beds = new LinkedHashMap<>(32, 0.75F, true);

    private record BedKey(Identifier dimension, BlockPos bed) { }
    private record ChunkKey(Identifier dimension, ChunkPos chunk) { }
    private record CachedBeds(long expires, List<PoiRecord> homes) { }

    private static final class Resident {
        UUID group;
        int nextChunk;
        boolean needsBed;
        boolean resting;
        boolean arrivedAtWork;
        long nextAssignment;
        long nextMove;
        long routeStarted;
        long reconsiderShelter;
        long retryBedroom;
        long retryBedNotice;
        int shelterCursor;
        int approach;
        int triedWorkSides;
        boolean reachedForecourt;
        boolean homeRoute;
        BlockPos destination;
        BlockPos workStation;
        BlockPos shelter;
        BlockPos lastBed;
        BlockPos reportedBedLoss;
        GlobalPos independentAnchor;
        WalkTarget route;
    }

    CivilianSchedule(SettlementData data, BiPredicate<UUID, BlockPos> notifyBedLoss) {
        this.data = data;
        this.notifyBedLoss = notifyBedLoss;
        for (var home : data.homes.values()) claims.putIfAbsent(new BedKey(home.dimension(), home.bed()), home.resident());
    }

    static boolean isNight(ServerLevel level) {
        return Math.floorMod(level.getDefaultClockTime(), 24_000L) >= 12_000L;
    }

    /** A missing attachment means this villager still runs unmodified vanilla sleep rules. */
    public static boolean blocksNativeSleep(Villager villager) {
        if (IronChains.isLinked(villager)) return true;
        Boolean allowed = villager.getAttached(ALLOW_SLEEP);
        if (allowed == null) return false;
        if (!allowed || !(villager.level() instanceof ServerLevel level)) return true;
        return villager.getBrain().getMemory(MemoryModuleType.HOME)
                .filter(home -> home.dimension().equals(level.dimension()))
                .map(home -> !canReachBedFromHere(level, villager, home.pos())).orElse(true);
    }

    public static boolean permitsNativeWork(Villager villager) {
        return Boolean.TRUE.equals(villager.getAttached(AT_WORK)) && !IronChains.isLinked(villager)
                && !villager.isSleeping() && !villager.isPassenger() && !villager.isTrading()
                && villager.level() instanceof ServerLevel level && !isNight(level);
    }

    public static BehaviorControl<Villager> nativeWork(BehaviorControl<Villager> work) {
        return new WorkBehavior(work);
    }

    private record WorkBehavior(BehaviorControl<Villager> work) implements BehaviorControl<Villager> {
        @Override public Behavior.Status getStatus() { return work.getStatus(); }
        @Override public Set<MemoryModuleType<?>> getRequiredMemories() { return work.getRequiredMemories(); }
        @Override public boolean tryStart(ServerLevel level, Villager villager, long tick) {
            return permitsNativeWork(villager) && work.tryStart(level, villager, tick);
        }
        @Override public void tickOrStop(ServerLevel level, Villager villager, long tick) {
            if (permitsNativeWork(villager)) work.tickOrStop(level, villager, tick);
            else work.doStop(level, villager, tick);
        }
        @Override public void doStop(ServerLevel level, Villager villager, long tick) {
            work.doStop(level, villager, tick);
        }
        @Override public String debugString() { return work.debugString(); }
    }

    int shortage(UUID group) {
        return shortages.getOrDefault(group, 0);
    }

    boolean lackingHome(Villager villager) {
        var state = loaded.get(villager.getUUID());
        return state != null && state.needsBed;
    }

    boolean isTracked(Villager villager) {
        UUID id = villager.getUUID();
        return loaded.containsKey(id) || data.homes.containsKey(id);
    }

    boolean hasAssignedHome(Villager villager) {
        var home = data.homes.get(villager.getUUID());
        if (home == null || !(villager.level() instanceof ServerLevel level)) return false;
        return home.dimension().equals(level.dimension().identifier())
                && villager.getUUID().equals(claims.get(new BedKey(home.dimension(), home.bed())))
                && validBed(level, home.bed());
    }

    static BlockPos completeBedHead(ServerLevel level, BlockPos clicked) {
        if (!SettlementService.loaded(level, clicked)) return null;
        var selected = level.getBlockState(clicked);
        if (!(selected.getBlock() instanceof BedBlock)) return null;
        var head = selected.getValue(BedBlock.PART) == BedPart.HEAD ? clicked : clicked.relative(selected.getValue(BedBlock.FACING));
        return validBed(level, head) ? head.immutable() : null;
    }

    void designateHome(ServerLevel level, Villager villager, UUID group, CityLayout city,
                       BlockPos clickedBed, Predicate<BlockPos> owns) {
        BlockPos bed = completeBedHead(level, clickedBed);
        if (bed == null) throw homeError("invalid_home");
        var direction = level.getBlockState(bed).getValue(BedBlock.FACING);
        BlockPos foot = bed.relative(direction.getOpposite());
        if (!owns.test(bed) || !owns.test(foot)) {
            throw homeError("invalid_home");
        }
        if (!walkable(level, bedroomApproach(level, bed, 0))) {
            throw homeError("home_unreachable");
        }
        UUID id = villager.getUUID();
        Identifier dimension = level.dimension().identifier();
        UUID claimant = claims.get(new BedKey(dimension, bed));
        boolean sleepingHere = villager.isSleeping() && villager.getSleepingPos().filter(bed::equals).isPresent();
        if (claimant != null && !claimant.equals(id) || !sleepingHere && level.getBlockState(bed).getValue(BedBlock.OCCUPIED)
                || !bindPoi(level, villager, bed)) {
            throw homeError("home_occupied");
        }
        // Reserve the new bed first. A failed assignment leaves the previous bed and native POI intact.
        var previous = data.homes.get(id);
        if (previous != null && !(previous.dimension().equals(dimension) && previous.bed().equals(bed))) {
            releaseHome(villager, previous);
        }
        if (villager.isSleeping() && !sleepingHere) villager.stopSleeping();
        BlockPos entry = entrance(city, bed);
        remember(id, group, dimension, entry == null ? bed : entry, bed, true);
        var state = loaded.get(id);
        if (state != null) {
            state.reportedBedLoss = null;
            state.retryBedNotice = 0;
            state.retryBedroom = 0;
            setShortage(state, false);
        }
    }

    void update(Villager villager, UUID group, CityLayout city, BlockPos anchor,
                Predicate<BlockPos> owns, long now, boolean alert) {
        update(villager, group, city, anchor, owns, now, alert, false, false, null);
    }

    BlockPos independentAnchor(ServerLevel level, Villager villager) {
        var state = loaded.computeIfAbsent(villager.getUUID(), ignored -> new Resident());
        if (state.independentAnchor == null || !state.independentAnchor.dimension().equals(level.dimension())) {
            var brain = villager.getBrain();
            var anchor = brain.getMemory(MemoryModuleType.HOME)
                    .or(() -> brain.getMemory(MemoryModuleType.MEETING_POINT))
                    .or(() -> brain.getMemory(MemoryModuleType.JOB_SITE))
                    .filter(pos -> pos.dimension().equals(level.dimension()))
                    .orElseGet(() -> GlobalPos.of(level.dimension(), villager.blockPosition()));
            state.independentAnchor = anchor;
        }
        return state.independentAnchor.pos();
    }

    void update(Villager villager, UUID group, CityLayout city, BlockPos anchor,
                Predicate<BlockPos> owns, long now, boolean alert, boolean explicit,
                boolean externalWork, BlockPos station) {
        if (!(villager.level() instanceof ServerLevel level) || !villager.isAlive()) return;
        UUID id = villager.getUUID();
        var state = loaded.computeIfAbsent(id, ignored -> new Resident());
        if (!group.equals(state.group)) {
            setShortage(state, false);
            stopOwnRoute(villager, state);
            state.group = group;
            state.nextAssignment = 0;
            state.reconsiderShelter = 0;
            state.shelter = null;
            state.workStation = null;
            state.reportedBedLoss = null;
            state.retryBedNotice = 0;
        }
        var home = home(level, villager, state, city, anchor, owns, now);
        if (home != null && !home.bed().equals(state.lastBed)) {
            state.lastBed = home.bed();
            state.reachedForecourt = false;
            state.approach = 0;
        }
        explicit |= IronChains.isLinked(villager);
        boolean night = isNight(level);
        boolean enteringRest = !state.resting && (night || alert) && !explicit;
        state.resting = (night || alert) && !explicit;
        boolean validHome = home != null && validBed(level, home.bed());
        boolean canSleep = night && !alert && !explicit && validHome && now >= state.retryBedroom;
        if (!Boolean.valueOf(canSleep).equals(villager.getAttached(ALLOW_SLEEP))) villager.setAttached(ALLOW_SLEEP, canSleep);
        double workRadius = state.arrivedAtWork && station != null && station.equals(state.workStation) ? 4.0 : 2.0;
        state.arrivedAtWork = !explicit && !night && !alert && station != null
                && station.closerToCenterThan(villager.position(), workRadius);
        setAtWork(villager, state.arrivedAtWork);
        setShortage(state, home == null);
        if (villager.isSleeping()) {
            if (canSleep && villager.getSleepingPos().filter(home.bed()::equals).isPresent()) return;
            villager.stopSleeping();
        }
        var brain = villager.getBrain();
        if (explicit) {
            stopOwnRoute(villager, state);
            state.reachedForecourt = false;
            brain.setActiveActivityIfPossible(Activity.IDLE);
            return;
        }
        if (villager.isTrading() || villager.isPassenger()) return;
        if (!night && !alert) {
            state.reachedForecourt = false;
            if (externalWork) {
                stopOwnRoute(villager, state);
                brain.setActiveActivityIfPossible(permitsNativeWork(villager) ? Activity.WORK : Activity.IDLE);
            } else if (station != null) {
                brain.setActiveActivityIfPossible(Activity.WORK);
                if (!station.equals(state.workStation) || state.arrivedAtWork) state.triedWorkSides = 0;
                // Let native work keep its short paths around the station after the commute.
                if (!state.arrivedAtWork) {
                    boolean sameWorkRoute = station.equals(state.workStation) && state.destination != null
                            && state.destination.distManhattan(station) == 1;
                    boolean blocked = sameWorkRoute && now - state.routeStarted > ROUTE_TIMEOUT
                            && !villager.getNavigation().isInProgress()
                            && brain.hasMemoryValue(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE);
                    boolean keepApproach = sameWorkRoute && !blocked
                            && walkable(level, state.destination) && owns.test(state.destination);
                    if (blocked) {
                        for (Direction side : Direction.Plane.HORIZONTAL) {
                            if (station.relative(side).equals(state.destination)) state.triedWorkSides |= 1 << side.get2DDataValue();
                        }
                    }
                    var approach = keepApproach ? state.destination
                            : workApproach(level, station, owns, villager.position(), state.triedWorkSides);
                    if (approach == null && state.triedWorkSides != 0) {
                        state.triedWorkSides = 0;
                        state.routeStarted = now;
                        approach = workApproach(level, station, owns, villager.position(), 0);
                    }
                    if (approach != null) walk(villager, state, approach, now, false);
                    else stopOwnRoute(villager, state);
                } else stopOwnRoute(villager, state);
                state.workStation = station;
            } else {
                state.workStation = null;
                brain.setActiveActivityIfPossible(Activity.IDLE);
                var wait = validHome ? bedroomApproach(level, home.bed(), 0) : anchor;
                if (wait != null && owns.test(wait) && walkable(level, wait)) walk(villager, state, wait, now, false);
                else stopOwnRoute(villager, state);
            }
            return;
        }
        if (enteringRest) {
            stopOwnRoute(villager, state);
            brain.eraseMemory(MemoryModuleType.WALK_TARGET);
            villager.getNavigation().stop();
        }
        if (alert || !validHome || now < state.retryBedroom) {
            brain.setActiveActivityIfPossible(Activity.IDLE);
            var safe = shelter(level, villager, state, city, anchor, owns, now);
            if (safe != null) {
                walk(villager, state, safe, now, false);
            } else stopOwnRoute(villager, state);
            return;
        }
        brain.setActiveActivityIfPossible(Activity.REST);
        BlockPos bed = home.bed();
        if (canReachBedFromHere(level, villager, bed)
                && !level.getBlockState(bed).getValue(BedBlock.OCCUPIED)) {
            stopOwnRoute(villager, state);
            villager.getNavigation().stop();
            brain.eraseMemory(MemoryModuleType.WALK_TARGET);
            villager.startSleeping(bed);
            brain.setMemory(MemoryModuleType.LAST_SLEPT, now);
            return;
        }
        if (state.homeRoute && now - state.routeStarted > ROUTE_TIMEOUT && !villager.getNavigation().isInProgress()
                && brain.hasMemoryValue(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE)) {
            state.retryBedroom = now + SHELTER_RETRY;
            state.approach++;
            stopOwnRoute(villager, state);
            return;
        }
        BlockPos destination = homeRoute(level, villager, city, home, state);
        walk(villager, state, destination, now, true);
    }

    private static BlockPos workApproach(ServerLevel level, BlockPos station, Predicate<BlockPos> owns, Vec3 from,
                                         int triedSides) {
        BlockPos closest = null;
        double distance = Double.MAX_VALUE;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            if ((triedSides & (1 << side.get2DDataValue())) != 0) continue;
            var spot = station.relative(side);
            double candidate = spot.distToCenterSqr(from);
            if (candidate < distance && owns.test(spot) && walkable(level, spot)) {
                closest = spot;
                distance = candidate;
            }
        }
        return closest;
    }

    void forget(Villager villager) {
        var home = data.homes.get(villager.getUUID());
        if (villager.level() instanceof ServerLevel && home != null) {
            if (villager.isSleeping() && villager.getSleepingPos().filter(home.bed()::equals).isPresent()) villager.stopSleeping();
            releaseHome(villager, home);
        }
        unload(villager);
    }

    /** Only release stale vanilla reservations inside generated private housing. */
    void releaseMilitaryHome(Villager villager, CityLayout city) {
        if (villager.isSleeping()) villager.stopSleeping();
        if (data.homes.containsKey(villager.getUUID()) || city == null || !(villager.level() instanceof ServerLevel level)) return;
        var brain = villager.getBrain();
        var home = brain.getMemory(MemoryModuleType.HOME).orElse(null);
        if (home == null || !home.dimension().equals(level.dimension()) || city.residentialEntrance(home.pos()) == null) return;
        UUID claimant = claims.get(new BedKey(level.dimension().identifier(), home.pos()));
        if (claimant == null || claimant.equals(villager.getUUID())) villager.releasePoi(MemoryModuleType.HOME);
        brain.eraseMemory(MemoryModuleType.HOME);
    }

    void suspendHome(Villager villager) {
        if (loaded.containsKey(villager.getUUID())) unload(villager);
        if (!Boolean.FALSE.equals(villager.getAttached(ALLOW_SLEEP))) villager.setAttached(ALLOW_SLEEP, false);
        if (villager.isSleeping()) villager.stopSleeping();
    }

    void unload(Villager villager) {
        var state = loaded.remove(villager.getUUID());
        if (state != null) {
            setShortage(state, false);
            stopOwnRoute(villager, state);
        }
        villager.removeAttached(ALLOW_SLEEP);
        villager.removeAttached(AT_WORK);
    }

    private SettlementData.Home home(ServerLevel level, Villager villager, Resident state, CityLayout city,
                                     BlockPos anchor, Predicate<BlockPos> owns, long now) {
        UUID id = villager.getUUID();
        Identifier dimension = level.dimension().identifier();
        var previous = data.homes.get(id);
        if (previous != null) {
            var position = previous.bed();
            if (state.group.equals(previous.group()) && !state.group.equals(id) && !dimension.equals(previous.dimension())) {
                return null;
            }
            UUID claimant = claims.get(new BedKey(previous.dimension(), position));
            if (state.group.equals(previous.group()) && dimension.equals(previous.dimension()) && id.equals(claimant)
                    && owns.test(position) && (previous.designated() || entrance(city, position) != null)) {
                if (bedChunksUnavailable(level, position)) return previous;
                if (validBed(level, position) && (!previous.designated() || owns.test(position.relative(
                        level.getBlockState(position).getValue(BedBlock.FACING).getOpposite())))
                        && bindPoi(level, villager, position)) {
                    state.reportedBedLoss = null;
                    state.retryBedNotice = 0;
                    return previous;
                }
                // A realm resident waits for a new assignment instead of claiming a different bed.
                if (!state.group.equals(id)) {
                    clearHomeMemory(villager, previous);
                    if (!position.equals(state.reportedBedLoss) && now >= state.retryBedNotice) {
                        state.retryBedNotice = now + 200;
                        if (notifyBedLoss.test(state.group, position)) state.reportedBedLoss = position;
                    }
                    return null;
                }
            }
            releaseHome(villager, previous);
            state.nextAssignment = now;
        }
        if (now < state.nextAssignment) return null;
        state.nextAssignment = now + BED_LOOKUP_INTERVAL + Math.floorMod(id.hashCode(), 13);
        var nativeHome = villager.getBrain().getMemory(MemoryModuleType.HOME);
        if (nativeHome.isPresent()) {
            var global = nativeHome.orElseThrow();
            if (global.dimension().equals(level.dimension())) {
                var candidate = global.pos();
                if (eligible(level, city, owns, candidate) && bindPoi(level, villager, candidate)) {
                    return remember(id, state.group, dimension, entrance(city, candidate), candidate, false);
                }
            }
            villager.releasePoi(MemoryModuleType.HOME);
            villager.getBrain().eraseMemory(MemoryModuleType.HOME);
        }
        List<ChunkPos> search = city != null ? city.residentialChunks() : closestHomeChunks(anchor);
        BlockPos candidate = nearestBed(level, state, city, anchor, owns, now, search);
        if (candidate == null || !bindPoi(level, villager, candidate)) return null;
        return remember(id, state.group, dimension, entrance(city, candidate), candidate, false);
    }

    private static List<ChunkPos> closestHomeChunks(BlockPos anchor) {
        var origin = ChunkPos.containing(anchor);
        return ChunkPos.rangeClosed(origin, PLAYER_HOME_RADIUS).sorted(Comparator.comparingInt(chunk -> {
            int dx = chunk.x() - origin.x();
            int dz = chunk.z() - origin.z();
            return dx * dx + dz * dz;
        })).toList();
    }

    private BlockPos nearestBed(ServerLevel level, Resident state, CityLayout city, BlockPos anchor,
                                Predicate<BlockPos> owns, long now, List<ChunkPos> search) {
        Identifier dimension = level.dimension().identifier();
        BlockPos best = null;
        double distance = Double.MAX_VALUE;
        boolean scanned = false;
        int first = state.nextChunk;
        for (int i = 0; i < search.size(); i++) {
            int index = Math.floorMod(first + i, search.size());
            ChunkPos chunk = search.get(index);
            if (level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) == null) continue;
            var key = new ChunkKey(dimension, chunk);
            var cached = beds.get(key);
            if (cached == null || now >= cached.expires()) {
                if (scanned) continue;
                var found = level.getPoiManager().getInChunk(holder -> holder.is(PoiTypes.HOME), chunk,
                        PoiManager.Occupancy.ANY).toList();
                cached = new CachedBeds(now + BED_CACHE_LIFETIME, found);
                beds.put(key, cached);
                if (beds.size() > MAX_CACHED_CHUNKS) beds.pollFirstEntry();
                state.nextChunk = index + 1;
                scanned = true;
            }
            for (var home : cached.homes()) {
                if (!home.hasSpace()) continue;
                var bed = home.getPos();
                double candidateDistance = bed.distSqr(anchor);
                if (candidateDistance < distance && eligible(level, city, owns, bed)) {
                    best = bed;
                    distance = candidateDistance;
                }
            }
        }
        return best;
    }

    private boolean eligible(ServerLevel level, CityLayout city, Predicate<BlockPos> owns, BlockPos position) {
        return entrance(city, position) != null && !claims.containsKey(new BedKey(level.dimension().identifier(), position))
                && owns.test(position) && validBed(level, position)
                && (city != null || !level.canSeeSky(position.above()))
                && level.getPoiManager().existsAtPosition(PoiTypes.HOME, position);
    }

    private static BlockPos entrance(CityLayout city, BlockPos bed) {
        return city == null ? bed : city.residentialEntrance(bed);
    }

    private SettlementData.Home remember(UUID id, UUID group, Identifier dimension, BlockPos entrance, BlockPos bed,
                                        boolean designated) {
        var home = new SettlementData.Home(id, group, dimension, entrance, bed, designated);
        data.homes.put(id, home);
        claims.put(new BedKey(dimension, bed), id);
        data.setDirty();
        return home;
    }

    private void releaseHome(Villager villager, SettlementData.Home home) {
        if (home == null) return;
        claims.remove(new BedKey(home.dimension(), home.bed()), villager.getUUID());
        data.homes.remove(villager.getUUID());
        data.setDirty();
        clearHomeMemory(villager, home);
    }

    private static void clearHomeMemory(Villager villager, SettlementData.Home home) {
        if (villager.getBrain().getMemory(MemoryModuleType.HOME).filter(pos -> pos.pos().equals(home.bed())
                && pos.dimension().identifier().equals(home.dimension())).isEmpty()) return;
        villager.releasePoi(MemoryModuleType.HOME);
        villager.getBrain().eraseMemory(MemoryModuleType.HOME);
    }

    private static boolean bindPoi(ServerLevel level, Villager villager, BlockPos bed) {
        var position = GlobalPos.of(level.dimension(), bed);
        var brain = villager.getBrain();
        if (brain.getMemory(MemoryModuleType.HOME).filter(position::equals).isPresent()) return true;
        var reserved = level.getPoiManager().take(holder -> holder.is(PoiTypes.HOME), (holder, pos) -> pos.equals(bed), bed, 1);
        if (reserved.isEmpty()) return false;
        villager.releasePoi(MemoryModuleType.HOME);
        brain.setMemory(MemoryModuleType.HOME, position);
        level.debugSynchronizers().updatePoi(bed);
        return true;
    }

    private static boolean validBed(ServerLevel level, BlockPos head) {
        if (!SettlementService.loaded(level, head)) return false;
        var state = level.getBlockState(head);
        if (!(state.getBlock() instanceof BedBlock) || state.getValue(BedBlock.PART) != BedPart.HEAD) return false;
        var facing = state.getValue(BedBlock.FACING);
        var foot = head.relative(facing.getOpposite());
        if (!SettlementService.loaded(level, foot)) return false;
        var base = level.getBlockState(foot);
        return base.is(state.getBlock()) && base.getValue(BedBlock.PART) == BedPart.FOOT && base.getValue(BedBlock.FACING) == facing;
    }

    private static boolean bedChunksUnavailable(ServerLevel level, BlockPos head) {
        if (!SettlementService.loaded(level, head)) return true;
        var state = level.getBlockState(head);
        return state.getBlock() instanceof BedBlock && state.getValue(BedBlock.PART) == BedPart.HEAD
                && !SettlementService.loaded(level, head.relative(state.getValue(BedBlock.FACING).getOpposite()));
    }

    private static boolean canReachBedFromHere(ServerLevel level, Villager villager, BlockPos bed) {
        if (!validBed(level, bed)) return false;
        var foot = bed.relative(level.getBlockState(bed).getValue(BedBlock.FACING).getOpposite());
        return canReachBedHalf(level, villager, bed, bed, foot)
                || canReachBedHalf(level, villager, foot, bed, foot);
    }

    private static boolean canReachBedHalf(ServerLevel level, Villager villager, BlockPos half, BlockPos head, BlockPos foot) {
        if (!half.closerToCenterThan(villager.position(), 2.15)) return false;
        var destination = Vec3.atCenterOf(half).add(0, 0.35, 0);
        var hit = level.clip(new ClipContext(villager.getEyePosition(), destination,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, villager));
        return hit.getType() == HitResult.Type.MISS || head.equals(hit.getBlockPos()) || foot.equals(hit.getBlockPos());
    }

    private static BlockPos homeRoute(ServerLevel level, Villager villager, CityLayout city,
                                     SettlementData.Home home, Resident state) {
        var entrance = home.entrance();
        if (city != null && city.compact() && city.houseVersion() >= 1
                && (!home.designated() || !entrance.equals(home.bed())) && !city.insideResidence(entrance, villager.blockPosition())) {
            if (!state.reachedForecourt && villager.getZ() >= entrance.getZ() - 1
                    && entrance.closerToCenterThan(villager.position(), 2.15)) {
                state.reachedForecourt = true;
            }
            // Approach the actual front door before pathing toward an upstairs or rear bedroom.
            return state.reachedForecourt ? entrance.north(4) : entrance;
        }
        return bedroomApproach(level, home.bed(), state.approach);
    }

    private static BlockPos bedroomApproach(ServerLevel level, BlockPos bed, int attempt) {
        var facing = level.getBlockState(bed).getValue(BedBlock.FACING);
        var footward = facing.getOpposite();
        var left = facing.getCounterClockWise();
        var right = facing.getClockWise();
        var foot = bed.relative(footward);
        BlockPos[] approaches = {bed.relative(left), bed.relative(right), foot.relative(left), foot.relative(right),
                foot.relative(footward), bed.relative(facing)};
        for (int index = 0; index < approaches.length; index++) {
            var side = approaches[Math.floorMod(attempt + index, approaches.length)];
            if (walkable(level, side)) return side;
        }
        return foot;
    }

    private static BlockPos shelter(ServerLevel level, Villager villager, Resident state, CityLayout city,
                                    BlockPos anchor, Predicate<BlockPos> owns, long now) {
        boolean blocked = state.destination != null && state.destination.equals(state.shelter)
                && now - state.routeStarted > ROUTE_TIMEOUT && !villager.getNavigation().isInProgress()
                && villager.getBrain().hasMemoryValue(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE);
        if (!blocked && now < state.reconsiderShelter
                && (state.shelter == null || owns.test(state.shelter))) return state.shelter;
        var rejected = blocked ? state.shelter : null;
        state.reconsiderShelter = now + SHELTER_RETRY + Math.floorMod(villager.getUUID().hashCode(), 13);
        if (!blocked && state.shelter != null && safeShelter(level, state.shelter, null, owns)) return state.shelter;
        state.shelter = findShelter(level, villager, state, city, anchor, rejected, owns);
        return state.shelter;
    }

    private static BlockPos findShelter(ServerLevel level, Villager villager, Resident state, CityLayout city,
                                        BlockPos anchor, BlockPos rejected, Predicate<BlockPos> owns) {
        var current = villager.blockPosition();
        if (safeShelter(level, current, rejected, owns)) return current;
        BlockPos best = null;
        double distance = Double.MAX_VALUE;
        if (city != null) {
            for (var home : city.entrances(CityLayout.District.RESIDENTIAL)) {
                for (int x : new int[] {-3, -1, 1, 3}) {
                    var inside = home.offset(x, 0, -4);
                    var id = villager.getUUID();
                    double candidateDistance = Math.sqrt(inside.distSqr(current))
                            + Math.floorMod(id.hashCode() ^ Long.hashCode(inside.asLong()), 7);
                    if (candidateDistance < distance && safeShelter(level, inside, rejected, owns)) {
                        best = inside;
                        distance = candidateDistance;
                    }
                }
            }
            if (best != null) return best;
            var hall = city.center().north(13);
            if (safeShelter(level, hall, rejected, owns)) return hall;
        }
        if (safeShelter(level, anchor, rejected, owns)) return anchor;
        var origin = current.distSqr(anchor) <= 16 * 16 ? current : anchor;
        int skip = state.shelterCursor;
        int inspected = 0;
        for (var candidate : BlockPos.spiralAround(origin, 8, Direction.NORTH, Direction.EAST)) {
            if (skip-- > 0) continue;
            state.shelterCursor++;
            for (int dy = 0; dy <= 1; dy++) {
                var spot = candidate.above(dy);
                if (safeShelter(level, spot, rejected, owns)) return spot.immutable();
            }
            if (++inspected >= SHELTER_SAMPLE) return null;
        }
        state.shelterCursor = 0;
        return null;
    }

    private static boolean safeShelter(ServerLevel level, BlockPos position, BlockPos rejected, Predicate<BlockPos> owns) {
        return !position.equals(rejected) && SettlementService.loaded(level, position) && owns.test(position)
                && !level.canSeeSky(position) && walkable(level, position);
    }

    private static boolean walkable(ServerLevel level, BlockPos position) {
        if (!SettlementService.loaded(level, position) || !level.isInsideBuildHeight(position.below())) return false;
        var floor = position.below();
        if (!level.getBlockState(floor).isCollisionShapeFullBlock(level, floor)) return false;
        var state = level.getBlockState(position);
        var upper = level.getBlockState(position.above());
        return state.getFluidState().isEmpty() && upper.getFluidState().isEmpty()
                && state.getCollisionShape(level, position).max(Direction.Axis.Y) <= 0.125
                && upper.getCollisionShape(level, position.above()).isEmpty();
    }

    private static void walk(Villager villager, Resident state, BlockPos target, long now, boolean homeRoute) {
        if (target == null || !SettlementService.loaded((ServerLevel) villager.level(), target)) return;
        if (!target.equals(state.destination)) {
            stopOwnRoute(villager, state);
            state.destination = target;
            state.routeStarted = now;
            state.nextMove = now;
        }
        state.homeRoute = homeRoute;
        if (now < state.nextMove || target.closerToCenterThan(villager.position(), 1.0)) return;
        state.nextMove = now + ROUTE_RETRY + Math.floorMod(villager.getUUID().hashCode(), 11);
        var brain = villager.getBrain();
        if (brain.getMemory(MemoryModuleType.WALK_TARGET).orElse(null) != state.route || state.route == null) {
            state.route = new WalkTarget(target, 0.55F, 0);
            brain.setMemory(MemoryModuleType.WALK_TARGET, state.route);
        }
    }

    private static void stopOwnRoute(Villager villager, Resident state) {
        if (state.route != null && villager.getBrain().getMemory(MemoryModuleType.WALK_TARGET).orElse(null) == state.route) {
            villager.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
            if (!IronChains.isLinked(villager)) villager.getNavigation().stop();
        }
        state.route = null;
        state.destination = null;
        state.homeRoute = false;
    }

    private static void setAtWork(Villager villager, boolean value) {
        if (value) {
            if (!Boolean.TRUE.equals(villager.getAttached(AT_WORK))) villager.setAttached(AT_WORK, true);
        } else if (villager.getAttached(AT_WORK) != null) villager.removeAttached(AT_WORK);
    }

    private void setShortage(Resident state, boolean value) {
        if (state.needsBed == value) return;
        state.needsBed = value;
        shortages.compute(state.group, (group, count) -> {
            int next = (count == null ? 0 : count) + (value ? 1 : -1);
            return next > 0 ? next : null;
        });
    }

    private static IllegalStateException homeError(String key) {
        return new IllegalStateException("kingdomsofmc.recruitment." + key);
    }
}
