package dev.kingdomsofmc.fabric.undead;

import dev.kingdomsofmc.fabric.castle.Castles;
import dev.kingdomsofmc.fabric.territory.gate.GateService;
import dev.kingdomsofmc.fabric.territory.gate.GateService.ZombieGate;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Supplier;

/** Adds short coordinated approaches, leaving ordinary targeting and melee to vanilla. */
public final class ZombieTactics {
    public record Options(boolean enabled, double nightSpawnMultiplier) {
        public Options {
            if (!Double.isFinite(nightSpawnMultiplier) || nightSpawnMultiplier < 0 || nightSpawnMultiplier > 4) {
                throw new IllegalArgumentException("Zombie night spawn multiplier must be in 0–4.");
            }
        }

        public static Options defaults() {
            return new Options(true, 1.5);
        }
    }

    private static final int MAX_NATURAL_PACK = 16;
    private static final int MAX_ALLIES = 8;
    private static final int MAX_PATH_ATTEMPTS = 3;
    private static final int LEVEL_PATHS_PER_TICK = 8;
    private static final int[] STEP_HEIGHTS = {0, -1, 1, -2, 2};
    private static final int[][] RING = {{0, -3}, {2, -2}, {3, 0}, {2, 2}, {0, 3}, {-2, 2}, {-3, 0}, {-2, -2}};
    private static final WeakHashMap<ServerLevel, PathBudget> PATH_BUDGETS = new WeakHashMap<>();
    private static Supplier<Options> options = Options::defaults;

    private static final class PathBudget {
        long tick = Long.MIN_VALUE;
        int used;
    }

    private ZombieTactics() {}

