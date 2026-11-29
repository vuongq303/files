package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Action;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Page;
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.fabric.territory.RealmStyle;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import dev.kingdomsofmc.fabric.territory.gate.GateKit;
import dev.kingdomsofmc.fabric.territory.gate.GateService;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Choice;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Field;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Request;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.phys.Vec3;

public final class ManagementSmoke {
    @GameTest
    public void commandStickComponents(GameTestHelper test) {
        var stick = new ItemStack(CommandStick.ITEM);
        test.assertTrue(stick.hasFoil() && Boolean.TRUE.equals(stick.get(DataComponents.ENCHANTMENT_GLINT_OVERRIDE)),
                "The Command Stick has its own permanent glint");
        test.assertTrue(!stick.isEnchanted() && !stick.isDamageableItem() && !stick.is(Items.STICK),
                "The stick is a distinct, non-damageable item that needs no enchantment");
        test.assertTrue(stick.getHoverName().getStyle().getColor().getValue() == 0xFFAA00,
                "The visible title is gold");
        test.succeed();
    }

    @GameTest
    public void managementRequests(GameTestHelper test) {
        var player = test.makeMockServerPlayerInLevel();
        var view = new ManagementService.View(player, 100);
        var choice = new Field("Access", "", "walk", 8, List.of(new Choice("walk", "Entry", "oak_door", 0)));
        var permit = new Action("permit", "Grant visit", "oak_door", "", "Check the visitor", List.of(choice));
        var legitimate = new Request(view.token, 1, 1, "permit", "", List.of("walk"), true);
        test.assertTrue(ManagementService.matchesSession(view, legitimate)
                && ManagementService.accepted(permit, legitimate), "The offered and confirmed choice is valid");
        test.assertTrue(!ManagementService.matchesSession(view,
                new Request(UUID.randomUUID(), 1, 1, "permit", "", List.of("walk"), true)), "A foreign session is rejected");
        view.sequence = 1;
        test.assertTrue(!ManagementService.matchesSession(view, legitimate), "A request cannot be replayed");
        test.assertTrue(!ManagementService.accepted(null, legitimate), "Unlisted actions are rejected");
        test.assertTrue(!ManagementService.accepted(permit,
                new Request(view.token, 1, 2, "permit", "", List.of("build"), true)), "Unlisted choices are rejected");
        test.assertTrue(!ManagementService.accepted(permit,
                new Request(view.token, 1, 2, "permit", "", List.of("walk"), false)), "Confirmation is required");
        test.getLevel().getServer().getPlayerList().remove(player);
        test.succeed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void commandStickOffersSharedGateHealthAndRepair(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        var ruler = test.makeMockServerPlayerInLevel();
        var owner = ruler.getUUID();
        BlockPos ground = test.absolutePos(new BlockPos(7, 0, 8));
        for (int x = -3; x <= 3; x++) {
            level.setBlockAndUpdate(ground.east(x), Blocks.STONE.defaultBlockState());
            for (int y = 1; y <= 5; y++) level.setBlockAndUpdate(ground.offset(x, y, 0), Blocks.AIR.defaultBlockState());
        }
        ruler.snapTo(Vec3.atBottomCenterOf(ground.north(2).above()));
        session.territories.found(level, owner, "GateMenu" + owner.toString().substring(0, 7), "Gate Yard",
                TerritoryBounds.between(level.dimension().identifier(), ground.offset(-4, 0, -4),
                        ground.offset(4, 5, 3), false), RealmStyle.DEFAULT);
        test.runBeforeTestEnd(() -> {
            session.territories.removeRealm(owner);
            session.kingdoms.disband(owner);
            level.getServer().getPlayerList().remove(ruler);
        });
        ruler.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(GateKit.ITEM));
        var gate = session.gates.place(ruler, ground, Direction.SOUTH);
        var snapshot = new ManagementPages(session, ruler, new ManagementService.View(ruler, 100)).snapshot(1, Page.GATES);
        var row = snapshot.sections().stream().filter(section -> section.page() == Page.GATES).findFirst().orElseThrow()
                .rows().stream().filter(candidate -> candidate.id().equals(gate.id().toString())).findFirst().orElseThrow();
        test.assertValueEqual(row.title(), GateService.title(gate), "The menu forwards the translatable kit name");
        test.assertTrue(row.details().getFirst().getSiblings().contains(GateService.healthLabel(gate.health(), gate.maxHealth())),
                "The gate row shows the server's shared health");
        test.assertTrue(row.actions().stream().anyMatch(action -> action.id().equals("gate_repair")
                        && !action.lockReason().getString().isEmpty()), "The existing gate menu offers repair with a full-health reason");
        test.succeed();
    }
    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void delegatedSoldierAndArmory(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        var ruler = test.makeMockServerPlayerInLevel();
        UUID owner = ruler.getUUID();
        UUID officer = UUID.randomUUID();
        UUID civilian = UUID.randomUUID();
        BlockPos armory = test.absolutePos(new BlockPos(1, 1, 1));
        ruler.snapTo(Vec3.atCenterOf(armory));
        var soldier = test.spawn(EntityTypes.VILLAGER, new BlockPos(1, 1, 2));
        level.setBlockAndUpdate(armory, Blocks.BARREL.defaultBlockState());
        test.runBeforeTestEnd(() -> {
            if (session.kingdoms.hasRealm(owner)) TestManagement.dissolve(ruler);
            soldier.discard();
            level.getServer().getPlayerList().remove(ruler);
        });
        session.territories.found(level, owner, "Armory" + owner.toString().substring(0, 7), "Armory Yard",
                TerritoryBounds.between(level.dimension().identifier(), armory, armory.offset(2, 0, 2), false),
                RealmStyle.DEFAULT);
        ruler.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.EMERALD));
        TestManagement.recruit(ruler, soldier);
        session.roster.commission(soldier.getUUID(), Role.INFANTRY);
        soldier.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_SWORD));
        session.territories.appoint(owner, owner, officer, Rank.GOLD);
        session.territories.appoint(owner, owner, civilian, Rank.GOLD);
        session.territories.setMilitary(owner, officer, true);
        session.territories.grant(owner, officer, Permission.COMMAND_ARMY, soldier.getUUID());
        test.assertTrue(ArmyOrders.canCommand(session, officer, owner, soldier.getUUID()), "The assigned Gold officer may order this soldier");
        test.assertTrue(!ArmyOrders.canCommand(session, officer, owner, null)
                && !ArmyOrders.canCommand(session, civilian, owner, soldier.getUUID()), "Rank alone cannot command the company or soldiers");
        session.actions.demobilize(ruler, soldier, armory);
        var barrel = (BarrelBlockEntity) level.getBlockEntity(armory);
        test.assertTrue(soldier.getMainHandItem().isEmpty() && barrel.getItem(0).is(Items.DIAMOND_SWORD),
                "Discharge transfers the real sword to an owned barrel");
        test.assertTrue(!ArmyOrders.canCommand(session, officer, owner, soldier.getUUID()), "The civilian cannot remain in the unit");
        test.succeed();
    }

}
