package dev.kingdomsofmc.fabric.undead.mixin;

import dev.kingdomsofmc.fabric.undead.ZombieCycle;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

@Mixin(StructureTemplate.class)
abstract class DeferredZombieGuardMixin {
    @Inject(method = "createEntityIgnoreException", at = @At("RETURN"), cancellable = true)
    private static void kingdoms$deferCastleGuard(ProblemReporter reporter, ServerLevelAccessor level, CompoundTag source,
                                                   CallbackInfoReturnable<Optional<Entity>> callback) {
        if (callback.getReturnValue().isPresent()) return;
        var marker = ZombieCycle.deferCastleGuard(level.getLevel(), source, reporter);
        if (marker.isPresent()) callback.setReturnValue(marker);
    }
}
