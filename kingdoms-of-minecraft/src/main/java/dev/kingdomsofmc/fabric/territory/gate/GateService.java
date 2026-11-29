package dev.kingdomsofmc.fabric.territory.gate;

import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.fabric.medieval.world.CityFortifications;
import dev.kingdomsofmc.fabric.medieval.settlement.SettlementService;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.Territory;
import dev.kingdomsofmc.fabric.territory.TerritoryService;
import dev.kingdomsofmc.fabric.territory.TerritoryStatus;
import dev.kingdomsofmc.simulation.NpcRoster;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.Vec3;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

/** Manages synchronized fence gate rows, their guard posts and physical sieges. */
public final class GateService {
    public static final String NATURAL_MARKER = "kingdomsofmc.medieval_station.gate";
    private static final String CITY_GATE_MARKER = NATURAL_MARKER + ".city";
    private static final String CITY_GATE_ALONG_Z = NATURAL_MARKER + ".along_z";
    private static final int MAX_CAPTURES = 32;
    private static final int CAPTURE_APPROACH_DISTANCE = 3;
    private static final int MAX_UPDATES_PER_TICK = 12;
    private static final int INTERACT_RANGE = 8;
    private static final int MANAGEMENT_RANGE = 36;
    private static Function<MinecraftServer, GateService> getService = ignored -> null;

    public enum Mode implements StringRepresentable {
        CLOSED, OPEN, LOCKDOWN;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public enum State { CLOSED, OPEN, ALERT, LOCKDOWN, CAPTURING, CAPTURED, INVALID, UNLOADED }

    public record Gate(UUID id, String name, Identifier dimension, GateShape shape, UUID territoryId, UUID realmId,
                       boolean natural, Mode mode, State state, List<UUID> guards, int requiredGuards,
                       long siegeTicksRemaining) {}

    private record Chunk(Identifier dimension, int x, int z) {}

    private record Approach(Direction outward, int length) {}

    private record Capture(UUID player, UUID attacker, UUID defender, UUID territory, Direction side, long finishes) {}

    private static final class Runtime {
        long openUntil;
        long alertUntil;
        long nextStaffCheck;
        long nextThreatScan;
        long manualCloseUntil;
    }

    private final MinecraftServer server;
    private final Kingdoms kingdoms;
    private final NpcRoster roster;
    private final TerritoryService territories;
    private final SettlementService settlements;
    private final Supplier<GateOptions> options;
    private final GateData data;
    private final Map<Chunk, List<GateData.Entry>> nearby = new HashMap<>();
    private final Map<UUID, GateData.Entry> guardPosts = new HashMap<>();
    private final List<GateData.Entry> queue = new ArrayList<>();
    private final Map<GateData.Entry, Runtime> runtime = new IdentityHashMap<>();
    private final Map<GateData.Entry, Capture> captures = new LinkedHashMap<>();
    private final Map<UUID, Marker> markers = new LinkedHashMap<>();
    private int cursor;

    public GateService(MinecraftServer server, Kingdoms kingdoms, NpcRoster roster, TerritoryService territories,
                       SettlementService settlements, Supplier<GateOptions> options) {
        this.server = server;
        this.kingdoms = kingdoms;
        this.roster = roster;
        this.territories = territories;
        this.settlements = settlements;
        this.options = options;
        this.data = server.overworld().getDataStorage().computeIfAbsent(GateData.TYPE);
        for (var gate : data.gates.values()) index(gate);
    }

    public static void install(Function<MinecraftServer, GateService> service) {
        getService = service;
    }

    public static GateService active(ServerLevel level) {
        return getService.apply(level.getServer());
    }

    public Gate register(ServerPlayer actor, String name, BlockPos first, BlockPos second) {
        ServerLevel level = actor.level();
        GateShape shape = GateShape.between(first, second);
        if (!close(actor, shape.center(), MANAGEMENT_RANGE)) {
            throw new IllegalArgumentException("Select a nearby gate in your current dimension.");
        }
        Territory territory = territories.at(level, shape.center()).orElseThrow(GateService::unclaimed);
        requireManage(actor, territory);
        requirePhysical(level, shape, territory);
        var gate = add(new GateData.Entry(UUID.randomUUID(), requireName(name), level.dimension().identifier(),
                shape, Optional.empty()));
        gate.shape.setOpen(level, false);
        staffWithAvailableGuards(level, gate, territory, options.get().guardsPerGate());
        return view(level, gate, territory, clock());
    }

