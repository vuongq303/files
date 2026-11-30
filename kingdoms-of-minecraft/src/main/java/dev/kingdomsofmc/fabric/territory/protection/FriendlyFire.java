package dev.kingdomsofmc.fabric.territory.protection;

import dev.kingdomsofmc.fabric.territory.TerritoryService;
import dev.kingdomsofmc.fabric.territory.protection.mixin.CombatOwnerAccessor;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityReference;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.TraceableEntity;

import java.util.UUID;
import java.util.function.Supplier;

/** Resolves a combat origin against the server's current diplomacy. */
public final class FriendlyFire {
    private static final int MAX_OWNER_DEPTH = 8;
    private static final ScopedValue<ServerPlayer> RESPAWN_BLAST_OWNER = ScopedValue.newInstance();

    private FriendlyFire() {}

    public static boolean blocks(ServerLevel level, Entity attacker, Entity victim) {
        return blocks(TerritoryProtection.service(level), attacker, victim);
    }

    static boolean blocks(TerritoryService territories, DamageSource damage, Entity victim) {
        Entity attacker = damage.getEntity();
        if (attacker == null) attacker = damage.getDirectEntity();
        if (attacker == null && damage.is(DamageTypes.BAD_RESPAWN_POINT) && RESPAWN_BLAST_OWNER.isBound()) {
            attacker = RESPAWN_BLAST_OWNER.get();
        }
        return blocks(territories, attacker, victim);
    }

    public static <T> T withRespawnBlastOwner(ServerPlayer player, Supplier<T> action) {
        return ScopedValue.where(RESPAWN_BLAST_OWNER, player).call(action::get);
    }

    static boolean blocks(TerritoryService territories, Entity attacker, Entity victim) {
        if (territories == null || attacker == null || attacker == victim || victim == null) return false;
        UUID defender = territories.combatRealm(victim);
        if (defender == null) return false;
        UUID victimId = victim.getUUID();
        Entity origin = attacker;
        for (int step = 0; step < MAX_OWNER_DEPTH; step++) {
            if (origin.getUUID().equals(victimId)) return false;
            if (origin instanceof TraceableEntity traceable) {
                Entity owner = traceable.getOwner();
                if (owner == null) {
                    EntityReference<?> reference = origin instanceof CombatOwnerAccessor stored
                            ? stored.kingdoms$ownerReference() : null;
                    if (reference == null) return false;
                    UUID ownerId = reference.getUUID();
                    return !victimId.equals(ownerId)
                            && territories.shareCombatAlliance(defender, territories.combatRealm(ownerId));
                }
                origin = owner;
            } else if (origin instanceof LightningBolt bolt && bolt.getCause() != null) {
                origin = bolt.getCause();
            } else {
                return territories.shareCombatAlliance(defender, territories.combatRealm(origin));
            }
        }
        return false;
    }
}
