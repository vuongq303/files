package dev.kingdomsofmc.fabric.territory.gate;

import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.fabric.medieval.settlement.SettlementService;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.fabric.territory.Territory;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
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
import net.minecraft.world.phys.AABB;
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

/** Authoritative management for loaded fence gate rows and bounded passages through a defended border. */
public final class GateService {
    public static final String NATURAL_MARKER = "kingdomsofmc.medieval_station.gate";
    private static final int MAX_CAPTURES = 32;
    private static final int MAX_ASSAULT_ADMISSIONS = 1024;
    private static final int CONTEST_RADIUS = 8;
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

    public record AnnexationProgress(BlockPos objective, long holdTicksRemaining, long accessTicksRemaining) {
        public boolean ready() { return holdTicksRemaining == 0 && accessTicksRemaining > 0; }
    }

    private record Chunk(Identifier dimension, int x, int z) {}

    private record Approach(Direction outward, int length) {}

    private record Capture(UUID player, UUID attacker, UUID defender, UUID territory, Approach approach, long finishes) {}

    private record Admission(GateData.Entry gate, GateData.Lane lane) {}

    private record Annexation(GateData.Entry gate, GateData.Lane lane, TerritoryBounds initialBounds,
                              BlockPos objective, long readyAt) {}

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
    private final Map<UUID, Admission> admissions = new HashMap<>();
    private final Map<UUID, Annexation> annexations = new LinkedHashMap<>();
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
        if (laneActive(gate, territory, clock())) throw new IllegalStateException("This gate is under active siege control.");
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
        if (laneActive(gate, territory, clock())) throw new IllegalStateException("This gate is under active siege control.");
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
        admissions.values().removeIf(admission -> admission.gate() == gate);
        annexations.values().removeIf(annexation -> annexation.gate() == gate);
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
            message(actor, "Gate invalid or outside your reach.");
            return true;
        }
        var status = runtime.get(gate);
        if (gate.mode == Mode.LOCKDOWN || blocked(territory) || alertCloses(status, now)) {
            message(actor, "This gate is closed under alert or lockdown.");
        } else if (laneActive(gate, territory, now)) {
            message(actor, "This gate is under siege control.");
        } else if (territories.mayEnterAtGate(actor, territory, gate.id, gate.shape.center())) {
            status.openUntil = now + 60;
            gate.shape.setOpen(level, true);
        } else {
            status.alertUntil = Math.max(status.alertUntil, now + 20);
            message(actor, "Gate access denied. Use a valid realm badge or visitor permit.");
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
        if (!canCapture(actor) || laneActive(gate, territory, clock()) || !gate.shape.intact(level)) {
            throw new IllegalStateException("A loaded, intact gate and an active Survival or Adventure attacker are required.");
        }
        var approach = approach(level, gate, territory.realmId(), actor.blockPosition());
        if (approach == null || !holdsApproach(actor, gate, approach)) {
            throw new IllegalStateException("Stand on the gate's outside approach, level with its opening.");
        }
        if (captures.size() >= MAX_CAPTURES || captures.containsKey(gate)
                || captures.values().stream().anyMatch(capture -> capture.player.equals(actor.getUUID()))) {
            throw new IllegalStateException("An attacker is already holding a gate or the active siege limit was reached.");
        }
        long finish = clock() + options.get().captureSeconds() * 20L;
        captures.put(gate, new Capture(actor.getUUID(), attacker, territory.realmId(), territory.id(), approach, finish));
        message(actor, "Hold your position on the outside gate approach until capture finishes.");
    }

    public Optional<BlockPos> annexationObjective(ServerPlayer actor, UUID gateId) {
        var gate = data.gates.get(gateId);
        if (gate == null || !gate.dimension.equals(actor.level().dimension().identifier()) || gate.naturalSite.isPresent()) {
            return Optional.empty();
        }
        var territory = territories.at(actor.level(), gate.shape.center()).orElse(null);
        if (territory == null || territory.legacy() || !laneActive(gate, territory, clock())
                || !sameRealm(actor, gate.lane.attacker())) return Optional.empty();
        return objective(actor.level(), gate, territory, gate.lane);
    }

    public Optional<AnnexationProgress> annexationProgress(ServerPlayer actor, UUID gateId) {
        var hold = annexations.get(actor.getUUID());
        if (hold == null || !hold.gate().id.equals(gateId)) return Optional.empty();
        long now = clock();
        return Optional.of(new AnnexationProgress(hold.objective(), Math.max(0, hold.readyAt() - now),
                Math.max(0, hold.lane().expires() - now)));
    }

    public void beginAnnexation(ServerPlayer actor, UUID gateId) {
        var gate = requireGate(actor, gateId);
        var point = annexationObjective(actor, gateId).orElseThrow(() ->
                new IllegalStateException("Capture and pass through an intact gate of an exact player territory first."));
        var territory = territories.at(actor.level(), point).orElseThrow(GateService::unclaimed);
        if (annexations.containsKey(actor.getUUID()) || annexations.values().stream()
                .anyMatch(hold -> hold.lane().territory().equals(territory.id()))) {
            throw new IllegalStateException("An annexation hold is already active for this territory or attacker.");
        }
        if (annexations.size() >= MAX_CAPTURES) throw new IllegalStateException("The active annexation limit was reached.");
        long now = clock();
        long duration = Math.min(Kingdoms.CAPTURE_TICKS, options.get().accessSeconds() * 10L);
        var hold = new Annexation(gate, gate.lane, territory.bounds(), point, now + duration);
        String blocked = annexationBlocker(actor, hold, now);
        if (blocked != null) throw new IllegalStateException(blocked);
        if (hold.lane().expires() - hold.readyAt() < 40) {
            throw new IllegalStateException("Too little time remains on this gate's siege access to annex the territory.");
        }
        annexations.put(actor.getUUID(), hold);
        message(actor, "Hold the inner gate objective, then confirm annexation before siege access expires.");
    }

    /** Final explicit confirmation after holding the objective, with all authority revalidated. */
    public Territory finishAnnexation(ServerPlayer actor, UUID gateId) {
        var hold = annexations.get(actor.getUUID());
        if (hold == null || !hold.gate().id.equals(gateId)) throw new IllegalStateException("Start the annexation hold first.");
        long now = clock();
        String blocked = annexationBlocker(actor, hold, now);
        if (blocked != null) {
            annexations.remove(actor.getUUID());
            throw new IllegalStateException(blocked);
        }
        if (now < hold.readyAt()) throw new IllegalStateException("Keep holding the inner gate objective until the timer finishes.");
        var territory = territories.annexVerified(hold.lane().attacker(), hold.lane().territory());
        var gate = hold.gate();
        gate.lane = null;
        gate.mode = Mode.CLOSED;
        runtime.get(gate).openUntil = 0;
        admissions.values().removeIf(admission -> admission.gate() == gate);
        annexations.remove(actor.getUUID());
        gate.shape.setOpen(actor.level(), false);
        data.setDirty();
        return territory;
    }

    /** Boundary movement calls this after ordinary membership/coverage has denied the path. */
    public boolean gateTransit(ServerLevel level, Entity actor, BlockPos origin, BlockPos destination,
                               Territory target) {
        if (actor.level() != level || !target.bounds().contains(destination) || origin.distSqr(destination) > 4L) {
            return false;
        }
        long now = clock();
        if (admittedInside(level, actor, origin, destination, target, now)) return true;
        for (var gate : candidates(level, destination)) {
            var owner = territories.at(level, gate.shape.center()).orElse(null);
            if (owner == null || !inScope(level, gate, owner.id(), owner.realmId(), target, destination)) continue;
            if (laneActive(gate, owner, now)) {
                GateData.Lane lane = gate.lane;
                if (sameRealm(actor, lane.attacker()) && fits(gate, lane, origin, destination)
                        && gate.shape.setOpen(level, true)) {
                    if (gate.shape.signedOffset(origin, lane.outward()) > 0
                            && gate.shape.signedOffset(destination, lane.outward()) <= 0
                            && (admissions.size() < MAX_ASSAULT_ADMISSIONS || admissions.containsKey(actor.getUUID()))) {
                        admissions.put(actor.getUUID(), new Admission(gate, lane));
                    }
                    return true;
                }
                continue;
            }
            Runtime state = runtime.get(gate);
            if (gate.mode == Mode.LOCKDOWN || blocked(owner) || alertCloses(state, now)
                    || !territories.mayEnterAtGate(actor, owner, gate.id, gate.shape.center())) continue;
            Approach approach = approach(level, gate, owner.realmId(), origin);
            if (approach == null || !inPassage(gate, approach, origin, destination)
                    || !gate.shape.setOpen(level, true)) continue;
            state.openUntil = now + 60;
            int before = gate.shape.signedOffset(origin, approach.outward);
            int after = gate.shape.signedOffset(destination, approach.outward);
            if (before > 0 && after <= 0 && owner.id().equals(target.id())) {
                return territories.admitAtGate(actor, target, gate.id, destination);
            }
            if (before > 0 && after > 0) return true;
        }
        return false;
    }

    /** A siege grants combat strictly within the same physical lane. Asset permissions stay independent. */
    public boolean gateCombat(ServerLevel level, Entity attacker, BlockPos defendedPosition, Territory target) {
        if (attacker.level() != level || !target.bounds().contains(defendedPosition)) return false;
        long now = clock();
        for (var gate : candidates(level, defendedPosition)) {
            var owner = territories.at(level, gate.shape.center()).orElse(null);
            if (owner != null && inScope(level, gate, owner.id(), owner.realmId(), target, defendedPosition)
                    && laneActive(gate, owner, now)
                    && sameRealm(attacker, gate.lane.attacker()) && gate.shape.intact(level)
                    && fits(gate, gate.lane, attacker.blockPosition(), defendedPosition)) return true;
        }
        return false;
    }

    /** Interior siege combat after gate passage applies to actual defenders, including the sovereign king. */
    public boolean gateCombat(ServerLevel level, Entity attacker, Entity victim, Territory target) {
        return victim.level() == level && sameRealm(victim, target.realmId()) && defendingUnit(victim, target.realmId())
                && (gateCombat(level, attacker, victim.blockPosition(), target)
                || admittedInside(level, attacker, attacker.blockPosition(), victim.blockPosition(), target, clock()));
    }

    private boolean admittedInside(ServerLevel level, Entity actor, BlockPos origin, BlockPos destination,
                                   Territory target, long now) {
        var admission = admissions.get(actor.getUUID());
        if (admission == null || actor.level() != level || admission.gate().lane != admission.lane()
                || !admission.gate().dimension.equals(level.dimension().identifier())
                || !sameRealm(actor, admission.lane().attacker())) {
            return false;
        }
        var gate = admission.gate();
        var lane = admission.lane();
        var base = territories.at(level, gate.shape.center()).orElse(null);
        return base != null && laneActive(gate, base, now)
                && inScope(level, gate, lane.territory(), lane.defender(), target, destination)
                && isInScope(level, gate, lane, actor.blockPosition()) && isInScope(level, gate, lane, origin);
    }

    private boolean isInScope(ServerLevel level, GateData.Entry gate, GateData.Lane lane, BlockPos position) {
        var territory = territories.at(level, position).orElse(null);
        return territory != null && inScope(level, gate, lane.territory(), lane.defender(), territory, position);
    }

    private boolean inScope(ServerLevel level, GateData.Entry gate, UUID territoryId, UUID defender,
                            Territory other, BlockPos position) {
        return other.realmId().equals(defender) && (other.id().equals(territoryId) || other.legacy()
                && gate.naturalSite.filter(site -> settlements.isSettlementLand(site, level, position)).isPresent());
    }

    private boolean defendingUnit(Entity victim, UUID realm) {
        if (victim instanceof ServerPlayer player) {
            return territories.mayRealm(player.getUUID(), realm, Permission.COMMAND_ARMY);
        }
        if (settlements.npcIdentity(victim).filter(identity -> identity.rank().isAtLeast(Rank.SILVER)).isPresent()) {
            return true;
        }
        return victim instanceof Villager villager && (guardPosts.containsKey(villager.getUUID())
                || roster.find(villager.getUUID()).filter(profile -> profile.role().military()).isPresent());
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
        admissions.remove(entity.getUUID());
        annexations.remove(entity.getUUID());
    }

    public void onDeath(LivingEntity entity) {
        admissions.remove(entity.getUUID());
        annexations.remove(entity.getUUID());
        var gate = guardPosts.remove(entity.getUUID());
        if (gate != null) {
            gate.staff.removeIf(staff -> staff.id().equals(entity.getUUID()));
            data.setDirty();
        }
    }

    public void tick(long now) {
        finishCaptures(now);
        tickAnnexations(now);
        if (now % 20 == 0) {
            discoverNatural();
            admissions.values().removeIf(admission -> admission.gate().lane != admission.lane()
                    || admission.lane().expires() <= now);
        }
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
            if (gate.lane != null) {
                gate.lane = null;
                data.setDirty();
            }
            return;
        }
        var status = runtime.get(gate);
        if (gate.lane != null && !laneActive(gate, territory, now)) {
            gate.lane = null;
            data.setDirty();
        }
        if (gate.lane != null) {
            gate.shape.setOpen(level, true);
            return;
        }
        GateOptions config = options.get();
        if (now >= status.nextStaffCheck) {
            status.nextStaffCheck = now + 80;
            refreshStaff(level, gate, territory.realmId());
            if (gate.initialStaff < config.guardsPerGate() && gate.naturalSite.isPresent() && !blocked(territory)
                    && territory.status() != TerritoryStatus.WAR && territory.status() != TerritoryStatus.SIEGE) {
                seedNaturalStaff(level, gate, territory, config.guardsPerGate());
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
                    || !atWar(capture.attacker(), capture.defender()) || !holdsApproach(player, gate, capture.approach())) {
                if (player != null) message(player, "Gate capture interrupted.");
                it.remove();
                continue;
            }
            if (now < capture.finishes()) continue;
            it.remove();
            if (!capture.approach().equals(approach(level, gate, capture.defender(), player.blockPosition()))
                    || !gate.shape.setOpen(level, true)) {
                message(player, "Gate capture interrupted. Repair or clear the opening.");
                continue;
            }
            gate.lane = new GateData.Lane(capture.attacker(), capture.defender(), capture.territory(), capture.approach().outward(),
                    capture.approach().length(), now + options.get().accessSeconds() * 20L);
            data.setDirty();
            message(player, "Gate captured. Your realm has temporary access through this opening.");
        }
    }

    private void tickAnnexations(long now) {
        for (Iterator<Map.Entry<UUID, Annexation>> it = annexations.entrySet().iterator(); it.hasNext();) {
            var entry = it.next();
            var player = server.getPlayerList().getPlayer(entry.getKey());
            String blocked = player == null ? "Annexation canceled." : annexationBlocker(player, entry.getValue(), now);
            if (blocked != null) {
                it.remove();
                if (player != null) message(player, blocked);
            } else if (entry.getValue().readyAt() == now) {
                message(player, "The inner gate objective is secure. Confirm annexation before access expires.");
            }
        }
    }

    private String annexationBlocker(ServerPlayer player, Annexation hold, long now) {
        ServerLevel level = player.level();
        var gate = hold.gate();
        var lane = hold.lane();
        var territory = territories.at(level, gate.shape.center()).orElse(null);
        var admission = admissions.get(player.getUUID());
        if (!canCapture(player) || !gate.dimension.equals(level.dimension().identifier()) || gate.lane != lane
                || territory == null || territory.legacy() || !territory.bounds().equals(hold.initialBounds())
                || !laneActive(gate, territory, now) || admission == null || admission.gate() != gate
                || admission.lane() != lane || !sameRealm(player, lane.attacker())
                || !territories.mayRealm(player.getUUID(), lane.attacker(), Permission.COMMAND_ARMY)
                || !territories.mayRealm(player.getUUID(), lane.attacker(), Permission.MANAGE_TERRITORY)) {
            return "Annexation requires the same active gate capture, lawful passage and granted military and territory authority.";
        }
        var actorLand = territories.at(level, player.blockPosition()).orElse(null);
        if (actorLand == null || !actorLand.id().equals(territory.id()) || !close(player, hold.objective(), 3)
                || gate.shape.signedOffset(player.blockPosition(), lane.outward()) >= 0
                || !gate.shape.intact(level) || !objective(level, gate, territory, lane).filter(hold.objective()::equals).isPresent()) {
            return "Stay on the loaded inner gate objective throughout the annexation hold.";
        }
        var blockers = new ArrayList<LivingEntity>();
        level.getEntities(EntityTypeTest.forClass(LivingEntity.class), new AABB(hold.objective()).inflate(CONTEST_RADIUS),
                entity -> entity != player && entity.isAlive() && !entity.isSpectator()
                        && close(entity, hold.objective(), CONTEST_RADIUS)
                        && contestedBy(entity, lane), blockers, 1);
        return blockers.isEmpty() ? null : "A hostile defender contests the annexation objective.";
    }

    private Optional<BlockPos> objective(ServerLevel level, GateData.Entry gate, Territory territory, GateData.Lane lane) {
        for (int depth = 2; depth >= 1; depth--) {
            var point = gate.shape.center().relative(lane.outward().getOpposite(), depth);
            if (!GateShape.loaded(level, point) || !territory.bounds().contains(point)
                    || !level.getBlockState(point.below()).isFaceSturdy(level, point.below(), Direction.UP)
                    || !level.getBlockState(point).getCollisionShape(level, point).isEmpty()
                    || !level.getBlockState(point.above()).getCollisionShape(level, point.above()).isEmpty()) continue;
            return Optional.of(point);
        }
        return Optional.empty();
    }

    private boolean contestedBy(LivingEntity entity, GateData.Lane lane) {
        if (entity instanceof ServerPlayer player) {
            return canCapture(player) && territories.realmOf(player)
                    .filter(realm -> realm.equals(lane.defender()) || atWar(lane.attacker(), realm)).isPresent();
        }
        return sameRealm(entity, lane.defender()) && defendingUnit(entity, lane.defender());
    }

    private void discoverNatural() {
        for (Marker marker : markers.values().stream().limit(8).toList()) {
            UUID markerId = marker.getUUID();
            markers.remove(markerId);
            if (!marker.isAlive() || !(marker.level() instanceof ServerLevel level)) continue;
            var center = marker.blockPosition().south(2);
            var shape = new GateShape(center.west(2), true, 5, 3);
            UUID id = UUID.nameUUIDFromBytes(("native_gate:" + level.dimension().identifier() + ":"
                    + center.asLong()).getBytes(StandardCharsets.UTF_8));
            if (data.gates.containsKey(id)) continue;
            if (!shape.loaded(level)) {
                markers.put(markerId, marker);
                continue;
            }
            var site = settlements.settlementAt(level, center)
                    .filter(summary -> summary.center().south(27).equals(center)).orElse(null);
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
        for (UUID id : settlements.ensureGateGuards(level, naturalId, count)) {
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
        BlockPos post = guardPost(level, gate, gate.staff.size());
        var staff = new GateData.Staff(guard.getUUID(), post, Optional.ofNullable(VillageDefense.assignment(guard)));
        gate.staff.add(staff);
        guardPosts.put(guard.getUUID(), gate);
        syncGuard(level, gate, guard, realm);
        data.setDirty();
    }

    private void unassign(ServerLevel level, GateData.Entry gate, GateData.Staff staff) {
        if (level.getEntity(staff.id()) instanceof Villager guard) {
            VillageDefense.clearAssignment(guard);
            staff.previous().ifPresent(previous -> {
                if (previous.role().military()) {
                    VillageDefense.assignGuard(guard, previous.settlement(), previous.role(),
                            previous.station(), previous.patrol());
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
        if (gate.naturalSite.isPresent()) normal = Direction.NORTH;
        else {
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
                        && hostile(entity, territory.realmId()), threats, 8);
        return threats.stream().min(Comparator.comparingDouble(entity -> entity.distanceToSqr(
                Vec3.atCenterOf(gate.shape.center())))).orElse(null);
    }

    private boolean hostile(LivingEntity actor, UUID defender) {
        if (actor instanceof ServerPlayer player && player.isCreative()) return false;
        if (sameRealm(actor, defender)) return false;
        if (actor instanceof Enemy && !(actor instanceof NeutralMob)) return true;
        return territories.realmOf(actor).filter(realm -> atWar(realm, defender)).isPresent();
    }

    private boolean shouldOpenForApproach(ServerLevel level, GateData.Entry gate, Territory owner) {
        var arriving = new ArrayList<LivingEntity>();
        level.getEntities(EntityTypeTest.forClass(LivingEntity.class), gate.shape.opening().inflate(2.0, 0.0, 2.0),
                entity -> entity.isAlive() && !entity.isSpectator() && !guardPosts.containsKey(entity.getUUID())
                        && territories.mayEnterAtGate(entity, owner, gate.id, gate.shape.center()), arriving, 1);
        return !arriving.isEmpty();
    }

    private Gate view(ServerLevel level, GateData.Entry gate, Territory territory, long now) {
        Runtime status = runtime.get(gate);
        Capture capture = captures.get(gate);
        State state;
        if (!gate.shape.loaded(level)) state = State.UNLOADED;
        else if (!gate.shape.intact(level)) state = State.INVALID;
        else if (laneActive(gate, territory, now)) state = State.CAPTURED;
        else if (capture != null) state = State.CAPTURING;
        else if (gate.mode == Mode.LOCKDOWN || blocked(territory)) state = State.LOCKDOWN;
        else if (threatened(status, now)) state = State.ALERT;
        else if (gate.mode == Mode.OPEN || status.openUntil > now) state = State.OPEN;
        else state = State.CLOSED;
        return new Gate(gate.id, gate.name, gate.dimension, gate.shape, territory.id(), territory.realmId(),
                gate.naturalSite.isPresent(), gate.mode, state, gate.staff.stream().map(GateData.Staff::id).toList(),
                options.get().guardsPerGate(), state == State.CAPTURED ? gate.lane.expires() - now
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
            if (!inScope(level, gate, base.id(), owner, at, point)) return -1;
        }
        return -1;
    }

    private static boolean holdsApproach(ServerPlayer player, GateData.Entry gate, Approach approach) {
        BlockPos pos = player.blockPosition();
        int step = gate.shape.signedOffset(pos, approach.outward());
        return gate.shape.inLane(pos, approach.outward(), approach.length())
                && step >= Math.max(1, approach.length() - 2);
    }

    private static boolean fits(GateData.Entry gate, GateData.Lane lane, BlockPos one, BlockPos two) {
        return gate.shape.inLane(one, lane.outward(), lane.approach())
                && gate.shape.inLane(two, lane.outward(), lane.approach());
    }

    private static boolean inPassage(GateData.Entry gate, Approach approach, BlockPos one, BlockPos two) {
        return gate.shape.inLane(one, approach.outward(), approach.length())
                && gate.shape.inLane(two, approach.outward(), approach.length());
    }

    private boolean laneActive(GateData.Entry gate, Territory territory, long now) {
        return gate.lane != null && now < gate.lane.expires() && gate.lane.outward().getAxis() == gate.shape.normal()
                && gate.lane.defender().equals(territory.realmId())
                && gate.lane.territory().equals(territory.id())
                && atWar(gate.lane.attacker(), territory.realmId());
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
        player.sendSystemMessage(Component.literal(message), true);
    }
}