    public List<Gate> gates(ServerPlayer actor) {
        return queue.stream().filter(gate -> gate.dimension.equals(actor.level().dimension().identifier()))
                .map(gate -> territories.at(actor.level(), gate.shape.center())
                        .filter(territory -> territories.may(actor.getUUID(), territory, Permission.PASS_GATE)
                                || territories.may(actor.getUUID(), territory, Permission.MANAGE_GATES))
                        .map(territory -> view(actor.level(), gate, territory, clock())).orElse(null))
                .filter(java.util.Objects::nonNull).toList();
    }

    public Optional<Gate> nearby(ServerPlayer actor) {
        return candidates(actor.level(), actor.blockPosition()).stream()
                .filter(gate -> close(actor, gate.shape.center(), GateShape.MAX_APPROACH + 3))
                .min(Comparator.comparingDouble(gate -> actor.distanceToSqr(Vec3.atCenterOf(gate.shape.center()))))
                .flatMap(gate -> territories.at(actor.level(), gate.shape.center())
                        .map(territory -> view(actor.level(), gate, territory, clock())));
    }

    /** Defense measures a gate from its real aperture, independently of border movement. */
    public Optional<Territory> defenseSite(ServerLevel level, BlockPos position, UUID realm, int range) {
        var point = Vec3.atBottomCenterOf(position);
        double nearest = (double) range * range;
        Territory best = null;
        for (var gate : candidates(level, position)) {
            double distance = gate.shape.opening().distanceToSqr(point);
            if (distance > nearest) continue;
            var site = territories.at(level, gate.shape.center()).orElse(null);
            if (site != null && site.realmId().equals(realm) && gate.shape.intact(level)) {
                nearest = distance;
                best = site;
            }
        }
        return Optional.ofNullable(best);
    }

    public Optional<Gate> inspect(ServerPlayer actor, UUID id) {
        var gate = data.gates.get(id);
        if (gate == null || !gate.dimension.equals(actor.level().dimension().identifier())) return Optional.empty();
        return territories.at(actor.level(), gate.shape.center())
                .filter(territory -> close(actor, gate.shape.center(), MANAGEMENT_RANGE)
                        || territories.may(actor.getUUID(), territory, Permission.MANAGE_GATES))
                .map(territory -> view(actor.level(), gate, territory, clock()));
    }

    public void open(ServerPlayer actor, UUID id) {
        setMode(actor, id, Mode.OPEN);
    }

    public void close(ServerPlayer actor, UUID id) {
        setMode(actor, id, Mode.CLOSED);
    }

    public void setLockdown(ServerPlayer actor, UUID id, boolean active) {
        setMode(actor, id, active ? Mode.LOCKDOWN : Mode.CLOSED);
    }

    public void setMode(ServerPlayer actor, UUID id, Mode mode) {
        GateData.Entry gate = requireGate(actor, id);
        Territory territory = managedTerritory(actor, gate);
        ServerLevel level = actor.level();
        if (!gate.shape.intact(level)) throw new IllegalStateException("Restore the gate and its clear opening first.");
        if (breachActive(gate, territory, clock())) throw new IllegalStateException("This gate is under active siege control.");
        Runtime status = runtime.get(gate);
        if (mode == Mode.OPEN && (blocked(territory) || alertCloses(status, clock()))) {
            throw new IllegalStateException("Lift the blockade or secure the gate before holding it open.");
        }
        gate.mode = mode;
        status.openUntil = 0;
        status.manualCloseUntil = mode == Mode.CLOSED ? clock() + 60 : 0;
        data.setDirty();
        gate.shape.setOpen(level, mode == Mode.OPEN);
    }

    public void remove(ServerPlayer actor, UUID id) {
        GateData.Entry gate = requireGate(actor, id);
        Territory territory = managedTerritory(actor, gate);
        if (gate.naturalSite.isPresent()) throw new IllegalStateException("A generated city gate is part of its settlement.");
        if (breachActive(gate, territory, clock())) throw new IllegalStateException("This gate is under active siege control.");
        for (var staff : gate.staff) {
            if (!(actor.level().getEntity(staff.id()) instanceof Villager)) {
                throw new IllegalStateException("Load the assigned guards before removing the gate.");
            }
        }
        for (var staff : List.copyOf(gate.staff)) unassign(actor.level(), gate, staff);
        gate.shape.setOpen(actor.level(), false);
        data.gates.remove(gate.id);
        queue.remove(gate);
        captures.remove(gate);
        runtime.remove(gate);
        cells(gate, key -> {
            var entries = nearby.get(key);
            if (entries == null) return;
            entries.remove(gate);
            if (entries.isEmpty()) nearby.remove(key);
        });
        data.setDirty();
    }

