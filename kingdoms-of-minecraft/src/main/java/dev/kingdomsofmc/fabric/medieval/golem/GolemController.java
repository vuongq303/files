package dev.kingdomsofmc.fabric.medieval.golem;

import dev.kingdomsofmc.fabric.IronChains;
import dev.kingdomsofmc.fabric.territory.protection.FriendlyFire;
import dev.kingdomsofmc.fabric.undead.mixin.MobGoalsAccess;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;

/** Coordinates loaded Iron Golems. Combat and forge path updates stay on the server thread. */
public final class GolemController {
    private static final int SAMPLE_INTERVAL = 10;
    private static final int MAX_PER_SLOT = 32;
    private static final int MAX_CHARGES = 32;
    private static final int TARGET_SIGHT_GRACE = 60;
    private static final Identifier GUARD_ATTACK = id("guardian_attack");
    private static final Identifier GUARD_RESISTANCE = id("guardian_knockback");
    private static final Identifier WARDEN_ATTRIBUTES = id("warden_attributes");
    private static final List<Stat> STATS = List.of(
            new Stat(Attributes.MAX_HEALTH, GolemOptions::maxHealth), new Stat(Attributes.ARMOR, GolemOptions::armor),
            new Stat(Attributes.ARMOR_TOUGHNESS, GolemOptions::armorToughness), new Stat(Attributes.ATTACK_DAMAGE, GolemOptions::attackDamage),
            new Stat(Attributes.KNOCKBACK_RESISTANCE, GolemOptions::knockbackResistance),
            new Stat(Attributes.FOLLOW_RANGE, GolemOptions::detectionRange), new Stat(Attributes.MOVEMENT_SPEED, GolemOptions::movementSpeed));
    private static final AttachmentType<GolemMemory> MEMORY = AttachmentRegistry.createPersistent(
            id("golem_tactics"), GolemMemory.CODEC);
    private static final Map<MinecraftServer, GolemController> RUNNING = new IdentityHashMap<>();

    public enum State {
        IDLE, PATROLLING, GUARDING, COMBAT, DEFENDING, USING_SKILL, RETREATING, WAITING_REPAIR, REPAIRING, RETURNING
    }

    private record Stat(Holder<Attribute> type, ToDoubleFunction<GolemOptions> value) {}

    static final class Watch {
        final IronGolem golem;
        final int slot;
        final Goal controlledMovement;
        final Goal controlledTargets;
        GolemOptions applied;
        boolean attributesChecked;
        boolean movementReady;
        State state = State.IDLE;
        LivingEntity combatTarget;
        GolemSkills.Charge charge;
        GolemSupport.RepairSite repairSite;
        GlobalPos reservation;
        BlockPos fallback;
        BlockPos rally;
        BlockPos patrolDuty;
        BlockPos patrolPost;
        long lastTargetSight;
        long nextPath;
        long nextSmithPath;
        long nextRepair;
        long stationSince;
        long stationRetry;
        long nextSelfDefense;
        long returnUntil;
        long slamEnds;
        int patrolPoint;

        Watch(IronGolem golem) {
            this.golem = golem;
            slot = Math.floorMod(golem.getUUID().hashCode(), SAMPLE_INTERVAL);
            controlledMovement = new Goal() {
                {
                    setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
                }

                @Override
                public boolean canUse() {
                    return IronChains.isLinked(golem) || WardenGolem.isWarden(golem)
                            && (retreating() || charge != null || state == State.RETURNING || golem.getTarget() == null);
                }

                @Override
                public void start() {
                    // The previous Vanilla MOVE goal has stopped and can no longer clear a newly assigned path.
                    movementReady = true;
                }

                @Override
                public void stop() {
                    movementReady = false;
                    if (!IronChains.isLinked(golem)) golem.getNavigation().stop();
                }
            };
            controlledTargets = new Goal() {
                {
                    setFlags(EnumSet.of(Flag.TARGET));
                }

                @Override
                public boolean canUse() {
                    return WardenGolem.isWarden(golem);
                }
            };
        }

        boolean retreating() {
            return state == State.RETREATING || state == State.WAITING_REPAIR || state == State.REPAIRING;
        }

    }

    private final Supplier<GolemOptions> options;
    private final Function<MinecraftServer, GolemSupport> lookup;
    private final MinecraftServer server;
    private final Map<UUID, Watch> loaded = new HashMap<>();
    private final Map<UUID, Watch> charging = new HashMap<>();
    private final List<ArrayDeque<Watch>> schedule = new ArrayList<>(SAMPLE_INTERVAL);
    private final GolemRepair repairs = new GolemRepair();

