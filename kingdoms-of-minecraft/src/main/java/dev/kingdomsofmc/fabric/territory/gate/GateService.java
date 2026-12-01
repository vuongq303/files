package dev.kingdomsofmc.fabric.territory.gate;

import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.fabric.medieval.world.CityFortifications;
import dev.kingdomsofmc.fabric.medieval.settlement.SettlementService;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.Territory;
import dev.kingdomsofmc.fabric.territory.TerritoryService;
import dev.kingdomsofmc.fabric.territory.TerritoryStatus;
import dev.kingdomsofmc.fabric.undead.ZombieCycle;
import dev.kingdomsofmc.simulation.NpcRoster;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.Vec3;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

/** Manages synchronized fence gate rows, portcullises and their guard posts. */
public final class GateService {
    public static final String NATURAL_MARKER = "kingdomsofmc.medieval_station.gate";
    private static final String CITY_GATE_MARKER = NATURAL_MARKER + ".city";
    private static final String CITY_GATE_ALONG_Z = NATURAL_MARKER + ".along_z";
    private static final int MAX_UPDATES_PER_TICK = 12;
    private static final int MAX_MOVEMENTS_PER_TICK = 8;
    private static final int LIFT_STEP_TICKS = 4;
    private static final int LARGE_ALERT_HOLD = 160;
    private static final int DAYLIGHT_STABLE_TICKS = 20;
    private static final int INTERACT_RANGE = 8;
    private static final int MANAGEMENT_RANGE = 36;
    public static final String KIT_NAME = "kingdomsofmc.gate.kit_title";
    public static final String LARGE_NAME = "item.kingdomsofmc.large_gate_kit";
    private static Function<MinecraftServer, GateService> getService = ignored -> null;

    public enum Mode implements StringRepresentable {
        CLOSED, OPEN, LOCKDOWN, AUTO;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public enum State { CLOSED, OPEN, ALERT, LOCKDOWN, INVALID, UNLOADED, OPENING, CLOSING }


    public record Gate(UUID id, String name, Identifier dimension, GateShape shape, UUID territoryId, UUID realmId,
                       boolean natural, Mode mode, State state, List<UUID> guards, int requiredGuards,
                       boolean multiblock, boolean large, int lift) {}


    private record Chunk(Identifier dimension, int x, int z) {}

    private record Cell(Identifier dimension, long position) {}

    private record TerritoryKey(Identifier dimension, UUID id, boolean legacy) {}

    private record Approach(Direction outward, int length) {}


    private static final class Runtime {
        long openUntil;
        long alertUntil;
        long nextStaffCheck;
        long nextThreatScan;
        long manualCloseUntil;
        long nextLift;
        long nextValidation;
        boolean clearance;
        boolean sampledDaylight;
        boolean observedDaylight;
        boolean heldDaylight;
        long daylightSince;
        long ownershipRevision = Long.MIN_VALUE;
        boolean claimed;
    }