    public void assignGuard(ServerPlayer actor, UUID id, Villager guard) {
        GateData.Entry gate = requireGate(actor, id);
        Territory territory = managedTerritory(actor, gate);
        if (!eligible(guard, actor.level(), gate, territory.realmId())) {
            throw new IllegalArgumentException("Choose one of your trained, adult soldiers near the gate without a gate post.");
        }
        if (gate.staff.size() >= 8) throw new IllegalStateException("This gate already has eight guard assignments.");
        assign(actor.level(), gate, guard, territory.realmId());
    }

    public void removeGuard(ServerPlayer actor, UUID id, UUID guard) {
        GateData.Entry gate = requireGate(actor, id);
        managedTerritory(actor, gate);
        var staff = gate.staff.stream().filter(candidate -> candidate.id().equals(guard)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("This guard has no assignment at the gate."));
        if (!(actor.level().getEntity(guard) instanceof Villager)) {
            throw new IllegalStateException("Load the guard before reassigning it.");
        }
        unassign(actor.level(), gate, staff);
    }

    public boolean isPosted(UUID soldier) {
        return guardPosts.containsKey(soldier);
    }

    public boolean managed(ServerLevel level, BlockPos pos) {
        var gate = atBlock(level, pos);
        return gate != null && territories.at(level, gate.shape.center()).isPresent();
    }

    /** Intercept vanilla use only for a registered physical gate. */
    public boolean interact(ServerPlayer actor, BlockPos position) {
        var gate = atBlock(actor.level(), position);
        if (gate == null) return false;
        ServerLevel level = actor.level();
        var territory = territories.at(level, gate.shape.center()).orElse(null);
        if (territory == null) return false;
        long now = clock();
        if (!close(actor, position, INTERACT_RANGE) || !gate.shape.intact(level)) {
            message(actor, "outside_reach");
            return true;
        }
        var status = runtime.get(gate);
        if (breachActive(gate, territory, now)) {
            message(actor, "capture_open");
        } else if (gate.mode == Mode.LOCKDOWN || blocked(territory) || alertCloses(status, now)) {
            message(actor, "locked");
        } else if (territories.mayOpenGate(actor, territory)) {
            status.openUntil = now + 60;
            gate.shape.setOpen(level, true);
        } else {
            status.alertUntil = Math.max(status.alertUntil, now + 20);
            message(actor, "permission_required");
        }
        return true;
    }

    public void beginCapture(ServerPlayer actor, UUID id) {
        GateData.Entry gate = requireGate(actor, id);
        ServerLevel level = actor.level();
        Territory territory = territories.at(level, gate.shape.center()).orElseThrow(GateService::unclaimed);
        UUID attacker = territories.realmOf(actor).orElseThrow(() -> new IllegalStateException("Join a realm first."));
        if (!territories.mayRealm(actor.getUUID(), attacker, Permission.COMMAND_ARMY)) {
            throw new IllegalStateException("You need military command authority to lead a gate assault.");
        }
        if (!atWar(attacker, territory.realmId())) {
            throw new IllegalStateException("Your realm must be at war with the gate's realm.");
        }
        if (!canCapture(actor) || breachActive(gate, territory, clock()) || !gate.shape.intact(level)) {
            throw new IllegalStateException("A loaded, intact gate and an active Survival or Adventure attacker are required.");
        }
        Direction side = approachSide(gate.shape, actor.blockPosition());
        if (side == null || !gate.shape.onApproach(actor.blockPosition(), side, CAPTURE_APPROACH_DISTANCE)) {
            throw new IllegalStateException("Stand within three blocks of the passage, level with the gate.");
        }
        if (captures.size() >= MAX_CAPTURES || captures.containsKey(gate)
                || captures.values().stream().anyMatch(capture -> capture.player.equals(actor.getUUID()))) {
            throw new IllegalStateException("An attacker is already holding a gate or the active siege limit was reached.");
        }
        long finish = clock() + options.get().captureSeconds() * 20L;
        captures.put(gate, new Capture(actor.getUUID(), attacker, territory.realmId(), territory.id(), side, finish));
        message(actor, "capture_started");
    }

    public void discoverLoaded() {
        for (ServerLevel level : server.getAllLevels()) {
            var found = new ArrayList<Marker>();
            level.getEntities(EntityTypes.MARKER, marker -> marker.entityTags().contains(NATURAL_MARKER), found, 128);
            for (Marker marker : found) onLoad(marker, level);
        }
    }

