package dev.kingdomsofmc.fabric.chain.mixin;

import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Old stacks resolve to the new item holder and use its canonical ID on the next save. */
@Mixin(MappedRegistry.class)
abstract class ChainRopeItemMigrationMixin<T> {
    @Unique
    private static final Identifier kingdoms$legacyChain = Identifier.fromNamespaceAndPath("kingdomsofmc", "iron_chain");

    @Unique
    private static final Identifier kingdoms$chainRope = Identifier.fromNamespaceAndPath("kingdomsofmc", "chain_rope");

    @Shadow
    public abstract ResourceKey<? extends Registry<T>> key();

    @ModifyVariable(method = "get(Lnet/minecraft/resources/Identifier;)Ljava/util/Optional;", at = @At("HEAD"), argsOnly = true)
    private Identifier kingdoms$migrateChain(Identifier id) {
        return kingdoms$legacyChain.equals(id) && Registries.ITEM.equals(key()) ? kingdoms$chainRope : id;
    }
}
