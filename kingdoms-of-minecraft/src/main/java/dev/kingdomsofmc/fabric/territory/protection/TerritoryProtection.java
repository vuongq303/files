package dev.kingdomsofmc.fabric.territory.protection;

import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.Territory;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import dev.kingdomsofmc.fabric.territory.TerritoryService;
import dev.kingdomsofmc.fabric.territory.gate.GateService;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.WeakHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

public final class TerritoryProtection {
    public record Options(boolean players, boolean hostileMobs, boolean neutralMobs,
                          boolean unregisteredAnimals, boolean preventNaturalHostileSpawns, boolean protectAssets) {
        public static final Options DEFAULT = new Options(true, true, true, true, true, true);
    }

    @FunctionalInterface
    public interface GateTransit {
        boolean permits(ServerLevel level, Entity entity, BlockPos from, BlockPos to, Territory territory);
    }

    @FunctionalInterface
    public interface GateCombat {
        boolean permits(ServerLevel level, Entity attacker, BlockPos at, Territory territory);
    }

    private static final WeakHashMap<ServerPlayer, Long> MESSAGES = new WeakHashMap<>();
    private static final WeakHashMap<Entity, Long> EJECTIONS = new WeakHashMap<>();
    private static final WeakHashMap<Mob, Long> STOPPED_PATHS = new WeakHashMap<>();
    private static final WeakHashMap<ServerPlayer, LegalPosition> LAST_LAWFUL = new WeakHashMap<>();
    private static final WeakHashMap<ServerPlayer, MenuAccess> MENUS = new WeakHashMap<>();
    private static Function<MinecraftServer, TerritoryService> territories = server -> null;
    private static GateTransit gates = (level, entity, from, to, territory) -> false;
    private static GateCombat siege = (level, entity, to, territory) -> false;
    private static Supplier<Options> options = () -> Options.DEFAULT;

    private record MenuAccess(int containerId, ServerLevel level, BlockPos position, Permission permission) {
    }

    private record LegalPosition(ServerLevel level, Vec3 position) {
    }

    private TerritoryProtection() {
    }

