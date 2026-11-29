package dev.kingdomsofmc.fabric.territory.gate;

import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;

public final class GateKit extends Item {
    public static final Identifier ID = Identifier.fromNamespaceAndPath("kingdomsofmc", "gate_kit");
    private static final ResourceKey<Item> KEY = ResourceKey.create(Registries.ITEM, ID);
    public static final Item ITEM = Registry.register(BuiltInRegistries.ITEM, KEY,
            new GateKit(new Properties().setId(KEY).stacksTo(16)));

    private GateKit(Properties properties) {
        super(properties);
    }

    public static void register() {
        AttackBlockCallback.EVENT.register((player, level, hand, pos, face) -> {
            if (level instanceof ServerLevel server && player instanceof ServerPlayer actor) {
                var gates = GateService.active(server);
                if (gates != null && gates.damage(actor, pos)) return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (!player.isSpectator() && !player.getItemInHand(hand).is(ITEM)
                    && level instanceof ServerLevel server && player instanceof ServerPlayer actor) {
                var gates = GateService.active(server);
                if (gates != null && gates.interactPanel(actor, hit.getBlockPos())) return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        });
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (context.getPlayer() == null || context.getPlayer().isSpectator()) return InteractionResult.PASS;
        if (context.getLevel() instanceof ServerLevel server && context.getPlayer() instanceof ServerPlayer actor) {
            var gates = GateService.active(server);
            if (gates == null) return InteractionResult.FAIL;
            if (context.getClickedFace() != Direction.UP) {
                actor.sendSystemMessage(Component.translatable("kingdomsofmc.gate.kit_top"), true);
                return InteractionResult.FAIL;
            }
            try {
                gates.place(actor, context.getClickedPos(), context.getHorizontalDirection());
            } catch (IllegalArgumentException | IllegalStateException failure) {
                String detail = failure.getMessage();
                var reason = detail != null && detail.startsWith("kingdomsofmc.gate.")
                        ? Component.translatable(detail) : Component.translatable("kingdomsofmc.gate.kit_unavailable");
                actor.sendSystemMessage(reason, true);
                return InteractionResult.FAIL;
            }
        }
        return InteractionResult.SUCCESS;
    }
}
