package dev.kingdomsofmc.fabric.undead.mixin;

import dev.kingdomsofmc.fabric.undead.ZombieCycle;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnRequest;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityType.class)
abstract class ZombieSpawnMixin {
    @Inject(method = "create(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/EntitySpawnRequest;)Lnet/minecraft/world/entity/Entity;",
            at = @At("HEAD"), cancellable = true)
    private void kingdoms$restrictZombieCreation(Level level, EntitySpawnRequest request, CallbackInfoReturnable<Entity> callback) {
        if (ZombieCycle.denySpawn((EntityType<?>) (Object) this, level, request.reason())) callback.setReturnValue(null);
    }
}
