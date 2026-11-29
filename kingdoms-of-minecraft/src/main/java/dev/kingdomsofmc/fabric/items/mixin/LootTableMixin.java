package dev.kingdomsofmc.fabric.items.mixin;

import dev.kingdomsofmc.fabric.items.ItemRules;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootTable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.function.Consumer;

@Mixin(LootTable.class)
abstract class LootTableMixin {
    @ModifyVariable(method = "getRandomItemsRaw(Lnet/minecraft/world/level/storage/loot/LootContext;Ljava/util/function/Consumer;)V",
            at = @At("HEAD"), argsOnly = true)
    private Consumer<ItemStack> kingdomsofmc$filterGeneratedLoot(Consumer<ItemStack> output) {
        if (!ItemRules.active() || !ItemRules.rules().blockLootMending()) {
            return output;
        }
        return stack -> {
            ItemRules.removeMending(stack);
            output.accept(stack);
        };
    }
}