    public void onLoad(Entity entity, ServerLevel level) {
        if (entity instanceof Marker marker && marker.entityTags().contains(NATURAL_MARKER) && markers.size() < 128) {
            markers.putIfAbsent(marker.getUUID(), marker);
        } else if (entity instanceof Villager guard) {
            var gate = guardPosts.get(guard.getUUID());
            if (gate != null && gate.dimension.equals(level.dimension().identifier())) {
                var owner = territories.at(level, gate.shape.center()).orElse(null);
                if (owner != null) syncGuard(level, gate, guard, owner.realmId());
            }
        }
    }

    public void onUnload(Entity entity, ServerLevel level) {
        if (entity instanceof Marker marker) markers.remove(marker.getUUID(), marker);
    }

    public void onDeath(LivingEntity entity) {
        var gate = guardPosts.remove(entity.getUUID());
        if (gate != null) {
            gate.staff.removeIf(staff -> staff.id().equals(entity.getUUID()));
            data.setDirty();
        }
    }

    public void tick(long now) {
        finishCaptures(now);
        if (now % 20 == 0) discoverNatural();
        int budget = Math.min(queue.size(), MAX_UPDATES_PER_TICK);
        for (int index = 0; index < budget; index++) {
            if (cursor >= queue.size()) cursor = 0;
            var gate = queue.get(cursor++);
            var level = level(gate.dimension);
            if (level == null || !gate.shape.loaded(level)) continue;
            var territory = territories.at(level, gate.shape.center()).orElse(null);
            if (territory != null) tickLoaded(level, gate, territory, now);
        }
    }

    private void tickLoaded(ServerLevel level, GateData.Entry gate, Territory territory, long now) {
        if (!gate.shape.intact(level)) {
            if (gate.breach != null) {
                gate.breach = null;
                data.setDirty();
            }
            return;
        }
        var status = runtime.get(gate);
        if (gate.breach != null && !breachActive(gate, territory, now)) {
            gate.breach = null;
            data.setDirty();
        }
        if (gate.breach != null) {
            gate.shape.setOpen(level, true);
            return;
        }
        GateOptions config = options.get();
        if (now >= status.nextStaffCheck) {
            status.nextStaffCheck = now + 80;
            refreshStaff(level, gate, territory.realmId());
            int desired = desiredStaff(gate);
            if (gate.initialStaff < desired && gate.naturalSite.isPresent() && !blocked(territory)
                    && territory.status() != TerritoryStatus.WAR && territory.status() != TerritoryStatus.SIEGE) {
                seedNaturalStaff(level, gate, territory, desired);
                if (gate.initialStaff < gate.staff.size()) {
                    gate.initialStaff = gate.staff.size();
                    data.setDirty();
                }
            }
        }
        if (now >= status.nextThreatScan) {
            status.nextThreatScan = now + 10;
            if (active(level, gate.shape.center(), 48)) {
                var threat = nearbyThreat(level, gate, territory, config.threatRadius());
                if (threat != null) {
                    status.alertUntil = now + 100;
                    VillageDefense.raiseAlarm(level, territory.realmId(), threat);
                }
                if (gate.mode != Mode.LOCKDOWN && !blocked(territory) && !alertCloses(status, now)
                        && now >= status.manualCloseUntil
                        && shouldOpenForApproach(level, gate, territory)) status.openUntil = now + 35;
            }
        }
        boolean open = gate.mode != Mode.LOCKDOWN && !blocked(territory)
                && (!config.closeWhenThreatened() || !threatened(status, now))
                && (gate.mode == Mode.OPEN || status.openUntil > now);
        gate.shape.setOpen(level, open);
    }

    private void finishCaptures(long now) {
        for (Iterator<Map.Entry<GateData.Entry, Capture>> it = captures.entrySet().iterator(); it.hasNext();) {
            var entry = it.next();
            var gate = entry.getKey();
            var capture = entry.getValue();
            var player = server.getPlayerList().getPlayer(capture.player());
            var level = level(gate.dimension);
            var territory = level == null ? null : territories.at(level, gate.shape.center()).orElse(null);
            if (player == null || player.level() != level || !canCapture(player) || territory == null
                    || !capture.defender().equals(territory.realmId()) || !sameRealm(player, capture.attacker())
                    || !capture.territory().equals(territory.id())
                    || !territories.mayRealm(player.getUUID(), capture.attacker(), Permission.COMMAND_ARMY)
                    || !atWar(capture.attacker(), capture.defender())
                    || !gate.shape.onApproach(player.blockPosition(), capture.side(), CAPTURE_APPROACH_DISTANCE)) {
                if (player != null) message(player, "capture_interrupted");
                it.remove();
                continue;
            }
            if (now < capture.finishes()) continue;
            it.remove();
            if (!gate.shape.setOpen(level, true)) {
                message(player, "capture_obstructed");
                continue;
            }
            gate.breach = new GateData.Breach(capture.attacker(), capture.defender(), capture.territory(),
                    now + options.get().accessSeconds() * 20L);
            data.setDirty();
            message(player, "capture_open");
        }
    }

