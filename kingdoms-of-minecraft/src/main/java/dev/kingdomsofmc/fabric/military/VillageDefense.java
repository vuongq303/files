package dev.kingdomsofmc.fabric.military;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.kingdomsofmc.fabric.IronChains;
import dev.kingdomsofmc.fabric.KingdomsMod;
import dev.kingdomsofmc.fabric.military.GuardEquipment.Weapon;
import dev.kingdomsofmc.fabric.territory.defense.BorderDefense;
import dev.kingdomsofmc.fabric.territory.defense.BorderDefense.PostKind;
import dev.kingdomsofmc.fabric.territory.protection.FriendlyFire;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.animal.equine.Horse;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;

/** Persistent duties for generated garrisons and server-side combat for trained citizens. */
public final class VillageDefense {
    private static final int MAX_PATROL_STOPS = 12;
    private static final int MAX_UPDATES_PER_TICK = 36;
    private static final int UPDATE_INTERVAL = 5;
    private static final int EQUIPMENT_INTERVAL = 80;
    private static final int ALARM_DURATION = 160;
    private static final int COMMAND_INTERVAL = 25;
    public static final int ESCORT_LEASH = 16;
    private static final int MAX_SEARCH_RESULTS = 24;
    private static final AttachmentType<Assignment> DUTY = AttachmentRegistry.createPersistent(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "village_defense"), Assignment.CODEC);
    private static final AttachmentType<Boolean> CAVALRY_MOUNT_ISSUED = AttachmentRegistry.createPersistent(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "cavalry_mount_issued"), Codec.BOOL);
    private static final AttachmentType<Boolean> SELF_EQUIPPED = AttachmentRegistry.createPersistent(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "voluntary_military_service"), Codec.BOOL);
    private static final AttachmentType<GlobalPos> STANDBY_POST = AttachmentRegistry.createPersistent(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "soldier_standby_post"), GlobalPos.CODEC);
    private static final Map<MinecraftServer, Defense> SERVERS = new IdentityHashMap<>();
    private static volatile Options options = Options.defaults();
    private static Function<Villager, Role> configuredRole = villager -> null;
    private static BiFunction<Villager, Assignment, GeneratedPatrol> configuredPatrol = (villager, assignment) -> null;

    private VillageDefense() {}

    public enum ArmorTier { DIAMOND, NETHERITE }

    public record Options(ArmorTier minimumArmorTier, boolean forceFullArmor, boolean forceMaxEnchantments,
                          boolean civilianArmor, boolean royalGuardEnabled, boolean patrolEnabled) {
        public Options {
            Objects.requireNonNull(minimumArmorTier, "minimumArmorTier");
        }

        public static Options defaults() {
            return new Options(ArmorTier.DIAMOND, true, true, false, true, true);
        }
    }

    public enum Role implements StringRepresentable {
        CIVILIAN(null, false, false, 0),
        GATE_GUARD(Weapon.SWORD, true, false, 8),
        PATROL(Weapon.SPEAR, true, false, 16),
        WALL_GUARD(Weapon.BOW, false, false, 27),
        INFANTRY(Weapon.SWORD, false, false, 16),
        ARCHER(Weapon.BOW, false, false, 27),
        CROSSBOWMAN(Weapon.CROSSBOW, false, false, 27),
        SHIELD_GUARD(Weapon.SWORD, true, false, 10),
        CAVALRY(Weapon.SPEAR, false, false, 18),
        ROYAL_GUARD(Weapon.SWORD, true, true, 6),
        CAPTAIN(Weapon.AXE, true, true, 12),
        COMMANDER(Weapon.SWORD, true, true, 14),
        GENERAL(Weapon.SWORD, true, true, 16);

        private static final Codec<Role> CODEC = StringRepresentable.fromEnum(Role::values);
        private final Weapon weapon;
        private final boolean shield;
        private final boolean elite;
        private final int pursuit;
        private final String serialized;

        Role(Weapon weapon, boolean shield, boolean elite, int pursuit) {
            this.weapon = weapon;
            this.shield = shield;
            this.elite = elite;
            this.pursuit = pursuit;
            this.serialized = name().toLowerCase(Locale.ROOT);
        }

        @Override
        public String getSerializedName() {
            return serialized;
        }

        public boolean military() {
            return weapon != null;
        }

        Weapon weapon() {
            return weapon;
        }

        boolean shield() {
            return shield;
        }

        boolean elite() {
            return elite;
        }

        boolean ranged() {
            return weapon == Weapon.BOW || weapon == Weapon.CROSSBOW;
        }

    }

    public record Assignment(UUID settlement, Role role, BlockPos station, List<BlockPos> patrol, PostKind kind) {
        public static final Codec<Assignment> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                UUIDUtil.CODEC.fieldOf("settlement").forGetter(Assignment::settlement),
                Role.CODEC.fieldOf("role").forGetter(Assignment::role),
                BlockPos.CODEC.fieldOf("station").forGetter(Assignment::station),
                BlockPos.CODEC.listOf(0, MAX_PATROL_STOPS).optionalFieldOf("patrol", List.of()).forGetter(Assignment::patrol),
                StringRepresentable.fromEnum(PostKind::values).optionalFieldOf("kind")
                        .forGetter(assignment -> java.util.Optional.of(assignment.kind()))
        ).apply(instance, (settlement, role, station, patrol, kind) ->
                new Assignment(settlement, role, station, patrol, kind.orElseGet(() -> PostKind.forRole(role)))));

        public Assignment(UUID settlement, Role role, BlockPos station, List<BlockPos> patrol) {
            this(settlement, role, station, patrol, PostKind.forRole(role));
        }

        public Assignment {
            Objects.requireNonNull(settlement, "settlement");
            Objects.requireNonNull(role, "role");
            Objects.requireNonNull(kind, "kind");
            station = station.immutable();
            patrol = patrol.stream().map(BlockPos::immutable).toList();
            if (patrol.size() > MAX_PATROL_STOPS) {
                throw new IllegalArgumentException("A patrol can have at most " + MAX_PATROL_STOPS + " stops.");
            }
        }
    }

    /** Derived from a generated city. The assignment attachment keeps its original size and format. */
    public record GeneratedPatrol(List<BlockPos> points, boolean wall, List<BlockPos> stairs) {
        public GeneratedPatrol {
            points = points.stream().map(BlockPos::immutable).toList();
            stairs = stairs.stream().map(BlockPos::immutable).toList();
            if (points.size() < 2 || stairs.size() % 3 != 0) {
                throw new IllegalArgumentException("A patrol needs a circuit, with stair landings in groups of three.");
            }
        }
    }

    public static void configure(Options configuration) {
        options = Objects.requireNonNull(configuration);
    }

    public static boolean royalGuardEnabled() {
        return options.royalGuardEnabled();
    }

    public static boolean patrolEnabled() {
        return options.patrolEnabled();
    }

    public static void register(Function<Villager, Role> trainedRole) {
        register(trainedRole, (villager, assignment) -> null);
    }

    public static void register(Function<Villager, Role> trainedRole,
                                BiFunction<Villager, Assignment, GeneratedPatrol> generatedPatrol) {
        configuredRole = trainedRole;
        configuredPatrol = Objects.requireNonNull(generatedPatrol);
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof Villager villager) {
                state(level).track(villager);
            }
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (entity instanceof Villager villager) {
                Defense defense = SERVERS.get(level.getServer());
                if (defense != null) {
                    defense.untrack(level, villager);
                }
            }
        });
        ServerEntityEvents.EQUIPMENT_CHANGE.register((entity, slot, old, current) -> {
            if (entity instanceof Villager villager && entity.level() instanceof ServerLevel level) {
                Defense defense = SERVERS.get(level.getServer());
                Duty duty = defense == null ? null : defense.loaded.get(villager);
                if (duty != null) {
                    duty.reviewEquipment = 0;
                }
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            Defense defense = SERVERS.get(server);
            if (defense != null) {
                defense.tick(trainedRole);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(SERVERS::remove);
    }

    public static Assignment assignment(Villager villager) {
        return ((AttachmentTarget) villager).getAttached(DUTY);
    }

    public static boolean selfEquipped(Villager villager) {
        return ((AttachmentTarget) villager).getAttachedOrElse(SELF_EQUIPPED, false);
    }

    public static void clearSelfEquipped(Villager villager) {
        ((AttachmentTarget) villager).removeAttached(SELF_EQUIPPED);
    }

    public static void chooseService(Villager villager, Role role, boolean currentlyServing) {
        if (!currentlyServing) registerUnissuedService(villager);
        var post = assignment(villager);
        if (post != null && post.role().military()) {
            assignGuard(villager, post.settlement(), role, post.station(), post.patrol(), post.kind());
        } else if (post != null) {
            clearAssignment(villager);
        }
    }

    public static void registerUnissuedService(Villager villager) {
        if (villager.isSleeping()) villager.stopSleeping();
        if (villager.removeTag("kingdomsofmc.work_tool")) {
            villager.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        }
        villager.setAttached(SELF_EQUIPPED, true);
        villager.setCanPickUpLoot(false);
    }

    public static InteractionResult interactEquipment(ServerPlayer actor, Villager guard, InteractionHand hand) {
        return GuardEquipment.interact(actor, guard, hand);
    }

    public static Role militaryRole(Villager villager) {
        if (villager.isBaby()) return null;
        var assignment = assignment(villager);
        Role role = assignment == null ? configuredRole.apply(villager) : assignment.role();
        return role != null && role.military() ? role : null;
    }

    public static void assignGuard(Villager guard, UUID settlementId, Role role, BlockPos station, List<BlockPos> patrol) {
        assignGuard(guard, settlementId, role, station, patrol, PostKind.forRole(role));
    }

    public static void assignGuard(Villager guard, UUID settlementId, Role role, BlockPos station, List<BlockPos> patrol,
                                   PostKind kind) {
        if (guard.isBaby() || !role.military()) {
            throw new IllegalArgumentException("Assign an adult villager and a military role.");
        }
        assign(guard, new Assignment(settlementId, role, station, patrol, kind));
    }

    public static void assignCivilian(Villager civilian, UUID settlementId, BlockPos shelter) {
        assign(civilian, new Assignment(settlementId, Role.CIVILIAN, shelter, List.of()));
    }

    public static void clearAssignment(Villager villager) {
        ((AttachmentTarget) villager).removeAttached(DUTY);
        if (villager.level() instanceof ServerLevel level) {
            Defense defense = SERVERS.get(level.getServer());
            Duty duty = defense == null ? null : defense.loaded.get(villager);
            if (duty != null) {
                duty.reviewEquipment = 0;
                duty.nextMovement = 0;
                defense.releaseTarget(level, villager, duty);
                duty.waypoint = 0;
                duty.waitAtPost = 0;
                duty.combat.disengage(villager);
                duty.commandDestination = null;
            }
        }
    }

    private static void assign(Villager villager, Assignment assignment) {
        ((AttachmentTarget) villager).setAttached(DUTY, assignment);
        if (villager.level() instanceof ServerLevel level) {
            Defense defense = state(level);
            Duty entry = defense.loaded.get(villager);
            if (entry != null) {
                entry.reviewEquipment = 0;
                entry.nextMovement = 0;
                entry.waypoint = 0;
            }
        }
    }

    public static void raiseAlarm(ServerLevel level, UUID settlementId, LivingEntity hostile) {
        if (validThreat(hostile) && hostile.level() == level) {
            state(level).alert(level, settlementId, hostile);
        }
    }

    /** Immediate combat handoff for a defense caller that already validated the target. */
    public static void attackOrdered(Villager soldier, LivingEntity target, Runnable onHit) {
        if (soldier.isBaby() || IronChains.isLinked(soldier)
                || !(soldier.level() instanceof ServerLevel level) || target.level() != level) {
            return;
        }
        Defense defense = state(level);
        Duty duty = defense.track(soldier);
        duty.commandDestination = null;
        duty.commandTarget = target.getUUID();
        duty.escortCommander = null;
        duty.commandUntil = defense.clock + COMMAND_INTERVAL;
        duty.onOrderedHit = onHit;
    }

    /** Keeps a moving formation destination even while this soldier engages a local threat. */
    public static void escortOrdered(Villager soldier, ServerPlayer commander, boolean company, Vec3 formation,
                                     LivingEntity threat, Runnable onHit) {
        if (soldier.isBaby() || IronChains.isLinked(soldier) || !(soldier.level() instanceof ServerLevel level)
                || commander.level() != level || !commander.isAlive() || commander.isSpectator()) return;
        Defense defense = state(level);
        Duty duty = defense.track(soldier);
        if (duty.escortCommander == null || duty.commandUntil < defense.clock) duty.nextMovement = 0;
        duty.escortCommander = commander.getUUID();
        duty.companyEscort = company;
        duty.commandPost = null;
        duty.commandPatrol = null;
        duty.commandDestination = formation;
        duty.commandTarget = threat instanceof Enemy && validOpponent(level, soldier, threat) ? threat.getUUID() : null;
        duty.commandUntil = defense.clock + COMMAND_INTERVAL;
        duty.onOrderedHit = duty.commandTarget == null ? null : onHit;
    }

    /** Temporarily override the active duty without altering a soldier's permanent garrison or gear. */
    public static void postOrdered(Villager soldier, UUID realm, BlockPos station, PostKind kind, GeneratedPatrol route) {
        if (soldier.isBaby() || IronChains.isLinked(soldier) || !(soldier.level() instanceof ServerLevel level)) return;
        Role role = militaryRole(soldier);
        if (role == null) return;
        Defense defense = state(level);
        Duty duty = defense.track(soldier);
        var prior = duty.commandPost;
        if (prior == null || !prior.settlement().equals(realm) || !prior.station().equals(station)
                || prior.kind() != kind || prior.role() != role || duty.commandPatrol != route) {
            duty.commandPost = new Assignment(realm, role, station, List.of(), kind);
            duty.commandPatrol = route;
            duty.nextMovement = 0;
            duty.waitAtPost = 0;
            defense.releaseTarget(level, soldier, duty);
            duty.combat.disengage(soldier);
        }
        duty.escortCommander = null;
        duty.commandDestination = null;
        duty.commandTarget = null;
        duty.onOrderedHit = null;
        duty.commandUntil = defense.clock + COMMAND_INTERVAL;
    }

    public static void clearEscort(Villager soldier, UUID commander, boolean company) {
        if (!(soldier.level() instanceof ServerLevel level)) return;
        Defense defense = SERVERS.get(level.getServer());
        Duty duty = defense == null ? null : defense.loaded.get(soldier);
        if (duty == null || !commander.equals(duty.escortCommander) || duty.companyEscort != company) return;
        duty.escortCommander = null;
        duty.commandDestination = null;
        duty.commandTarget = null;
        duty.onOrderedHit = null;
        duty.commandUntil = -1;
        duty.nextMovement = 0;
        duty.combat.disengage(soldier);
        if (!IronChains.isLinked(soldier)) GuardCombat.stopMovement(soldier);
    }

    public static boolean controlsMovement(Mob actor) {
        if (!(actor instanceof Villager villager) || !(actor.level() instanceof ServerLevel level)) return false;
        if (IronChains.isLinked(villager)) return true;
        Defense defense = SERVERS.get(level.getServer());
        Duty duty = defense == null ? null : defense.loaded.get(villager);
        return duty != null && duty.controlsNavigation;
    }

    public static boolean carriesMilitaryEquipment(Villager actor) {
        if (!(actor.level() instanceof ServerLevel level)) return false;
        Defense defense = SERVERS.get(level.getServer());
        Duty duty = defense == null ? null : defense.loaded.get(actor);
        return duty != null && duty.role != null;
    }

    public static boolean shelterAlarm(ServerLevel level, UUID group) {
        Defense defense = SERVERS.get(level.getServer());
        return defense != null && defense.activeAlarm(level, group) != null;
    }

    public static void clearOrderedAttack(Villager soldier) {
        if (soldier.level() instanceof ServerLevel level) {
            Defense defense = SERVERS.get(level.getServer());
            Duty duty = defense == null ? null : defense.loaded.get(soldier);
            if (duty != null && duty.commandTarget != null) {
                if (duty.combat.targets(duty.commandTarget) && duty.defenseTarget == null) {
                    duty.combat.disengage(soldier);
                }
                duty.commandTarget = null;
                duty.onOrderedHit = null;
            }
        }
    }

    public static LivingEntity orderedTarget(Villager soldier) {
        if (!(soldier.level() instanceof ServerLevel level)) return null;
        Defense defense = SERVERS.get(level.getServer());
        Duty duty = defense == null ? null : defense.loaded.get(soldier);
        return duty == null || duty.commandUntil < defense.clock ? null : entity(level, duty.commandTarget);
    }

    public static boolean canPursue(Villager soldier, LivingEntity target) {
        if (!(soldier.level() instanceof ServerLevel level)) return false;
        Defense defense = SERVERS.get(level.getServer());
        Duty duty = defense == null ? null : defense.loaded.get(soldier);
        return validOpponent(level, soldier, target)
                && (duty == null || duty.combat.canPursue(target, defense.clock));
    }

    private static Defense state(ServerLevel level) {
        return SERVERS.computeIfAbsent(level.getServer(), ignored -> new Defense());
    }

    private static boolean validThreat(LivingEntity entity) {
        return entity != null && entity.isAlive() && !entity.isSpectator()
                && (!(entity instanceof Player player) || !player.isCreative());
    }

    private static boolean validOpponent(ServerLevel level, Villager guard, LivingEntity entity) {
        return validThreat(entity) && entity != guard && entity.level() == level && !FriendlyFire.blocks(level, guard, entity);
    }

    private static boolean spontaneousThreat(Mob mob) {
        return mob instanceof Enemy && validThreat(mob)
                && (!(mob instanceof NeutralMob) || mob.getTarget() instanceof Villager);
    }

    private record Alarm(ServerLevel level, UUID threat, long expires, long lastNotice) {}

    private static final class Update {
        final int entityId;
        Villager actor;
        Duty duty;
        long due;

        Update(Villager actor, Duty duty, long due) {
            entityId = actor.getId();
            this.actor = actor;
            this.duty = duty;
            this.due = due;
        }

        void cancel() {
            actor = null;
            duty = null;
        }
    }

    private record ChaseArea(ServerLevel level, GeneratedPatrolMovement wall, BlockPos anchor,
                             double leashSquared) implements Predicate<BlockPos> {
        @Override
        public boolean test(BlockPos point) {
            return (anchor == null || anchor.distSqr(point) <= leashSquared)
                    && (wall == null || wall.safeDeck(level, point));
        }
    }

    private static final class Duty {
        private final GuardCombat combat = new GuardCombat();
        private Update update;
        private Role role;
        private UUID commandTarget;
        private UUID escortCommander;
        private boolean companyEscort;
        private Vec3 commandDestination;
        private Assignment commandPost;
        private GeneratedPatrol commandPatrol;
        private UUID defenseTarget;
        private Runnable onOrderedHit;
        private long commandUntil;
        private long reviewEquipment;
        private long nextSearch;
        private long renewFocusAt;
        private long nextMovement;
        private long waitAtPost;
        private long nextMount;
        private int waypoint;
        private Assignment patrolAssignment;
        private GeneratedPatrolMovement generated;
        private long nextPatrolLookup;
        private long nextDistanceCheck;
        private boolean nearPlayers = true;
        private boolean controlsNavigation;
        private boolean linked;
        private Path mirroredPath;
        private ChaseArea chaseArea;
    }

    private static final class Defense {
        private final Map<Villager, Duty> loaded = new IdentityHashMap<>();
        private final PriorityQueue<Update> pending = new PriorityQueue<>(Comparator.comparingLong((Update update) -> update.due)
                .thenComparingInt(update -> update.entityId));
        private final Map<UUID, Alarm> alarms = new HashMap<>();
        private final GuardEquipment equipment = new GuardEquipment();
        private long clock;

        Duty track(Villager villager) {
            return loaded.computeIfAbsent(villager, actor -> {
                var duty = new Duty();
                int phase = Math.floorMod(actor.getUUID().hashCode(), UPDATE_INTERVAL);
                duty.update = new Update(actor, duty, clock + 1 + phase);
                pending.add(duty.update);
                return duty;
            });
        }

        void untrack(ServerLevel level, Villager villager) {
            Duty duty = loaded.remove(villager);
            if (duty != null) {
                duty.update.cancel();
                releaseTarget(level, villager, duty);
            }
        }

        void tick(Function<Villager, Role> trainedRole) {
            clock++;
            if (clock % ALARM_DURATION == 0) {
                alarms.values().removeIf(alarm -> alarm.expires() <= clock);
            }
            for (int examined = 0, work = 0; examined < 2 * MAX_UPDATES_PER_TICK && work < MAX_UPDATES_PER_TICK; examined++) {
                var first = pending.peek();
                if (first == null || first.due > clock) {
                    return;
                }
                pending.remove();
                Villager villager = first.actor;
                if (villager == null) continue;
                work++;
                if (villager.isAlive() && villager.level() instanceof ServerLevel level) {
                    var duty = first.duty;
                    update(level, villager, duty, trainedRole);
                    mirrorNavigationPath(villager, duty);
                    int interval = UPDATE_INTERVAL;
                    if (duty.defenseTarget == null && duty.commandUntil < clock) {
                        int phase = Math.floorMod(villager.getUUID().hashCode(), 7);
                        if (clock >= duty.nextDistanceCheck) {
                            duty.nearPlayers = level.hasNearbyAlivePlayer(villager.getX(), villager.getY(), villager.getZ(), 128);
                            duty.nextDistanceCheck = clock + 40 + phase;
                        }
                        if (!duty.nearPlayers) interval = 35 + phase;
                    }
                    if (interval == UPDATE_INTERVAL && !duty.combat.engaged() && !duty.linked
                            && duty.escortCommander == null && duty.generated != null
                            && duty.generated.approachingWaypoint(villager)) {
                        // Resolve the handoff before the short final path segment runs out.
                        // Navigation still advances every entity tick; only the last few blocks need a prompt decision.
                        interval = 2;
                    }
                    first.due = clock + interval;
                    if (first.actor != null) pending.add(first);
                } else {
                    if (villager.level() instanceof ServerLevel level) untrack(level, villager);
                    else loaded.remove(villager);
                }
            }
        }

        private static void mirrorNavigationPath(Villager villager, Duty duty) {
            if (!duty.controlsNavigation && duty.mirroredPath == null) return;
            var brain = villager.getBrain();
            Path remembered = brain.getMemory(MemoryModuleType.PATH).orElse(null);
            if (!duty.controlsNavigation) {
                if (remembered == duty.mirroredPath) brain.eraseMemory(MemoryModuleType.PATH);
                duty.mirroredPath = null;
                return;
            }
            var navigation = GuardCombat.navigation(villager);
            Path active = navigation.isInProgress() ? navigation.getPath() : null;
            // Vanilla door interaction reads the current nodes without owning the route.
            if (active != remembered) {
                if (active == null) brain.eraseMemory(MemoryModuleType.PATH);
                else brain.setMemory(MemoryModuleType.PATH, active);
            }
            duty.mirroredPath = active;
        }

        void update(ServerLevel level, Villager villager, Duty duty, Function<Villager, Role> trainedRole) {
            if (IronChains.isLinked(villager)) {
                if (!duty.linked) {
                    releaseTarget(level, villager, duty);
                    duty.combat.disengage(villager);
                    duty.linked = true;
                }
                return;
            }
            if (duty.linked) {
                duty.linked = false;
                duty.nextMovement = 0;
            }
            var permanent = assignment(villager);
            Role role = permanent == null ? trainedRole.apply(villager) : permanent.role();
            if (villager.isBaby() || role == Role.CIVILIAN) {
                role = null;
            }
            if (role == Role.ROYAL_GUARD && !options.royalGuardEnabled()) {
                role = Role.GATE_GUARD;
            }
            boolean controlled = role != null;
            if (duty.controlsNavigation && !controlled) GuardCombat.stopMovement(villager);
            duty.controlsNavigation = controlled;
            if (role != duty.role || clock >= duty.reviewEquipment) {
                if (role != duty.role) duty.renewFocusAt = 0;
                duty.role = role;
                if (role == null) {
                    equipment.disarmCivilian(level, villager, options.civilianArmor());
                    releaseTarget(level, villager, duty);
                    duty.combat.disengage(villager);
                } else if (permanent != null && !selfEquipped(villager)) {
                    equipment.equip(level, villager, role, options);
                } else if (!selfEquipped(villager)) {
                    registerUnissuedService(villager);
                }
                duty.reviewEquipment = clock + EQUIPMENT_INTERVAL;
            }
            if (duty.commandUntil < clock) {
                duty.commandPost = null;
                duty.commandPatrol = null;
            }
            Assignment assignment = duty.commandPost == null ? permanent : duty.commandPost;
            refreshPatrol(villager, duty, role == null ? null : assignment);
            if (role == null) {
                if (assignment != null) {
                    flee(level, villager, duty, assignment);
                }
                return;
            }
            if (role == Role.CAVALRY && !selfEquipped(villager) && clock >= duty.nextMount) {
                duty.nextMount = clock + 60;
                equipMount(level, villager);
            }

            var movement = duty.generated;
            if (duty.escortCommander != null) {
                ServerPlayer commander = escortCommander(level, duty);
                if (commander != null) {
                    escort(level, villager, duty, movement, commander);
                    return;
                }
                clearEscort(villager, duty.escortCommander, duty.companyEscort);
            }
            BlockPos anchor = assignment == null ? villager.blockPosition() : assignment.station();
            if (movement != null) {
                anchor = movement.anchor();
                if (!movement.mayFightFrom(villager.blockPosition())) {
                    releaseTarget(level, villager, duty);
                    duty.combat.disengage(villager);
                    movement.tick(level, villager, clock, 0.75F);
                    return;
                }
            }
            LivingEntity ordered = duty.commandUntil >= clock ? entity(level, duty.commandTarget) : null;
            if (validOpponent(level, villager, ordered)) {
                releaseTarget(level, villager, duty);
                if (movement != null) movement.pause();
                if (duty.combat.attack(level, villager, ordered, false, clock, duty.onOrderedHit,
                        chaseArea(level, duty, movement, null, 0))) return;
            }
            duty.onOrderedHit = null;
            if (assignment == null) {
                duty.combat.disengage(villager);
                holdStandby(level, villager, duty);
                return;
            }
            var border = BorderDefense.active(level);
            boolean managed = border != null && border.handles(villager);
            LivingEntity target = managed ? activeDefenseTarget(level, villager, duty, assignment, role, border, anchor)
                    : defenseTarget(level, villager, duty, assignment, role, anchor);
            if (target != null) {
                int leash = managed ? border.chaseRange() : 0;
                if (duty.combat.attack(level, villager, target, GuardEquipment.ranged(villager.getMainHandItem()), clock, null,
                        chaseArea(level, duty, movement, managed ? anchor : null, leash * leash))) {
                    if (movement != null) movement.pause();
                    return;
                }
                releaseTarget(level, villager, duty);
                duty.nextSearch = clock + 5;
            }
            duty.combat.disengage(villager);
            if (movement != null) {
                movement.tick(level, villager, clock, role == Role.CAVALRY ? 1.15F : 0.75F);
            } else {
                patrol(level, villager, duty, assignment, role, managed ? border : null);
            }
        }

        private void holdStandby(ServerLevel level, Villager villager, Duty duty) {
            var post = villager.getAttached(STANDBY_POST);
            if (post == null || !post.dimension().equals(level.dimension())) {
                post = GlobalPos.of(level.dimension(), villager.blockPosition().immutable());
                villager.setAttached(STANDBY_POST, post);
            }
            BlockPos stand = post.pos();
            if (distance(villager, stand) <= 4D || !level.hasChunkAt(stand) || clock < duty.nextMovement) return;
            duty.nextMovement = clock + 20 + Math.floorMod(villager.getUUID().hashCode(), 7);
            GuardCombat.goTo(villager, Vec3.atBottomCenterOf(stand), 0.75F);
        }

        private static ChaseArea chaseArea(ServerLevel level, Duty duty, GeneratedPatrolMovement movement,
                                           BlockPos anchor, double leashSquared) {
            GeneratedPatrolMovement wall = movement != null && movement.wall() ? movement : null;
            if (wall == null && anchor == null) return null;
            var previous = duty.chaseArea;
            if (previous == null || previous.level() != level || previous.wall() != wall
                    || !Objects.equals(previous.anchor(), anchor) || previous.leashSquared() != leashSquared) {
                duty.chaseArea = new ChaseArea(level, wall, anchor, leashSquared);
            }
            return duty.chaseArea;
        }

        private ServerPlayer escortCommander(ServerLevel level, Duty duty) {
            return duty.commandUntil >= clock && level.getEntity(duty.escortCommander) instanceof ServerPlayer commander
                    && commander.isAlive() && !commander.isSpectator() ? commander : null;
        }

        private static boolean escortThreat(ServerLevel level, Villager guard, ServerPlayer commander, LivingEntity target) {
            return target instanceof Enemy && validOpponent(level, guard, target)
                    && commander.distanceToSqr(guard) <= ESCORT_LEASH * ESCORT_LEASH
                    && commander.distanceToSqr(target) <= ESCORT_LEASH * ESCORT_LEASH;
        }

        private void escort(ServerLevel level, Villager guard, Duty duty, GeneratedPatrolMovement movement,
                            ServerPlayer commander) {
            releaseTarget(level, guard, duty);
            if (movement != null) movement.pause();
            LivingEntity threat = entity(level, duty.commandTarget);
            if (escortThreat(level, guard, commander, threat)
                    && duty.combat.attack(level, guard, threat, false, clock, duty.onOrderedHit,
                    chaseArea(level, duty, null, commander.blockPosition(), (ESCORT_LEASH - 1) * (ESCORT_LEASH - 1)))) return;
            duty.combat.disengage(guard);
            march(level, guard, duty);
        }

        private void march(ServerLevel level, Villager villager, Duty duty) {
            var destination = duty.commandDestination;
            var navigation = GuardCombat.navigation(villager);
            double distance = villager.distanceToSqr(destination);
            if (distance <= (navigation.isInProgress() ? 3.0 : 4.0)) {
                if (navigation.isInProgress()) GuardCombat.stopMovement(villager);
                return;
            }
            if (clock < duty.nextMovement || !level.hasChunkAt(BlockPos.containing(destination))) return;
            duty.nextMovement = clock + 12 + Math.floorMod(villager.getUUID().hashCode(), 5);
            if (villager.isSleeping()) villager.stopSleeping();
            GuardCombat.goTo(villager, destination, 1.05F);
        }

        private void refreshPatrol(Villager villager, Duty duty, Assignment assignment) {
            var commanded = duty.commandPatrol;
            boolean enabled = commanded != null || options.patrolEnabled();
            if (!enabled || duty.patrolAssignment != assignment) {
                if (duty.generated != null) GuardCombat.stopMovement(villager);
                duty.patrolAssignment = assignment;
                duty.generated = null;
                duty.nextPatrolLookup = 0;
            }
            if (!enabled || assignment == null || duty.generated != null
                    || clock < duty.nextPatrolLookup) return;
            duty.nextPatrolLookup = clock + 200;
            GeneratedPatrol route = commanded != null ? commanded : configuredPatrol.apply(villager, assignment);
            if (route != null) duty.generated = new GeneratedPatrolMovement(route, villager);
        }

        private void flee(ServerLevel level, Villager villager, Duty duty, Assignment assignment) {
            LivingEntity attacker = recentAttacker(villager);
            if (attacker != null) {
                alert(level, assignment.settlement(), attacker);
            }
            if (KingdomsMod.managesCivilianShelter(villager)) return;
            if (activeAlarm(level, assignment.settlement()) != null && clock >= duty.nextMovement
                    && level.hasChunkAt(assignment.station())) {
                duty.nextMovement = clock + 25;
                if (distance(villager, assignment.station()) > 4D) {
                    villager.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(assignment.station(), 0.95F, 1));
                }
            }
        }

        private LivingEntity defenseTarget(ServerLevel level, Villager villager, Duty duty, Assignment assignment, Role role,
                                           BlockPos anchor) {
            List<BlockPos> alternativePosts = duty.generated == null && options.patrolEnabled()
                    && (role == Role.PATROL || role == Role.CAVALRY) ? assignment.patrol() : List.of();
            LivingEntity previous = entity(level, duty.defenseTarget);
            if (inRange(level, villager, role, previous, anchor, alternativePosts)
                    && duty.combat.canPursue(previous, clock)) {
                return previous;
            }
            duty.defenseTarget = null;
            if (clock < duty.nextSearch
                    || distanceFromDuty(villager, anchor, alternativePosts) > (role.pursuit + 4) * (role.pursuit + 4)) {
                return null;
            }
            duty.nextSearch = clock + 18 + Math.floorMod(villager.getUUID().hashCode(), 7);
            LivingEntity recent = recentAttacker(villager);
            LivingEntity target = inRange(level, villager, role, recent, anchor, alternativePosts)
                    && duty.combat.canPursue(recent, clock) ? recent
                    : activeAlarm(level, assignment.settlement());
            if (!inRange(level, villager, role, target, anchor, alternativePosts) || !duty.combat.canPursue(target, clock)) {
                target = null;
                double nearest = Double.POSITIVE_INFINITY;
                boolean ranged = GuardEquipment.ranged(villager.getMainHandItem());
                for (Mob threat : level.getEntitiesOfClass(Mob.class,
                        villager.getBoundingBox().inflate(Math.min(role.pursuit, 24)), VillageDefense::spontaneousThreat)) {
                    double squared = villager.distanceToSqr(threat);
                    if (squared >= nearest || !inRange(level, villager, role, threat, anchor, alternativePosts)
                            || !duty.combat.canPursue(threat, clock)
                            || ranged && !villager.getSensing().hasLineOfSight(threat)) continue;
                    target = threat;
                    nearest = squared;
                }
            }
            if (target != null) {
                duty.defenseTarget = target.getUUID();
                alert(level, assignment.settlement(), target);
            }
            return target;
        }

        private LivingEntity activeDefenseTarget(ServerLevel level, Villager guard, Duty duty, Assignment assignment,
                                                  Role role, BorderDefense border, BlockPos anchor) {
            double leash = border.chaseRange();
            boolean ranged = GuardEquipment.ranged(guard.getMainHandItem());
            if (distance(guard, anchor) > leash * leash) {
                releaseTarget(level, guard, duty);
                return null;
            }
            LivingEntity previous = entity(level, duty.defenseTarget);
            if (defendLocally(level, guard, assignment, ranged, border, previous, leash, anchor,
                    previous != null && duty.combat.holdsFocusThroughCover(previous, clock))
                    && duty.combat.canPursue(previous, clock)
                    && (clock < duty.renewFocusAt || reserveFocus(border, guard, previous, duty, ranged))) return previous;
            releaseTarget(level, guard, duty);
            if (clock < duty.nextSearch) return null;
            duty.nextSearch = clock + 14 + Math.floorMod(guard.getUUID().hashCode(), 7);
            LivingEntity reported = activeAlarm(level, assignment.settlement());
            var nearby = new ArrayList<LivingEntity>();
            if (defendLocally(level, guard, assignment, ranged, border, reported, leash, anchor, false)
                    && duty.combat.canPursue(reported, clock)) nearby.add(reported);
            level.getEntities(EntityTypeTest.forClass(LivingEntity.class),
                    guard.getBoundingBox().inflate(Math.min(leash, ranged ? 27 : 32)),
                    candidate -> candidate != reported && duty.combat.canPursue(candidate, clock)
                            && defendLocally(level, guard, assignment, ranged, border, candidate, leash, anchor, false),
                    nearby, MAX_SEARCH_RESULTS);
            nearby.sort(Comparator.comparingDouble(guard::distanceToSqr));
            for (LivingEntity target : nearby) {
                if (!reserveFocus(border, guard, target, duty, ranged)) continue;
                duty.defenseTarget = target.getUUID();
                alert(level, assignment.settlement(), target);
                return target;
            }
            return null;
        }

        private boolean reserveFocus(BorderDefense border, Villager guard, LivingEntity target, Duty duty, boolean ranged) {
            if (!border.reserve(guard, target, ranged)) return false;
            // Renew within the border's focus timeout rather than rewriting the reservation every AI update.
            duty.renewFocusAt = clock + 12;
            return true;
        }

        private static boolean defendLocally(ServerLevel level, Villager guard, Assignment assignment, boolean ranged,
                                             BorderDefense border, LivingEntity candidate, double leash, BlockPos anchor,
                                             boolean retainsFocus) {
            if (candidate == null || distance(candidate, anchor) > leash * leash) {
                return false;
            }
            double engagement = ranged ? Math.min(leash, 27) : leash;
            return guard.distanceToSqr(candidate) <= engagement * engagement
                    && validOpponent(level, guard, candidate)
                    && border.shouldEngage(level, guard, assignment, candidate)
                    && (!ranged || retainsFocus || guard.getSensing().hasLineOfSight(candidate));
        }

        private void releaseTarget(ServerLevel level, Villager guard, Duty duty) {
            if (duty.defenseTarget == null) return;
            var border = BorderDefense.active(level);
            if (border != null) border.release(guard, duty.defenseTarget);
            duty.defenseTarget = null;
            duty.renewFocusAt = 0;
        }

        private static boolean inRange(ServerLevel level, Villager villager, Role role, LivingEntity target, BlockPos anchor,
                                       List<BlockPos> alternativePosts) {
            return target != null && villager.distanceToSqr(target) < (role.pursuit + 3) * (role.pursuit + 3)
                    && distanceFromDuty(target, anchor, alternativePosts) <= role.pursuit * role.pursuit
                    && validOpponent(level, villager, target);
        }

        private static double distanceFromDuty(LivingEntity target, BlockPos anchor, List<BlockPos> alternativePosts) {
            double anchorDistance = distance(target, anchor);
            for (BlockPos post : alternativePosts) {
                anchorDistance = Math.min(anchorDistance, distance(target, post));
            }
            return anchorDistance;
        }

        private void patrol(ServerLevel level, Villager villager, Duty duty, Assignment assignment, Role role, BorderDefense border) {
            if (clock < duty.nextMovement) {
                return;
            }
            duty.nextMovement = clock + 20 + Math.floorMod(villager.getUUID().hashCode(), 5);
            boolean returning = border != null
                    && distance(villager, assignment.station()) > border.chaseRange() * border.chaseRange();
            var route = options.patrolEnabled() && !returning ? assignment.patrol() : List.<BlockPos>of();
            BlockPos destination = route.isEmpty() ? assignment.station() : route.get(Math.floorMod(duty.waypoint, route.size()));
            if (!level.hasChunkAt(destination)) {
                return;
            }
            if (distance(villager, destination) <= 3D) {
                if (duty.waitAtPost == 0) {
                    duty.waitAtPost = clock + 35 + Math.floorMod(villager.getUUID().hashCode(), 60);
                }
                if (!route.isEmpty() && clock >= duty.waitAtPost) {
                    duty.waypoint = (duty.waypoint + 1) % route.size();
                    duty.waitAtPost = 0;
                }
                if (GuardCombat.navigation(villager).isInProgress()) GuardCombat.stopMovement(villager);
                return;
            }
            if (villager.isSleeping()) {
                villager.stopSleeping();
            }
            GuardCombat.goTo(villager, destination, role == Role.CAVALRY ? 1.15F : 0.75F);
        }

        private void alert(ServerLevel level, UUID settlementId, LivingEntity attacker) {
            Alarm prior = alarms.get(settlementId);
            long lastNotice = prior == null ? -ALARM_DURATION : prior.lastNotice();
            if (clock - lastNotice >= ALARM_DURATION) {
                Component message = Component.translatable("kingdomsofmc.defense.alarm");
                level.players().stream().filter(player -> player.distanceToSqr(attacker) < 36 * 36)
                        .forEach(player -> player.sendSystemMessage(message));
                lastNotice = clock;
            }
            alarms.put(settlementId, new Alarm(level, attacker.getUUID(), clock + ALARM_DURATION, lastNotice));
        }

        private LivingEntity activeAlarm(ServerLevel level, UUID settlementId) {
            Alarm alarm = alarms.get(settlementId);
            return alarm != null && alarm.level() == level && alarm.expires() > clock ? entity(level, alarm.threat()) : null;
        }
    }

    private static double distance(LivingEntity entity, BlockPos position) {
        return entity.distanceToSqr(position.getX() + 0.5, position.getY(), position.getZ() + 0.5);
    }

    private static LivingEntity entity(ServerLevel level, UUID id) {
        return id != null && level.getEntity(id) instanceof LivingEntity entity ? entity : null;
    }

    private static LivingEntity recentAttacker(Villager villager) {
        LivingEntity attacker = villager.getLastHurtByMob();
        return villager.level() instanceof ServerLevel level && validOpponent(level, villager, attacker)
                && villager.tickCount - villager.getLastHurtByMobTimestamp() < 100 ? attacker : null;
    }

    private static void equipMount(ServerLevel level, Villager cavalry) {
        var attachments = (AttachmentTarget) cavalry;
        if (cavalry.isPassenger() || attachments.getAttachedOrElse(CAVALRY_MOUNT_ISSUED, false)) {
            return;
        }
        Horse horse = EntityTypes.HORSE.create(level, EntitySpawnReason.STRUCTURE);
        if (horse == null) {
            return;
        }
        for (BlockPos candidate : BlockPos.withinBoxByManhattanDistance(cavalry.blockPosition(), 2, 0, 2)) {
            if (candidate.equals(cavalry.blockPosition()) || !level.hasChunkAt(candidate)
                    || level.getBlockState(candidate.below()).getCollisionShape(level, candidate.below()).isEmpty()) {
                continue;
            }
            horse.setPos(Vec3.atBottomCenterOf(candidate));
            if (!level.noCollision(horse, horse.getBoundingBox()) || !level.addFreshEntity(horse)) {
                continue;
            }
            horse.setTamed(true);
            horse.setPersistenceRequired();
            horse.setItemSlot(EquipmentSlot.SADDLE, new ItemStack(Items.SADDLE));
            horse.setDropChance(EquipmentSlot.SADDLE, 0F);
            attachments.setAttached(CAVALRY_MOUNT_ISSUED, true);
            cavalry.startRiding(horse, true, true);
            return;
        }
    }
}
