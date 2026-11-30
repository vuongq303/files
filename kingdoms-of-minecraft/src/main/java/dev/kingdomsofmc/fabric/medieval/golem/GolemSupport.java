package dev.kingdomsofmc.fabric.medieval.golem;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.level.pathfinder.Path;

import java.util.Optional;
import java.util.UUID;

/** Settlement ownership, duties and stock are supplied by the world that owns a golem. */
public interface GolemSupport {
    GolemSupport NONE = new GolemSupport() {
        @Override public Optional<RepairSite> findForge(IronGolem golem) { return Optional.empty(); }
        @Override public boolean payIron(UUID settlementId, int amount) { return false; }
        @Override public boolean friendOf(IronGolem golem, Entity other) { return false; }
    };

    record RepairSite(UUID settlementId, BlockPos station, UUID smith) {}

    static boolean isRepairSmith(Villager villager) {
        var profession = villager.getVillagerData().profession();
        return villager.isAlive() && !villager.isBaby() && (profession.is(VillagerProfession.ARMORER)
                || profession.is(VillagerProfession.TOOLSMITH) || profession.is(VillagerProfession.WEAPONSMITH));
    }

    Optional<RepairSite> findForge(IronGolem golem);

    default Path repairPath(IronGolem golem, BlockPos station) {
        return golem.getNavigation().createPath(station, 1);
    }

    boolean payIron(UUID settlementId, int amount);

    boolean friendOf(IronGolem golem, Entity other);

    default boolean kingdomGuard(IronGolem golem) {
        return false;
    }

    default boolean enemyOf(IronGolem golem, Entity other) {
        return false;
    }

    default Optional<BlockPos> dutyPosition(IronGolem golem) {
        return Optional.empty();
    }

    default void report(IronGolem golem, String state) {}
}
