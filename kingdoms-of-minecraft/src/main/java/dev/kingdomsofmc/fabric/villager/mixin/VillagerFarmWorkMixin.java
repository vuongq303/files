package dev.kingdomsofmc.fabric.villager.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.kingdomsofmc.fabric.villager.ProfessionActions;
import dev.kingdomsofmc.fabric.villager.ProfessionActions.Action;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.behavior.HarvestFarmland;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(HarvestFarmland.class)
abstract class VillagerFarmWorkMixin {
    @WrapOperation(method = "tick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/npc/villager/Villager;J)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;destroyBlock(Lnet/minecraft/core/BlockPos;ZLnet/minecraft/world/entity/Entity;)Z"))
    private boolean kingdoms$showHarvest(ServerLevel level, BlockPos crop, boolean drops, Entity worker,
                                         Operation<Boolean> original) {
        boolean harvested = original.call(level, crop, drops, worker);
        if (harvested && worker instanceof Villager villager) ProfessionActions.play(villager, Action.HARVEST, 18);
        return harvested;
    }

    @WrapOperation(method = "tick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/npc/villager/Villager;J)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean kingdoms$showSowing(ServerLevel level, BlockPos crop, BlockState state, Operation<Boolean> original,
                                       ServerLevel tickLevel, Villager worker, long now) {
        boolean sown = original.call(level, crop, state);
        if (sown) ProfessionActions.play(worker, Action.SOW, 18);
        return sown;
    }
}
