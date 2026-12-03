package dev.kingdomsofmc.fabric.villager.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.kingdomsofmc.fabric.villager.BuilderFocus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.behavior.EntityTracker;
import net.minecraft.world.entity.ai.behavior.LookAtTargetSink;
import net.minecraft.world.entity.ai.behavior.PositionTracker;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.villager.Villager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Optional;

@Mixin(LookAtTargetSink.class)
abstract class VillagerPlayerLookMixin {
    @ModifyExpressionValue(method = "tick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Mob;J)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/ai/Brain;getMemory(Lnet/minecraft/world/entity/ai/memory/MemoryModuleType;)Ljava/util/Optional;"))
    private Optional<PositionTracker> kingdoms$ignoreNearbyPlayers(Optional<PositionTracker> look,
                                                                    ServerLevel level, Mob mob) {
        if (look.orElse(null) instanceof EntityTracker tracked && mob instanceof Villager villager
                && BuilderFocus.ignoresPlayer(villager, tracked.getEntity())) {
            villager.getBrain().eraseMemory(MemoryModuleType.LOOK_TARGET);
            return Optional.empty();
        }
        return look;
    }
}
