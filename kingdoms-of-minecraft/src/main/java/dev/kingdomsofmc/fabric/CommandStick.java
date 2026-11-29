package dev.kingdomsofmc.fabric;

import com.mojang.serialization.Codec;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Prediction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

final class CommandStick extends Item {
    static final Identifier ID = Identifier.fromNamespaceAndPath("kingdomsofmc", "command_stick");
    private static final ResourceKey<Item> KEY = ResourceKey.create(Registries.ITEM, ID);
    static final Item ITEM = Registry.register(BuiltInRegistries.ITEM, KEY,
            new CommandStick(new Properties().setId(KEY).stacksTo(1)
                    .component(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true)));

    private CommandStick(Properties properties) {
        super(properties);
    }

    static void register() {
        var grant = AttachmentRegistry.<Boolean>create(Identifier.fromNamespaceAndPath("kingdomsofmc", "command_stick_given"),
                builder -> builder.persistent(Codec.BOOL).copyOnDeath());
        ServerPlayConnectionEvents.JOIN.register((connection, sender, server) -> {
            ServerPlayer player = connection.player;
            if (!player.getAttachedOrElse(grant, false)) {
                player.getInventory().placeItemBackInInventory(new ItemStack(ITEM), Prediction.SERVER_ONLY);
                player.setAttached(grant, true);
            }
            if (KingdomsMod.active(server) != null) player.sendSystemMessage(Component.translatable("kingdomsofmc.loaded"));
        });
        ServerPlayConnectionEvents.DISCONNECT.register((connection, server) -> {
            var session = KingdomsMod.active(server);
            if (session != null) session.management.disconnect(connection.player.getUUID());
        });
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) ->
                player.getItemInHand(hand).is(ITEM) ? InteractionResult.FAIL : InteractionResult.PASS);
        AttackBlockCallback.EVENT.register((player, level, hand, pos, face) -> {
            if (!player.getItemInHand(hand).is(ITEM) || player.isSpectator()) return InteractionResult.PASS;
            if (player instanceof ServerPlayer serverPlayer) {
                var session = KingdomsMod.active(serverPlayer.level().getServer());
                if (session != null) session.management.block(serverPlayer, pos, true);
            }
            return InteractionResult.SUCCESS;
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (!player.getItemInHand(hand).is(ITEM) || player.isSpectator()) return InteractionResult.PASS;
            if (player instanceof ServerPlayer serverPlayer) {
                var session = KingdomsMod.active(serverPlayer.level().getServer());
                if (session != null && !session.management.block(serverPlayer, hit.getBlockPos(), false)) {
                    session.management.open(serverPlayer, null, player.isShiftKeyDown());
                }
            }
            return InteractionResult.SUCCESS;
        });
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (!player.getItemInHand(hand).is(ITEM) || player.isSpectator()) return InteractionResult.PASS;
            if (player instanceof ServerPlayer serverPlayer) {
                var session = KingdomsMod.active(serverPlayer.level().getServer());
                if (session != null) session.management.interact(serverPlayer, entity, player.isShiftKeyDown());
            }
            return InteractionResult.SUCCESS;
        });
    }

    static boolean held(ServerPlayer player) {
        return player.getMainHandItem().is(ITEM) || player.getOffhandItem().is(ITEM);
    }

    @Override
    public Component getName(ItemStack stack) {
        return super.getName(stack).copy().withStyle(ChatFormatting.GOLD);
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (player.isSpectator()) return InteractionResult.PASS;
        if (player instanceof ServerPlayer serverPlayer) {
            var session = KingdomsMod.active(serverPlayer.level().getServer());
            if (session != null) session.management.open(serverPlayer, null, player.isShiftKeyDown());
        }
        return InteractionResult.SUCCESS;
    }
}