    private void discoverNatural() {
        for (Marker marker : markers.values().stream().limit(8).toList()) {
            UUID markerId = marker.getUUID();
            markers.remove(markerId);
            if (!marker.isAlive() || !(marker.level() instanceof ServerLevel level)) continue;
            boolean city = marker.entityTags().contains(CITY_GATE_MARKER);
            boolean alongX = !city || !marker.entityTags().contains(CITY_GATE_ALONG_Z);
            boolean grand = city && marker.entityTags().contains(CityFortifications.GRAND_GATE_TAG);
            var center = city ? marker.blockPosition() : marker.blockPosition().south(2);
            int width = grand ? CityFortifications.GATE_WIDTH : 5;
            var shape = new GateShape(alongX ? center.west(width / 2) : center.north(width / 2),
                    alongX, width, grand ? CityFortifications.GATE_CLEARANCE : 3);
            UUID id = UUID.nameUUIDFromBytes(("native_gate:" + level.dimension().identifier() + ":"
                    + center.asLong()).getBytes(StandardCharsets.UTF_8));
            if (data.gates.containsKey(id)) continue;
            if (!shape.loaded(level)) {
                markers.put(markerId, marker);
                continue;
            }
            var site = settlements.settlementAt(level, center)
                    .filter(summary -> city || summary.center().south(27).equals(center)).orElse(null);
            var owner = territories.at(level, center).orElse(null);
            if (site == null || owner == null) {
                markers.put(markerId, marker);
                continue;
            }
            if (!shape.intact(level) || intersects(level, shape) || data.gates.size() >= GateData.MAX_GATES) continue;
            add(new GateData.Entry(id, "City gate", level.dimension().identifier(), shape, Optional.of(site.id())));
        }
    }

    private void seedNaturalStaff(ServerLevel level, GateData.Entry gate, Territory territory, int count) {
        var naturalId = gate.naturalSite.orElseThrow();
        for (UUID id : settlements.ensureGateGuards(level, naturalId, gate.shape.center(), count)) {
            if (gate.staff.size() >= count) return;
            if (!guardPosts.containsKey(id) && level.getEntity(id) instanceof Villager guard
                    && sameRealm(guard, territory.realmId())) assign(level, gate, guard, territory.realmId());
        }
    }

    private void staffWithAvailableGuards(ServerLevel level, GateData.Entry gate, Territory territory, int count) {
        var guards = new ArrayList<Villager>();
        level.getEntities(EntityTypes.VILLAGER, villager -> eligible(villager, level, gate, territory.realmId()),
                guards, count);
        for (Villager guard : guards) assign(level, gate, guard, territory.realmId());
    }

    private void refreshStaff(ServerLevel level, GateData.Entry gate, UUID realm) {
        for (var staff : List.copyOf(gate.staff)) {
            if (!(level.getEntity(staff.id()) instanceof Villager guard)) continue;
            if (!guard.isAlive() || !sameRealm(guard, realm)) unassign(level, gate, staff);
            else syncGuard(level, gate, guard, realm);
        }
    }

    private void syncGuard(ServerLevel level, GateData.Entry gate, Villager guard, UUID realm) {
        if (!sameRealm(guard, realm) || guard.isBaby()) return;
        var staff = gate.staff.stream().filter(slot -> slot.id().equals(guard.getUUID())).findFirst().orElse(null);
        if (staff == null || !GateShape.loaded(level, staff.post())) return;
        var assigned = VillageDefense.assignment(guard);
        if (assigned == null || !assigned.settlement().equals(realm) || assigned.role() != VillageDefense.Role.GATE_GUARD
                || !assigned.station().equals(staff.post())) {
            VillageDefense.assignGuard(guard, realm, VillageDefense.Role.GATE_GUARD, staff.post(), List.of());
        }
    }

    private void assign(ServerLevel level, GateData.Entry gate, Villager guard, UUID realm) {
        var prior = VillageDefense.assignment(guard);
        BlockPos post = grand(gate) && prior != null && prior.role() == VillageDefense.Role.GATE_GUARD
                && prior.station().atY(gate.shape.center().getY()).distSqr(gate.shape.center()) <= 16 * 16
                ? prior.station() : guardPost(level, gate, gate.staff.size());
        var staff = new GateData.Staff(guard.getUUID(), post, Optional.ofNullable(prior));
        gate.staff.add(staff);
        guardPosts.put(guard.getUUID(), gate);
        syncGuard(level, gate, guard, realm);
        data.setDirty();
    }

