package dev.kingdomsofmc.fabric.recruitment;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.UUID;

/** The vanilla nine-slot client screen renders a server-owned Emerald escrow. */
final class RecruitmentMenu extends AbstractContainerMenu {
    private static final int FIRST_PAYMENT_SLOT = 1;
    private static final int CONFIRM_SLOT = 7;
    private static final int CANCEL_SLOT = 8;
    private static final int INVENTORY_START = 9;
    private static final int PAYMENT_SLOTS = CONFIRM_SLOT - FIRST_PAYMENT_SLOT;
    static final int MAX_PAYMENT = PAYMENT_SLOTS * 64;

    private final SimpleContainer payment = new SimpleContainer(PAYMENT_SLOTS);
    private final SimpleContainer display = new SimpleContainer(3);
    private final RecruitmentService service;
    private final UUID owner;
    private final ResourceKey<Level> dimension;
    private final RecruitmentService.Quote quote;
    private final UUID preferred;
    private final UUID customer;
    private final Inventory inventory;
    private int lastTender = -1;
    private int lastBalance = -1;
    private boolean completed;

    RecruitmentMenu(int id, Inventory inventory, RecruitmentService service, UUID owner, ResourceKey<Level> dimension,
                    RecruitmentService.Quote quote, UUID preferred) {
        super(MenuType.GENERIC_9x1, id);
        this.service = service;
        this.owner = owner;
        this.dimension = dimension;
        this.quote = quote;
        this.preferred = preferred;
        this.customer = inventory.player.getUUID();
        this.inventory = inventory;
        addSlot(readOnlySlot(0, 0));
        for (int slot = 0; slot < PAYMENT_SLOTS; slot++) {
            addSlot(new Slot(payment, slot, 8 + (slot + FIRST_PAYMENT_SLOT) * 18, 18) {
                @Override
                public boolean mayPlace(ItemStack stack) { return stack.is(Items.EMERALD); }
            });
        }
        addSlot(readOnlySlot(1, CONFIRM_SLOT));
        addSlot(readOnlySlot(2, CANCEL_SLOT));
        addStandardInventorySlots(inventory, 8, 49);
        var role = Component.translatableWithFallback("kingdomsofmc.recruitment.kind." + quote.kind().key(),
                quote.kind().name());
        display.setItem(0, named(new ItemStack(quote.kind().iconItem()), Component.translatableWithFallback(
                "kingdomsofmc.recruitment.payment_preview", "Recruit %s × %s", quote.quantity(), role)));
        display.setItem(2, named(new ItemStack(Items.BARRIER), Component.translatable("gui.cancel")));
        refreshPayment();
    }

    private Slot readOnlySlot(int index, int column) {
        return new Slot(display, index, 8 + column * 18, 18) {
            @Override public boolean mayPlace(ItemStack stack) { return false; }
            @Override public boolean mayPickup(Player player) { return false; }
        };
    }

    @Override
    public boolean stillValid(Player player) {
        return !completed && player instanceof ServerPlayer serverPlayer && customer.equals(player.getUUID())
                && service.canUsePayment(serverPlayer, owner, dimension);
    }

    @Override
    public void clicked(int slot, int button, ContainerInput input, Player player) {
        if (slot == 0 || slot == CONFIRM_SLOT || slot == CANCEL_SLOT) {
            if (slot != 0 && button == 0 && input == ContainerInput.PICKUP && getCarried().isEmpty()
                    && player instanceof ServerPlayer customer && stillValid(customer)) {
                if (slot == CANCEL_SLOT) customer.closeContainer();
                else confirm(customer);
            }
            return;
        }
        if (stillValid(player)) super.clicked(slot, button, input, player);
    }

    private void confirm(ServerPlayer player) {
        try {
            service.settle(player, owner, dimension, quote.kind(), quote.quantity(), preferred, quote.totalPrice(), payment);
        } catch (IllegalArgumentException | IllegalStateException failure) {
            String message = failure.getMessage();
            player.sendOverlayMessage(message != null && message.startsWith("kingdomsofmc.")
                    ? Component.translatable(message) : Component.literal(java.util.Objects.toString(message, "Recruitment failed.")));
            return;
        }
        completed = true;
        player.sendSystemMessage(Component.translatableWithFallback("kingdomsofmc.recruitment.payment_success",
                "Recruited %s", quote.quantity()));
        player.closeContainer();
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (!stillValid(player) || index < FIRST_PAYMENT_SLOT || index >= slots.size()
                || index == CONFIRM_SLOT || index == CANCEL_SLOT) return ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack old = stack.copy();
        boolean moved = index < CONFIRM_SLOT
                ? moveItemStackTo(stack, INVENTORY_START, slots.size(), false)
                : stack.is(Items.EMERALD) && moveItemStackTo(stack, FIRST_PAYMENT_SLOT, CONFIRM_SLOT, false);
        if (!moved || stack.getCount() == old.getCount()) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY, old);
        else slot.setChanged();
        return old;
    }

    @Override
    public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        return slot.container != display && super.canTakeItemForPickAll(stack, slot);
    }

    @Override
    public void broadcastChanges() {
        refreshPayment();
        super.broadcastChanges();
    }

    private void refreshPayment() {
        int deposit = RecruitmentService.emeralds(payment);
        int balance = RecruitmentService.emeralds(inventory);
        if (lastTender == deposit && lastBalance == balance) return;
        lastTender = deposit;
        lastBalance = balance;
        var confirm = named(new ItemStack(deposit >= quote.totalPrice() ? Items.EMERALD_BLOCK : Items.PAPER),
                Component.translatableWithFallback("kingdomsofmc.recruitment.payment_confirm",
                        "Confirm · %s/%s Emeralds", deposit, quote.totalPrice()));
        confirm.set(DataComponents.LORE, new ItemLore(List.of(Component.translatableWithFallback(
                "kingdomsofmc.recruitment.payment_balance", "Inventory: %s Emeralds · After purchase: %s",
                balance, Math.max(0, balance + deposit - quote.totalPrice())))));
        display.setItem(1, confirm);
    }

    @Override
    public void removed(Player player) {
        completed = true;
        super.removed(player);
        clearContainer(player, payment);
    }

    private static ItemStack named(ItemStack stack, Component name) {
        stack.set(DataComponents.ITEM_NAME, name);
        return stack;
    }
}
