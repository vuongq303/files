package dev.kingdomsofmc.fabric.territory.protection;

import dev.kingdomsofmc.fabric.territory.TerritoryService;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;

import java.util.function.BooleanSupplier;
import java.util.function.Function;

public final class TerritoryProtection {
    @FunctionalInterface
    public interface CombatObserver {
        void attempted(ServerLevel level, Entity attacker, LivingEntity victim);
    }

    private static Function<MinecraftServer, TerritoryService> territories = server -> null;
    private static BooleanSupplier preventNaturalHostileSpawns = () -> true;

    private TerritoryProtection() {}

    public static void register(Function<MinecraftServer, TerritoryService> service, CombatObserver combat,
                                BooleanSupplier suppressHostileSpawns) {
        territories = service;
        preventNaturalHostileSpawns = suppressHostileSpawns;
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((victim, source, amount) -> {
            if (!(victim.level() instanceof ServerLevel level)) return true;
            if (FriendlyFire.blocks(level, source, victim)) return false;
            if (amount > 0 && source.getEntity() != null) combat.attempted(level, source.getEntity(), victim);
            return true;
        });
    }

    public static boolean denyNaturalSpawn(ServerLevel level, MobCategory category, BlockPos position) {
        if (category != MobCategory.MONSTER || !preventNaturalHostileSpawns.getAsBoolean()) return false;
        TerritoryService service = service(level);
        return service != null && service.at(level, position).isPresent();
    }

    static TerritoryService service(ServerLevel level) {
        return territories.apply(level.getServer());
    }
}
