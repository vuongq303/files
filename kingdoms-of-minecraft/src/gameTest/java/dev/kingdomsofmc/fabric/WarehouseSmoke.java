package dev.kingdomsofmc.fabric;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import dev.kingdomsofmc.fabric.medieval.world.BlueprintCatalog;
import dev.kingdomsofmc.fabric.medieval.world.BlueprintPlan;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

public final class WarehouseSmoke {
    @GameTest
    public void vanillaMenuMovesComponentsAndChecksPermission(GameTestHelper test) {
        var actor = connected(test);
        var store = new RealmWarehouse();
        var owner = actor.getUUID();
        var authorized = new AtomicBoolean(true);
        var enchanted = new ItemStack(Items.DIAMOND_PICKAXE);
        enchanted.set(DataComponents.CUSTOM_NAME, Component.literal("Warehouse pickaxe"));
        enchanted.setDamageValue(37);
        enchanted.enchant(test.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                .getOrThrow(Enchantments.EFFICIENCY), 4);
        actor.getInventory().setItem(6, enchanted.copy());

        store.open(actor, owner, ignored -> authorized.get());
        var menu = (WarehouseMenu) actor.containerMenu;
        test.assertTrue(menu.getType() == MenuType.GENERIC_9x6 && menu.slots.size() == 90,
                "A vanilla chest packet opens a shared stock with the player's hotbar and inventory");
        int inventorySlot = menu.findSlot(actor.getInventory(), 6).orElseThrow();
        menu.clicked(inventorySlot, 0, ContainerInput.QUICK_MOVE, actor);
        test.assertTrue(actor.getInventory().getItem(6).isEmpty() && ItemStack.matches(menu.getSlot(0).getItem(), enchanted),
                "Shift-click transfers the exact item without keeping a copy in the player inventory");

        // A page button cannot be shift-clicked, then is navigable with a normal click.
        menu.clicked(53, 0, ContainerInput.QUICK_MOVE, actor);
        test.assertTrue(actor.containerMenu == menu && store.count(owner, Items.ARROW) == 0,
                "Page controls never become stored items");
        menu.clicked(53, 0, ContainerInput.PICKUP, actor);
        var second = (WarehouseMenu) actor.containerMenu;
        test.assertTrue(second != menu && second.getSlot(0).getItem().isEmpty(),
                "Changing page gives a fresh native container and shows only the next page");
        second.clicked(45, 0, ContainerInput.PICKUP, actor);
        var first = (WarehouseMenu) actor.containerMenu;
        authorized.set(false);
        first.clicked(0, 0, ContainerInput.QUICK_MOVE, actor);
        test.assertTrue(!first.stillValid(actor) && ItemStack.matches(first.getSlot(0).getItem(), enchanted),
                "Revoking permission prevents a withdrawal from an open menu");
        authorized.set(true);

        var restored = restore(test, store);
        restored.open(actor, owner, ignored -> true);
        var reloaded = (WarehouseMenu) actor.containerMenu;
        reloaded.clicked(0, 0, ContainerInput.QUICK_MOVE, actor);
        test.assertTrue(restored.isEmpty(owner)
                        && actor.getInventory().getNonEquipmentItems().stream().anyMatch(stack -> ItemStack.matches(stack, enchanted)),
                "The native SavedData codec retains equipment data and a withdrawal moves it back intact");
        test.succeed();
    }