    private final MinecraftServer server;
    private final Kingdoms kingdoms;
    private final NpcRoster roster;
    private final TerritoryService territories;
    private final SettlementService settlements;
    private final Supplier<GateOptions> options;
    private final GateData data;
    private final Map<Chunk, List<GateData.Entry>> nearby = new HashMap<>();
    private final Map<Cell, GateData.Entry> locked = new HashMap<>();
    private final Map<UUID, GateData.Entry> guardPosts = new HashMap<>();
    private final List<GateData.Entry> queue = new ArrayList<>();
    private final Map<GateData.Entry, Runtime> runtime = new IdentityHashMap<>();
    private final LinkedHashSet<GateData.Entry> moving = new LinkedHashSet<>();
    private final LinkedHashSet<GateData.Entry> recheck = new LinkedHashSet<>();
    private final Map<UUID, Marker> markers = new LinkedHashMap<>();
    private final Map<TerritoryKey, List<GateData.Entry>> scheduledByTerritory = new HashMap<>();
    private long territoryRevision = Long.MIN_VALUE;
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
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, generated) -> {
            var gates = active(level);
            if (gates != null) gates.chunkChanged(level, chunk.getPos(), true);
        });
        ServerChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> {
            var gates = active(level);
            if (gates != null) gates.chunkChanged(level, chunk.getPos(), false);
        });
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
        setOpen(level, gate, false);
        staffWithAvailableGuards(level, gate, territory, options.get().guardsPerGate());
        return view(level, gate, territory, clock());
    }

    /** Places a complete gate, consuming a kit only after success. */
    public Gate place(ServerPlayer actor, BlockPos ground, Direction facing) {
        return place(actor, ground, facing, false);
    }

    public Gate placeLarge(ServerPlayer actor, BlockPos ground, Direction facing) {
        return place(actor, ground, facing, true);
    }

    private Gate place(ServerPlayer actor, BlockPos ground, Direction facing, boolean large) {
        ServerLevel level = actor.level();
        if (!actor.isAlive() || actor.isSpectator() || !close(actor, ground, INTERACT_RANGE) || !facing.getAxis().isHorizontal()) {
            throw failure("outside_reach");
        }
        GateShape shape = GatePanel.above(ground, facing, large);
        Territory territory = territories.at(level, shape.center()).orElseThrow(GateService::unclaimed);
        requireManage(actor, territory);
        ItemStack kit = material(actor, large ? GateKit.LARGE_ITEM : GateKit.ITEM);
        if (kit.isEmpty()) throw failure("kit_unavailable");
        validateBuilding(actor, level, shape, territory, large);
        requireCapacity();
        var gate = new GateData.Entry(UUID.randomUUID(), large ? LARGE_NAME : KIT_NAME,
                level.dimension().identifier(), shape, Optional.empty(), large);
        gate.panel = true;
        if (!GatePanel.write(level, shape, false)) throw failure("kit_unavailable");
        add(gate);
        kit.consume(1, actor);
        staffWithAvailableGuards(level, gate, territory, options.get().guardsPerGate());
        message(actor, "kit_placed", title(gate));
        return view(level, gate, territory, clock());
    }

    public static Component title(Gate gate) {
        return title(gate.name());
    }

    private static Component title(GateData.Entry gate) {
        return title(gate.name);
    }

    private static Component title(String name) {
        return KIT_NAME.equals(name) || LARGE_NAME.equals(name) ? Component.translatable(name) : Component.literal(name);
    }

    public boolean interactivePanel(ServerLevel level, BlockPos pos) {
        var gate = locked.get(cell(level, pos));
        if (!hasClaim(level, gate) || !gate.panel) return false;
        if (gate.large) return onLargePanel(gate, pos);
        return pos.getY() >= gate.shape.base().getY()
                || gate.raised && gate.shape.center().below().equals(pos);
    }

    /** Raises the same alarm for an attack on a realm resident anywhere in this gate's territory. */
    public void onHostileAttack(ServerLevel level, Entity attacker, LivingEntity victim) {
        if (attacker == null || attacker == victim || attacker.level() != level || victim.level() != level
                || !attacker.isAlive() || attacker.isSpectator()
                || attacker instanceof ServerPlayer player && player.isCreative()) return;
        var territory = territories.at(level, victim.blockPosition()).orElse(null);
        if (territory == null || !territories.belongsTo(victim, territory)) return;
        UUID hostileRealm = territories.combatRealm(attacker);
        if (territories.sameCombatRealm(hostileRealm, territory.realmId())) return;
        if (!(attacker instanceof ServerPlayer) && !(attacker instanceof Enemy && !(attacker instanceof NeutralMob))
                && (hostileRealm == null || !territories.defendingUnit(attacker, hostileRealm)
                && !atWar(hostileRealm, territory.realmId()))) return;
        refreshTerritories();
        long now = clock();
        for (var gate : scheduledByTerritory.getOrDefault(territoryKey(level, territory), List.of())) {
            alertGate(level, gate, now);
        }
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

    /** Resolve a military destination to the interior of the existing physical gate. */
    public Optional<BlockPos> orderedGuardPost(ServerLevel level, UUID realm, BlockPos selected, int slot) {
        Vec3 target = Vec3.atCenterOf(selected);
        return candidates(level, selected).stream()
                .filter(gate -> !gate.retired && gate.shape.opening().distanceToSqr(target) <= 9
                        && territories.owns(level, gate.shape.center(), realm) && intact(level, gate))
                .min(Comparator.comparingDouble(gate -> gate.shape.opening().distanceToSqr(target)))
                .map(gate -> guardPost(level, gate, Math.floorMod(slot, 8)))
                .filter(post -> territories.owns(level, post, realm) && GateShape.loaded(level, post)
                        && level.getBlockState(post.below()).isFaceSturdy(level, post.below(), Direction.UP)
                        && level.getBlockState(post).getCollisionShape(level, post).isEmpty()
                        && level.getBlockState(post.above()).getCollisionShape(level, post.above()).isEmpty());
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
            if (site != null && site.realmId().equals(realm) && intact(level, gate)) {
                nearest = distance;
                best = site;
            }
        }
        return Optional.ofNullable(best);
    }

    public Optional<Gate> inspect(ServerPlayer actor, UUID id) {
        var gate = data.gates.get(id);
        if (gate == null || gate.retired || !gate.dimension.equals(actor.level().dimension().identifier())) return Optional.empty();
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

    public void automatic(ServerPlayer actor, UUID id) {
        setMode(actor, id, Mode.AUTO);
    }

    public void setMode(ServerPlayer actor, UUID id, Mode mode) {
        GateData.Entry gate = requireGate(actor, id);
        Territory territory = managedTerritory(actor, gate);
        ServerLevel level = actor.level();
        if (mode == Mode.AUTO && !gate.scheduled()) throw failure("kit_unavailable");
        if (!intact(level, gate)) throw failure("restore_opening");
        Runtime status = runtime.get(gate);
        if (mode == Mode.OPEN && (gate.scheduled() ? danger(territory, status, clock())
                : blocked(territory) || alertCloses(status, clock()))) {
            throw failure("hold_locked");
        }
        gate.mode = mode;
        status.openUntil = 0;
        status.manualCloseUntil = mode == Mode.CLOSED ? clock() + 60 : 0;
        data.setDirty();
        boolean open = gate.scheduled() ? scheduledOpen(level, gate, territory, clock()) && !ZombieCycle.isNight(level)
                : mode == Mode.OPEN;
        setOpen(level, gate, open);
    }

    public void remove(ServerPlayer actor, UUID id) {
        GateData.Entry gate = requireGate(actor, id);
        managedTerritory(actor, gate);
        if (gate.naturalSite.isPresent()) throw new IllegalStateException("A generated city gate is part of its settlement.");
        if (gate.panel && !gate.shape.loaded(actor.level())) throw failure("kit_unavailable");
        for (var staff : gate.staff) {
            if (!(actor.level().getEntity(staff.id()) instanceof Villager)) {
                throw new IllegalStateException("Load the assigned guards before removing the gate.");
            }
        }
        if (gate.panel) {
            if (!GatePanel.clear(actor.level(), gate)) throw failure("kit_unavailable");
        } else {
            setOpen(actor.level(), gate, false);
        }
        for (var staff : List.copyOf(gate.staff)) unassign(actor.level(), gate, staff);
        unlock(gate);
        data.gates.remove(gate.id);
        queue.remove(gate);
        moving.remove(gate);
        recheck.remove(gate);
        runtime.remove(gate);
        cells(gate, key -> {
            var entries = nearby.get(key);
            if (entries == null) return;
            entries.remove(gate);
            if (entries.isEmpty()) nearby.remove(key);
        });
        territoryRevision = Long.MIN_VALUE;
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
        return gate != null && !gate.retired && territories.at(level, gate.shape.center()).isPresent();
    }

    /** Intercept vanilla use only for a registered physical gate. */
    public boolean interact(ServerPlayer actor, BlockPos position) {
        var gate = atBlock(actor.level(), position);
        if (gate == null || gate.retired) return false;
        ServerLevel level = actor.level();
        var territory = territories.at(level, gate.shape.center()).orElse(null);
        if (territory == null) return false;
        long now = clock();
        if (!close(actor, position, INTERACT_RANGE) || !intact(level, gate)) {
            message(actor, "outside_reach");
            return true;
        }
        if (gate.large) {
            message(actor, territories.may(actor.getUUID(), territory, Permission.MANAGE_GATES)
                    ? "automatic_hint" : "permission_required");
            return true;
        }
        var status = runtime.get(gate);
        if (gate.scheduled() ? ZombieCycle.isNight(level) || !scheduledOpen(level, gate, territory, now)
                : gate.mode == Mode.LOCKDOWN || blocked(territory) || alertCloses(status, now)) {
            message(actor, "locked");
        } else if (territories.mayOpenGate(actor, territory)) {
            if (gate.panel && gate.raised && position.equals(gate.shape.center().below())
                    && territories.may(actor.getUUID(), territory, Permission.MANAGE_GATES)) {
                setMode(actor, gate.id, Mode.CLOSED);
            } else {
                status.openUntil = now + 60;
                setOpen(level, gate, true);
            }
        } else {
            status.alertUntil = Math.max(status.alertUntil, now + 20);
            message(actor, "permission_required");
        }
        return true;
    }

    /** Built gates accept direct use on their panel or the center of the threshold when raised. */
    public boolean interactPanel(ServerPlayer actor, BlockPos position) {
        var gate = locked.get(cell(actor.level(), position));
        if (gate == null || !gate.panel) return false;
        if (gate.large && !onLargePanel(gate, position)) return false;
        if (position.getY() < gate.shape.base().getY()
                && (!gate.raised || !gate.shape.center().below().equals(position) || !actor.isShiftKeyDown())) return false;
        return interact(actor, position);
    }

    public void discoverLoaded() {
        for (ServerLevel level : server.getAllLevels()) {
            var found = new ArrayList<Marker>();
            level.getEntities(EntityTypes.MARKER, marker -> marker.entityTags().contains(NATURAL_MARKER), found);
            for (Marker marker : found) onLoad(marker, level);
        }
    }

    public void onLoad(Entity entity, ServerLevel level) {
        if (entity instanceof Marker marker && marker.entityTags().contains(NATURAL_MARKER)) {
            if (!data.gates.containsKey(naturalGateId(level, naturalCenter(marker)))) {
                markers.putIfAbsent(marker.getUUID(), marker);
            }
        } else if (entity instanceof Villager guard) {
            var gate = guardPosts.get(guard.getUUID());
            if (gate != null && gate.dimension.equals(level.dimension().identifier())) {
                if (gate.retired) {
                    gate.staff.stream().filter(slot -> slot.id().equals(guard.getUUID())).findFirst()
                            .ifPresent(staff -> unassign(level, gate, staff));
                    return;
                }
                var owner = territories.at(level, gate.shape.center()).orElse(null);
                if (owner != null) syncGuard(level, gate, guard, owner.realmId());
            }
        }
    }

    public void onUnload(Entity entity, ServerLevel level) {
        if (entity instanceof Marker marker) markers.remove(marker.getUUID(), marker);
    }

    private void chunkChanged(ServerLevel level, ChunkPos chunk, boolean loaded) {
        var entries = nearby.getOrDefault(new Chunk(level.dimension().identifier(), chunk.x(), chunk.z()), List.of());
        for (var gate : entries) {
            if (!gate.scheduled() || gate.retired || !gate.shape.touches(chunk)) continue;
            var status = runtime.get(gate);
            status.sampledDaylight = false;
            status.nextValidation = 0;
            status.nextThreatScan = 0;
            status.nextLift = 0;
            moving.remove(gate);
            if (loaded) recheck.add(gate);
            else recheck.remove(gate);
        }
    }

    public void onDeath(LivingEntity entity) {
        var gate = guardPosts.remove(entity.getUUID());
        if (gate != null) {
            gate.staff.removeIf(staff -> staff.id().equals(entity.getUUID()));
            data.setDirty();
        }
    }

    public void tick(long now) {
        if (now % 20 == 0) {
            discoverNatural();
        }
        int refreshed = Math.min(recheck.size(), MAX_UPDATES_PER_TICK / 2);
        for (int index = 0; index < refreshed; index++) updateGate(recheck.removeFirst(), now);
        int budget = Math.min(queue.size(), MAX_UPDATES_PER_TICK - refreshed);
        for (int index = 0; index < budget; index++) {
            if (cursor >= queue.size()) cursor = 0;
            updateGate(queue.get(cursor++), now);
        }
        advanceLargeGates(now);
    }

    private void updateGate(GateData.Entry gate, long now) {
        var level = level(gate.dimension);
        if (level == null || gate.retired || !gate.shape.loaded(level)) return;
        var territory = territories.at(level, gate.shape.center()).orElse(null);
        if (territory != null) tickLoaded(level, gate, territory, now);
    }

    private void tickLoaded(ServerLevel level, GateData.Entry gate, Territory territory, long now) {
        var status = runtime.get(gate);
        if (!(gate.large ? verifyLarge(level, gate, status, now) : intact(level, gate))) return;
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
            if (gate.scheduled() || active(level, gate.shape.center(), 48)) {
                var threat = nearbyThreat(level, gate, territory, config.threatRadius());
                if (threat != null) {
                    if (gate.scheduled()) rememberAlert(gate, status, now);
                    else status.alertUntil = now + 100;
                    VillageDefense.raiseAlarm(level, territory.realmId(), threat);
                }
                if (!gate.scheduled() && gate.mode != Mode.LOCKDOWN && !blocked(territory) && !alertCloses(status, now)
                        && now >= status.manualCloseUntil
                        && shouldOpenForApproach(level, gate, territory)) status.openUntil = now + 35;
            }
        }
        if (gate.scheduled()) {
            boolean open = scheduledOpen(level, gate, territory, now);
            if (gate.large) requestLarge(gate, open);
            else setOpen(level, gate, open);
            return;
        }
        boolean open = gate.mode != Mode.LOCKDOWN && !blocked(territory)
                && (!config.closeWhenThreatened() || !threatened(status, now))
                && (gate.mode == Mode.OPEN || status.openUntil > now);
        setOpen(level, gate, open);
    }

    private void discoverNatural() {
        for (Marker marker : markers.values().stream().limit(8).toList()) {
            UUID markerId = marker.getUUID();
            markers.remove(markerId);
            if (!marker.isAlive() || !(marker.level() instanceof ServerLevel level)) continue;
            boolean city = marker.entityTags().contains(CITY_GATE_MARKER);
            boolean alongX = !city || !marker.entityTags().contains(CITY_GATE_ALONG_Z);
            boolean grand = city && marker.entityTags().contains(CityFortifications.GRAND_GATE_TAG);
            boolean large = city && marker.entityTags().contains(CityFortifications.PORTCULLIS_GATE_TAG);
            var center = naturalCenter(marker);
            int width = large ? GatePanel.LARGE_WIDTH : grand ? CityFortifications.GATE_WIDTH : 5;
            var shape = new GateShape(alongX ? center.west(width / 2) : center.north(width / 2),
                    alongX, width, large ? GatePanel.LARGE_HEIGHT : grand ? CityFortifications.GATE_CLEARANCE : 3);
            UUID id = naturalGateId(level, center);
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
            if (intersects(level, shape, large) || queue.size() >= GateData.MAX_GATES || data.gates.size() >= GateData.MAX_RECORDS) continue;
            var gate = new GateData.Entry(id, large ? LARGE_NAME : "City gate", level.dimension().identifier(),
                    shape, Optional.of(site.id()), large);
            if (large) {
                int observed = GatePanel.observedLift(level, shape);
                if (observed >= 0) {
                    gate.lift = observed;
                    gate.raised = observed == GatePanel.LIFT;
                    gate.targetRaised = gate.raised;
                } else if (!GatePanel.initializeNatural(level, shape)) {
                    markers.put(markerId, marker);
                    continue;
                }
            } else if (!shape.intact(level)) {
                markers.put(markerId, marker);
                continue;
            }
            add(gate);
        }
    }

    private static BlockPos naturalCenter(Marker marker) {
        return marker.entityTags().contains(CITY_GATE_MARKER) ? marker.blockPosition() : marker.blockPosition().south(2);
    }

    private static UUID naturalGateId(ServerLevel level, BlockPos center) {
        return UUID.nameUUIDFromBytes(("native_gate:" + level.dimension().identifier() + ":"
                + center.asLong()).getBytes(StandardCharsets.UTF_8));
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
        var staff = migrateStaff(level, gate, guard.getUUID());
        if (staff == null || !GateShape.loaded(level, staff.post())) return;
        var assigned = VillageDefense.assignment(guard);
        if (assigned == null || !assigned.settlement().equals(realm) || assigned.role() != VillageDefense.Role.GATE_GUARD
                || !assigned.station().equals(staff.post())) {
            VillageDefense.assignGuard(guard, realm, VillageDefense.Role.GATE_GUARD, staff.post(), List.of());
        }
    }

    private GateData.Staff migrateStaff(ServerLevel level, GateData.Entry gate, UUID guard) {
        for (int index = 0; index < gate.staff.size(); index++) {
            var saved = gate.staff.get(index);
            if (!saved.id().equals(guard)) continue;
            if (gate.naturalSite.isEmpty()) return saved;
            var site = gate.naturalSite.get();
            var post = settlements.migrateExteriorGatePost(level, site, guard, saved.post());
            var previous = saved.previous().map(prior -> {
                var position = settlements.migrateExteriorGatePost(level, site, guard, prior.station());
                return position.equals(prior.station()) ? prior : new VillageDefense.Assignment(
                        prior.settlement(), prior.role(), position, prior.patrol(), prior.kind());
            });
            if (post.equals(saved.post()) && previous.equals(saved.previous())) return saved;
            var migrated = new GateData.Staff(guard, post, previous);
            gate.staff.set(index, migrated);
            data.setDirty();
            return migrated;
        }
        return null;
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
        return gate.naturalSite.isPresent() && (gate.large || gate.shape.height() == CityFortifications.GATE_CLEARANCE);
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
                        && hostile(entity, territory, gate.scheduled()), threats, 8);
        return threats.stream().min(Comparator.comparingDouble(entity -> entity.distanceToSqr(
                Vec3.atCenterOf(gate.shape.center())))).orElse(null);
    }

    private boolean hostile(LivingEntity actor, Territory territory, boolean scheduled) {
        if (actor instanceof ServerPlayer player && player.isCreative()) return false;
        boolean dangerousMob = actor instanceof Enemy && !(actor instanceof NeutralMob);
        boolean soldier = territories.realmOf(actor).filter(realm -> territories.defendingUnit(actor, realm)).isPresent();
        if (!(actor instanceof ServerPlayer) && !dangerousMob && !soldier) return false;
        return switch (territories.access(territory.realmId(), actor, territory.id())) {
            case UNAUTHORIZED -> !scheduled || dangerousMob;
            case ENEMY -> true;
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
        State state;
        if (!gate.shape.loaded(level)) state = State.UNLOADED;
        else if (!intact(level, gate)) state = State.INVALID;
        else if (gate.moving()) state = gate.targetRaised ? State.OPENING : State.CLOSING;
        else if (gate.mode == Mode.LOCKDOWN || blocked(territory)) state = State.LOCKDOWN;
        else if (threatened(status, now)) state = State.ALERT;
        else if (gate.panel ? gate.raised : gate.shape.open(level)) state = State.OPEN;
        else state = State.CLOSED;
        return new Gate(gate.id, gate.name, gate.dimension, gate.shape, territory.id(), territory.realmId(),
                gate.naturalSite.isPresent(), gate.mode, state, gate.staff.stream().map(GateData.Staff::id).toList(),
                desiredStaff(gate), gate.panel, gate.large, gate.lift);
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
        if (gate == null || gate.retired || !gate.dimension.equals(against.level().dimension().identifier())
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
        if (intersects(level, shape, false)) throw new IllegalArgumentException("This opening already contains a registered gate.");
        for (int index = 0; index < shape.width(); index++) {
            for (int y = 0; y < shape.height(); y++) {
                var at = territories.at(level, shape.at(index).above(y)).orElse(null);
                if (at == null || !owner.realmId().equals(at.realmId())) throw unclaimed();
            }
        }
    }

    private void validateBuilding(ServerPlayer actor, ServerLevel level, GateShape shape, Territory owner,
                                  boolean large) {
        if (!GatePanel.canBuild(level, shape, large) || intersects(level, shape, large)) throw failure("kit_unavailable");
        for (int column = 0; column < shape.width(); column++) {
            for (int row = -1; row < GatePanel.rows(shape, large); row++) {
                BlockPos pos = shape.at(column).above(row);
                var other = locked.get(cell(level, pos));
                var at = territories.at(level, pos).orElse(null);
                if (other != null || at == null || !territoryKey(level, owner).equals(territoryKey(level, at))
                        || !territories.may(actor.getUUID(), at, Permission.BUILD, pos)) throw failure("kit_unavailable");
            }
        }
    }

    private static ItemStack material(ServerPlayer actor, Item item) {
        for (var hand : InteractionHand.values()) {
            var stack = actor.getItemInHand(hand);
            if (stack.is(item)) return stack;
        }
        var inventory = actor.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            var stack = inventory.getItem(slot);
            if (stack.is(item)) return stack;
        }
        return ItemStack.EMPTY;
    }

    private boolean intact(ServerLevel level, GateData.Entry gate) {
        return !gate.retired && (gate.panel ? GatePanel.intact(level, gate) : gate.shape.intact(level));
    }

    private boolean setOpen(ServerLevel level, GateData.Entry gate, boolean open) {
        if (gate.retired) return false;
        if (gate.large) {
            if (!intact(level, gate)) return false;
            requestLarge(gate, open);
            return true;
        }
        if (!gate.panel) return gate.shape.setOpen(level, open);
        if (!intact(level, gate)) return false;
        if (open == gate.raised) return true;
        if (!open && GatePanel.occupied(level, gate.shape)) return false;
        if (!GatePanel.write(level, gate.shape, open)) return false;
        gate.raised = open;
        data.setDirty();
        return true;
    }

    private void requestLarge(GateData.Entry gate, boolean open) {
        if (gate.targetRaised != open) {
            gate.targetRaised = open;
            data.setDirty();
        }
        if (gate.moving()) moving.add(gate);
        else moving.remove(gate);
    }

    private void alertGate(ServerLevel level, GateData.Entry gate, long now) {
        if (!rememberAlert(gate, runtime.get(gate), now)) return;
        if (gate.large) requestLarge(gate, false);
        else setOpen(level, gate, false);
    }

    private boolean rememberAlert(GateData.Entry gate, Runtime status, long now) {
        long until = now + LARGE_ALERT_HOLD;
        if (until <= status.alertUntil) return false;
        status.alertUntil = until;
        gate.alertUntil = until;
        data.setDirty();
        return true;
    }

    private boolean scheduledOpen(ServerLevel level, GateData.Entry gate, Territory territory, long now) {
        var status = runtime.get(gate);
        boolean day = stableDaylight(level, status, now);
        if (!day || gate.mode != Mode.OPEN && gate.mode != Mode.AUTO || danger(territory, status, now)) return false;
        if (status.observedDaylight) return true;
        // A short clock correction can hold an existing opening but cannot create one after dark.
        if (gate.large) return gate.targetRaised;
        return gate.panel ? gate.raised : gate.shape.open(level);
    }

    private static boolean danger(Territory territory, Runtime status, long now) {
        return blocked(territory) || threatened(status, now) || territory.status() == TerritoryStatus.WAR
                || territory.status() == TerritoryStatus.SIEGE;
    }

    private static boolean stableDaylight(ServerLevel level, Runtime status, long now) {
        boolean day = !ZombieCycle.isNight(level);
        if (!status.sampledDaylight || day != status.observedDaylight) {
            status.observedDaylight = day;
            status.daylightSince = now;
            if (!status.sampledDaylight) status.heldDaylight = day;
            status.sampledDaylight = true;
        }
        if (now - status.daylightSince >= DAYLIGHT_STABLE_TICKS) status.heldDaylight = day;
        return status.heldDaylight;
    }

    private static boolean onLargePanel(GateData.Entry gate, BlockPos pos) {
        int row = pos.getY() - gate.shape.base().getY();
        return row >= gate.lift && row < gate.lift + gate.shape.height();
    }

    private boolean verifyLarge(ServerLevel level, GateData.Entry gate, Runtime status, long now) {
        if (now < status.nextValidation) return status.clearance;
        status.nextValidation = now + 20;
        status.clearance = GatePanel.intact(level, gate);
        if (!status.clearance) {
            int observed = GatePanel.observedLift(level, gate.shape);
            if (observed >= 0) {
                gate.lift = observed;
                gate.raised = observed == GatePanel.LIFT;
                requestLarge(gate, gate.targetRaised);
                status.clearance = true;
                data.setDirty();
            } else {
                status.clearance = GatePanel.reconcile(level, gate);
            }
        }
        return status.clearance;
    }

    private void advanceLargeGates(long now) {
        int budget = Math.min(moving.size(), MAX_MOVEMENTS_PER_TICK);
        for (int index = 0; index < budget; index++) {
            var gate = moving.removeFirst();
            if (!gate.moving()) continue;
            var level = level(gate.dimension);
            var status = runtime.get(gate);
            if (level == null || status == null || !gate.shape.loaded(level) || !hasClaim(level, gate)) continue;
            if (now >= status.nextLift && verifyLarge(level, gate, status, now) && gate.moving()) {
                status.nextLift = now + LIFT_STEP_TICKS;
                int next = gate.lift + (gate.targetRaised ? 1 : -1);
                if (GatePanel.intact(level, gate) && GatePanel.stepAvailable(level, gate, next)
                        && GatePanel.shift(level, gate.shape, gate.lift, next)) {
                    gate.lift = next;
                    gate.raised = next == GatePanel.LIFT;
                    data.setDirty();
                }
            }
            if (gate.moving()) moving.add(gate);
        }
    }

    private void refreshTerritories() {
        long revision = territories.revision();
        if (territoryRevision == revision) return;
        scheduledByTerritory.clear();
        for (var gate : queue) {
            if (!gate.scheduled()) continue;
            var level = level(gate.dimension);
            if (level == null) continue;
            var territory = territories.at(level, gate.shape.center()).orElse(null);
            if (territory == null) continue;
            var key = territoryKey(level, territory);
            scheduledByTerritory.computeIfAbsent(key, ignored -> new ArrayList<>()).add(gate);
        }
        territoryRevision = revision;
    }

    private static TerritoryKey territoryKey(ServerLevel level, Territory territory) {
        return new TerritoryKey(level.dimension().identifier(), territory.legacy() ? territory.realmId() : territory.id(),
                territory.legacy());
    }

    private GateData.Entry add(GateData.Entry gate) {
        requireCapacity();
        data.gates.put(gate.id, gate);
        index(gate);
        territoryRevision = Long.MIN_VALUE;
        data.setDirty();
        return gate;
    }

    private void requireCapacity() {
        if (queue.size() >= GateData.MAX_GATES || data.gates.size() >= GateData.MAX_RECORDS) throw new IllegalStateException("This world reached its gate limit.");
    }

    private void index(GateData.Entry gate) {
        for (var staff : gate.staff) guardPosts.putIfAbsent(staff.id(), gate);
        if (gate.retired) return;
        queue.add(gate);
        var status = new Runtime();
        status.alertUntil = gate.alertUntil;
        runtime.put(gate, status);
        cells(gate, key -> nearby.computeIfAbsent(key, ignored -> new ArrayList<>()).add(gate));
        lock(gate);
        if (gate.scheduled()) recheck.add(gate);
    }

    private void lock(GateData.Entry gate) {
        GatePanel.eachLocked(gate, pos -> locked.putIfAbsent(new Cell(gate.dimension, pos.asLong()), gate));
    }

    private void unlock(GateData.Entry gate) {
        GatePanel.eachLocked(gate, pos -> locked.remove(new Cell(gate.dimension, pos.asLong()), gate));
    }

    private static Cell cell(ServerLevel level, BlockPos pos) {
        return new Cell(level.dimension().identifier(), pos.asLong());
    }

    private boolean hasClaim(ServerLevel level, GateData.Entry gate) {
        if (gate == null) return false;
        var state = runtime.get(gate);
        long revision = territories.revision();
        if (state.ownershipRevision != revision) {
            state.claimed = territories.at(level, gate.shape.center()).isPresent();
            state.ownershipRevision = revision;
        }
        return state.claimed;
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

    private boolean intersects(ServerLevel level, GateShape opening, boolean large) {
        var sweep = GatePanel.swept(opening, large);
        return candidates(level, opening.center()).stream()
                .anyMatch(other -> GatePanel.swept(other.shape, other.large).intersects(sweep));
    }

    private GateData.Entry atBlock(ServerLevel level, BlockPos pos) {
        return locked.get(cell(level, pos));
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

    private static IllegalStateException failure(String key) {
        return new IllegalStateException("kingdomsofmc.gate." + key);
    }

    private static void message(ServerPlayer player, String message, Object... arguments) {
        player.sendSystemMessage(Component.translatable("kingdomsofmc.gate." + message, arguments), true);
    }
}
