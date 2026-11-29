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

    private static final int EXCAVATION_DEPTH = 3;
    private static final int CACHED_COLUMNS = 512;
    private static final WeakHashMap<ServerPlayer, MenuAccess> MENUS = new WeakHashMap<>();
    private static final WeakHashMap<ServerLevel, LinkedHashMap<Long, Integer>> TERRAIN_SURFACES = new WeakHashMap<>();
    private static Function<MinecraftServer, TerritoryService> territories = server -> null;
    private static CombatObserver combat = (level, attacker, victim) -> { };
    private static Supplier<Options> options = () -> Options.DEFAULT;

    private record MenuAccess(int containerId, ServerLevel level, BlockPos position, Permission permission) {
    }

    private TerritoryProtection() {
    }

    public static void register(Function<MinecraftServer, TerritoryService> service, CombatObserver observer,
                                Supplier<Options> settings) {
        territories = service;
        combat = observer;
        options = settings;
        PlayerBlockBreakEvents.BEFORE.register((level, player, position, state, blockEntity) ->
                !(level instanceof ServerLevel serverLevel)
                        || mayAct(serverLevel, player, position, Permission.BUILD)
                        || blockEntity == null && mayExcavate(serverLevel, position, state));
        ServerLivingEntityEvents.ALLOW_DAMAGE.register(
                (victim, source, amount) -> amount <= 0 || !(victim.level() instanceof ServerLevel level)
                        || mayDamage(level, victim, source));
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
        if (!options.get().protectAssets() || service == null) {
            return true;
        }
        Territory territory = service.at(level, at).orElse(null);
        return territory == null || actor != null && actor.level() == level
                && service.may(actor.getUUID(), territory, permission, at);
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
        if (attacker == null || attacker.level() != level) {
            return false;
        }
        if (attacker != victim && victim instanceof LivingEntity living && service.belongsTo(victim, territory)) {
            combat.attempted(level, attacker, living);
        }
        return service.belongsTo(attacker, territory)
                || service.defendingUnit(victim, territory.realmId())
                && service.realmOf(attacker).filter(realm -> service.atWar(realm, territory.realmId())).isPresent();
    }

    public static boolean mayProjectileHitBlock(ServerLevel level, Projectile projectile, BlockPos hit) {
        if (!options.get().protectAssets()) {
            return true;
        }
        TerritoryService service = service(level);
        Territory territory = service == null ? null : service.at(level, hit).orElse(null);
        Entity owner = projectile.getOwner();
        return territory == null || owner != null && service.belongsTo(owner, territory);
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

}