    @GameTest
    public void workersPayAtomicallyForInputsFoodAndToolWear(GameTestHelper test) {
        var stock = new RealmWarehouse();
        var owner = UUID.randomUUID();
        var tool = new ItemStack(Items.IRON_PICKAXE);
        tool.setDamageValue(12);
        test.assertTrue(stock.deposit(owner, List.of(new ItemStack(Items.COAL, 3),
                new ItemStack(Items.MUSHROOM_STEW), tool)), "Physical inputs fit in warehouse");

        var random = RandomSource.create(1);
        var output = List.of(new ItemStack(Items.IRON_INGOT, 2));
        var costs = Map.of(Items.COAL, 2);
        var invoked = new AtomicBoolean();
        test.assertFalse(stock.work(owner, costs, 1, item -> item.is(Items.IRON_PICKAXE), 1, random, output, () -> {
            invoked.set(true);
            return false;
        }), "Failed world placement cancels the whole plan");
        test.assertTrue(invoked.get() && stock.count(owner, Items.COAL) == 3 && stock.count(owner, Items.MUSHROOM_STEW) == 1
                        && stock.peekTool(owner, item -> item.is(Items.IRON_PICKAXE)).getDamageValue() == 12,
                "The rejected plan did not charge material, consume food or wear the pickaxe");
        test.assertTrue(stock.work(owner, costs, 1, item -> item.is(Items.IRON_PICKAXE), 1, random, output, () -> true),
                "The validated production cycle consumes real inputs and stores the output");
        test.assertFalse(stock.work(owner, costs, 1, item -> item.is(Items.IRON_PICKAXE), 1, random, output, () -> {
            throw test.assertionException("A second worker cannot start without enough stock");
        }), "Another worker cannot use the same food or coal");
        test.assertTrue(stock.count(owner, Items.COAL) == 1 && stock.count(owner, Items.MUSHROOM_STEW) == 0
                        && stock.count(owner, Items.BOWL) == 1 && stock.count(owner, Items.IRON_INGOT) == 2
                        && stock.peekTool(owner, item -> item.is(Items.IRON_PICKAXE)).getDamageValue() == 13,
                "The result, one empty bowl and exact remaining tool wear are conserved");
        test.succeed();
    }

    @GameTest
    public void aFullWarehouseDoesNotDuplicateConqueredStock(GameTestHelper test) {
        var stock = new RealmWarehouse();
        var winner = UUID.randomUUID();
        var loser = UUID.randomUUID();
        int capacity = RealmWarehouse.SLOTS_PER_PAGE * RealmWarehouse.PAGE_COUNT;
        test.assertTrue(stock.deposit(winner, Collections.nCopies(capacity, new ItemStack(Items.COBBLESTONE, 64)))
                        && stock.deposit(loser, new ItemStack(Items.AMETHYST_SHARD, 8)),
                "Fill every physical slot, including the last warehouse page");
        test.assertFalse(stock.canAbsorb(winner, loser) || stock.absorb(winner, loser),
                "A full warehouse cannot partially consume the defeated kingdom's inventory");
        test.assertTrue(stock.count(loser, Items.AMETHYST_SHARD) == 8 && stock.count(winner, Items.AMETHYST_SHARD) == 0,
                "The full output path leaves source and destination unchanged");
        stock = restore(test, stock);
        test.assertTrue(stock.count(winner, Items.COBBLESTONE) == capacity * 64
                        && stock.consume(winner, Map.of(Items.COBBLESTONE, 64)) && stock.absorb(winner, loser)
                        && stock.absorb(winner, loser) && stock.isEmpty(loser)
                        && stock.count(winner, Items.AMETHYST_SHARD) == 8,
                "All pages reload and conquest moves rather than copies stacks, even when attempted again");
        test.succeed();
    }

    @GameTest
    public void warehouseCanSaveAndPayForAnOrnateCastle(GameTestHelper test) {
        var blueprint = BlueprintCatalog.get(Identifier.fromNamespaceAndPath("kingdomsofmc", "castle_ornate"), "plains");
        var bill = BlueprintPlan.compute(blueprint).required();
        var materials = new ArrayList<ItemStack>();
        bill.forEach((item, count) -> {
            var fullStack = new ItemStack(item);
            for (int left = count; left > 0; left -= fullStack.getMaxStackSize()) {
                materials.add(fullStack.copyWithCount(Math.min(left, fullStack.getMaxStackSize())));
            }
        });
        var stock = new RealmWarehouse();
        var owner = UUID.randomUUID();
        test.assertTrue(stock.deposit(owner, materials), "The warehouse can hold all castle materials at once");
        stock = restore(test, stock);
        test.assertTrue(stock.payBlueprint(owner, bill) && stock.isEmpty(owner),
                "Paid materials remain accessible in every warehouse page after loading");
        test.succeed();
    }

