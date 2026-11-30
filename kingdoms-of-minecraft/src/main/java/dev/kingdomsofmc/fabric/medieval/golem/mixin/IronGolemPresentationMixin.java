package dev.kingdomsofmc.fabric.medieval.golem.mixin;

import dev.kingdomsofmc.fabric.medieval.golem.WardenGolem;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.animal.golem.AbstractGolem;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(IronGolem.class)
abstract class IronGolemPresentationMixin extends AbstractGolem {
    @Unique private boolean kingdoms$wardenDimensions;

    protected IronGolemPresentationMixin(EntityType<? extends AbstractGolem> type, Level level) {
        super(type, level);
    }

    @Override
    protected Component getTypeName() {
        return WardenGolem.isWarden((IronGolem) (Object) this) ? Component.translatable(WardenGolem.NAME) : super.getTypeName();
    }

    @Override
    protected EntityDimensions getDefaultDimensions(Pose pose) {
        EntityDimensions vanilla = super.getDefaultDimensions(pose);
        return WardenGolem.isWarden((IronGolem) (Object) this) ? WardenGolem.dimensions(vanilla) : vanilla;
    }

    @Inject(method = "aiStep", at = @At("HEAD"))
    private void kingdoms$applyWardenDimensions(CallbackInfo ci) {
        if (level().isClientSide()) {
            boolean warden = WardenGolem.isWarden((IronGolem) (Object) this);
            if (warden != kingdoms$wardenDimensions) {
                kingdoms$wardenDimensions = warden;
                refreshDimensions();
            }
        }
    }

    @Inject(method = "doHurtTarget", at = @At("RETURN"))
    private void kingdoms$showWardenAttack(ServerLevel level, Entity target, CallbackInfoReturnable<Boolean> ci) {
        if (ci.getReturnValueZ()) WardenGolem.attack((IronGolem) (Object) this);
    }
}
