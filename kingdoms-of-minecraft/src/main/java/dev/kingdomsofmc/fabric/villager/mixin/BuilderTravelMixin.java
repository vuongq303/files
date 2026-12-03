package dev.kingdomsofmc.fabric.villager.mixin;

import dev.kingdomsofmc.fabric.villager.BuilderMotion;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(Villager.class)
abstract class BuilderTravelMixin extends AbstractVillager implements BuilderMotion.Carrier {
    @Unique private BuilderMotion kingdoms$builderMotion;

    protected BuilderTravelMixin(EntityType<? extends AbstractVillager> type, Level level) {
        super(type, level);
    }

    @Override
    public BuilderMotion kingdoms$getBuilderMotion() {
        return kingdoms$builderMotion;
    }

    @Override
    public void kingdoms$setBuilderMotion(BuilderMotion motion) {
        kingdoms$builderMotion = motion;
    }

    @Override
    public void travel(Vec3 input) {
        if (kingdoms$builderMotion == null || !kingdoms$builderMotion.travel((Villager) (Object) this)) {
            super.travel(input);
        }
    }
}