    private int desiredStaff(GateData.Entry gate) {
        return grand(gate) ? 8 : options.get().guardsPerGate();
    }

    private static boolean grand(GateData.Entry gate) {
        return gate.naturalSite.isPresent() && gate.shape.height() == CityFortifications.GATE_CLEARANCE;
    }

    private void unassign(ServerLevel level, GateData.Entry gate, GateData.Staff staff) {
        if (level.getEntity(staff.id()) instanceof Villager guard) {
            VillageDefense.clearAssignment(guard);
            var realm = territories.at(level, gate.shape.center()).map(Territory::realmId);
            boolean restore = guard.isAlive() && realm.filter(owner -> sameRealm(guard, owner)).isPresent();
            staff.previous().filter(previous -> restore).ifPresent(previous -> {
                if (previous.role().military()) {
                    VillageDefense.assignGuard(guard, previous.settlement(), previous.role(),
                            previous.station(), previous.patrol(), previous.kind());
                } else {
                    VillageDefense.assignCivilian(guard, previous.settlement(), previous.station());
                }
            });
        }
        gate.staff.remove(staff);
        guardPosts.remove(staff.id(), gate);
        data.setDirty();
    }

    private boolean eligible(Villager actor, ServerLevel level, GateData.Entry gate, UUID realm) {
        var defense = VillageDefense.assignment(actor);
        return actor.level() == level && actor.isAlive() && !actor.isBaby() && !guardPosts.containsKey(actor.getUUID())
                && close(actor, gate.shape.center(), 16) && sameRealm(actor, realm)
                && (defense != null && defense.role().military()
                || roster.find(actor.getUUID()).filter(profile -> profile.role().military()).isPresent());
    }

    private BlockPos guardPost(ServerLevel level, GateData.Entry gate, int index) {
        var widthAxis = gate.shape.alongX() ? Direction.EAST : Direction.SOUTH;
        var normal = gate.shape.alongX() ? Direction.SOUTH : Direction.EAST;
        var center = gate.shape.center();
        if (gate.naturalSite.isPresent()) {
            var city = settlements.settlementAt(level, center).map(SettlementService.Summary::center).orElse(center);
            if (gate.shape.alongX()) normal = city.getZ() <= center.getZ() ? Direction.NORTH : Direction.SOUTH;
            else normal = city.getX() <= center.getX() ? Direction.WEST : Direction.EAST;
        } else {
            var owner = territories.at(level, center).orElse(null);
            if (owner != null) {
                var outer = approach(level, gate, owner.realmId(), center);
                if (outer != null) normal = outer.outward().getOpposite();
            }
        }
        for (int attempt = 0; attempt < 8; attempt++) {
            int slot = (index + attempt) % 8;
            var candidate = center.relative(normal, 2 + slot / 2).relative(widthAxis, slot % 2 == 0 ? -2 : 2);
            if (GateShape.loaded(level, candidate) && level.getBlockState(candidate.below())
                    .isFaceSturdy(level, candidate.below(), Direction.UP)
                    && level.getBlockState(candidate).getCollisionShape(level, candidate).isEmpty()
                    && level.getBlockState(candidate.above()).getCollisionShape(level, candidate.above()).isEmpty()
                    && gate.staff.stream().noneMatch(staff -> staff.post().equals(candidate))) {
                return candidate;
            }
        }
        return center.relative(normal);
    }

    private LivingEntity nearbyThreat(ServerLevel level, GateData.Entry gate, Territory territory, int radius) {
        var threats = new ArrayList<LivingEntity>();
        level.getEntities(EntityTypeTest.forClass(LivingEntity.class), gate.shape.opening().inflate(radius),
                entity -> entity.isAlive() && !entity.isSpectator() && close(entity, gate.shape.center(), radius)
                        && hostile(entity, territory), threats, 8);
        return threats.stream().min(Comparator.comparingDouble(entity -> entity.distanceToSqr(
                Vec3.atCenterOf(gate.shape.center())))).orElse(null);
    }

