package dev.kingdomsofmc.fabric.territory.protection.mixin;

import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.EntityReference;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.projectile.Projectile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Vanilla retains this reference even when the owner has disconnected or unloaded. */
@Mixin({Projectile.class, PrimedTnt.class, AreaEffectCloud.class})
public interface CombatOwnerAccessor {
    @Accessor("owner")
    EntityReference<?> kingdoms$ownerReference();

    @Accessor("owner")
    void kingdoms$ownerReference(EntityReference<?> owner);
}
