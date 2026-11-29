package dev.kingdomsofmc.fabric;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.block.state.BlockState;

/** Server-side veto for a villager's proposed harvest or construction block change. */
public final class SettlementBlockEvents {
    public static final Event<BeforeChange> BEFORE_CHANGE = EventFactory.createArrayBacked(
            BeforeChange.class, listeners -> (level, pos, worker, replacement) -> {
                for (BeforeChange listener : listeners) {
                    if (!listener.allow(level, pos, worker, replacement)) {
                        return false;
                    }
                }
                return true;
            });

    @FunctionalInterface
    public interface BeforeChange {
        boolean allow(ServerLevel level, BlockPos pos, Villager worker, BlockState replacement);
    }

    private SettlementBlockEvents() { }
}