    private boolean hostile(LivingEntity actor, Territory territory) {
        if (actor instanceof ServerPlayer player && player.isCreative()) return false;
        boolean dangerousMob = actor instanceof Enemy && !(actor instanceof NeutralMob);
        boolean soldier = territories.realmOf(actor).filter(realm -> territories.defendingUnit(actor, realm)).isPresent();
        if (!(actor instanceof ServerPlayer) && !dangerousMob && !soldier) return false;
        return switch (territories.access(territory.realmId(), actor, territory.id())) {
            case UNAUTHORIZED, ENEMY -> true;
            case MEMBER, APPROVED, TEMPORARY -> false;
        };
    }

    private boolean shouldOpenForApproach(ServerLevel level, GateData.Entry gate, Territory owner) {
        var arriving = new ArrayList<LivingEntity>();
        level.getEntities(EntityTypeTest.forClass(LivingEntity.class), gate.shape.opening().inflate(2.0, 0.0, 2.0),
                entity -> entity.isAlive() && !entity.isSpectator() && !guardPosts.containsKey(entity.getUUID())
                        && territories.mayOpenGate(entity, owner), arriving, 1);
        return !arriving.isEmpty();
    }

    private Gate view(ServerLevel level, GateData.Entry gate, Territory territory, long now) {
        Runtime status = runtime.get(gate);
        Capture capture = captures.get(gate);
        State state;
        if (!gate.shape.loaded(level)) state = State.UNLOADED;
        else if (!gate.shape.intact(level)) state = State.INVALID;
        else if (breachActive(gate, territory, now)) state = State.CAPTURED;
        else if (capture != null) state = State.CAPTURING;
        else if (gate.mode == Mode.LOCKDOWN || blocked(territory)) state = State.LOCKDOWN;
        else if (threatened(status, now)) state = State.ALERT;
        else if (gate.mode == Mode.OPEN || status.openUntil > now) state = State.OPEN;
        else state = State.CLOSED;
        return new Gate(gate.id, gate.name, gate.dimension, gate.shape, territory.id(), territory.realmId(),
                gate.naturalSite.isPresent(), gate.mode, state, gate.staff.stream().map(GateData.Staff::id).toList(),
                desiredStaff(gate), state == State.CAPTURED ? gate.breach.expires() - now
                : state == State.CAPTURING ? Math.max(0, capture.finishes() - now) : 0);
    }

    private Approach approach(ServerLevel level, GateData.Entry gate, UUID owner, BlockPos from) {
        var positive = gate.shape.alongX() ? Direction.SOUTH : Direction.EAST;
        int offset = gate.shape.signedOffset(from, positive);
        Direction side = offset < 0 ? positive.getOpposite() : positive;
        int exit = findExit(level, gate, owner, side);
        if (exit > 0) return new Approach(side, exit + 1);
        if (offset != 0) return null;
        side = side.getOpposite();
        exit = findExit(level, gate, owner, side);
        return exit > 0 ? new Approach(side, exit + 1) : null;
    }

    private int findExit(ServerLevel level, GateData.Entry gate, UUID owner, Direction outward) {
        var base = territories.at(level, gate.shape.center()).orElse(null);
        if (base == null || !base.realmId().equals(owner)) return -1;
        for (int step = 1; step < GateShape.MAX_APPROACH; step++) {
            BlockPos point = gate.shape.center().relative(outward, step);
            var at = territories.at(level, point).orElse(null);
            if (at == null) return step;
            if (!at.id().equals(base.id())) return -1;
        }
        return -1;
    }

    private static Direction approachSide(GateShape shape, BlockPos position) {
        Direction positive = shape.alongX() ? Direction.SOUTH : Direction.EAST;
        int offset = shape.signedOffset(position, positive);
        return offset == 0 ? null : offset > 0 ? positive : positive.getOpposite();
    }

    private boolean breachActive(GateData.Entry gate, Territory territory, long now) {
        return gate.breach != null && now < gate.breach.expires()
                && gate.breach.defender().equals(territory.realmId())
                && gate.breach.territory().equals(territory.id())
                && atWar(gate.breach.attacker(), territory.realmId());
    }

    private static boolean blocked(Territory territory) {
        return territory.status() == TerritoryStatus.BLOCKADE;
    }

    private static boolean threatened(Runtime status, long now) {
        return status.alertUntil > now;
    }

    private boolean alertCloses(Runtime status, long now) {
        return options.get().closeWhenThreatened() && threatened(status, now);
    }

    private boolean sameRealm(Entity entity, UUID realm) {
        return territories.realmOf(entity).filter(realm::equals).isPresent();
    }

    private boolean atWar(UUID attacker, UUID defender) {
        var first = kingdoms.realm(attacker).orElse(null);
        var second = kingdoms.realm(defender).orElse(null);
        return first != null && second != null && kingdoms.atWar(first.id(), second.id());
    }

