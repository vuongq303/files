package dev.kingdomsofmc.fabric.villager.mixin;

import dev.kingdomsofmc.fabric.villager.BuilderFocus;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Villager.class)
abstract class VillagerLookControlMixin extends AbstractVillager {
    protected VillagerLookControlMixin(EntityType<? extends AbstractVillager> type, Level level) {
        super(type, level);
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void kingdoms$assignLookControl(EntityType<? extends Villager> type, Level level, CallbackInfo callback) {
        if (!level.isClientSide()) lookControl = new BuilderFocus((Villager) (Object) this);
    }
}