    public static void register(Function<MinecraftServer, TerritoryService> service, GateTransit transit,
                                GateCombat combat, Supplier<Options> settings) {
        territories = service;
        gates = transit;
        siege = combat;
        options = settings;
        PlayerBlockBreakEvents.BEFORE.register((level, player, position, state, blockEntity) ->
                !(level instanceof ServerLevel serverLevel)
                        || mayAct(serverLevel, player, position, Permission.BUILD));
        ServerLivingEntityEvents.ALLOW_DAMAGE.register(
                (victim, source, amount) -> !(victim.level() instanceof ServerLevel level)
                        || mayDamage(level, victim, source));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ServerPlayer player = handler.getPlayer();
            TerritoryService serviceOnDisconnect = territories.apply(server);
            if (serviceOnDisconnect != null) {
                serviceOnDisconnect.endVisit(player.getUUID());
            }
            MENUS.remove(player);
            LAST_LAWFUL.remove(player);
            MESSAGES.remove(player);
            EJECTIONS.remove(player);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            MESSAGES.clear();
            EJECTIONS.clear();
            STOPPED_PATHS.clear();
            LAST_LAWFUL.clear();
            MENUS.clear();
        });
    }

    public static boolean allowsMovement(ServerLevel level, Entity vehicle, Vec3 to) {
        TerritoryService service = service(level);
        if (service == null || !finite(to) || vehicle.position().equals(to)) {
            return true;
        }
        if (!allowsPath(level, service, vehicle, vehicle.position(), to)) {
            return false;
        }
        if (!vehicle.isVehicle()) {
            return true;
        }
        Vec3 displacement = to.subtract(vehicle.position());
        for (Entity passenger : vehicle.getIndirectPassengers()) {
            if (!allowsPath(level, service, passenger, passenger.position(), passenger.position().add(displacement))) {
                return false;
            }
        }
        return true;
    }

    private static boolean allowsPath(ServerLevel level, TerritoryService service, Entity subject, Vec3 from, Vec3 to) {
        if (!restricted(subject)) {
            return true;
        }
        return BorderPath.permits(from, to, (previous, next) -> {
            Territory territory = service.at(level, next).orElse(null);
            return territory == null || service.belongsTo(subject, territory)
                    || acceptedFromInside(service, subject, territory, previous, next)
                    || gates.permits(level, subject, previous, next, territory);
        });
    }

    private static boolean acceptedFromInside(TerritoryService service, Entity subject, Territory territory,
                                              BlockPos from, BlockPos to) {
        return territory.bounds().contains(from) && service.mayVisit(subject, territory, from)
                && service.mayVisit(subject, territory, to);
    }

    public static boolean allowsTeleport(Entity mover, TeleportTransition transition) {
        TerritoryService service = service(transition.newLevel());
        if (service == null) {
            return true;
        }
        Vec3 to = PositionMoveRotation.calculateAbsolute(PositionMoveRotation.of(mover),
                PositionMoveRotation.of(transition), transition.relatives()).position();
        return allowsTeleport(transition.newLevel(), mover, to);
    }

    public static boolean allowsTeleport(ServerLevel level, Entity vehicle, Vec3 to) {
        TerritoryService service = service(level);
        return service == null || !finite(to) || allowsMountedLanding(level, service, vehicle, to);
    }

    private static boolean allowsMountedLanding(ServerLevel level, TerritoryService service, Entity vehicle, Vec3 to) {
        BlockPos landing = BlockPos.containing(to);
        Territory territory = service.at(level, landing).orElse(null);
        if (territory != null && !allowedLanding(level, service, vehicle, territory, landing)) {
            inform(vehicle);
            return false;
        }
        for (Entity passenger : vehicle.getPassengers()) {
            // Use the same seat position and attachment adjustment as vanilla positionRider.
            Vec3 offset = vehicle.getPassengerRidingPosition(passenger)
                    .subtract(passenger.getVehicleAttachmentPoint(vehicle)).subtract(vehicle.position());
            if (!allowsMountedLanding(level, service, passenger, to.add(offset))) {
                return false;
            }
        }
        return true;
    }

    private static boolean allowedLanding(ServerLevel level, TerritoryService service, Entity actor,
                                          Territory territory, BlockPos landing) {
        return !restricted(actor) || service.belongsTo(actor, territory)
                || actor.level() == level && acceptedFromInside(service, actor, territory, actor.blockPosition(), landing);
    }

    public static Vec3 movement(ServerLevel level, Entity entity, Vec3 delta) {
        if (delta.lengthSqr() == 0 || allowsMovement(level, entity, entity.position().add(delta))) {
            return delta;
        }
        inform(entity);
        stopBlockedMob(entity, level.getGameTime());
        return Vec3.ZERO;
    }

    public static void inform(Entity entity) {
        if (!(entity instanceof ServerPlayer player)) {
            return;
        }
        long now = player.level().getGameTime();
        long last = MESSAGES.getOrDefault(player, Long.MIN_VALUE);
        if (now >= last && last != Long.MIN_VALUE && now - last < 40) {
            return;
        }
        MESSAGES.put(player, now);
        player.sendSystemMessage(Component.translatable("kingdomsofmc.territory.entry_denied"), true);
    }

    public static void verifyResident(ServerLevel level, Entity entity) {
        if (Math.floorMod(level.getGameTime() + entity.getId(), 20L) != 0 || entity.isRemoved()
                || !restricted(entity)) {
            return;
        }
        TerritoryService service = service(level);
        if (service == null) {
            return;
        }
        BlockPos from = entity.blockPosition();
        Territory territory = service.at(level, from).orElse(null);
        if (territory == null) {
            service.endVisit(entity.getUUID());
            if (entity instanceof ServerPlayer player) {
                LAST_LAWFUL.put(player, new LegalPosition(level, player.position()));
            }
            return;
        }
        if (service.mayEnter(entity, territory, from)
                || gates.permits(level, entity, from, from, territory)) {
            if (entity instanceof ServerPlayer player && service.belongsTo(player, territory)) {
                LAST_LAWFUL.put(player, new LegalPosition(level, player.position()));
            }
            return;
        }
        long now = level.getGameTime();
        long next = EJECTIONS.getOrDefault(entity, Long.MIN_VALUE);
        if (now < next) {
            return;
        }
        EJECTIONS.put(entity, now + 80);
        stopBlockedMob(entity, now);
        inform(entity);
        Vec3 safe = safeExit(level, service, entity, territory.bounds(), from);
        if (safe != null) {
            if (entity instanceof ServerPlayer player) {
                player.setCamera(player);
            }
            entity.stopRiding();
            entity.teleportTo(safe.x, safe.y, safe.z);
            entity.setDeltaMovement(Vec3.ZERO);
            entity.resetFallDistance();
        }
    }

    private static Vec3 safeExit(ServerLevel level, TerritoryService service, Entity entity,
                                 TerritoryBounds bounds, BlockPos from) {
        List<BlockPos> edges = new ArrayList<>(6);
        edges.add(new BlockPos(bounds.minX() - 1, from.getY(), from.getZ()));
        edges.add(new BlockPos(bounds.maxX() + 1, from.getY(), from.getZ()));
        edges.add(new BlockPos(from.getX(), from.getY(), bounds.minZ() - 1));
        edges.add(new BlockPos(from.getX(), from.getY(), bounds.maxZ() + 1));
        if (bounds.minY() != null) {
            edges.add(new BlockPos(from.getX(), bounds.minY() - 1, from.getZ()));
            edges.add(new BlockPos(from.getX(), bounds.maxY() + 1, from.getZ()));
        }
        edges.sort(Comparator.comparingDouble(from::distSqr));
        for (BlockPos edge : edges) {
            for (int i = 0; i <= 12; i++) {
                int dy = i % 2 == 0 ? -(i / 2) : (i + 1) / 2;
                BlockPos candidate = edge.offset(0, dy, 0);
                Vec3 safe = safePosition(level, service, entity, candidate);
                if (safe != null) {
                    return safe;
                }
            }
        }
        LegalPosition last = entity instanceof ServerPlayer player ? LAST_LAWFUL.get(player) : null;
        return last == null || last.level != level ? null
                : safePosition(level, service, entity, BlockPos.containing(last.position));
    }

    private static Vec3 safePosition(ServerLevel level, TerritoryService service, Entity entity, BlockPos candidate) {
        Vec3 feet = Vec3.atBottomCenterOf(candidate);
        var box = entity.getBoundingBox().move(feet.subtract(entity.position()));
        if (level.isOutsideBuildHeight(candidate) || !level.getWorldBorder().isWithinBounds(candidate)
                || !level.hasChunkAt(Mth.floor(box.minX), Mth.floor(box.minZ))
                || !level.hasChunkAt(Mth.floor(box.maxX), Mth.floor(box.minZ))
                || !level.hasChunkAt(Mth.floor(box.minX), Mth.floor(box.maxZ))
                || !level.hasChunkAt(Mth.floor(box.maxX), Mth.floor(box.maxZ))) {
            return null;
        }
        Territory target = service.at(level, candidate).orElse(null);
        if (target != null && !allowedLanding(level, service, entity, target, candidate)) {
            return null;
        }
        BlockPos below = candidate.below();
        return level.getBlockState(below).isFaceSturdy(level, below, Direction.UP)
                && level.getFluidState(candidate).isEmpty() && level.noCollision(entity, box) ? feet : null;
    }

    private static void stopBlockedMob(Entity entity, long now) {
        if (entity instanceof Mob mob && now >= STOPPED_PATHS.getOrDefault(mob, Long.MIN_VALUE)) {
            STOPPED_PATHS.put(mob, now + 10);
            mob.getNavigation().stop();
            mob.setDeltaMovement(0, Math.min(0, mob.getDeltaMovement().y), 0);
        }
    }

    public static boolean mayPathfind(ServerLevel level, Mob mob, BlockPos target) {
        if (!options.get().hostileMobs() || !(mob instanceof Enemy)
                && mob.getType().getCategory() != MobCategory.MONSTER) {
            return true;
        }
        TerritoryService service = service(level);
        if (service == null) {
            return true;
        }
        Territory territory = service.at(level, target).orElse(null);
        return territory == null || service.belongsTo(mob, territory);
    }

    public static boolean denyNaturalSpawn(ServerLevel level, MobCategory category, BlockPos position) {
        return category == MobCategory.MONSTER && options.get().preventNaturalHostileSpawns()
                && at(level, position) != null;
    }

    public static boolean mayAct(ServerLevel level, Entity actor, BlockPos at, Permission permission) {
        return mayAct(service(level), level, actor, at, permission);
    }

    private static boolean mayAct(TerritoryService service, ServerLevel level, Entity actor, BlockPos at,
                                  Permission permission) {
        if (!options.get().protectAssets() || service == null) {
            return true;
        }
        Territory territory = service.at(level, at).orElse(null);
        return territory == null || actor != null && service.may(actor.getUUID(), territory, permission, at)
                && (service.belongsTo(actor, territory) || actor.level() == level
                && acceptedFromInside(service, actor, territory, actor.blockPosition(), at));
    }

    public static boolean mayUseBlock(ServerLevel level, ServerPlayer player, BlockPos at, boolean placingBlock) {
        if (!options.get().protectAssets() || service(level) == null) {
            return true;
        }
        if (!level.hasChunkAt(at)) {
            return false;
        }
        BlockState state = level.getBlockState(at);
        if (state.getBlock() instanceof FenceGateBlock) {
            GateService manager = GateService.active(level);
            if (manager != null && manager.managed(level, at)) {
                return true;
            }
        }
        if (state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE
                && !mayAct(level, player, at.relative(ChestBlock.getConnectedDirection(state)), Permission.CONTAINER)) {
            return false;
        }
        if (level.getBlockEntity(at) instanceof Container || state.getMenuProvider(level, at) != null) {
            return mayAct(level, player, at, Permission.CONTAINER);
        }
        if (state.getBlock() instanceof DoorBlock || state.getBlock() instanceof TrapDoorBlock
                || state.getBlock() instanceof FenceGateBlock || state.getBlock() instanceof ButtonBlock
                || state.getBlock() instanceof LeverBlock) {
            return mayAct(level, player, at, Permission.INTERACT);
        }
        return mayAct(level, player, at, placingBlock ? Permission.BUILD : Permission.INTERACT);
    }

    public static boolean mayUseEntity(ServerLevel level, ServerPlayer actor, Entity target) {
        return mayAct(level, actor, target.blockPosition(), usePermission(target));
    }

    public static Permission usePermission(Entity target) {
        if (target instanceof AbstractVillager) {
            return Permission.TRADE;
        }
        return target instanceof Container || target instanceof MenuProvider ? Permission.CONTAINER : Permission.INTERACT;
    }

    public static void trackMenu(ServerPlayer actor, AbstractContainerMenu previous, BlockPos position,
                                 Permission permission) {
        if (actor.containerMenu != previous) {
            MENUS.put(actor, new MenuAccess(actor.containerMenu.containerId, actor.level(), position.immutable(), permission));
        }
    }

    public static boolean verifyMenu(ServerPlayer player) {
        MenuAccess access = MENUS.get(player);
        if (access == null) {
            return true;
        }
        if (player.containerMenu.containerId != access.containerId) {
            MENUS.remove(player);
            return true;
        }
        if (access.level != player.level() || !mayAct(access.level, player, access.position, access.permission)) {
            MENUS.remove(player);
            player.closeContainer();
            return false;
        }
        return true;
    }

    public static boolean mayDamage(ServerLevel level, Entity victim, DamageSource source) {
        TerritoryService service = service(level);
        if (!options.get().protectAssets() || service == null) {
            return true;
        }
        BlockPos victimPos = victim.blockPosition();
        Territory land = service.at(level, victimPos).orElse(null);
        if (land == null) {
            return true;
        }
        Entity attacker = source.getEntity();
        if (attacker == victim || attacker == null && !source.is(DamageTypeTags.IS_EXPLOSION)) {
            return true;
        }
        return mayAttackVictim(level, service, attacker, victim, land);
    }

    public static boolean mayAttackEntity(ServerLevel level, Entity attacker, Entity victim) {
        TerritoryService service = service(level);
        if (!options.get().protectAssets() || service == null) {
            return true;
        }
        BlockPos at = victim.blockPosition();
        Territory territory = service.at(level, at).orElse(null);
        return territory == null || mayAttackVictim(level, service, attacker, victim, territory);
    }

    private static boolean mayAttackVictim(ServerLevel level, TerritoryService service, Entity attacker, Entity victim,
                                           Territory territory) {
        if (mayAttack(level, service, attacker, victim.blockPosition(), territory)) {
            return true;
        }
        GateService manager = GateService.active(level);
        return attacker != null && manager != null && manager.gateCombat(level, attacker, victim, territory);
    }

    private static boolean mayAttack(ServerLevel level, TerritoryService service, Entity attacker,
                                     BlockPos victimPos, Territory land) {
        return attacker != null && (service.belongsTo(attacker, land)
                || siege.permits(level, attacker, victimPos, land));
    }

    public static boolean allowsProjectile(ServerLevel level, Projectile projectile, Vec3 destination) {
        TerritoryService service = service(level);
        if (!options.get().protectAssets() || service == null || !finite(destination)) {
            return true;
        }
        Entity owner = projectile.getOwner();
        return BorderPath.permits(projectile.position(), destination, (previous, next) -> {
            Territory territory = service.at(level, next).orElse(null);
            return territory == null || mayAttack(level, service, owner, next, territory);
        });
    }

    public static boolean mayProjectileHit(ServerLevel level, Projectile projectile, BlockPos hit) {
        TerritoryService service = service(level);
        if (!options.get().protectAssets() || service == null) {
            return true;
        }
        Territory territory = service.at(level, hit).orElse(null);
        return territory == null || mayAttack(level, service, projectile.getOwner(), hit, territory);
    }

    public static boolean mayExplodeBlock(ServerLevel level, Entity actor, BlockPos at) {
        return mayAct(level, actor, at, Permission.BUILD);
    }

    public static boolean mayTransfer(ServerLevel level, BlockPos from, BlockPos to) {
        if (!options.get().protectAssets()) {
            return true;
        }
        TerritoryService service = service(level);
        if (service == null) {
            return true;
        }
        Territory source = service.at(level, from).orElse(null);
        Territory target = service.at(level, to).orElse(null);
        return source == target || source != null && target != null && source.realmId().equals(target.realmId());
    }

    private static TerritoryService service(ServerLevel level) {
        return territories.apply(level.getServer());
    }

    private static Territory at(ServerLevel level, BlockPos position) {
        TerritoryService service = service(level);
        return service == null ? null : service.at(level, position).orElse(null);
    }

    private static boolean restricted(Entity entity) {
        Options current = options.get();
        return switch (entity) {
            case ServerPlayer ignored -> current.players();
            case Enemy ignored -> current.hostileMobs();
            case Animal ignored -> current.unregisteredAnimals();
            case Mob mob -> mob.getType().getCategory() == MobCategory.MONSTER
                    ? current.hostileMobs() : current.neutralMobs();
            default -> false;
        };
    }

    private static boolean finite(Vec3 pos) {
        return Double.isFinite(pos.x) && Double.isFinite(pos.y) && Double.isFinite(pos.z);
    }
}