    public static void register(Supplier<Options> settings) {
        options = settings;
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof Zombie zombie && zombie.getType() == EntityTypes.ZOMBIE && goal(zombie) == null) {
                zombie.getGoalSelector().addGoal(1, new ApproachGoal(zombie));
            }
        });
    }

    public static boolean operational(Zombie zombie, ServerLevel level) {
        return options.get().enabled() && zombie.getType() == EntityTypes.ZOMBIE && zombie.isAlive()
                && !zombie.isNoAi() && !zombie.isPassenger() && !zombie.isInWater()
                && !zombie.entityTags().contains(Castles.GUARD_TAG)
                && level.getDifficulty() != Difficulty.PEACEFUL && ZombieCycle.isNight(level);
    }

    public static boolean denyNaturalSpawn(EntityType<?> type, EntitySpawnReason reason) {
        return type == EntityTypes.ZOMBIE && reason == EntitySpawnReason.NATURAL
                && options.get().nightSpawnMultiplier() == 0;
    }

    public static int nightPackSize(ServerLevel level, EntityType<?> type, int ordinary) {
        if (type != EntityTypes.ZOMBIE || !ZombieCycle.isNight(level)) return ordinary;
        double scale = options.get().nightSpawnMultiplier();
        if (scale == 1 || ordinary <= 0) return ordinary;
        if (scale == 0) return 0;
        return (int) Math.clamp(Math.round(ordinary * scale), 1, Math.max(ordinary, MAX_NATURAL_PACK));
    }

    private static ApproachGoal goal(Zombie zombie) {
        for (var wrapped : zombie.getGoalSelector().getAvailableGoals()) {
            if (wrapped.getGoal() instanceof ApproachGoal approach) return approach;
        }
        return null;
    }

    private static boolean takePathBudget(ServerLevel level) {
        var budget = PATH_BUDGETS.computeIfAbsent(level, ignored -> new PathBudget());
        long tick = level.getGameTime();
        if (budget.tick != tick) {
            budget.tick = tick;
            budget.used = 0;
        }
        if (budget.used >= LEVEL_PATHS_PER_TICK) return false;
        budget.used++;
        return true;
    }

    private static BlockPos walkableNear(ServerLevel level, BlockPos ideal) {
        if (!level.hasChunkAt(ideal)) return null;
        for (int vertical : STEP_HEIGHTS) {
            var feet = ideal.above(vertical);
            var floor = feet.below();
            var head = feet.above();
            if (!level.isInsideBuildHeight(floor) || !level.isInsideBuildHeight(head)) continue;
            if (level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP)
                    && level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                    && level.getBlockState(head).getCollisionShape(level, head).isEmpty()
                    && level.getFluidState(feet).isEmpty()) return feet;
        }
        return null;
    }

    private static final class ApproachGoal extends Goal {
        private final Zombie zombie;
        private final int stagger;
        private int alternate;
        private long nextDecision;
        private long deadline;
        private long lastMove;
        private long nextStrike;
        private UUID unreachableGate;
        private long retryGateAt;
        private Vec3 lastPosition;
        private BlockPos destination;
        private BlockPos quarryStart;
        private LivingEntity quarry;
        private GateService gates;
        private ZombieGate gate;
        private Path route;

        private ApproachGoal(Zombie zombie) {
            this.zombie = zombie;
            this.stagger = Math.floorMod(zombie.getUUID().hashCode(), 13);
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override
        public boolean canUse() {
            if (!(zombie.level() instanceof ServerLevel level) || !operational(zombie, level)) return false;
            long now = level.getGameTime();
            if (now < nextDecision) return false;
            nextDecision = now + 14 + stagger;
            var allies = allies(level);
            LivingEntity target = target(allies);
            int sector = allies.indexOf(zombie) + alternate;
            gates = GateService.active(level);
            if (gates != null) {
                var candidate = gates.zombieGate(zombie, now < retryGateAt ? unreachableGate : null).orElse(null);
                if (candidate != null && focusGate(candidate, target, allies.size())) {
                    if (approachGate(level, candidate, allies, sector)) {
                        gate = candidate;
                        return true;
                    }
                    deferGate(candidate, now);
                }
            }
            if (allies.size() < 2 || target == null || zombie.isWithinMeleeAttackRange(target)) return false;
            for (int attempt = 0; attempt < MAX_PATH_ATTEMPTS; attempt++) {
                int[] offset = RING[Math.floorMod(sector + attempt * 3, RING.length)];
                var stand = target.blockPosition().offset(offset[0], 0, offset[1]);
                if (!plan(level, allies, stand)) continue;
                quarry = target;
                quarryStart = target.blockPosition();
                return true;
            }
            alternate++;
            return false;
        }

        private List<Zombie> allies(ServerLevel level) {
            var result = new ArrayList<Zombie>();
            result.add(zombie);
            level.getEntities(EntityTypes.ZOMBIE, zombie.getBoundingBox().inflate(11, 4, 11),
                    other -> other != zombie && other.distanceToSqr(zombie) <= 121
                            && operational(other, level), result, MAX_ALLIES);
            result.sort(Comparator.comparing(Zombie::getUUID));
            return result;
        }

        private LivingEntity target(List<Zombie> allies) {
            var own = zombie.getTarget();
            if (valid(own)) return own;
            for (Zombie teammate : allies) {
                var shared = teammate.getTarget();
                if (!valid(shared)) continue;
                zombie.setTarget(shared);
                return shared;
            }
            return null;
        }

        private boolean valid(LivingEntity target) {
            return (target instanceof Player || target instanceof AbstractVillager || target instanceof IronGolem)
                    && target.isAlive() && !target.isSpectator() && zombie.canAttack(target)
                    && (!(target instanceof Player player) || !player.isCreative()) && zombie.distanceToSqr(target) <= 625;
        }

        private boolean focusGate(ZombieGate candidate, LivingEntity target, int allies) {
            double distance = zombie.distanceToSqr(Vec3.atBottomCenterOf(candidate.shape().center()));
            if (target == null) return distance <= 36 || allies >= 2;
            var delta = target.blockPosition().subtract(candidate.shape().center());
            boolean targetBeyond = delta.getX() * candidate.side().getStepX() + delta.getZ() * candidate.side().getStepZ() <= 0;
            return targetBeyond && (!zombie.getSensing().hasLineOfSight(target) || distance <= 64);
        }

        private boolean approachGate(ServerLevel level, ZombieGate candidate, List<Zombie> allies, int sector) {
            var shape = candidate.shape();
            int slots = (shape.width() + 1) / 2;
            Direction transverse = shape.alongX() ? Direction.EAST : Direction.SOUTH;
            for (int attempt = 0; attempt < MAX_PATH_ATTEMPTS; attempt++) {
                int lane = Math.floorMod(sector + attempt, slots);
                int slope = (sector / slots + attempt) % 2;
                BlockPos stand = shape.base().relative(transverse, lane * 2).relative(candidate.side(), 1 + slope);
                if (plan(level, allies, stand)) return true;
            }
            if (gates.reachableZombiePart(zombie, candidate).isEmpty()) return false;
            destination = zombie.blockPosition();
            route = null;
            return true;
        }

        private boolean plan(ServerLevel level, List<Zombie> allies, BlockPos preferred) {
            BlockPos stand = walkableNear(level, preferred);
            if (stand == null || crowded(allies, stand)) return false;
            if (zombie.distanceToSqr(Vec3.atBottomCenterOf(stand)) <= 0.65) {
                destination = stand;
                route = null;
                return true;
            }
            if (!takePathBudget(level)) return false;
            Path path = zombie.getNavigation().createPath(stand, 0);
            if (path == null || !path.canReach()) return false;
            destination = stand;
            route = path;
            return true;
        }

        private boolean crowded(List<Zombie> allies, BlockPos stand) {
            for (Zombie other : allies) {
                if (other == zombie) continue;
                if (other.distanceToSqr(Vec3.atBottomCenterOf(stand)) < 1.44) return true;
                var approaching = goal(other);
                if (approaching != null && approaching.destination != null
                        && stand.distSqr(approaching.destination) < 2.25) return true;
            }
            return false;
        }

        @Override
        public void start() {
            long now = zombie.level().getGameTime();
            lastPosition = zombie.position();
            lastMove = now;
            deadline = now + 110;
            nextStrike = now;
            if (route != null) zombie.getNavigation().moveTo(route, 1.05);
            else zombie.getNavigation().stop();
        }

        @Override
        public boolean canContinueToUse() {
            if (!(zombie.level() instanceof ServerLevel level) || !operational(zombie, level)
                    || level.getGameTime() >= deadline) return false;
            if (gate != null) {
                return gates.zombieCanTargetGate(zombie, gate.id());
            }
            return valid(quarry) && !zombie.isWithinMeleeAttackRange(quarry)
                    && quarryStart.distSqr(quarry.blockPosition()) <= 9
                    && zombie.distanceToSqr(Vec3.atBottomCenterOf(destination)) > 1.0
                    && !zombie.getNavigation().isDone();
        }

        @Override
        public boolean requiresUpdateEveryTick() {
            return true;
        }

        @Override
        public void tick() {
            long now = zombie.level().getGameTime();
            if (gate != null && now >= nextStrike) {
                nextStrike = now + 5;
                var part = gates.reachableZombiePart(zombie, gate).orElse(null);
                if (part != null && (route == null || zombie.getNavigation().isDone()
                        || zombie.distanceToSqr(Vec3.atBottomCenterOf(destination)) <= 2.25)) {
                    zombie.getLookControl().setLookAt(part.getX() + 0.5, part.getY() + 0.5, part.getZ() + 0.5);
                    zombie.getNavigation().stop();
                    if (gates.damageFromZombie(zombie, gate.id(), part)) {
                        zombie.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT);
                    }
                    nextStrike = now + 20;
                    lastMove = now;
                    return;
                }
            } else if (quarry != null) {
                zombie.getLookControl().setLookAt(quarry);
            }
            if (zombie.position().distanceToSqr(lastPosition) >= 0.16) {
                lastPosition = zombie.position();
                lastMove = now;
            } else if (now - lastMove >= 24) {
                if (gate != null) deferGate(gate, now);
                deadline = now;
            }
        }

        private void deferGate(ZombieGate failed, long now) {
            unreachableGate = failed.id();
            retryGateAt = now + 65;
            alternate++;
        }

        @Override
        public void stop() {
            nextDecision = zombie.level().getGameTime() + 24 + stagger;
            alternate++;
            zombie.getNavigation().stop();
            gate = null;
            quarry = null;
            quarryStart = null;
            destination = null;
            route = null;
        }
    }
}