    private GolemController(MinecraftServer server, Supplier<GolemOptions> options,
                            Function<MinecraftServer, GolemSupport> lookup) {
        this.server = server;
        this.options = options;
        this.lookup = lookup;
        for (int i = 0; i < SAMPLE_INTERVAL; i++) {
            schedule.add(new ArrayDeque<>());
        }
    }

    public static void register(Supplier<GolemOptions> options, Function<MinecraftServer, GolemSupport> support) {
        WardenGolem.initialize();
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof IronGolem golem) {
                RUNNING.computeIfAbsent(level.getServer(), server -> new GolemController(server, options, support))
                        .loaded(golem);
            }
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (entity instanceof IronGolem golem) {
                GolemController controller = RUNNING.get(level.getServer());
                if (controller != null) {
                    controller.unloaded(golem);
                }
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            GolemController controller = RUNNING.get(server);
            if (controller != null) {
                controller.tick();
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(RUNNING::remove);
    }

    public static boolean blocksVanillaTarget(IronGolem golem, LivingEntity target) {
        if (IronChains.isLinked(golem) || friendly(golem, target)) return true;
        GolemController controller = controller(golem);
        if (controller == null || !WardenGolem.isWarden(golem) || !controller.options.get().enabled()) {
            return false;
        }
        Watch watch = controller.loaded.get(golem.getUUID());
        return (watch != null && (watch.retreating() || watch.combatTarget != null
                && watch.combatTarget != target && watch.combatTarget.isAlive()))
                || (!controller.options.get().friendlyFire() && protectedEntity(controller.support(), golem, target));
    }

    public static float incomingDamage(IronGolem golem, float amount) {
        GolemController controller = controller(golem);
        return controller != null && WardenGolem.isWarden(golem) && controller.options.get().enabled() && controller.options.get().guardianModeEnabled()
                && memory(golem).guardianUntil() > controller.time() ? amount * 0.5F : amount;
    }

    public static String inspect(IronGolem golem) {
        GolemController controller = controller(golem);
        Watch watch = controller == null ? null : controller.loaded.get(golem.getUUID());
        if (watch == null) {
            return "IDLE";
        }
        long now = controller.time();
        GolemMemory memory = memory(golem);
        return "%s · HP %.0f/%.0f · slam %ds · charge %ds · guardian %ds".formatted(watch.state, golem.getHealth(),
                golem.getMaxHealth(), seconds(memory.slamReady(), now), seconds(memory.chargeReady(), now),
                seconds(memory.guardianReady(), now));
    }

    /** Defer state and status labels to the observing client's selected language. */
    public static Component describeForClient(IronGolem golem) {
        GolemController controller = controller(golem);
        Watch watch = controller == null ? null : controller.loaded.get(golem.getUUID());
        State state = watch == null ? State.IDLE : watch.state;
        GolemMemory memory = watch == null ? GolemMemory.INITIAL : memory(golem);
        long now = controller == null ? 0 : controller.time();
        return Component.translatable("kingdomsofmc.panel.golem_status",
                Component.translatable("kingdomsofmc.status." + state.name().toLowerCase(Locale.ROOT)),
                Math.round(golem.getHealth()), Math.round(golem.getMaxHealth()), seconds(memory.slamReady(), now),
                seconds(memory.chargeReady(), now), seconds(memory.guardianReady(), now));
    }

    public static boolean repair(IronGolem golem) {
        GolemController controller = controller(golem);
        Watch watch = controller == null ? null : controller.loaded.get(golem.getUUID());
        if (watch == null || !WardenGolem.isWarden(golem) || !controller.options.get().enabled() || !controller.options.get().autoRepairEnabled()
                || golem.getHealth() >= golem.getMaxHealth() || controller.support().findForge(golem).isEmpty()) {
            return false;
        }
        controller.enterRetreat(watch, controller.support());
        return true;
    }

    static GolemMemory memory(IronGolem golem) {
        return ((AttachmentTarget) golem).getAttachedOrElse(MEMORY, GolemMemory.INITIAL);
    }

    static void update(IronGolem golem, GolemMemory memory) {
        ((AttachmentTarget) golem).setAttached(MEMORY, memory);
    }

    static void change(Watch watch, State state, GolemSupport support) {
        if (watch.state != state) {
            watch.state = state;
            support.report(watch.golem, state.name());
        }
    }

    static boolean hostile(GolemSupport support, IronGolem golem, LivingEntity living) {
        return living.isAlive() && living != golem && !friendly(golem, living)
                && !protectedEntity(support, golem, living)
                && (living instanceof Enemy || support.enemyOf(golem, living)) && golem.canAttack(living);
    }

    private static boolean friendly(IronGolem golem, LivingEntity target) {
        return golem.level() instanceof ServerLevel level && FriendlyFire.blocks(level, golem, target);
    }

    private static boolean protectedEntity(GolemSupport support, IronGolem golem, LivingEntity living) {
        if (golem == living || golem.isAlliedTo(living) || support.friendOf(golem, living)) {
            return true;
        }
        return (living instanceof Villager || living instanceof IronGolem || living instanceof Player)
                && !support.enemyOf(golem, living);
    }

    private static GolemController controller(IronGolem golem) {
        return golem.level() instanceof ServerLevel level ? RUNNING.get(level.getServer()) : null;
    }

    private void loaded(IronGolem golem) {
        Watch previous = loaded.get(golem.getUUID());
        if (previous != null) {
            unload(previous);
        }
        Watch watch = new Watch(golem);
        loaded.put(golem.getUUID(), watch);
        schedule.get(watch.slot).addLast(watch);
        ((MobGoalsAccess) golem).kingdoms$goals().addGoal(0, watch.controlledMovement);
        ((MobGoalsAccess) golem).kingdoms$targets().addGoal(0, watch.controlledTargets);
        if (refreshOwnership(watch, options.get(), support()) && memory(golem).retreating()) {
            watch.state = State.RETREATING;
        }
    }

    public static void refreshOwnership(IronGolem golem) {
        var controller = controller(golem);
        if (controller == null) return;
        Watch watch = controller.loaded.get(golem.getUUID());
        if (watch != null && watch.golem == golem) controller.refreshOwnership(watch, controller.options.get(), controller.support());
    }

    private boolean refreshOwnership(Watch watch, GolemOptions settings, GolemSupport support) {
        IronGolem golem = watch.golem;
        if (support == GolemSupport.NONE) return WardenGolem.isWarden(golem);
        boolean authorized = settings.enabled() && support.kingdomGuard(golem);
        if (WardenGolem.update(golem, authorized) && !authorized) {
            charging.remove(golem.getUUID(), watch);
            GolemSkills.stopCharge(watch);
            repairs.release(watch);
            watch.combatTarget = null;
            watch.patrolDuty = null;
            watch.patrolPost = null;
            golem.getNavigation().stop();
            golem.setTarget(null);
            modifier(golem, Attributes.ATTACK_DAMAGE, GUARD_ATTACK, 0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL, false);
            modifier(golem, Attributes.KNOCKBACK_RESISTANCE, GUARD_RESISTANCE, 0, AttributeModifier.Operation.ADD_VALUE, false);
            change(watch, State.IDLE, support);
        }
        applyAttributes(watch, settings, authorized);
        return authorized;
    }

    private void unloaded(IronGolem golem) {
        Watch watch = loaded.get(golem.getUUID());
        if (watch != null && watch.golem == golem) {
            unload(watch);
        }
    }

    private void unload(Watch watch) {
        loaded.remove(watch.golem.getUUID());
        schedule.get(watch.slot).remove(watch);
        charging.remove(watch.golem.getUUID());
        repairs.release(watch);
        ((MobGoalsAccess) watch.golem).kingdoms$goals().removeGoal(watch.controlledMovement);
        ((MobGoalsAccess) watch.golem).kingdoms$targets().removeGoal(watch.controlledTargets);
    }

    private void tick() {
        long now = time();
        GolemOptions settings = options.get();
        GolemSupport support = support();
        for (Watch watch : List.copyOf(charging.values())) {
            if (charging.get(watch.golem.getUUID()) != watch) {
                continue;
            }
            if (!WardenGolem.isWarden(watch.golem) || !settings.enabled() || !settings.ironChargeEnabled()
                    || IronChains.isLinked(watch.golem) || !isTicking(watch.golem)
                    || !GolemSkills.tickCharge(watch, settings, support, now)) {
                charging.remove(watch.golem.getUUID(), watch);
                GolemSkills.stopCharge(watch);
            }
        }
        var batch = schedule.get((int) (now % SAMPLE_INTERVAL));
        int count = Math.min(batch.size(), MAX_PER_SLOT);
        for (int i = 0; i < count; i++) {
            Watch watch = batch.removeFirst();
            batch.addLast(watch);
            if (isTicking(watch.golem)) {
                sample(watch, settings, support, now);
            }
        }
    }

    private void sample(Watch watch, GolemOptions settings, GolemSupport support, long now) {
        IronGolem golem = watch.golem;
        LivingEntity currentTarget = golem.getTarget();
        if (currentTarget != null && friendly(golem, currentTarget)) golem.setTarget(null);
        if (!refreshOwnership(watch, settings, support)) return;
        GolemMemory tactics = memory(golem);
        boolean guardian = settings.guardianModeEnabled() && tactics.guardianUntil() > now;
        modifier(golem, Attributes.ATTACK_DAMAGE, GUARD_ATTACK, 0.25, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL,
                guardian);
        modifier(golem, Attributes.KNOCKBACK_RESISTANCE, GUARD_RESISTANCE, 0.25,
                AttributeModifier.Operation.ADD_VALUE, guardian);
        if (IronChains.isLinked(golem)) {
            watch.combatTarget = null;
            watch.patrolPost = null;
            golem.setTarget(null);
            repairs.release(watch);
            return;
        }
        double health = golem.getHealth() / golem.getMaxHealth() * 100;
        if (health < settings.retreatHealthPercent() || tactics.retreating() || watch.retreating()) {
            if (!watch.retreating()) {
                enterRetreat(watch, support);
            }
            repairs.tick(watch, settings, support, now);
            return;
        }
        if (watch.charge != null) {
            return;
        }
        if (watch.state == State.RETURNING) {
            if (repairs.returnToDuty(watch, support, now)) {
                return;
            }
            change(watch, State.GUARDING, support);
        }

        BlockPos post = support.dutyPosition(golem).orElse(null);
        Vec3 duty = post == null ? null : Vec3.atBottomCenterOf(post);
        double leash = settings.detectionRange() * settings.detectionRange();
        LivingEntity primary = watch.combatTarget;
        boolean retained = primary != null && inRange(golem, primary, duty, leash) && hostile(support, golem, primary);
        boolean visible = retained && golem.hasLineOfSight(primary);
        if (visible) watch.lastTargetSight = now;
        if (!retained || now - watch.lastTargetSight > TARGET_SIGHT_GRACE) {
            watch.combatTarget = null;
            List<LivingEntity> candidates = GolemSkills.targets(golem, settings.detectionRange(),
                    target -> (duty == null || target.distanceToSqr(duty) <= leash) && hostile(support, golem, target));
            LivingEntity attacker = golem.getLastHurtByMob();
            if (attacker != null && golem.tickCount - golem.getLastHurtByMobTimestamp() <= TARGET_SIGHT_GRACE
                    && candidates.contains(attacker) && golem.hasLineOfSight(attacker)) {
                primary = attacker;
            } else {
                primary = candidates.stream().filter(golem::hasLineOfSight)
                        .min(Comparator.comparingDouble(golem::distanceToSqr)).orElse(null);
            }
            visible = primary != null;
            if (visible) watch.lastTargetSight = now;
            watch.combatTarget = primary;
        }
        if (golem.getTarget() != primary) golem.setTarget(primary);
        if (primary == null) {
            if (guardian) {
                GolemSkills.guardianParticles(golem);
                change(watch, State.DEFENDING, support);
            } else {
                guard(watch, post, support, now);
            }
            return;
        }
        watch.patrolPost = null;
        boolean guardianReady = settings.guardianModeEnabled() && health < 60 && now >= tactics.guardianReady();
        boolean slamReady = settings.earthquakeEnabled() && now >= tactics.slamReady();
        double skillRange = Math.min(settings.detectionRange(), guardianReady ? 12 : 6);
        List<LivingEntity> meleeThreats = !guardian && (guardianReady || slamReady)
                ? GolemSkills.targets(golem, skillRange, target -> (duty == null || target.distanceToSqr(duty) <= leash)
                        && hostile(support, golem, target)) : List.of();
        if (guardian) {
            GolemSkills.guardianTick(golem, support);
            change(watch, State.DEFENDING, support);
        } else if (guardianReady && GolemSkills.guardianNeeded(golem, meleeThreats)) {
            GolemSkills.startGuardian(golem, support, now);
            modifier(golem, Attributes.ATTACK_DAMAGE, GUARD_ATTACK, 0.25,
                    AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL, true);
            modifier(golem, Attributes.KNOCKBACK_RESISTANCE, GUARD_RESISTANCE, 0.25,
                    AttributeModifier.Operation.ADD_VALUE, true);
            change(watch, State.DEFENDING, support);
        } else if (slamReady && GolemSkills.canSlam(golem, meleeThreats)) {
            GolemSkills.slam(golem, settings, support, now);
            watch.slamEnds = now + 10;
            change(watch, State.USING_SKILL, support);
        } else if (visible && settings.ironChargeEnabled() && now >= tactics.chargeReady()
                && charging.size() < MAX_CHARGES && GolemSkills.startCharge(watch, primary, now)) {
            charging.put(golem.getUUID(), watch);
            change(watch, State.USING_SKILL, support);
        } else if (now >= watch.slamEnds) {
            change(watch, State.COMBAT, support);
        }
    }

    private static boolean inRange(IronGolem golem, LivingEntity target, Vec3 duty, double rangeSquared) {
        return target.level() == golem.level() && golem.distanceToSqr(target) <= rangeSquared
                && (duty == null || target.distanceToSqr(duty) <= rangeSquared);
    }

    private void guard(Watch watch, BlockPos duty, GolemSupport support, long now) {
        var golem = watch.golem;
        if (duty == null) {
            if (watch.patrolPost != null) golem.getNavigation().stop();
            watch.patrolPost = null;
            watch.patrolDuty = null;
            change(watch, State.IDLE, support);
        } else if (golem.distanceToSqr(duty.getX() + 0.5, duty.getY(), duty.getZ() + 0.5) > 12 * 12) {
            watch.patrolPost = null;
            watch.patrolDuty = null;
            change(watch, State.RETURNING, support);
            watch.returnUntil = now + 200;
            watch.nextPath = now;
        } else {
            GolemSkills.patrol(watch, duty, support, now);
        }
    }

    private void enterRetreat(Watch watch, GolemSupport support) {
        charging.remove(watch.golem.getUUID());
        GolemSkills.stopCharge(watch);
        update(watch.golem, memory(watch.golem).retreat(true));
        watch.combatTarget = null;
        watch.patrolPost = null;
        watch.patrolDuty = null;
        watch.golem.setTarget(null);
        watch.golem.getNavigation().stop();
        watch.rally = support.dutyPosition(watch.golem).orElse(watch.golem.blockPosition());
        watch.nextPath = 0;
        change(watch, State.RETREATING, support);
    }

    private static boolean isTicking(IronGolem golem) {
        return golem.isAlive() && golem.level() instanceof ServerLevel level
                && level.areEntitiesActuallyLoadedAndTicking(golem.chunkPosition());
    }

    private static void applyAttributes(Watch watch, GolemOptions settings, boolean authorized) {
        GolemOptions desired = authorized ? settings : null;
        if (watch.attributesChecked && Objects.equals(desired, watch.applied)) return;
        IronGolem golem = watch.golem;
        float previousMax = golem.getMaxHealth();
        double healthRatio = golem.getHealth() / (double) previousMax;
        boolean legacy = !watch.attributesChecked && (legacyStats(golem, settings) || legacyStats(golem, GolemOptions.defaults()));
        watch.attributesChecked = true;
        watch.applied = desired;
        var defaults = DefaultAttributes.getSupplier(EntityTypes.IRON_GOLEM);
        for (Stat stat : STATS) {
            var attribute = golem.getAttribute(stat.type());
            if (attribute == null) continue;
            attribute.removeModifier(WARDEN_ATTRIBUTES);
            if (legacy) attribute.setBaseValue(defaults.getBaseValue(stat.type()));
            if (authorized) {
                double change = stat.value().applyAsDouble(settings) - attribute.getBaseValue();
                if (change != 0) attribute.addPermanentModifier(new AttributeModifier(WARDEN_ATTRIBUTES, change, AttributeModifier.Operation.ADD_VALUE));
            }
        }
        if (golem.isAlive() && golem.getMaxHealth() != previousMax) {
            golem.setHealth((float) Math.min(golem.getMaxHealth(), healthRatio * golem.getMaxHealth()));
        }
    }

    private static boolean legacyStats(IronGolem golem, GolemOptions settings) {
        return STATS.stream().allMatch(stat -> {
            var attribute = golem.getAttribute(stat.type());
            return attribute != null && Double.compare(attribute.getBaseValue(), stat.value().applyAsDouble(settings)) == 0;
        });
    }

    private static void modifier(IronGolem golem, Holder<Attribute> type, Identifier id, double value,
                                 AttributeModifier.Operation operation, boolean active) {
        var attribute = golem.getAttribute(type);
        if (attribute != null && active != attribute.hasModifier(id)) {
            if (active) attribute.addTransientModifier(new AttributeModifier(id, value, operation));
            else attribute.removeModifier(id);
        }
    }

    private long time() {
        return server.overworld().getGameTime();
    }

    private GolemSupport support() {
        GolemSupport support = lookup.apply(server);
        return support == null ? GolemSupport.NONE : support;
    }

    private static long seconds(long then, long now) {
        return Math.max(0, (then - now + 19) / 20);
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("kingdomsofmc", path);
    }
}
