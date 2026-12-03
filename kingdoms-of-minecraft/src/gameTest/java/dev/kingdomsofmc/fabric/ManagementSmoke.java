package dev.kingdomsofmc.fabric;

import com.mojang.authlib.GameProfile;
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
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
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
    public void builderContextCannotEnterConstruction(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        var management = new ManagementService(session);
        var ruler = test.makeMockServerPlayerInLevel();
        var owner = ruler.getUUID();
        var builder = test.spawn(EntityTypes.VILLAGER, new BlockPos(4, 2, 4));
        var resident = test.spawn(EntityTypes.VILLAGER, new BlockPos(5, 2, 4));
        ruler.snapTo(test.absoluteVec(new Vec3(3.5, 2, 4.5)));
        ruler.setGameMode(GameType.SURVIVAL);
        ruler.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(CommandStick.ITEM));
        session.territories.found(level, owner, "Builder" + owner.toString().substring(0, 7), "Workshop",
                TerritoryBounds.between(level.dimension().identifier(), test.absolutePos(new BlockPos(2, 1, 2)),
                        test.absolutePos(new BlockPos(12, 2, 12)), false), RealmStyle.DEFAULT);
        test.runBeforeTestEnd(() -> {
            session.roster.remove(builder.getUUID());
            session.roster.remove(resident.getUUID());
            builder.discard();
            resident.discard();
            if (session.kingdoms.hasRealm(owner)) TestManagement.dissolve(ruler);
            level.getServer().getPlayerList().remove(ruler);
        });
        TestManagement.recruit(ruler, builder);
        TestManagement.recruit(ruler, resident);
        session.roster.assign(builder.getUUID(), Role.BUILDER);
        session.territories.appoint(owner, owner, builder.getUUID(), Rank.COPPER);
        session.territories.appoint(owner, owner, resident.getUUID(), Rank.COPPER);

        var direct = management.openView(ruler, builder, false);
        management.update(ruler, direct, Page.CONTEXT);
        String removedShortcut = "resident_construction";
        test.assertTrue(direct.offered.keySet().stream().noneMatch(key -> key.action().equals(removedShortcut)
                        || key.action().startsWith("blueprint_")),
                "A resident view never offers construction through the builder");

        // Simulate a compatible client sending the old shortcut from an earlier offered view.
        var obsolete = new Action(removedShortcut, "Construction", "bricks", "", "", List.of());
        String subject = builder.getUUID().toString();
        direct.offered = Map.of(new ManagementService.ActionKey(removedShortcut, subject), obsolete);
        long revision = direct.revision;
        management.request(ruler, new Request(direct.token, revision, 1, removedShortcut, subject, List.of(), false));
        test.assertTrue(direct.revision == revision && session.blueprints.projects(owner).isEmpty(),
                "An obsolete construction action cannot open the library or start a job");

        var other = management.openView(ruler, resident, false);
        management.update(ruler, other, Page.CONTEXT);
        test.assertTrue(other.offered.containsKey(new ManagementService.ActionKey("choose_resident_profession",
                resident.getUUID().toString())), "The unassigned resident still offers career selection");

        var general = management.openView(ruler, null, false);
        var overview = management.update(ruler, general, management.overviewPage(ruler, general));
        test.assertTrue(overview.sections().stream().anyMatch(section -> section.page() == Page.BUILDINGS)
                        && general.offered.containsKey(new ManagementService.ActionKey("blueprint_projects", "")),
                "General Command Stick management still offers the construction library and projects");
        test.assertTrue(general.offered.containsKey(new ManagementService.ActionKey("release", subject)),
                "Population management still includes the builder as a resident");
        test.succeed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", skyAccess = true)
    public void commandStickRestoresAndConfirmsFoundingSurvey(GameTestHelper test) {
        var level = test.getLevel();
        var server = level.getServer();
        var session = KingdomsMod.active(server);
        var management = new ManagementService(session);
        var player = test.makeMockServerPlayerInLevel();
        var owner = player.getUUID();
        test.runBeforeTestEnd(() -> {
            session.foundingTerrain.remove(owner);
            if (session.kingdoms.hasRealm(owner)) TestManagement.dissolve(player);
            server.getPlayerList().remove(player);
        });
        for (int x = 3; x <= 8; x++) for (int z = 3; z <= 7; z++) {
            test.setBlock(x, 0, z, Blocks.STONE);
            var base = test.absolutePos(new BlockPos(x, 0, z));
            int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, base.getX(), base.getZ());
            for (int y = base.getY() + 1; y < top; y++) {
                level.setBlockAndUpdate(base.atY(y), Blocks.AIR.defaultBlockState());
            }
        }
        BlockPos first = test.absolutePos(new BlockPos(3, 0, 3));
        BlockPos second = test.absolutePos(new BlockPos(8, 0, 7));
        player.snapTo(test.absoluteVec(new Vec3(5.5, 1, 5.5)));
        player.setGameMode(GameType.SURVIVAL);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(CommandStick.ITEM));

        var initial = management.openView(player, null, false);
        var opening = management.update(player, initial, management.overviewPage(player, initial));
        test.assertTrue(opening.initial() == Page.FOUNDING && opening.sections().size() == 1
                        && opening.sections().getFirst().rows().isEmpty()
                        && opening.sections().getFirst().actions().stream().map(Action::id).toList().equals(List.of("begin_found")),
                "The unclaimed opening offers only two-corner selection");
        management.request(player, new Request(initial.token, initial.revision, 1, "begin_found", "", List.of(), false));
        test.assertTrue(management.block(player, first, true) && management.block(player, second, false),
                "The Command Stick's server block handlers record the corners");
        test.assertTrue(!management.block(player, second.north(), false), "Reopening on a block does not replace the second corner");
        test.startSequence()
                .thenWaitUntil(() -> test.assertValueEqual(session.foundingTerrain.status(player, first, second), "",
                        "This survey finishes preparing before stale confirmation is simulated"))
                .thenExecute(() -> {
                    var reopened = management.openView(player, null, false);
                    var preview = management.update(player, reopened, management.overviewPage(player, reopened));
                    var section = preview.sections().getFirst();
                    test.assertTrue(!reopened.token.equals(initial.token) && !preview.cancelOnEscape()
                                    && preview.initial() == Page.FOUNDING && preview.sections().size() == 1
                                    && section.actions().stream().map(Action::id).toList().equals(List.of("found"))
                                    && section.actions().getFirst().fields().isEmpty()
                                    && section.actions().getFirst().confirmation().getString().isEmpty()
                                    && section.rows().getFirst().details().size() == 3,
                            "Reopening provides both coordinates, area and one direct confirmation in a fresh menu session");

                    var saved = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
                    player.saveWithoutId(saved);
                    management.disconnect(owner);
                    // A detached player must not take ownership of the live player's advancement tracker.
                    var reloaded = new ServerPlayer(server, level, new GameProfile(UUID.randomUUID(), "SurveyReload"),
                            player.clientInformation());
                    reloaded.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), saved.buildResult()));
                    var restored = management.openView(reloaded, null, false);
                    var expected = TerritoryBounds.between(level.dimension().identifier(), first, second, false);
                    test.assertTrue(first.equals(restored.first) && second.equals(restored.second) && expected.equals(restored.bounds(false)),
                            "Player-data serialization restores both corners and the same full-height bounds after clearing the view");

                    management.disconnect(owner);
                    var pending = management.openView(player, null, false);
                    management.update(player, pending, management.overviewPage(player, pending));
                    UUID other = UUID.randomUUID();
                    session.territories.found(level, other, "Survey" + other.toString().substring(0, 7), "Competing plot", expected, RealmStyle.DEFAULT);
                    try {
                        management.request(player, new Request(pending.token, pending.revision, 1, "found", "", List.of(), false));
                        test.assertTrue(!session.kingdoms.hasRealm(owner) && !pending.selectionError.isEmpty()
                                        && pending.offered.containsKey(new ManagementService.ActionKey("begin_found", ""))
                                        && !pending.offered.containsKey(new ManagementService.ActionKey("found", "")),
                                "A new overlap rejects stale confirmation and restores only the reselect action");
                    } finally {
                        session.territories.removeRealm(other);
                        session.kingdoms.disband(other);
                    }

                    var finalView = management.openView(player, null, false);
                    management.update(player, finalView, management.overviewPage(player, finalView));
                    management.request(player, new Request(finalView.token, finalView.revision, 1, "found", "", List.of(), false));
                    test.assertTrue(session.territories.list(owner).stream().anyMatch(territory -> territory.bounds().equals(expected)),
                            "The server claims exactly the saved bounds when the only confirmation action is selected");
                    var managed = management.openView(player, null, false);
                    var destination = management.update(player, managed, management.overviewPage(player, managed));
                    test.assertTrue(destination.initial() == Page.OVERVIEW && destination.sections().stream().anyMatch(page -> page.page() == Page.TERRITORY)
                                    && destination.sections().stream().noneMatch(page -> page.page() == Page.FOUNDING) && managed.first == null,
                            "Successful confirmation consumes the draft and opens the existing kingdom management");
                }).thenSucceed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void commandStickOffersPhysicalGateControlsWithoutHitPoints(GameTestHelper test) {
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
        test.assertTrue(row.actions().stream().anyMatch(action -> action.id().equals("gate_open"))
                        && row.actions().stream().anyMatch(action -> action.id().equals("gate_close")),
                "Physical opening and closing remain available");
        test.assertTrue(row.actions().stream().noneMatch(action ->
                        List.of("gate_repair", "gate_siege").contains(action.id()))
                        && row.details().stream().noneMatch(detail -> detail.getString().contains("■")),
                "The menu offers no gate repair, capture or health display");
        test.succeed();
    }
    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void delegatedSoldierKeepsPermanentService(GameTestHelper test) {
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
        try {
            session.actions.demobilize(ruler, soldier, armory);
            throw test.assertionException("A permanent military occupation cannot be discharged");
        } catch (IllegalStateException expected) {
            test.assertValueEqual(expected.getMessage(), "kingdomsofmc.profession.fixed", "The retired action cannot change the role");
        }
        var barrel = (BarrelBlockEntity) level.getBlockEntity(armory);
        test.assertTrue(soldier.getMainHandItem().is(Items.DIAMOND_SWORD) && barrel.getItem(0).isEmpty(),
                "Declining discharge keeps equipment and the NPC's UUID untouched");
        test.assertTrue(ArmyOrders.canCommand(session, officer, owner, soldier.getUUID()),
                "The existing delegation continues to apply to the soldier");
        test.succeed();
    }

}
