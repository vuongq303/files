package dev.kingdomsofmc.fabric.territory.protection;

import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.Territory;
import dev.kingdomsofmc.fabric.territory.TerritoryService;
import dev.kingdomsofmc.fabric.territory.gate.GateService;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.Container;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.throwableitemprojectile.AbstractThrownPotion;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownExperienceBottle;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

public final class TerritoryProtection {
    public record Options(boolean preventNaturalHostileSpawns, boolean protectAssets) {
        public static final Options DEFAULT = new Options(true, true);
    }

    @FunctionalInterface
    public interface CombatObserver {
        void attempted(ServerLevel level, Entity attacker, LivingEntity victim);
    }

    public enum SiegeWard { NONE, SEALED, BREACHED }

    @FunctionalInterface
    public interface BreachResolver {
        SiegeWard ward(ServerLevel level, Territory territory, Entity attacker);
    }

    private static final int EXCAVATION_DEPTH = 3;
    private static final int CACHED_COLUMNS = 512;
    private static final WeakHashMap<ServerPlayer, MenuAccess> MENUS = new WeakHashMap<>();
    private static final WeakHashMap<ServerLevel, LinkedHashMap<Long, Integer>> TERRAIN_SURFACES = new WeakHashMap<>();
    private static Function<MinecraftServer, TerritoryService> territories = server -> null;
    private static CombatObserver combat = (level, attacker, victim) -> { };
    private static BreachResolver breach = (level, territory, attacker) -> SiegeWard.NONE;
    private static Supplier<Options> options = () -> Options.DEFAULT;

    private record MenuAccess(int containerId, ServerLevel level, BlockPos position, BlockPos partner,
                              UUID entity, Permission permission) {
    }

    private TerritoryProtection() {
    }

    public static void register(Function<MinecraftServer, TerritoryService> service, CombatObserver observer,
                                Supplier<Options> settings) {
        register(service, observer, settings, (level, territory, attacker) -> SiegeWard.NONE);
    }

