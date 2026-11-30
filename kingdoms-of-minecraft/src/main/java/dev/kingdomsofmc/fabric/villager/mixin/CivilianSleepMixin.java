package dev.kingdomsofmc.fabric.villager.mixin;

import dev.kingdomsofmc.fabric.medieval.settlement.CivilianSchedule;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.behavior.SleepInBed;
import net.minecraft.world.entity.npc.villager.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SleepInBed.class)
abstract class CivilianSleepMixin {
    @Inject(method = "checkExtraStartConditions", at = @At("HEAD"), cancellable = true)
    private void kingdoms$respectCivilianSchedule(ServerLevel level, LivingEntity entity,
                                                   CallbackInfoReturnable<Boolean> callback) {
        if (entity instanceof Villager villager && (VillageDefense.militaryRole(villager) != null
                || CivilianSchedule.blocksNativeSleep(villager))) {
            callback.setReturnValue(false);
        }
    }
}
