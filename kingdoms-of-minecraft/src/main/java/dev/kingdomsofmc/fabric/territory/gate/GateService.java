package dev.kingdomsofmc.fabric.territory.gate;

import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.fabric.medieval.world.CityFortifications;
import dev.kingdomsofmc.fabric.medieval.settlement.SettlementService;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.Territory;
import dev.kingdomsofmc.fabric.territory.TerritoryService;
import dev.kingdomsofmc.fabric.territory.TerritoryStatus;
import dev.kingdomsofmc.fabric.undead.ZombieTactics;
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
import net.minecraft.tags.ItemTags;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;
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
    private static final int MAX_MOVEMENTS_PER_TICK = 8;
    private static final int LIFT_STEP_TICKS = 4;
    private static final int LARGE_ALERT_HOLD = 160;
    private static final int DAYLIGHT_STABLE_TICKS = 20;
    private static final int INTERACT_RANGE = 8;
    private static final int MANAGEMENT_RANGE = 36;
    private static final int ATTACK_COOLDOWN = 10;
    private static final int REPAIR_HEALTH = 100;
    private static final int ZOMBIE_GATE_RANGE = 24;
    private static final double ZOMBIE_REACH_SQUARED = 9.0;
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

    public enum State { CLOSED, OPEN, ALERT, LOCKDOWN, CAPTURING, CAPTURED, INVALID, UNLOADED, DESTROYED, OPENING, CLOSING }

    public enum Ward { NONE, SEALED, BREACHED }

    public record Gate(UUID id, String name, Identifier dimension, GateShape shape, UUID territoryId, UUID realmId,
                       boolean natural, Mode mode, State state, List<UUID> guards, int requiredGuards,
                       long siegeTicksRemaining, int health, int maxHealth, boolean multiblock, boolean large, int lift) {}

    public record ZombieGate(UUID id, GateShape shape, Direction side) {}

    private record Chunk(Identifier dimension, int x, int z) {}

    private record Cell(Identifier dimension, long position) {}

    private record WardKey(Identifier dimension, UUID id, boolean legacy) {}

    private record Approach(Direction outward, int length) {}

    private record Capture(UUID player, UUID attacker, UUID defender, UUID territory, Direction side, long finishes) {}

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
    private final Map<UUID, Long> attackReady = new HashMap<>();
    private final Map<UUID, GateData.Entry> guardPosts = new HashMap<>();
    private final List<GateData.Entry> queue = new ArrayList<>();
    private final Map<GateData.Entry, Runtime> runtime = new IdentityHashMap<>();
    private final Map<GateData.Entry, Capture> captures = new LinkedHashMap<>();
    private final LinkedHashSet<GateData.Entry> moving = new LinkedHashSet<>();
    private final LinkedHashSet<GateData.Entry> recheck = new LinkedHashSet<>();
    private final Map<UUID, Marker> markers = new LinkedHashMap<>();
    private final Map<WardKey, Ward> wards = new HashMap<>();
    private final Map<WardKey, Ward> realmWards = new HashMap<>();
    private final Map<WardKey, List<GateData.Entry>> scheduledByTerritory = new HashMap<>();
    private long wardRevision = Long.MIN_VALUE;
    private GateData.Entry editing;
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

    /** Places or rebuilds a complete gate, consuming a kit only after success. */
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
        for (var known : candidates(level, ground)) {
            if (known.destroyed() && known.shape.center().below().equals(ground)) {
                if (known.large != large) throw failure(known.large ? "repair_large_material" : "repair_material");
                return repair(actor, known.id);
            }
        }
        GateShape shape = GatePanel.above(ground, facing, large);
        Territory territory = territories.at(level, shape.center()).orElseThrow(GateService::unclaimed);
        requireManage(actor, territory);
        ItemStack kit = material(actor, large ? GateKit.LARGE_ITEM : GateKit.ITEM);
        if (kit.isEmpty()) throw failure(large ? "repair_large_material" : "repair_material");
        validateBuilding(actor, level, shape, territory, large, null);
        requireCapacity();
        var gate = new GateData.Entry(UUID.randomUUID(), large ? LARGE_NAME : KIT_NAME,
                level.dimension().identifier(), shape, Optional.empty(), large);
        gate.panel = true;
        if (!edit(gate, () -> GatePanel.write(level, shape, false))) throw failure("kit_unavailable");
        add(gate);
        kit.consume(1, actor);
        staffWithAvailableGuards(level, gate, territory, options.get().guardsPerGate());
        message(actor, "kit_placed", title(gate));
        return view(level, gate, territory, clock());
    }

    /** Heals the shared pool with one ingot, or rebuilds a destroyed aperture using a fresh kit. */
    public Gate repair(ServerPlayer actor, UUID id) {
        GateData.Entry gate = requireGate(actor, id);
        Territory owner = managedTerritory(actor, gate);
        ServerLevel level = actor.level();
        if (!gate.shape.loaded(level)) throw failure("kit_unavailable");
        if (gate.destroyed() || !intact(level, gate)) {
            ItemStack kit = material(actor, gate.large ? GateKit.LARGE_ITEM : GateKit.ITEM);
            if (kit.isEmpty()) throw failure(gate.large ? "repair_large_material" : "repair_material");
            validateBuilding(actor, level, gate.shape, owner, gate.large, gate);
            if (!edit(gate, () -> gate.large ? GatePanel.shift(level, gate.shape, gate.lift, 0)
                    : GatePanel.write(level, gate.shape, false))) throw failure("kit_unavailable");
            unlock(gate);
            gate.panel = true;
            gate.raised = false;
            gate.lift = 0;
            gate.targetRaised = false;
            gate.alertUntil = 0;
            moving.remove(gate);
            gate.health = GateData.MAX_HEALTH;
            gate.breach = null;
            gate.mode = gate.scheduled() ? Mode.AUTO : Mode.CLOSED;
            gate.staff.forEach(staff -> guardPosts.put(staff.id(), gate));
            runtime.put(gate, new Runtime());
            lock(gate);
            kit.consume(1, actor);
            wardRevision = Long.MIN_VALUE;
            data.setDirty();
            message(actor, "rebuilt", title(gate));
        } else {
            if (gate.health == GateData.MAX_HEALTH) throw failure("full_health");
            ItemStack ingot = material(actor, Items.IRON_INGOT);
            if (ingot.isEmpty()) throw failure("repair_material");
            gate.health = Math.min(GateData.MAX_HEALTH, gate.health + REPAIR_HEALTH);
            ingot.consume(1, actor);
            data.setDirty();
            message(actor, "repaired", gate.health, GateData.MAX_HEALTH);
        }
        return view(level, gate, owner, clock());
    }

    public static Component healthLabel(int health, int maximum) {
        return Component.translatable("kingdomsofmc.gate.hit", health, maximum);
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

    /** Part positions also include load-bearing ground and the passage while a built panel is raised. */
    public boolean isPanel(ServerLevel level, BlockPos pos) {
        return hasClaim(level, locked.get(cell(level, pos)));
    }

    public boolean interactivePanel(ServerLevel level, BlockPos pos) {
        var gate = locked.get(cell(level, pos));
        if (!hasClaim(level, gate) || !gate.panel) return false;
        if (gate.large) return onLargePanel(gate, pos);
        return pos.getY() >= gate.shape.base().getY()
                || gate.raised && gate.shape.center().below().equals(pos);
    }

    /** Allows only the gate service to change a registered part through normal world writes. */
    public boolean allowsPartWrite(ServerLevel level, BlockPos pos) {
        var gate = locked.get(cell(level, pos));
        return gate == editing || !hasClaim(level, gate);
    }

    public Ward ward(ServerLevel level, Territory territory) {
        refreshWards();
        return wards.getOrDefault(wardKey(level, territory), Ward.NONE);
    }

    public boolean isBreached(ServerLevel level, UUID realmId) {
        refreshWards();
        return realmWards.get(new WardKey(level.dimension().identifier(), realmId, true)) == Ward.BREACHED;
    }

    public boolean hasTerritoryGate(ServerLevel level, Territory territory) {
        return ward(level, territory) != Ward.NONE;
    }

    public boolean isTerritoryBreached(ServerLevel level, Territory territory) {
        return ward(level, territory) == Ward.BREACHED;
    }

    /** Raises the same alarm for an attack on a realm resident anywhere in this gate's territory. */
    public void onHostileAttack(ServerLevel level, Entity attacker, LivingEntity victim) {
        if (attacker == null || attacker == victim || attacker.level() != level || victim.level() != level
                || !attacker.isAlive() || attacker.isSpectator()
                || attacker instanceof ServerPlayer player && player.isCreative()) return;
        var territory = territories.at(level, victim.blockPosition()).orElse(null);
        if (territory == null || !territories.belongsTo(victim, territory)) return;
        UUID hostileRealm = territories.combatRealm(attacker);
        if (territories.shareCombatAlliance(hostileRealm, territory.realmId())) return;
        if (!(attacker instanceof ServerPlayer) && !(attacker instanceof Enemy && !(attacker instanceof NeutralMob))
                && (hostileRealm == null || !atWar(hostileRealm, territory.realmId()))) return;
        refreshWards();
        long now = clock();
        for (var gate : scheduledByTerritory.getOrDefault(wardKey(level, territory), List.of())) {
            alertGate(level, gate, territory, now);
        }
    }

    /** Intercepts a left click before vanilla starts breaking a gate part. */
    public boolean damage(ServerPlayer actor, BlockPos pos) {
        ServerLevel level = actor.level();
        var gate = locked.get(cell(level, pos));
        if (!hasClaim(level, gate)) return false;
        boolean support = pos.getY() < gate.shape.base().getY();
        if (support && !(gate.panel && gate.raised && gate.shape.center().below().equals(pos))) return true;
        if (!support && gate.large && !onLargePanel(gate, pos)) return true;
        var owner = territories.at(level, gate.shape.center()).orElse(null);
        var realm = territories.realmOf(actor).orElse(null);
        if (owner == null || realm == null || !canCapture(actor) || !close(actor, pos, INTERACT_RANGE)
                || !atWar(realm, owner.realmId()) || !intact(level, gate)) {
            message(actor, "attack_denied");
            return true;
        }
        long now = clock();
        if (gate.scheduled()) alertGate(level, gate, owner, now);
        if (attackReady.getOrDefault(actor.getUUID(), 0L) > now) return true;
        attackReady.put(actor.getUUID(), now + ATTACK_COOLDOWN);
        ItemStack weapon = actor.getMainHandItem();
        int damage = weapon.is(ItemTags.AXES) ? 40 : weapon.is(ItemTags.PICKAXES) ? 30 : weapon.is(ItemTags.SWORDS) ? 24 : 10;
        if (!hurt(level, gate, damage)) message(actor, "kit_unavailable");
        else if (gate.destroyed()) message(actor, "destroyed", title(gate));
        else message(actor, "damaged", gate.health, GateData.MAX_HEALTH);
        return true;
    }

    /** Finds an existing physical gate near an ordinary, active night zombie. */
    public Optional<ZombieGate> zombieGate(Zombie zombie, UUID skip) {
        if (!(zombie.level() instanceof ServerLevel level) || !ZombieTactics.operational(zombie, level)) {
            return Optional.empty();
        }
        GateData.Entry nearest = null;
        double closest = ZOMBIE_GATE_RANGE * ZOMBIE_GATE_RANGE;
        for (var gate : candidates(level, zombie.blockPosition())) {
            double distance = gate.shape.opening().distanceToSqr(zombie.position());
            if (distance >= closest || gate.id.equals(skip) || !zombieCanTargetGate(level, gate)) continue;
            nearest = gate;
            closest = distance;
        }
        if (nearest == null) return Optional.empty();
        Direction side = approachSide(nearest.shape, zombie.blockPosition());
        if (side == null) side = nearest.shape.alongX() ? Direction.SOUTH : Direction.EAST;
        return Optional.of(new ZombieGate(nearest.id, nearest.shape, side));
    }

    public boolean zombieCanTargetGate(Zombie zombie, UUID id) {
        if (!(zombie.level() instanceof ServerLevel level) || !ZombieTactics.operational(zombie, level)) return false;
        var gate = data.gates.get(id);
        return gate != null && gate.dimension.equals(level.dimension().identifier()) && zombieCanTargetGate(level, gate);
    }

    private boolean zombieCanTargetGate(ServerLevel level, GateData.Entry gate) {
        return !gate.destroyed() && hasClaim(level, gate) && intact(level, gate)
                && (gate.panel ? !gate.raised : !level.getBlockState(gate.shape.base()).getValue(FenceGateBlock.OPEN));
    }

    public Optional<BlockPos> reachableZombiePart(Zombie zombie, ZombieGate target) {
        if (!zombieCanTargetGate(zombie, target.id())) return Optional.empty();
        var gate = data.gates.get(target.id());
        ServerLevel level = (ServerLevel) zombie.level();
        BlockPos closest = null;
        double distance = ZOMBIE_REACH_SQUARED;
        for (int column = 0; column < gate.shape.width(); column++) {
            for (int row = 0; row < (gate.panel ? 2 : 1); row++) {
                BlockPos part = gate.shape.at(column).above(row + gate.lift);
                double there = zombie.getEyePosition().distanceToSqr(Vec3.atCenterOf(part));
                if (there > distance || !clearZombieStrike(level, zombie, part)) continue;
                closest = part;
                distance = there;
            }
        }
        return Optional.ofNullable(closest);
    }

    public boolean damageFromZombie(Zombie zombie, UUID id, BlockPos part) {
        if (!zombieCanTargetGate(zombie, id)) return false;
        ServerLevel level = (ServerLevel) zombie.level();
        var gate = data.gates.get(id);
        if (locked.get(cell(level, part)) != gate || part.getY() < gate.shape.base().getY()
                || gate.large && !onLargePanel(gate, part)
                || !clearZombieStrike(level, zombie, part)) return false;
        long now = clock();
        if (gate.scheduled()) territories.at(level, gate.shape.center()).ifPresent(owner -> alertGate(level, gate, owner, now));
        if (attackReady.getOrDefault(zombie.getUUID(), 0L) > now) return false;
        attackReady.put(zombie.getUUID(), now + 20);
        return hurt(level, gate, 10);
    }

    private static boolean clearZombieStrike(ServerLevel level, Zombie zombie, BlockPos part) {
        Vec3 center = Vec3.atCenterOf(part);
        if (zombie.getEyePosition().distanceToSqr(center) > ZOMBIE_REACH_SQUARED) return false;
        var hit = level.clip(new ClipContext(zombie.getEyePosition(), center, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, zombie));
        return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(part);
    }

    private boolean hurt(ServerLevel level, GateData.Entry gate, int damage) {
        if (damage >= gate.health) return destroy(level, gate);
        gate.health -= damage;
        data.setDirty();
        return true;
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
            if (site != null && site.realmId().equals(realm) && intact(level, gate)) {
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

    public void automatic(ServerPlayer actor, UUID id) {
        setMode(actor, id, Mode.AUTO);
    }

    public void setMode(ServerPlayer actor, UUID id, Mode mode) {
        GateData.Entry gate = requireGate(actor, id);
        Territory territory = managedTerritory(actor, gate);
        ServerLevel level = actor.level();
        if (gate.destroyed()) throw failure("destroyed_manage");
        if (mode == Mode.AUTO && !gate.scheduled()) throw failure("kit_unavailable");
        if (!intact(level, gate)) throw failure("restore_opening");
        if (breachActive(gate, territory, clock())) throw failure("siege_control");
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
        Territory territory = managedTerritory(actor, gate);
        if (gate.destroyed()) throw failure("destroyed_manage");
        if (gate.naturalSite.isPresent()) throw new IllegalStateException("A generated city gate is part of its settlement.");
        if (breachActive(gate, territory, clock())) throw new IllegalStateException("This gate is under active siege control.");
        if (gate.panel && !gate.shape.loaded(actor.level())) throw failure("kit_unavailable");
        for (var staff : gate.staff) {
            if (!(actor.level().getEntity(staff.id()) instanceof Villager)) {
                throw new IllegalStateException("Load the assigned guards before removing the gate.");
            }
        }
        if (gate.panel) {
            if (!edit(gate, () -> GatePanel.clear(actor.level(), gate))) throw failure("kit_unavailable");
        } else {
            setOpen(actor.level(), gate, false);
        }
        for (var staff : List.copyOf(gate.staff)) unassign(actor.level(), gate, staff);
        unlock(gate);
        data.gates.remove(gate.id);
        queue.remove(gate);
        captures.remove(gate);
        moving.remove(gate);
        recheck.remove(gate);
        runtime.remove(gate);
        cells(gate, key -> {
            var entries = nearby.get(key);
            if (entries == null) return;
            entries.remove(gate);
            if (entries.isEmpty()) nearby.remove(key);
        });
        wardRevision = Long.MIN_VALUE;
        data.setDirty();
    }

    public void assignGuard(ServerPlayer actor, UUID id, Villager guard) {
        GateData.Entry gate = requireGate(actor, id);
        Territory territory = managedTerritory(actor, gate);
        if (gate.destroyed()) throw failure("destroyed_manage");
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
        return gate != null && !gate.destroyed() && territories.at(level, gate.shape.center()).isPresent();
    }

    /** Intercept vanilla use only for a registered physical gate. */
    public boolean interact(ServerPlayer actor, BlockPos position) {
        var gate = atBlock(actor.level(), position);
        if (gate == null || gate.destroyed()) return false;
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
        if (breachActive(gate, territory, now)) {
            message(actor, "capture_open");
        } else if (gate.scheduled() ? ZombieCycle.isNight(level) || !scheduledOpen(level, gate, territory, now)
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
        if (!canCapture(actor) || breachActive(gate, territory, clock()) || !intact(level, gate)) {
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
                if (gate.destroyed()) {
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
            if (!gate.scheduled() || gate.destroyed() || !gate.shape.touches(chunk)) continue;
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
        finishCaptures(now);
        if (now % 20 == 0) {
            discoverNatural();
            attackReady.values().removeIf(ready -> ready <= now);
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
        if (level == null || gate.destroyed() || !gate.shape.loaded(level)) return;
        var territory = territories.at(level, gate.shape.center()).orElse(null);
        if (territory != null) tickLoaded(level, gate, territory, now);
    }

    private void tickLoaded(ServerLevel level, GateData.Entry gate, Territory territory, long now) {
        var status = runtime.get(gate);
        if (!(gate.large ? verifyLarge(level, gate, status, now) : intact(level, gate))) return;
        if (gate.breach != null && !breachActive(gate, territory, now)) {
            gate.breach = null;
            data.setDirty();
        }
        if (gate.breach != null) {
            setOpen(level, gate, true);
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
            if (!setOpen(level, gate, true)) {
                message(player, "capture_obstructed");
                continue;
            }
            long opening = gate.large ? (GatePanel.LIFT - gate.lift) * (long) LIFT_STEP_TICKS : 0;
            gate.breach = new GateData.Breach(capture.attacker(), capture.defender(), capture.territory(),
                    now + opening + options.get().accessSeconds() * 20L);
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
            if (intersects(level, shape, large) || data.gates.size() >= GateData.MAX_GATES) continue;
            var gate = new GateData.Entry(id, large ? LARGE_NAME : "City gate", level.dimension().identifier(),
                    shape, Optional.of(site.id()), large);
            if (large) {
                int observed = GatePanel.observedLift(level, shape);
                if (observed >= 0) {
                    gate.lift = observed;
                    gate.raised = observed == GatePanel.LIFT;
                    gate.targetRaised = gate.raised;
                } else if (!edit(gate, () -> GatePanel.initializeNatural(level, shape))) {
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
        Capture capture = captures.get(gate);
        State state;
        if (gate.destroyed()) state = State.DESTROYED;
        else if (!gate.shape.loaded(level)) state = State.UNLOADED;
        else if (!intact(level, gate)) state = State.INVALID;
        else if (breachActive(gate, territory, now)) state = State.CAPTURED;
        else if (capture != null) state = State.CAPTURING;
        else if (gate.moving()) state = gate.targetRaised ? State.OPENING : State.CLOSING;
        else if (gate.mode == Mode.LOCKDOWN || blocked(territory)) state = State.LOCKDOWN;
        else if (threatened(status, now)) state = State.ALERT;
        else if (gate.panel ? gate.raised : gate.shape.open(level)) state = State.OPEN;
        else state = State.CLOSED;
        return new Gate(gate.id, gate.name, gate.dimension, gate.shape, territory.id(), territory.realmId(),
                gate.naturalSite.isPresent(), gate.mode, state, gate.staff.stream().map(GateData.Staff::id).toList(),
                desiredStaff(gate), state == State.CAPTURED ? gate.breach.expires() - now
                : state == State.CAPTURING ? Math.max(0, capture.finishes() - now) : 0,
                gate.health, GateData.MAX_HEALTH, gate.panel, gate.large, gate.lift);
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
        if (intersects(level, shape, false)) throw new IllegalArgumentException("This opening already contains a registered gate.");
        for (int index = 0; index < shape.width(); index++) {
            for (int y = 0; y < shape.height(); y++) {
                var at = territories.at(level, shape.at(index).above(y)).orElse(null);
                if (at == null || !owner.realmId().equals(at.realmId())) throw unclaimed();
            }
        }
    }

    private void validateBuilding(ServerPlayer actor, ServerLevel level, GateShape shape, Territory owner,
                                  boolean large, GateData.Entry replacing) {
        if (!GatePanel.canBuild(level, shape, large, replacing)) throw failure("kit_unavailable");
        var sweep = GatePanel.swept(shape, large);
        if (candidates(level, shape.center()).stream().anyMatch(other -> other != replacing
                && GatePanel.swept(other.shape, other.large).intersects(sweep))) throw failure("kit_unavailable");
        for (int column = 0; column < shape.width(); column++) {
            for (int row = -1; row < GatePanel.rows(shape, large); row++) {
                BlockPos pos = shape.at(column).above(row);
                var other = locked.get(cell(level, pos));
                var at = territories.at(level, pos).orElse(null);
                if (other != null && other != replacing || at == null || !wardKey(level, owner).equals(wardKey(level, at))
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
        return !gate.destroyed() && (gate.panel ? GatePanel.intact(level, gate) : gate.shape.intact(level));
    }

    private boolean setOpen(ServerLevel level, GateData.Entry gate, boolean open) {
        if (gate.destroyed()) return false;
        if (gate.large) {
            if (!intact(level, gate)) return false;
            requestLarge(gate, open);
            return true;
        }
        if (!gate.panel) return edit(gate, () -> gate.shape.setOpen(level, open));
        if (!intact(level, gate)) return false;
        if (open == gate.raised) return true;
        if (!open && GatePanel.occupied(level, gate.shape)) return false;
        if (!edit(gate, () -> GatePanel.write(level, gate.shape, open))) return false;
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

    private void alertGate(ServerLevel level, GateData.Entry gate, Territory owner, long now) {
        if (!rememberAlert(gate, runtime.get(gate), now) || breachActive(gate, owner, now)) return;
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
                status.clearance = edit(gate, () -> GatePanel.reconcile(level, gate));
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
                        && edit(gate, () -> GatePanel.shift(level, gate.shape, gate.lift, next))) {
                    gate.lift = next;
                    gate.raised = next == GatePanel.LIFT;
                    data.setDirty();
                }
            }
            if (gate.moving()) moving.add(gate);
        }
    }

    private boolean edit(GateData.Entry gate, BooleanSupplier action) {
        var previous = editing;
        editing = gate;
        try {
            return action.getAsBoolean();
        } finally {
            editing = previous;
        }
    }

    private boolean destroy(ServerLevel level, GateData.Entry gate) {
        if (!edit(gate, () -> GatePanel.clear(level, gate))) return false;
        gate.health = 0;
        unlock(gate);
        gate.raised = false;
        gate.lift = 0;
        gate.targetRaised = false;
        gate.alertUntil = 0;
        moving.remove(gate);
        recheck.remove(gate);
        gate.breach = null;
        gate.mode = Mode.CLOSED;
        captures.remove(gate);
        for (var staff : List.copyOf(gate.staff)) {
            if (level.getEntity(staff.id()) instanceof Villager) unassign(level, gate, staff);
        }
        wardRevision = Long.MIN_VALUE;
        data.setDirty();
        return true;
    }

    private void refreshWards() {
        long revision = territories.revision();
        if (wardRevision == revision) return;
        wards.clear();
        realmWards.clear();
        scheduledByTerritory.clear();
        for (var gate : queue) {
            var level = level(gate.dimension);
            if (level == null) continue;
            var territory = territories.at(level, gate.shape.center()).orElse(null);
            if (territory == null) continue;
            var state = gate.destroyed() ? Ward.BREACHED : Ward.SEALED;
            var key = wardKey(level, territory);
            wards.merge(key, state, GateService::mergeWard);
            realmWards.merge(new WardKey(gate.dimension, territory.realmId(), true), state, GateService::mergeWard);
            if (gate.scheduled() && !gate.destroyed()) {
                scheduledByTerritory.computeIfAbsent(key, ignored -> new ArrayList<>()).add(gate);
            }
        }
        wardRevision = revision;
    }

    private static Ward mergeWard(Ward first, Ward second) {
        return first == Ward.BREACHED || second == Ward.BREACHED ? Ward.BREACHED : Ward.SEALED;
    }

    private static WardKey wardKey(ServerLevel level, Territory territory) {
        return new WardKey(level.dimension().identifier(), territory.legacy() ? territory.realmId() : territory.id(),
                territory.legacy());
    }

    private GateData.Entry add(GateData.Entry gate) {
        requireCapacity();
        data.gates.put(gate.id, gate);
        index(gate);
        wardRevision = Long.MIN_VALUE;
        data.setDirty();
        return gate;
    }

    private void requireCapacity() {
        if (data.gates.size() >= GateData.MAX_GATES) throw new IllegalStateException("This world reached its gate limit.");
    }

    private void index(GateData.Entry gate) {
        queue.add(gate);
        var status = new Runtime();
        status.alertUntil = gate.alertUntil;
        runtime.put(gate, status);
        for (var staff : gate.staff) guardPosts.putIfAbsent(staff.id(), gate);
        cells(gate, key -> nearby.computeIfAbsent(key, ignored -> new ArrayList<>()).add(gate));
        if (!gate.destroyed()) lock(gate);
        if (gate.scheduled() && !gate.destroyed()) recheck.add(gate);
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

    private static IllegalStateException failure(String key) {
        return new IllegalStateException("kingdomsofmc.gate." + key);
    }

    private static void message(ServerPlayer player, String message, Object... arguments) {
        player.sendSystemMessage(Component.translatable("kingdomsofmc.gate." + message, arguments), true);
    }
}