    private GateData.Entry requireGate(ServerPlayer against, UUID id) {
        var gate = data.gates.get(id);
        if (gate == null || !gate.dimension.equals(against.level().dimension().identifier())
                || !close(against, gate.shape.center(), MANAGEMENT_RANGE)) {
            throw new IllegalArgumentException("Choose a gate in reach in your current dimension.");
        }
        return gate;
    }

    private Territory managedTerritory(ServerPlayer actor, GateData.Entry gate) {
        Territory territory = territories.at(actor.level(), gate.shape.center()).orElseThrow(GateService::unclaimed);
        requireManage(actor, territory);
        return territory;
    }

    private void requireManage(ServerPlayer actor, Territory territory) {
        if (!territories.may(actor.getUUID(), territory, Permission.MANAGE_GATES)) {
            throw new IllegalStateException("You need delegated gate management permission here.");
        }
    }

    private void requirePhysical(ServerLevel level, GateShape shape, Territory owner) {
        if (!shape.intact(level)) {
            throw new IllegalArgumentException("Select 3–11 aligned, supported fence gates with a clear three-block opening.");
        }
        if (intersects(level, shape)) throw new IllegalArgumentException("This opening already contains a registered gate.");
        for (int index = 0; index < shape.width(); index++) {
            for (int y = 0; y < shape.height(); y++) {
                var at = territories.at(level, shape.at(index).above(y)).orElse(null);
                if (at == null || !owner.realmId().equals(at.realmId())) throw unclaimed();
            }
        }
    }

    private GateData.Entry add(GateData.Entry gate) {
        if (data.gates.size() >= GateData.MAX_GATES) throw new IllegalStateException("This world reached its gate limit.");
        data.gates.put(gate.id, gate);
        index(gate);
        data.setDirty();
        return gate;
    }

    private void index(GateData.Entry gate) {
        queue.add(gate);
        runtime.put(gate, new Runtime());
        for (var staff : gate.staff) guardPosts.putIfAbsent(staff.id(), gate);
        cells(gate, key -> nearby.computeIfAbsent(key, ignored -> new ArrayList<>()).add(gate));
    }

    private static void cells(GateData.Entry gate, java.util.function.Consumer<Chunk> consumer) {
        var lower = gate.shape.base().offset(-GateShape.MAX_APPROACH - 3, 0, -GateShape.MAX_APPROACH - 3);
        var upper = gate.shape.end().offset(GateShape.MAX_APPROACH + 3, 0, GateShape.MAX_APPROACH + 3);
        for (int x = lower.getX() >> 4; x <= upper.getX() >> 4; x++) {
            for (int z = lower.getZ() >> 4; z <= upper.getZ() >> 4; z++) {
                consumer.accept(new Chunk(gate.dimension, x, z));
            }
        }
    }

    private boolean intersects(ServerLevel level, GateShape opening) {
        return candidates(level, opening.center()).stream()
                .anyMatch(other -> other.shape.opening().intersects(opening.opening()));
    }

    private GateData.Entry atBlock(ServerLevel level, BlockPos pos) {
        for (var gate : candidates(level, pos)) if (gate.shape.containsBlock(pos)) return gate;
        return null;
    }

    private List<GateData.Entry> candidates(ServerLevel level, BlockPos at) {
        return nearby.getOrDefault(new Chunk(level.dimension().identifier(), at.getX() >> 4, at.getZ() >> 4), List.of());
    }

    private ServerLevel level(Identifier dimension) {
        return server.getLevel(ResourceKey.create(Registries.DIMENSION, dimension));
    }

    private long clock() {
        return server.overworld().getGameTime();
    }

    private static boolean close(Entity entity, BlockPos position, int range) {
        return entity.distanceToSqr(Vec3.atCenterOf(position)) <= range * range;
    }

    private static boolean active(ServerLevel level, BlockPos position, int range) {
        return level.players().stream().anyMatch(player -> close(player, position, range) && player.isAlive());
    }

    private static boolean canCapture(ServerPlayer player) {
        return player.isAlive() && !player.isSpectator() && !player.isCreative();
    }

    private static IllegalStateException unclaimed() {
        return new IllegalStateException("The whole gate opening must be on the same claimed territory.");
    }

    private static String requireName(String value) {
        String name = value.strip();
        if (name.isEmpty() || name.codePointCount(0, name.length()) > 48
                || name.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Use a gate name of 1–48 printable characters.");
        }
        return name;
    }

    private static void message(ServerPlayer player, String message) {
        player.sendSystemMessage(Component.translatable("kingdomsofmc.gate." + message), true);
    }
}
