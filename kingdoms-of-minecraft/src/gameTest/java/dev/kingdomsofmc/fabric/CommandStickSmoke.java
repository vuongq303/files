package dev.kingdomsofmc.fabric;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.phys.Vec3;

public final class CommandStickSmoke {
    @GameTest
    public void joinNoticeUsesThreeStyledLinesAndThePackagedVersion(GameTestHelper test) {
        var lines = CommandStick.joinNotice();
        test.assertValueEqual(lines.size(), 3, "The join notice has exactly three lines");
        test.assertTrue(lines.getFirst().getString().equals("Kingdoms of Minecraft")
                        && TextColor.fromLegacyFormat(ChatFormatting.GOLD).equals(lines.getFirst().getStyle().getColor()),
                "The first line is the gold mod title");
        var metadata = FabricLoader.getInstance().getModContainer("kingdomsofmc").orElseThrow().getMetadata();
        test.assertTrue(lines.get(1).getContents() instanceof TranslatableContents version
                        && version.getKey().equals("kingdomsofmc.loaded.version")
                        && version.getArgs().length == 1
                        && metadata.getVersion().getFriendlyString().equals(version.getArgs()[0])
                        && TextColor.fromLegacyFormat(ChatFormatting.BLUE).equals(lines.get(1).getStyle().getColor()),
                "The second line is blue and localizes the actual installed mod version on the client");
        test.assertTrue(lines.getLast().getContents() instanceof TranslatableContents loaded
                        && loaded.getKey().equals("kingdomsofmc.loaded")
                        && TextColor.fromLegacyFormat(ChatFormatting.GREEN).equals(lines.getLast().getStyle().getColor()),
                "The final line is a localized green success message");
        test.succeed();
    }

    @GameTest
    public void heldAndMenuDrops(GameTestHelper test) {
        var player = makePlayer(test);
        var inventory = player.getInventory();
        var selected = stick("Selected");
        inventory.setItem(inventory.getSelectedSlot(), selected);
        player.drop(false);
        player.drop(true);
        test.assertTrue(inventory.getSelectedItem() == selected,
                "Q and Ctrl+Q preserve the selected stack before extracting it");

        var menu = player.inventoryMenu;
        int slot = menu.findSlot(inventory, inventory.getSelectedSlot()).orElseThrow();
        var carried = stick("Cursor");
        for (int button = 0; button < 2; button++) {
            menu.clicked(slot, button, ContainerInput.THROW, player);
            menu.setCarried(carried);
            menu.clicked(AbstractContainerMenu.SLOT_CLICKED_OUTSIDE, button, ContainerInput.PICKUP, player);
            test.assertTrue(menu.getSlot(slot).getItem() == selected && menu.getCarried() == carried,
                    "Slot and outside clicks leave the original stacks in place");
            menu.setCarried(ItemStack.EMPTY);
        }

        player.setGameMode(GameType.CREATIVE);
        player.connection.handleSetCreativeModeSlot(new ServerboundSetCreativeModeSlotPacket(-1, stick("Creative packet")));
        test.assertTrue(countSticks(player) == 1 && !hasDroppedStick(player),
                "A creative drop packet cannot create a ground stack or a second inventory stack");
        player.setGameMode(GameType.SURVIVAL);
        inventory.setItem(inventory.getSelectedSlot(), new ItemStack(Items.STICK));
        player.drop(false);
        test.assertTrue(inventory.getSelectedItem().isEmpty(), "A normal stick still drops");
        test.succeed();
    }

