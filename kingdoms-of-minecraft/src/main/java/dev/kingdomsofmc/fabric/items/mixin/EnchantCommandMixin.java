package dev.kingdomsofmc.fabric.items.mixin;

import dev.kingdomsofmc.fabric.items.ItemRules;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.commands.EnchantCommand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.enchantment.Enchantment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collection;

@Mixin(EnchantCommand.class)
abstract class EnchantCommandMixin {
    @Inject(method = "enchant", at = @At("HEAD"))
    private static void kingdomsofmc$rejectMendingCommand(CommandSourceStack source,
            Collection<? extends Entity> targets, Holder<Enchantment> enchantment, int level,
            CallbackInfoReturnable<Integer> callback) throws CommandSyntaxException {
        if (ItemRules.active() && ItemRules.rules().disableMending() && ItemRules.isMending(enchantment)) {
            throw new SimpleCommandExceptionType(
                    Component.literal("Mending is disabled in this world.")).create();
        }
    }
}
