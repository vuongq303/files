package dev.kingdomsofmc.fabric.villager.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.kingdomsofmc.fabric.wanderer.Wanderers;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootTable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Consumer;

@Mixin(LivingEntity.class)
abstract class ProfessionHuntLootMixin {
    @WrapOperation(method = "dropFromLootTable(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;ZLnet/minecraft/resources/ResourceKey;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;dropFromLootTable(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/damagesource/DamageSource;ZLnet/minecraft/resources/ResourceKey;Ljava/util/function/Consumer;)V"))
    private void kingdoms$carryOwnedHuntDrops(LivingEntity quarry, ServerLevel level, DamageSource source, boolean playerKill,
                                            ResourceKey<LootTable> table, Consumer<ItemStack> vanilla, Operation<Void> generate) {
        var hunter = Wanderers.huntingBeneficiary(quarry, source);
        if (hunter == null) {
            generate.call(quarry, level, source, playerKill, table, vanilla);
            return;
        }
        Consumer<ItemStack> collect = stack -> {
            if (!Wanderers.acceptHuntLoot(hunter, stack)) vanilla.accept(stack);
        };
        generate.call(quarry, level, source, playerKill, table, collect);
    }
}
