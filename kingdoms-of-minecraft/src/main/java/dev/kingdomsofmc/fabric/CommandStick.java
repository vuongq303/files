package dev.kingdomsofmc.fabric;

import com.mojang.serialization.Codec;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemStackWithSlot;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractCraftingMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gamerules.GameRules;

public final class CommandStick extends Item {
    static final Identifier ID = Identifier.fromNamespaceAndPath("kingdomsofmc", "command_stick");
    private static final ResourceKey<Item> KEY = ResourceKey.create(Registries.ITEM, ID);
    static final Item ITEM = Registry.register(BuiltInRegistries.ITEM, KEY,
            new CommandStick(new Properties().setId(KEY).stacksTo(1)
                    .component(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true)));
    private static final int NO_SLOT = 255;
    private static final AttachmentType<List<ItemStackWithSlot>> PENDING = AttachmentRegistry.createPersistent(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "command_sticks_pending"),
            ItemStackWithSlot.CODEC.listOf());

    private CommandStick(Properties properties) {
        super(properties);
    }

    static void register() {
        var grant = AttachmentRegistry.<Boolean>create(Identifier.fromNamespaceAndPath("kingdomsofmc", "command_stick_given"),
                builder -> builder.persistent(Codec.BOOL).copyOnDeath());
        var welcome = joinNotice();
        ServerPlayConnectionEvents.JOIN.register((connection, sender, server) -> {
            ServerPlayer player = connection.player;
            if (!player.getAttachedOrElse(grant, false)) {
                retain(player, new ItemStack(ITEM));
                player.setAttached(grant, true);
            }
            deliver(player);
            if (KingdomsMod.active(server) != null) welcome.forEach(player::sendSystemMessage);
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> server.getPlayerList().getPlayers().forEach(CommandStick::deliver));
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
            if (player.isSpectator()) return InteractionResult.PASS;
            if (!player.getItemInHand(hand).is(ITEM)) {
                if (player instanceof ServerPlayer supplier && entity instanceof Villager guard) {
                    return VillageDefense.interactEquipment(supplier, guard, hand);
                }
                return InteractionResult.PASS;
            }
            if (player instanceof ServerPlayer serverPlayer) {
                var session = KingdomsMod.active(serverPlayer.level().getServer());
                if (session != null) session.management.interact(serverPlayer, entity, player.isShiftKeyDown());
            }
            return InteractionResult.SUCCESS;
        });
    }

    static List<Component> joinNotice() {
        var metadata = FabricLoader.getInstance().getModContainer("kingdomsofmc").orElseThrow().getMetadata();
        return List.of(
                Component.literal(metadata.getName()).withStyle(ChatFormatting.GOLD),
                Component.translatable("kingdomsofmc.loaded.version", metadata.getVersion().getFriendlyString())
                        .withStyle(ChatFormatting.BLUE),
                Component.translatable("kingdomsofmc.loaded").withStyle(ChatFormatting.GREEN));
    }

    static boolean held(ServerPlayer player) {
        return player.getMainHandItem().is(ITEM) || player.getOffhandItem().is(ITEM);
    }

    public static boolean isStick(ItemStack stack) {
        return stack.is(ITEM);
    }

    public static void retain(ServerPlayer player, ItemStack stack) {
        enqueue(player, List.of(new ItemStackWithSlot(NO_SLOT, stack)));
        deliver(player);
    }

    public static void beforeDeath(ServerPlayer player) {
        saveTransient(player);
        if (player.isSpectator() || player.level().getGameRules().get(GameRules.KEEP_INVENTORY)) return;

        var retained = new ArrayList<ItemStackWithSlot>();
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            if (isStick(inventory.getItem(slot))) {
                retained.add(new ItemStackWithSlot(slot, inventory.removeItemNoUpdate(slot)));
            }
        }
        enqueue(player, retained);
    }

    public static void saveTransient(ServerPlayer player) {
        var retained = new ArrayList<ItemStackWithSlot>();
        var menu = player.containerMenu;
        var carried = menu.getCarried();
        if (isStick(carried)) {
            menu.setCarried(ItemStack.EMPTY);
            retained.add(new ItemStackWithSlot(NO_SLOT, carried));
        }
        retainCrafting(player.inventoryMenu, retained);
        if (menu != player.inventoryMenu && menu instanceof AbstractCraftingMenu crafting) retainCrafting(crafting, retained);
        enqueue(player, retained);
    }

    private static void retainCrafting(AbstractCraftingMenu menu, List<ItemStackWithSlot> retained) {
        for (var slot : menu.getInputGridSlots()) {
            if (isStick(slot.getItem())) {
                retained.add(new ItemStackWithSlot(NO_SLOT, slot.container.removeItemNoUpdate(slot.getContainerSlot())));
            }
        }
    }

    public static void restore(ServerPlayer oldPlayer, ServerPlayer newPlayer) {
        saveTransient(oldPlayer);
        var retained = oldPlayer.removeAttached(PENDING);
        if (retained != null) enqueue(newPlayer, retained);
        deliver(newPlayer);
    }

    private static void enqueue(ServerPlayer player, List<ItemStackWithSlot> newStacks) {
        if (newStacks.isEmpty()) return;
        var pending = new ArrayList<>(player.getAttachedOrElse(PENDING, List.of()));
        pending.addAll(newStacks);
        player.setAttached(PENDING, List.copyOf(pending));
    }

    static void deliver(ServerPlayer player) {
        var pending = player.getAttached(PENDING);
        if (pending == null || !player.isAlive()) return;

        var inventory = player.getInventory();
        var displaced = new ArrayList<ItemStackWithSlot>();
        for (var entry : pending) {
            int slot = entry.slot();
            if (slot < inventory.getContainerSize() && inventory.getItem(slot).isEmpty()) {
                inventory.setItem(slot, entry.stack());
            } else {
                displaced.add(entry);
            }
        }
        var overflow = new ArrayList<ItemStackWithSlot>();
        for (var entry : displaced) {
            int slot = inventory.getFreeSlot();
            if (slot < 0) overflow.add(entry);
            else inventory.setItem(slot, entry.stack());
        }
        if (overflow.size() == pending.size()) return;
        if (overflow.isEmpty()) player.removeAttached(PENDING);
        else player.setAttached(PENDING, List.copyOf(overflow));
        inventory.setChanged();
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