    @GameTest
    public void blueprintGroupsChargeAtomicallyAndReturnThePhysicalVariants(GameTestHelper test) {
        var stock = new RealmWarehouse();
        UUID owner = UUID.randomUUID();
        var payment = Map.of(
                Items.ACACIA_PLANKS, 41, Items.DARK_OAK_PLANKS, 59, Items.STONE_BRICK_STAIRS, 4,
                Items.BED.red(), 2, Items.STAINED_GLASS_PANE.blue(), 4);
        var available = List.of(
                new ItemStack(Items.OAK_PLANKS, 40), new ItemStack(Items.SPRUCE_PLANKS, 30),
                new ItemStack(Items.BIRCH_PLANKS, 30), new ItemStack(Items.OAK_STAIRS, 1),
                new ItemStack(Items.BIRCH_STAIRS, 1), new ItemStack(Items.COBBLESTONE_STAIRS, 1),
                new ItemStack(Items.OAK_SLAB, 12), new ItemStack(Items.BED.white()), new ItemStack(Items.BED.black()),
                new ItemStack(Items.GLASS_PANE, 2), new ItemStack(Items.STAINED_GLASS_PANE.pink(), 2),
                new ItemStack(Items.IRON_BARS, 4));
        test.assertTrue(stock.deposit(owner, available), "Create a real mixed material warehouse");
        var before = stock.blueprintStock(owner);
        var grouped = stock.groupedBlueprintStock(owner);
        test.assertValueEqual(grouped.getOrDefault(Items.OAK_PLANKS, 0), 100, "Planks add across three vanilla variants");
        test.assertValueEqual(grouped.getOrDefault(Items.COBBLESTONE_STAIRS, 0), 3, "Wood and stone stairs share a bill line");
        test.assertValueEqual(grouped.getOrDefault(Items.STONE_SLAB, 0), 12, "Slabs stay outside the stair and plank groups");
        test.assertValueEqual(grouped.getOrDefault(Items.GLASS_PANE, 0), 4, "Glass panes never count metal bars");
        test.assertTrue(stock.reserveBlueprint(owner, payment) == null && stock.blueprintStock(owner).equals(before),
                "A shortage for any group leaves all real stacks intact");
        test.assertTrue(stock.deposit(owner, new ItemStack(Items.NETHER_BRICK_STAIRS)),
                "Supply an eligible stair from another material");

        var expected = new java.util.HashMap<>(stock.blueprintStock(owner));
        expected.remove(Items.OAK_SLAB);
        expected.remove(Items.IRON_BARS);
        var reserve = stock.reserveBlueprint(owner, payment);
        test.assertTrue(expected.equals(reserve)
                        && stock.blueprintStock(owner).equals(Map.of(Items.OAK_SLAB, 12, Items.IRON_BARS, 4)),
                "Payment withdraws exactly 100 mixed planks, four mixed stairs, two beds and four panes");
        test.assertTrue(stock.deposit(owner, reserve.entrySet().stream()
                        .map(entry -> new ItemStack(entry.getKey(), entry.getValue())).toList()),
                "Refund the exact physical reserve");
        test.assertTrue(stock.blueprintStock(owner).getOrDefault(Items.NETHER_BRICK_STAIRS, 0) == 1
                        && stock.count(owner, Items.BED.red()) == 0 && stock.count(owner, Items.ACACIA_PLANKS) == 0,
                "Refund keeps actual species, color and stair material without minting the authored variants");
        test.succeed();
    }

    private static RealmWarehouse restore(GameTestHelper test, RealmWarehouse stock) {
        var codec = RealmWarehouse.TYPE.codec();
        var context = test.getLevel().registryAccess().createSerializationContext(JsonOps.INSTANCE);
        return codec.parse(context, codec.encodeStart(context, stock).getOrThrow()).getOrThrow();
    }

    private static ServerPlayer connected(GameTestHelper test) {
        var level = test.getLevel();
        var server = level.getServer();
        var id = UUID.randomUUID();
        var profile = new GameProfile(id, "Stock" + id.toString().substring(0, 8));
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var actor = new ServerPlayer(server, level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        var channel = new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, actor, cookie);
        test.runBeforeTestEnd(() -> {
            server.getPlayerList().remove(actor);
            channel.finishAndReleaseAll();
        });
        return actor;
    }
}
