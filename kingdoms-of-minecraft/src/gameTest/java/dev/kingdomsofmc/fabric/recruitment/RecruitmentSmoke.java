package dev.kingdomsofmc.fabric.recruitment;

import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.core.Kingdoms.Resource;
import dev.kingdomsofmc.fabric.badge.BadgePresentation;
import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.fabric.territory.TerritoryService;
import dev.kingdomsofmc.fabric.wanderer.Wanderers;
import dev.kingdomsofmc.simulation.NpcRoster;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

public final class RecruitmentSmoke {
    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void emeraldEscrowPreservesAnExistingRecruitUuid(GameTestHelper test) {
        var level = test.getLevel();
        var server = level.getServer();
        var kingdoms = new Kingdoms();
        var roster = new NpcRoster();
        var territories = new TerritoryService(kingdoms, roster);
        var wanderers = new Wanderers(server, kingdoms, roster);
        var service = new RecruitmentService(server, kingdoms, roster, wanderers, territories,
                () -> new RecruitmentService.Options(true, true, true, 3, 5, 600,
                        Map.of(RecruitmentService.Kind.CIVILIAN, 6)));
        var player = test.makeMockServerPlayerInLevel();
        var relative = new BlockPos(8, 3, 8);
        var center = test.absolutePos(relative);
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-6, -1, -6), center.offset(6, -1, 6))) {
            level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
        }
        player.setGameMode(GameType.SURVIVAL);
        player.snapTo(Vec3.atBottomCenterOf(center));
        var civilian = test.spawn(EntityTypes.VILLAGER, relative.west(3));
        civilian.setAge(0);
        civilian.addTag("kingdomsofmc.wanderer");
        var type = RecruitmentService.Kind.CIVILIAN;
        try {
            player.getInventory().setItem(0, new ItemStack(Items.EMERALD, 4));
            reject(test, () -> service.recruitFromInventory(player, type, 1, civilian.getUUID()), "Unauthorized hiring");
            var owner = player.getUUID();
            kingdoms.create(owner, "RecruitQA");
            test.assertTrue(service.quote(player, type, 1, civilian.getUUID()).ready(),
                    "The direct recruit offer needs no claimed receiving building");
            reject(test, () -> service.recruitFromInventory(player, type, 1, civilian.getUUID()), "Insufficient Emeralds");
            test.assertValueEqual(count(player), 4, "Failed purchases preserve the entire inventory");
            test.assertTrue(kingdoms.citizenOwner(civilian.getUUID()).isEmpty(), "Failed purchase does not enroll the candidate");

            service.openPayment(player, type, 1, civilian.getUUID());
            var cancelled = (RecruitmentMenu) player.containerMenu;
            shiftDeposit(player, cancelled);
            test.assertValueEqual(count(player), 0, "Actual Emeralds move from inventory into escrow");
            cancelled.clicked(7, 0, ContainerInput.PICKUP, player);
            test.assertTrue(player.containerMenu == cancelled, "Underfunded confirmation stays open without charging");
            cancelled.clicked(8, 0, ContainerInput.PICKUP, player);
            test.assertValueEqual(count(player), 4, "Cancel returns all deposited Emeralds");

            player.getInventory().setItem(0, new ItemStack(Items.EMERALD, 10));
            service.openPayment(player, type, 1, civilian.getUUID());
            var paid = (RecruitmentMenu) player.containerMenu;
            shiftDeposit(player, paid);
            paid.clicked(7, 0, ContainerInput.PICKUP, player);
            test.assertValueEqual(count(player), 4, "The configured six-Emerald price is charged once");
            test.assertValueEqual(kingdoms.realm(owner).orElseThrow().citizens(), Set.of(civilian.getUUID()),
                    "Direct recruitment enrolls the existing NPC and does not create a duplicate");
            test.assertTrue(level.getEntity(civilian.getUUID()) == civilian, "The same UUID identifies the same live NPC");
            test.assertValueEqual(territories.badge(civilian).orElseThrow().rank(), Rank.COPPER, "The civilian owns a Copper badge");
            test.assertValueEqual(BadgePresentation.display(civilian).rank(), Rank.COPPER, "The visible badge is immediate");
            paid.clicked(7, 0, ContainerInput.PICKUP, player);
            test.assertValueEqual(count(player), 4, "A completed menu cannot charge a replayed confirmation");
            reject(test, () -> service.recruitFromInventory(player, type, 1, civilian.getUUID()), "Repeated targeted purchase");
            test.assertValueEqual(count(player), 4, "A stale targeted purchase cannot take Emeralds");

            var infantry = RecruitmentService.Kind.INFANTRY;
            reject(test, () -> service.trainExisting(player, civilian, infantry), "Underfunded retraining");
            player.getInventory().setItem(0, new ItemStack(Items.EMERALD, service.price(infantry)));
            service.trainExisting(player, civilian, infantry);
            test.assertValueEqual(count(player), 0, "Optional retraining only charges its existing Emerald price");
            test.assertValueEqual(roster.find(civilian.getUUID()).orElseThrow().training().role(), NpcRoster.Role.INFANTRY,
                    "Training of the existing citizen retains its timer");
            test.assertValueEqual(kingdoms.realm(owner).orElseThrow().balance(Resource.FOOD), 0, "Training does not withdraw food");
            test.assertValueEqual(kingdoms.realm(owner).orElseThrow().balance(Resource.IRON), 0, "Training does not withdraw iron");
            player.getInventory().setItem(0, new ItemStack(Items.EMERALD, 18));
            var capped = service.quote(player, type, 3, null);
            test.assertTrue(!capped.ready() && capped.issue().endsWith(".population_limit"),
                    "A fully funded batch still honors the configured population cap");
            reject(test, () -> service.recruitFromInventory(player, type, 3, null), "Population cap");
            test.assertValueEqual(count(player), 18, "A population cap cannot charge for a partial batch");
            test.succeed();
        } finally {
            player.closeContainer();
            civilian.discard();
            server.getPlayerList().remove(player);
        }
    }

    private static void shiftDeposit(ServerPlayer player, RecruitmentMenu menu) {
        for (int slot = 9; slot < menu.slots.size(); slot++) {
            if (menu.getSlot(slot).getItem().is(Items.EMERALD)) menu.quickMoveStack(player, slot);
        }
    }

    private static int count(ServerPlayer player) {
        return RecruitmentService.emeralds(player.getInventory());
    }

    private static void reject(GameTestHelper test, Runnable action, String reason) {
        try {
            action.run();
        } catch (IllegalArgumentException | IllegalStateException expected) {
            return;
        }
        throw test.assertionException("%s must be rejected", reason);
    }
}