    @GameTest
    public void respawnKeepsOnlyTheActualCommandSticks(GameTestHelper test) {
        var oldPlayer = makePlayer(test);
        var level = oldPlayer.level();
        test.assertTrue(!level.getGameRules().get(GameRules.KEEP_INVENTORY), "Vanilla death drops are enabled");
        var selected = stick("Hotbar before death");
        var offhand = stick("Offhand before death");
        var carried = stick("Cursor before death");
        oldPlayer.getInventory().setItem(0, selected);
        oldPlayer.getInventory().setItem(6, new ItemStack(Items.COAL));
        oldPlayer.setItemSlot(EquipmentSlot.OFFHAND, offhand);
        oldPlayer.inventoryMenu.setCarried(carried);
        oldPlayer.setHealth(0);
        oldPlayer.die(oldPlayer.damageSources().genericKill());

        test.assertTrue(countSticks(oldPlayer) == 0 && oldPlayer.inventoryMenu.getCarried().isEmpty()
                && !hasDroppedStick(oldPlayer), "Death transfers ownership out of the old inventory without a ground drop");
        test.assertTrue(oldPlayer.level().getEntitiesOfClass(ItemEntity.class, oldPlayer.getBoundingBox().inflate(4),
                entity -> entity.getItem().is(Items.COAL)).size() == 1, "Other equipment follows the normal death drop");

        var replacement = makePlayer(test);
        replacement.restoreFrom(oldPlayer, false);
        test.assertTrue(replacement.getInventory().getItem(0) == selected && replacement.getOffhandItem() == offhand
                && contains(replacement, carried) && countSticks(replacement) == 3,
                "Native replacement returns the identical stacks, keeping the hotbar and offhand where possible");
        var subsequent = makePlayer(test);
        subsequent.restoreFrom(oldPlayer, false);
        test.assertTrue(countSticks(subsequent) == 0, "The old actor can no longer grant the same stacks");
        test.succeed();
    }

    @GameTest
    public void fullInventoryLogoutAndKeepEverything(GameTestHelper test) {
        var source = makePlayer(test);
        var inventory = source.getInventory();
        for (int slot = 0; slot < inventory.getNonEquipmentItems().size(); slot++) {
            inventory.setItem(slot, new ItemStack(Items.STONE, 64));
        }
        var stored = stick("Carried out of a full menu");
        source.inventoryMenu.setCarried(stored);
        source.inventoryMenu.removed(source);
        test.assertTrue(source.inventoryMenu.getCarried().isEmpty() && countSticks(source) == 0 && !hasDroppedStick(source),
                "Closing a menu with a full inventory reserves its carried stick");

        var crafting = stick("Crafting at logout");
        source.inventoryMenu.getCraftSlots().setItem(0, crafting);
        var level = source.level();
        var server = level.getServer();
        var players = server.getPlayerList();
        var profile = source.getGameProfile();
        players.remove(source);
        var saved = players.loadPlayerData(new NameAndId(profile)).orElseThrow();
        var reloaded = new ServerPlayer(server, level, profile, source.clientInformation());
        reloaded.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), saved));

        var replacement = makePlayer(test);
        replacement.restoreFrom(reloaded, true);
        test.assertTrue(replacement.getInventory().getFreeSlot() == -1 && countSticks(replacement) == 0,
                "Keep-everything replacement keeps both the full inventory and the saved overflow");
        replacement.getInventory().removeItemNoUpdate(2);
        replacement.getInventory().removeItemNoUpdate(3);
        CommandStick.deliver(replacement);
        CommandStick.deliver(replacement);
        test.assertTrue(ItemStack.matches(replacement.getInventory().getItem(2), stored)
                && ItemStack.matches(replacement.getInventory().getItem(3), crafting)
                && countSticks(replacement) == 2 && !hasDroppedStick(replacement),
                "Disk reload and keep-everything return both component-identical stacks exactly once");
        test.succeed();
    }

    private static ServerPlayer makePlayer(GameTestHelper test) {
        var player = test.makeMockServerPlayerInLevel();
        player.snapTo(test.absoluteVec(new Vec3(1.5, 2, 1.5)));
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().clearContent();
        test.runBeforeTestEnd(() -> {
            if (!player.isRemoved()) player.level().getServer().getPlayerList().remove(player);
        });
        return player;
    }

    private static ItemStack stick(String name) {
        var stack = new ItemStack(CommandStick.ITEM);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return stack;
    }

    private static int countSticks(ServerPlayer player) {
        var inventory = player.getInventory();
        int count = 0;
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            if (CommandStick.isStick(inventory.getItem(slot))) count += inventory.getItem(slot).getCount();
        }
        return count;
    }

    private static boolean contains(ServerPlayer player, ItemStack expected) {
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            if (inventory.getItem(slot) == expected) return true;
        }
        return false;
    }

    private static boolean hasDroppedStick(ServerPlayer player) {
        return !player.level().getEntitiesOfClass(ItemEntity.class, player.getBoundingBox().inflate(4),
                entity -> CommandStick.isStick(entity.getItem())).isEmpty();
    }
}