    public static void register(Function<MinecraftServer, TerritoryService> service, CombatObserver observer,
                                Supplier<Options> settings, BreachResolver siegeBreach) {
        territories = service;
        combat = observer;
        breach = siegeBreach;
        options = settings;
        PlayerBlockBreakEvents.BEFORE.register((level, player, position, state, blockEntity) ->
                !(level instanceof ServerLevel serverLevel)
                        || !isGatePanel(serverLevel, position) && (mayDamageStructure(serverLevel, player, position)
                        || blockEntity == null && mayExcavate(serverLevel, position, state)));
        ServerLivingEntityEvents.ALLOW_DAMAGE.register(
                (victim, source, amount) -> !(victim.level() instanceof ServerLevel level)
                        || (amount <= 0 ? !FriendlyFire.blocks(service(level), source, victim) : mayDamage(level, victim, source)));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> MENUS.remove(handler.getPlayer()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            MENUS.clear();
            TERRAIN_SURFACES.clear();
        });
    }

    private static boolean mayExcavate(ServerLevel level, BlockPos pos, BlockState state) {
        if (!(state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(BlockTags.BASE_STONE_NETHER) || state.is(BlockTags.DIRT))
                || !level.hasChunkAt(pos)
                || pos.getY() > level.getHeight(Heightmap.Types.OCEAN_FLOOR, pos.getX(), pos.getZ()) - EXCAVATION_DEPTH) {
            return false;
        }
        // The generated ground height excludes roofs and other later additions to the heightmap.
        var columns = TERRAIN_SURFACES.computeIfAbsent(level, ignored -> new LinkedHashMap<>(32, 0.75f, true));
        long column = BlockPos.asLong(pos.getX(), 0, pos.getZ());
        Integer surface = columns.get(column);
        if (surface == null) {
            var chunks = level.getChunkSource();
            surface = chunks.getGenerator().getBaseHeight(pos.getX(), pos.getZ(), Heightmap.Types.OCEAN_FLOOR_WG,
                    level, chunks.randomState());
            if (columns.size() >= CACHED_COLUMNS) {
                columns.pollFirstEntry();
            }
            columns.put(column, surface);
        }
        return pos.getY() <= surface - EXCAVATION_DEPTH;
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
        if (permission == Permission.BUILD && isGatePanel(level, at)) return false;
        if (!options.get().protectAssets() || service == null) {
            return true;
        }
        Territory territory = service.at(level, at).orElse(null);
        return territory == null || actor != null && actor.level() == level
                && (service.may(actor.getUUID(), territory, permission, at)
                || permission == Permission.CONTAINER && mayRaid(level, service, actor, territory));
    }

    private static boolean isGatePanel(ServerLevel level, BlockPos position) {
        GateService gates = GateService.active(level);
        return gates != null && gates.isPanel(level, position);
    }

    public static boolean mayUseBlock(ServerLevel level, ServerPlayer player, BlockPos at, boolean placingBlock) {
        if (!options.get().protectAssets() || service(level) == null) {
            return true;
        }
        if (!level.hasChunkAt(at)) {
            return false;
        }
        BlockState state = level.getBlockState(at);
        GateService manager = GateService.active(level);
        if (manager != null && (manager.interactivePanel(level, at)
                || state.getBlock() instanceof FenceGateBlock && manager.managed(level, at))) {
            return true;
        }
        BlockPos partner = chestPartner(at, state);
        if (partner != null && !mayAct(level, player, partner, Permission.CONTAINER)) {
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
        if (actor.containerMenu == previous) return;
        ServerLevel level = actor.level();
        BlockPos partner = permission == Permission.CONTAINER && level.hasChunkAt(position)
                ? chestPartner(position, level.getBlockState(position)) : null;
        MENUS.put(actor, new MenuAccess(actor.containerMenu.containerId, level, position.immutable(), partner, null, permission));
    }

    public static void trackEntityMenu(ServerPlayer actor, AbstractContainerMenu previous, Entity target) {
        if (actor.containerMenu == previous) return;
        MENUS.put(actor, new MenuAccess(actor.containerMenu.containerId, actor.level(), null, null,
                target.getUUID(), usePermission(target)));
    }

    private static BlockPos chestPartner(BlockPos position, BlockState state) {
        return state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE
                ? position.relative(ChestBlock.getConnectedDirection(state)) : null;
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
        if (access.level != player.level() || !mayUseOpenMenu(player, access)) {
            MENUS.remove(player);
            player.closeContainer();
            return false;
        }
        return true;
    }

    private static boolean mayUseOpenMenu(ServerPlayer player, MenuAccess access) {
        if (access.entity != null) {
            Entity target = access.level.getEntity(access.entity);
            return target != null && target.isAlive() && mayAct(access.level, player, target.blockPosition(), access.permission);
        }
        return mayAct(access.level, player, access.position, access.permission)
                && (access.partner == null || mayAct(access.level, player, access.partner, access.permission));
    }

    public static boolean mayDamage(ServerLevel level, Entity victim, DamageSource source) {
        TerritoryService service = service(level);
        if (FriendlyFire.blocks(service, source, victim)) return false;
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
        return mayAttackVictim(level, service, attacker, victim, land, true);
    }

    public static boolean mayAttackEntity(ServerLevel level, Entity attacker, Entity victim) {
        TerritoryService service = service(level);
        if (FriendlyFire.blocks(service, attacker, victim)) return false;
        return mayAttackInTerritory(level, service, attacker, victim, true);
    }

    public static boolean mayProjectileHitEntity(ServerLevel level, Projectile projectile, Entity victim) {
        TerritoryService service = service(level);
        // A potion or experience bottle can break on an ally. Evaluate the resulting effects individually.
        boolean friendly = FriendlyFire.blocks(service, projectile, victim);
        if (!(projectile instanceof AbstractThrownPotion || projectile instanceof ThrownExperienceBottle)
                && friendly) return false;
        return mayAttackInTerritory(level, service, projectile.getOwner(), victim, !friendly);
    }

    private static boolean mayAttackInTerritory(ServerLevel level, TerritoryService service, Entity attacker, Entity victim,
                                                boolean report) {
        if (!options.get().protectAssets() || service == null) {
            return true;
        }
        BlockPos at = victim.blockPosition();
        Territory territory = service.at(level, at).orElse(null);
        return territory == null || mayAttackVictim(level, service, attacker, victim, territory, report);
    }

    private static boolean mayAttackVictim(ServerLevel level, TerritoryService service, Entity attacker, Entity victim,
                                           Territory territory, boolean report) {
        if (attacker == null || attacker.level() != level) {
            return false;
        }
        if (report && attacker != victim && victim instanceof LivingEntity living && service.belongsTo(victim, territory)) {
            combat.attempted(level, attacker, living);
        }
        if (service.belongsTo(attacker, territory)) return true;
        if (victim instanceof ServerPlayer) {
            return service.defendingUnit(victim, territory.realmId())
                    && service.realmOf(attacker).filter(realm -> service.atWar(realm, territory.realmId())).isPresent();
        }
        return switch (breach.ward(level, territory, attacker)) {
            case NONE -> service.defendingUnit(victim, territory.realmId())
                    && service.realmOf(attacker).filter(realm -> service.atWar(realm, territory.realmId())).isPresent();
            case SEALED -> false;
            case BREACHED -> wartimeRaider(level, service, attacker, territory);
        };
    }

    private static boolean mayRaid(ServerLevel level, TerritoryService service, Entity attacker, Territory territory) {
        return wartimeRaider(level, service, attacker, territory) && breach.ward(level, territory, attacker) == SiegeWard.BREACHED;
    }

    private static boolean wartimeRaider(ServerLevel level, TerritoryService service, Entity attacker, Territory territory) {
        return attacker != null && attacker.level() == level && attacker.isAlive() && !attacker.isSpectator()
                && service.realmOf(attacker).filter(realm -> service.atWar(realm, territory.realmId())).isPresent();
    }

    public static boolean mayProjectileHitBlock(ServerLevel level, Projectile projectile, BlockPos hit) {
        if (isGatePanel(level, hit)) return false;
        if (!options.get().protectAssets()) {
            return true;
        }
        TerritoryService service = service(level);
        Territory territory = service == null ? null : service.at(level, hit).orElse(null);
        Entity owner = projectile.getOwner();
        return territory == null || owner != null && (service.belongsTo(owner, territory)
                || mayRaid(level, service, owner, territory));
    }

    public static boolean mayExplodeBlock(ServerLevel level, Entity actor, BlockPos at) {
        return !isGatePanel(level, at) && mayDamageStructure(level, actor, at);
    }

    private static boolean mayDamageStructure(ServerLevel level, Entity actor, BlockPos at) {
        TerritoryService service = service(level);
        if (!options.get().protectAssets() || service == null) return true;
        Territory territory = service.at(level, at).orElse(null);
        return territory == null || actor != null && actor.level() == level
                && (service.may(actor.getUUID(), territory, Permission.BUILD, at)
                || mayRaid(level, service, actor, territory));
    }

    public static boolean mayTransfer(ServerLevel level, BlockPos from, BlockPos to) {
        if (isGatePanel(level, from) || isGatePanel(level, to)) return false;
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

    static TerritoryService service(ServerLevel level) {
        return territories.apply(level.getServer());
    }

    private static Territory at(ServerLevel level, BlockPos position) {
        TerritoryService service = service(level);
        return service == null ? null : service.at(level, position).orElse(null);
    }

}
