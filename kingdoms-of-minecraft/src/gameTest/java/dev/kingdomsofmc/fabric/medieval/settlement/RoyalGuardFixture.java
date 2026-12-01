package dev.kingdomsofmc.fabric.medieval.settlement;

import dev.kingdomsofmc.fabric.military.VillageDefense;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.villager.Villager;

public final class RoyalGuardFixture {
    private RoyalGuardFixture() { }

    public static void assign(ServerLevel level, SettlementService.Summary summary, Villager guard, boolean royal) {
        var data = level.getServer().overworld().getDataStorage().computeIfAbsent(SettlementData.TYPE);
        var site = data.sites.get(summary.id());
        var old = site.units.get(guard.getUUID());
        site.units.put(guard.getUUID(), new SettlementData.Unit(old.id(), royal ? Duty.ROYAL_GUARD : Duty.INFANTRY,
                false, old.changedAt(), old.post(), old.mobile()));
        data.setDirty();
        VillageDefense.assignGuard(guard, summary.id(), royal ? VillageDefense.Role.ROYAL_GUARD : VillageDefense.Role.INFANTRY,
                guard.blockPosition(), java.util.List.of());
    }
}
