package dev.kingdomsofmc.fabric.territory.gate;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.fabric.KingdomsMod;
import dev.kingdomsofmc.fabric.medieval.settlement.SettlementService;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.RealmStyle;
import dev.kingdomsofmc.fabric.territory.Territory;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import dev.kingdomsofmc.fabric.territory.TerritoryService;
import dev.kingdomsofmc.fabric.territory.TerritoryService.AccessStatus;
import dev.kingdomsofmc.simulation.NpcRoster;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class GateSmoke {
    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void gateSavePreservesBreachAndReconcilesOnlyKnownHealthyColumns(GameTestHelper test) {
        var level = test.getLevel();
        BlockPos focus = test.absolutePos(new BlockPos(8, 1, 8));
        var chunk = ChunkPos.containing(focus);
        var shape = new GateShape(new BlockPos(chunk.getMinBlockX() - 3, focus.getY(), focus.getZ()),
                true, GatePanel.LARGE_WIDTH, GatePanel.LARGE_HEIGHT);
        for (int column = 0; column < shape.width(); column++) {
            BlockPos base = shape.at(column);
            level.setBlockAndUpdate(base.below(), Blocks.STONE.defaultBlockState());
            for (int row = 0; row < GatePanel.rows(shape, true); row++) {
                level.setBlockAndUpdate(base.above(row), Blocks.AIR.defaultBlockState());
            }
        }
        test.assertTrue(GatePanel.write(level, shape, false), "A real panel fills this two-chunk natural opening");
        UUID realm = UUID.randomUUID();
        var dimension = level.dimension().identifier();
        var large = new GateData.Entry(UUID.randomUUID(), "Panel", dimension, shape, Optional.of(realm), true);
        large.mode = GateService.Mode.OPEN;
        large.targetRaised = true;
        large.health = 317;
        large.breach = new GateData.Breach(UUID.randomUUID(), realm, UUID.randomUUID(), 48_000L);
        var oldFence = new GateData.Entry(UUID.randomUUID(), "Fence", dimension, shape, Optional.of(realm));
        oldFence.mode = GateService.Mode.CLOSED;
        var destroyed = new GateData.Entry(UUID.randomUUID(), "Ruins", dimension, shape, Optional.of(realm));
        destroyed.mode = GateService.Mode.CLOSED;
        destroyed.health = 0;
        var savedData = GateData.TYPE.constructor().get();
        for (var entry : List.of(large, oldFence, destroyed)) savedData.gates.put(entry.id, entry);
        var codec = GateData.TYPE.codec();
        var oldFile = codec.encodeStart(JsonOps.INSTANCE, savedData).getOrThrow().getAsJsonObject();
        oldFile.addProperty("schema", 1);
        var restored = codec.parse(JsonOps.INSTANCE, oldFile).getOrThrow();
        var reloaded = restored.gates.get(large.id);
        test.assertValueEqual(reloaded.breach, large.breach, "Temporary siege access survives re-reading saved gate data");
        test.assertValueEqual(reloaded.health, large.health, "Reload keeps the saved shared HP");
        test.assertValueEqual(restored.gates.get(oldFence.id).mode, GateService.Mode.AUTO,
                "An old approach-only natural fence row opts into daylight when upgraded");
        test.assertTrue(restored.gates.get(destroyed.id).destroyed(), "Upgrading does not resurrect old destroyed gates");

        // Emulate the later snapshot of one chunk by raising only its copy of the same panel.
        for (int column = 0; column < shape.width(); column++) {
            BlockPos base = shape.at(column);
            if (ChunkPos.containing(base).equals(ChunkPos.containing(shape.base()))) continue;
            var rowStates = new BlockState[shape.height()];
            for (int row = 0; row < shape.height(); row++) rowStates[row] = level.getBlockState(base.above(row));
            for (int row = 0; row < shape.height() + 2; row++) {
                var state = row < 2 ? Blocks.AIR.defaultBlockState() : rowStates[row - 2];
                level.setBlockAndUpdate(base.above(row), state);
            }
        }
        test.assertValueEqual(GatePanel.observedLift(level, shape), -1, "The two chunk snapshots omit a uniform lift");
        test.assertTrue(GatePanel.reconcile(level, reloaded) && GatePanel.intact(level, reloaded),
                "Recognized columns are reconciled to the saved phase without inventing a second panel");
        test.assertValueEqual(reloaded.health, 317, "Physical reconciliation leaves HP untouched");
        test.assertValueEqual(reloaded.breach, large.breach, "Physical reconciliation leaves siege access untouched");
        reloaded.health = 0;
        test.assertFalse(GatePanel.reconcile(level, reloaded), "The physical reconciler rejects a destroyed gate");
        test.succeed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void gateKitCraftsPlacesAndMovesAllParts(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var service = GateService.active(level);
        var territories = KingdomsMod.territories(level.getServer());
        BlockPos support = helper.absolutePos(new BlockPos(7, 0, 7));
        var member = player(helper, support.north(3).above());
        String name = "Kit" + member.getUUID().toString().substring(0, 6);
        var bounds = TerritoryBounds.between(level.dimension().identifier(), support.offset(-5, 0, -4),
                support.offset(5, 0, 4), false);
        var territory = territories.found(level, member.getUUID(), name, "Gate Kit", bounds, RealmStyle.DEFAULT);
        helper.runBeforeTestEnd(() -> {
            for (var gate : service.gates(member)) {
                if (gate.territoryId().equals(territory.id())) service.remove(member, gate.id());
            }
            territories.removeRealm(member.getUUID());
            removePlayers(level, member);
        });
        for (int x = -3; x <= 3; x++) {
            level.setBlockAndUpdate(support.east(x), Blocks.STONE.defaultBlockState());
        }
        member.snapTo(Vec3.atBottomCenterOf(support.north(3).above()), 0, 0);
        var recipe = (CraftingRecipe) level.getServer().getRecipeManager()
                .byKey(ResourceKey.create(Registries.RECIPE, GateKit.ID)).orElseThrow().value();
        var ingot = new ItemStack(Items.IRON_INGOT);
        var bars = new ItemStack(Items.IRON_BARS);
        var plank = new ItemStack(Items.SPRUCE_PLANKS);
        var materials = CraftingInput.of(3, 3, List.of(ingot, bars, ingot, plank, bars, plank, ingot, bars, ingot));
        helper.assertTrue(recipe.matches(materials, level), "Recipe accepts tagged spruce planks and specified iron ingredients");
        var kit = recipe.assemble(materials);
        helper.assertTrue(kit.is(GateKit.ITEM), "Recipe assembles the registered kit");
        member.setItemInHand(InteractionHand.MAIN_HAND, kit);
        var hit = new BlockHitResult(Vec3.atBottomCenterOf(support.above()), Direction.UP, support, false);
        helper.assertTrue(member.gameMode.useItemOn(member, level, kit, InteractionHand.MAIN_HAND, hit).consumesAction()
                && kit.isEmpty(), "Right-click places the gate and consumes the crafted kit in Survival");

        var gate = service.gates(member).stream().filter(candidate -> candidate.territoryId().equals(territory.id()))
                .findFirst().orElseThrow();
        helper.assertTrue(gate.multiblock() && gate.health() == 500 && gate.shape().width() == 7 && gate.shape().height() == 5,
                "One record covers the 7 by 5 physical panel and its 500 common HP");
        for (int x = -3; x <= 3; x++) for (int y = 1; y <= 5; y++) {
            var at = support.offset(x, y, 0);
            helper.assertTrue(service.isPanel(level, at) && !level.getBlockState(at).isAir(),
                    "All 35 sections are placed and protected");
        }
        var upper = support.above(5);
        helper.assertFalse(level.destroyBlock(upper, true), "A normal destruction call cannot remove one upper segment");
        helper.assertFalse(level.setBlockAndUpdate(support.west(3), Blocks.AIR.defaultBlockState()),
                "Direct writes cannot undermine the registered foundation");

        service.open(member, gate.id());
        for (int x = -3; x <= 3; x++) for (int y = 1; y <= 5; y++) {
            helper.assertTrue(level.getBlockState(support.offset(x, y, 0)).isAir(), "Opening clears the entire passage");
        }
        helper.assertFalse(level.setBlockAndUpdate(support.above(2), Blocks.STONE.defaultBlockState()),
                "The open panel reserves its full volume from obstruction");
        member.snapTo(Vec3.atBottomCenterOf(support.above()));
        service.close(member, gate.id());
        helper.assertTrue(level.getBlockState(support.above()).isAir(), "Closing waits while a player occupies the opening");
        member.snapTo(Vec3.atBottomCenterOf(support.north(3).above()));
        service.close(member, gate.id());
        helper.assertTrue(!level.getBlockState(upper).isAir() && !level.getBlockState(support.above()).isAir(),
                "Closing restores the upper and lower sections together");
        helper.succeed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void realGateStaffingAndVisitorAccess(GameTestHelper helper) {
        var f = new Fixture(helper);
        var visitor = player(helper, f.outside);
        var firstGuard = soldier(helper, f, new BlockPos(2, 1, 5));
        var secondGuard = soldier(helper, f, new BlockPos(7, 1, 5));
        rejects(helper, () -> f.gates.register(f.owner, "False Gate", f.first, f.center),
                "A narrow two-gate row cannot fit a golem");
        rejects(helper, () -> f.gates.register(visitor, "Forged Gate", f.first, f.last),
                "A stranger cannot claim control over this physical gate");

        var gate = f.gates.register(f.owner, "South Gate", f.first, f.last);
        helper.assertTrue(gate.guards().size() == 2, "Two trained villagers are assigned as gate guards");
        helper.assertTrue(VillageDefense.assignment(firstGuard).role() == VillageDefense.Role.GATE_GUARD
                && VillageDefense.assignment(secondGuard).role() == VillageDefense.Role.GATE_GUARD,
                "Gate guards use the existing anchored defense role");
        helper.assertFalse(VillageDefense.assignment(firstGuard).station().equals(
                VillageDefense.assignment(secondGuard).station()), "The first two guards have separate posts");

        f.gates.open(f.owner, gate.id());
        assertRow(helper, f, true);
        f.gates.close(f.owner, gate.id());
        assertRow(helper, f, false);
        moveToward(visitor, f.center.north(2));
        helper.assertTrue(visitor.getZ() > Vec3.atBottomCenterOf(f.center).z,
                "Closed fence gates keep the visitor on the near side of the actual gate plane");
        visitor.snapTo(Vec3.atBottomCenterOf(f.outside));
        helper.assertTrue(f.territories.access(f.owner.getUUID(), visitor, f.territory.id()) == AccessStatus.UNAUTHORIZED,
                "A visitor without a grant is identified at the gate");

        var grant = f.territories.grantAccess(f.owner.getUUID(), f.owner.getUUID(), f.territory.id(),
                List.of(visitor.getUUID()), 60).getFirst();
        helper.assertTrue(f.territories.access(f.owner.getUUID(), visitor, f.territory.id()) == AccessStatus.TEMPORARY,
                "A temporary grant is recognized before the visitor moves");
        f.gates.setLockdown(f.owner, gate.id(), true);
        helper.assertTrue(f.gates.interact(visitor, f.center), "A registered gate handles the interaction");
        assertRow(helper, f, false);
        f.gates.setLockdown(f.owner, gate.id(), false);
        helper.assertTrue(f.gates.interact(visitor, f.center), "A recognized visitor can open the synchronized gate");
        assertRow(helper, f, true);
        moveToward(visitor, f.center.north(2));
        helper.assertTrue(f.territory.bounds().contains(visitor.blockPosition()), "The visitor walks through the open row");
        helper.assertFalse(f.territories.may(visitor.getUUID(), f.territory, Permission.BUILD, f.center),
                "Visitor recognition grants no build permissions");
        var position = visitor.position();
        f.territories.revokeAccess(f.owner.getUUID(), grant.id());
        helper.assertTrue(f.territories.access(f.owner.getUUID(), visitor, f.territory.id()) == AccessStatus.UNAUTHORIZED,
                "Revocation immediately updates recognition");
        helper.assertTrue(visitor.position().equals(position), "Revocation keeps the visitor at the same position");

        f.gates.remove(f.owner, gate.id());
        firstGuard.discard();
        secondGuard.discard();
        removePlayers(f.level, visitor, f.owner);
        helper.succeed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 180)
    public void capturedGateIsPhysicallyOpenToAnyone(GameTestHelper helper) {
        var f = new Fixture(helper);
        var attacker = player(helper, f.outside);
        var outsider = player(helper, f.outside.east());
        String invader = "Invader" + attacker.getUUID().toString().substring(0, 6);
        f.kingdoms.create(attacker.getUUID(), invader);
        var gate = f.gates.register(f.owner, "South Gate", f.first, f.last);
        rejects(helper, () -> f.gates.beginCapture(attacker, gate.id()), "Gate capture requires an active war");
        f.kingdoms.war(attacker.getUUID(), f.defender);
        outsider.snapTo(Vec3.atBottomCenterOf(f.outside.east(3)));
        moveToward(outsider, f.center.east(3).north(2));
        helper.assertTrue(f.territory.bounds().contains(outsider.blockPosition()),
                "Open ground beside the gates stays walkable without permission");
        outsider.snapTo(Vec3.atBottomCenterOf(f.outside.east()));
        f.gates.beginCapture(attacker, gate.id());
        helper.onEachTick(() -> f.gates.tick(f.clock()));

        helper.startSequence().thenIdle(30).thenExecute(() -> assertRow(helper, f, false))
                .thenIdle(78).thenExecute(() -> {
            helper.assertTrue(f.gates.inspect(f.owner, gate.id()).orElseThrow().state() == GateService.State.CAPTURED,
                    "Holding beside the gates long enough forces the physical row open");
            assertRow(helper, f, true);
            moveToward(attacker, f.center.north(2));
            moveToward(outsider, f.center.east().north(2));
            helper.assertTrue(f.territory.bounds().contains(attacker.blockPosition())
                            && f.territory.bounds().contains(outsider.blockPosition()),
                    "Any actor can walk through a captured gate's open blocks");
            helper.assertTrue(f.territories.access(f.owner.getUUID(), outsider, f.territory.id()) == AccessStatus.UNAUTHORIZED,
                    "Using a captured opening grants no credential");
            helper.assertTrue(f.territories.territory(f.territory.id()).orElseThrow().realmId().equals(f.owner.getUUID()),
                    "A gate capture leaves territory ownership intact");

            helper.assertFalse(f.kingdoms.offerPeace(attacker.getUUID(), f.defender), "First realm offers peace");
            helper.assertTrue(f.kingdoms.offerPeace(f.owner.getUUID(), invader), "Second realm accepts peace");
            f.gates.tick(f.clock());
            assertRow(helper, f, false);
            helper.assertTrue(f.territory.bounds().contains(outsider.blockPosition()),
                    "Closing the captured row leaves entrants in place");
            f.gates.remove(f.owner, gate.id());
            removePlayers(f.level, attacker, outsider, f.owner);
        }).thenSucceed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 360)
    public void capturedGateClosesAfterTimedOpening(GameTestHelper helper) {
        var f = new Fixture(helper);
        var attacker = player(helper, f.outside);
        f.kingdoms.create(attacker.getUUID(), "Raider" + attacker.getUUID().toString().substring(0, 6));
        f.kingdoms.war(attacker.getUUID(), f.defender);
        var gate = f.gates.register(f.owner, "South Gate", f.first, f.last);
        f.gates.beginCapture(attacker, gate.id());
        helper.onEachTick(() -> f.gates.tick(f.clock()));
        helper.startSequence().thenIdle(109).thenExecute(() -> assertRow(helper, f, true))
                .thenIdle(200).thenExecute(() -> {
            assertRow(helper, f, false);
            helper.assertTrue(f.gates.inspect(f.owner, gate.id()).orElseThrow().state() != GateService.State.CAPTURED,
                    "An elapsed breach restores ordinary gate operation during an ongoing war");
            f.gates.remove(f.owner, gate.id());
            removePlayers(f.level, attacker, f.owner);
        }).thenSucceed();
    }

    private static void assertRow(GameTestHelper helper, Fixture f, boolean open) {
        for (BlockPos at : BlockPos.betweenClosed(f.first, f.last)) {
            helper.assertTrue(f.level.getBlockState(at).getValue(FenceGateBlock.OPEN) == open,
                    "Every fence gate has the same physical state");
        }
    }

    private static void moveToward(ServerPlayer player, BlockPos destination) {
        player.move(MoverType.SELF, Vec3.atBottomCenterOf(destination).subtract(player.position()));
    }

    private static void rejects(GameTestHelper helper, Runnable action, String assertion) {
        try {
            action.run();
        } catch (IllegalArgumentException | IllegalStateException expected) {
            return;
        }
        throw helper.assertionException(assertion);
    }

    private static Villager soldier(GameTestHelper helper, Fixture f, BlockPos relative) {
        var soldier = EntityTypes.VILLAGER.create(f.level, EntitySpawnReason.COMMAND);
        if (soldier == null) throw helper.assertionException("Could not create a villager");
        soldier.setAge(0);
        soldier.snapTo(Vec3.atBottomCenterOf(helper.absolutePos(relative)));
        helper.assertTrue(f.level.addFreshEntity(soldier), "Soldier joins the level");
        f.kingdoms.recruit(f.owner.getUUID(), soldier.getUUID());
        f.roster.register(soldier.getUUID(), null, true);
        f.roster.commission(soldier.getUUID(), NpcRoster.Role.GUARD);
        return soldier;
    }

    private static ServerPlayer player(GameTestHelper helper, BlockPos position) {
        var level = helper.getLevel();
        UUID id = UUID.randomUUID();
        var profile = new GameProfile(id, "GateTest" + id.toString().substring(0, 6));
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var result = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, result, cookie);
        result.setGameMode(GameType.SURVIVAL);
        result.snapTo(Vec3.atBottomCenterOf(position));
        return result;
    }

    private static void removePlayers(ServerLevel level, ServerPlayer... players) {
        for (ServerPlayer player : players) level.getServer().getPlayerList().remove(player);
    }

    private static final class Fixture {
        final ServerLevel level;
        final ServerPlayer owner;
        final Kingdoms kingdoms = new Kingdoms();
        final NpcRoster roster = new NpcRoster();
        final TerritoryService territories = new TerritoryService(kingdoms, roster);
        final Territory territory;
        final String defender;
        final GateService gates;
        final BlockPos first;
        final BlockPos last;
        final BlockPos center;
        final BlockPos outside;

        Fixture(GameTestHelper helper) {
            level = helper.getLevel();
            for (int x = 1; x <= 11; x++) {
                for (int z = 1; z <= 11; z++) helper.setBlock(x, 0, z, Blocks.STONE);
            }
            helper.setBlock(14, 0, 3, Blocks.STONE);
            for (int x = 4; x <= 6; x++) helper.setBlock(x, 1, 8, Blocks.OAK_FENCE_GATE);
            first = helper.absolutePos(new BlockPos(4, 1, 8));
            last = helper.absolutePos(new BlockPos(6, 1, 8));
            center = helper.absolutePos(new BlockPos(5, 1, 8));
            outside = center.south();
            owner = player(helper, helper.absolutePos(new BlockPos(5, 1, 3)));
            defender = "Defender" + owner.getUUID().toString().substring(0, 6);
            kingdoms.create(owner.getUUID(), defender);
            var bounds = TerritoryBounds.between(level.dimension().identifier(), helper.absolutePos(new BlockPos(1, 1, 1)),
                    helper.absolutePos(new BlockPos(10, 1, 8)), false);
            territory = territories.claim(owner.getUUID(), owner.getUUID(), "Gate Ground", bounds);
            var settlements = new SettlementService(level.getServer(), kingdoms, roster);
            territories.setNpcIdentity(settlements::npcIdentity);
            gates = new GateService(level.getServer(), kingdoms, roster, territories, settlements,
                    () -> new GateOptions(2, 5, 10, 12, true));
        }

        long clock() {
            return level.getServer().overworld().getGameTime();
        }
    }
}
