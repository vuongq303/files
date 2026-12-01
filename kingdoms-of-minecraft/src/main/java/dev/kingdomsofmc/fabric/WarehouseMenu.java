package dev.kingdomsofmc.fabric;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.UUID;
import java.util.function.Predicate;

/** A vanilla chest screen. The first five rows share the realm inventory and the last row selects a page. */
final class WarehouseMenu extends AbstractContainerMenu {
    private static final int ITEMS_END = RealmWarehouse.SLOTS_PER_PAGE;
    private static final int PREVIOUS = ITEMS_END;
    private static final int NEXT = ITEMS_END + 8;
    private static final int INVENTORY_START = 54;

    private final RealmWarehouse service;
    private final SimpleContainer controls = new SimpleContainer(9);
    private final UUID owner;
    private final UUID customer;
    private final Predicate<ServerPlayer> authorized;
    private final int page;

    WarehouseMenu(int id, Inventory inventory, RealmWarehouse service, SimpleContainer stock, UUID owner,
                  Predicate<ServerPlayer> authorized, int page) {
        super(MenuType.GENERIC_9x6, id);
        this.service = service;
        this.owner = owner;
        this.customer = inventory.player.getUUID();
        this.authorized = authorized;
        this.page = page;

        for (int i = 0; i < ITEMS_END; i++) {
            addSlot(new Slot(stock, page * ITEMS_END + i, 8 + i % 9 * 18, 18 + i / 9 * 18));
        }
        for (int column = 0; column < 9; column++) {
            addSlot(new Slot(controls, column, 8 + column * 18, 108) {
                @Override public boolean mayPlace(ItemStack stack) { return false; }
                @Override public boolean mayPickup(Player player) { return false; }
            });
        }
        if (page > 0) controls.setItem(0, icon(Items.ARROW, Component.translatable("kingdomsofmc.ui.previous")));
        controls.setItem(4, icon(Items.CHEST, Component.translatable("book.pageIndicator", page + 1, RealmWarehouse.PAGE_COUNT)));
        if (page + 1 < RealmWarehouse.PAGE_COUNT) controls.setItem(8, icon(Items.ARROW, Component.translatable("kingdomsofmc.ui.next")));
        addStandardInventorySlots(inventory, 8, 139);
    }

    @Override
    public boolean stillValid(Player player) {
        return player instanceof ServerPlayer actor && actor.isAlive() && !actor.isSpectator()
                && customer.equals(actor.getUUID()) && authorized.test(actor);
    }

    @Override
    public void clicked(int slot, int button, ContainerInput input, Player player) {
        if (!stillValid(player)) return;
        if (slot >= ITEMS_END && slot < INVENTORY_START) {
            if (button == 0 && input == ContainerInput.PICKUP && getCarried().isEmpty()) {
                if (slot == PREVIOUS && page > 0) service.openPage((ServerPlayer) player, owner, authorized, page - 1);
                if (slot == NEXT && page + 1 < RealmWarehouse.PAGE_COUNT) {
                    service.openPage((ServerPlayer) player, owner, authorized, page + 1);
                }
            }
            return;
        }
        super.clicked(slot, button, input, player);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (!stillValid(player) || index < 0 || index >= slots.size()
                || index >= ITEMS_END && index < INVENTORY_START) return ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack previous = stack.copy();
        boolean moved = index < ITEMS_END
                ? moveItemStackTo(stack, INVENTORY_START, slots.size(), true)
                : moveItemStackTo(stack, 0, ITEMS_END, false);
        if (!moved || stack.getCount() == previous.getCount()) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY, previous);
        else slot.setChanged();
        return previous;
    }

    @Override
    public boolean canDragTo(Slot slot) {
        return slot.container != controls && super.canDragTo(slot);
    }

    @Override
    public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        return slot.container != controls && super.canTakeItemForPickAll(stack, slot);
    }

    private static ItemStack icon(Item item, Component title) {
        var stack = new ItemStack(item);
        stack.set(DataComponents.ITEM_NAME, title);
        return stack;
    }
}
