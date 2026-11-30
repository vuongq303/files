package dev.kingdomsofmc.fabric;

import com.mojang.authlib.GameProfile;
import dev.kingdomsofmc.fabric.medieval.world.CityFortifications;
import dev.kingdomsofmc.fabric.medieval.world.CityLayout;
import dev.kingdomsofmc.fabric.territory.RealmStyle;
import dev.kingdomsofmc.fabric.territory.Territory;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import dev.kingdomsofmc.fabric.territory.TerritoryService;
import dev.kingdomsofmc.fabric.territory.gate.GateKit;
import dev.kingdomsofmc.fabric.territory.gate.GateService;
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
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class LargeGateSmoke {
    private static final int HALF_WIDTH = 5;
    private static final int BODY = 6;
    private static final int LIFT = 7;

    @GameTest(structure = "kingdoms_game_test:castle_arena",
            environment = "kingdoms_game_test:overworld_natural_gate_cycle", maxTicks = 650)
    public void naturalMainAndSideMarkersUseOneDayAndDangerSchedule(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        var service = GateService.active(level);
        BlockPos anchor = test.absolutePos(new BlockPos(8, 1, 8));
        var chunk = ChunkPos.containing(anchor);
        BlockPos origin = new BlockPos(chunk.getMinBlockX(), anchor.getY(), chunk.getMinBlockZ());
        BlockPos main = origin.offset(2, 0, 3);
        BlockPos side = origin.offset(11, 0, 8);
        BlockPos center = origin.offset(8, 0, 12);
        for (int x = -HALF_WIDTH; x <= HALF_WIDTH; x++) {
            level.setBlockAndUpdate(main.offset(x, -1, 0), Blocks.STONE.defaultBlockState());
            for (int y = 0; y < BODY + LIFT; y++) {
                level.setBlockAndUpdate(main.offset(x, y, 0), Blocks.AIR.defaultBlockState());
            }
        }
        for (int z = -2; z <= 2; z++) {
            level.setBlockAndUpdate(side.offset(0, -1, z), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(side.offset(0, 0, z), Blocks.OAK_FENCE_GATE.defaultBlockState()
                    .setValue(FenceGateBlock.FACING, Direction.EAST));
            level.setBlockAndUpdate(side.offset(0, 1, z), Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(side.offset(0, 2, z), Blocks.AIR.defaultBlockState());
        }
        BlockPos grass = main.east(2);
        BlockPos sideGrass = side.south(1).above();
        BlockPos obstruction = main.west(1).above(3);
        int quietUpdate = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        level.setBlock(grass, Blocks.SHORT_GRASS.defaultBlockState(), quietUpdate);
        level.setBlock(sideGrass, Blocks.SHORT_GRASS.defaultBlockState(), quietUpdate);
        level.setBlockAndUpdate(obstruction, Blocks.CRAFTING_TABLE.defaultBlockState());
        test.assertTrue(level.getBlockState(grass).is(Blocks.SHORT_GRASS)
                        && level.getBlockState(sideGrass).is(Blocks.SHORT_GRASS),
                "Vanilla vegetation is physically present at both natural openings before discovery");
        var resident = EntityTypes.VILLAGER.create(level, EntitySpawnReason.COMMAND);
        if (resident == null) throw test.assertionException("Unable to create the settlement witness");
        resident.setNoAi(true);
        resident.setNoGravity(true);
        resident.snapTo(Vec3.atBottomCenterOf(center));
        test.assertTrue(level.addFreshEntity(resident), "A real resident is present to found the marker fixture");
        var site = session.settlements.adopt(level, center, "plains", List.of(resident));
        var profile = new GameProfile(site.id(), "GateRealm" + site.id().toString().substring(0, 6));
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var owner = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, owner, cookie);
        owner.setGameMode(GameType.CREATIVE);
        owner.snapTo(Vec3.atBottomCenterOf(center.west(2)), 0, 0);
        var markers = new ArrayList<Marker>();
        markers.add(markGate(test, main, CityFortifications.PORTCULLIS_GATE_TAG));
        markers.add(markGate(test, side, CityLayout.GATE_ALONG_Z_TAG));
        test.runBeforeTestEnd(() -> {
            markers.forEach(Marker::discard);
            resident.discard();
            session.kingdoms.disband(site.id());
            level.getServer().getPlayerList().remove(owner);
        });

        GateService.Gate[] registered = new GateService.Gate[2];
        test.startSequence().thenWaitUntil(() -> gateAt(test, service, owner, side)).thenExecute(() -> {
            test.assertTrue(service.gates(owner).stream().noneMatch(entry -> entry.shape().center().equals(main)),
                    "The generated main gate cannot replace a foreign solid block");
            test.assertTrue(level.getBlockState(obstruction).is(Blocks.CRAFTING_TABLE)
                            && level.getBlockState(grass).is(Blocks.SHORT_GRASS),
                    "An obstructed opening leaves both its construction and its vegetation untouched");
            level.setBlockAndUpdate(obstruction, Blocks.AIR.defaultBlockState());
        }).thenWaitUntil(() -> {
            registered[0] = gateAt(test, service, owner, main);
            registered[1] = gateAt(test, service, owner, side);
            test.assertTrue(registered[0].natural() && registered[0].large() && registered[0].shape().alongX()
                            && !ChunkPos.containing(registered[0].shape().base()).equals(ChunkPos.containing(registered[0].shape().end())),
                    "The marked principal portcullis spans two chunks with the real aperture orientation");
            test.assertTrue(registered[1].natural() && !registered[1].large() && !registered[1].shape().alongX(),
                    "The secondary marker registers the intact fence row on its own axis");
            test.assertValueEqual(registered[0].mode(), GateService.Mode.AUTO, "The principal gate defaults to daylight control");
            test.assertValueEqual(registered[1].mode(), GateService.Mode.AUTO, "The secondary gate defaults to daylight control");
            assertNaturalGates(test, service, owner, main, side, true);
            test.assertTrue(level.getBlockState(grass).isAir(), "The retained marker retries and trims short grass inside the valid main sweep");
            test.assertTrue(level.getBlockState(sideGrass).is(Blocks.SHORT_GRASS),
                    "The existing fence gate does not clear noncolliding vegetation overhead");
        }).thenExecute(() -> {
            service.open(owner, registered[0].id());
            test.setTime(18_000L);
        }).thenWaitUntil(() -> assertNaturalGates(test, service, owner, main, side, false))
                .thenExecute(() -> {
                    test.assertValueEqual(gateAt(test, service, owner, main).mode(), GateService.Mode.OPEN,
                            "Night has priority over the retained manual daytime preference");
                    test.setTime(6_000L);
                }).thenWaitUntil(() -> assertNaturalGates(test, service, owner, main, side, true))
                .thenExecute(() -> {
                    var attacker = EntityTypes.PILLAGER.create(level, EntitySpawnReason.COMMAND);
                    if (attacker == null) throw test.assertionException("Unable to create a real threat");
                    attacker.snapTo(Vec3.atBottomCenterOf(center));
                    service.onHostileAttack(level, attacker, resident);
                    attacker.discard();
                }).thenWaitUntil(() -> assertNaturalGates(test, service, owner, main, side, false))
                .thenExecute(() -> {
                    test.setTime(18_000L);
                    markers.add(markGate(test, main, CityFortifications.PORTCULLIS_GATE_TAG));
                    markers.add(markGate(test, side, CityLayout.GATE_ALONG_Z_TAG));
                    service.discoverLoaded();
                }).thenIdle(180).thenExecute(() -> {
                    assertNaturalGates(test, service, owner, main, side, false);
                    test.assertValueEqual(gateAt(test, service, owner, main).id(), registered[0].id(), "A repeated marker cannot duplicate the main gate");
                    test.assertValueEqual(gateAt(test, service, owner, side).id(), registered[1].id(), "A repeated marker cannot duplicate the side gate");
                    test.setTime(6_000L);
                }).thenWaitUntil(() -> assertNaturalGates(test, service, owner, main, side, true)).thenSucceed();
    }

    private static GateService.Gate gateAt(GameTestHelper test, GateService service, ServerPlayer owner, BlockPos center) {
        var matching = service.gates(owner).stream().filter(entry -> entry.shape().center().equals(center)).toList();
        test.assertValueEqual(matching.size(), 1, "Exactly one natural gate is registered at " + center);
        return matching.getFirst();
    }

    private static void assertNaturalGates(GameTestHelper test, GateService service, ServerPlayer owner,
                                           BlockPos main, BlockPos side, boolean open) {
        var principal = gateAt(test, service, owner, main);
        test.assertValueEqual(principal.lift(), open ? LIFT : 0, "The full physical portcullis follows the schedule");
        test.assertValueEqual(principal.health(), 500, "Automatic movement leaves the shared HP intact");
        for (int x = -HALF_WIDTH; x <= HALF_WIDTH; x++) {
            test.assertValueEqual(test.getLevel().getBlockState(main.east(x)).isAir(), open,
                    "Every main gate column is synchronized across the chunk boundary");
        }
        for (int z = -2; z <= 2; z++) {
            test.assertValueEqual(test.getLevel().getBlockState(side.south(z)).getValue(FenceGateBlock.OPEN), open,
                    "Every leaf in the secondary row physically follows the schedule");
        }
    }

    private static Marker markGate(GameTestHelper test, BlockPos center, String type) {
        var marker = EntityTypes.MARKER.create(test.getLevel(), EntitySpawnReason.STRUCTURE);
        if (marker == null) throw test.assertionException("Unable to create the natural gate marker");
        marker.snapTo(Vec3.atBottomCenterOf(center));
        marker.addTag(GateService.NATURAL_MARKER);
        marker.addTag(CityLayout.CITY_GATE_TAG);
        marker.addTag(type);
        test.assertTrue(test.getLevel().addFreshEntity(marker), "The server accepted the natural gate marker");
        return marker;
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena",
            environment = "kingdoms_game_test:overworld_large_gate_cycle", maxTicks = 650)
    public void largeGateUsesRealMovingRowsAndSafeAutomaticCycles(GameTestHelper test) {
        var fixture = new Fixture(test);
        var gate = fixture.read();
        test.assertTrue(gate.large() && gate.multiblock() && gate.shape().alongX()
                        && gate.shape().width() == 11 && gate.shape().height() == BODY,
                "The new item places one real large 11 by 6 gate across the clicked support");
        test.assertTrue(gate.mode() == GateService.Mode.AUTO && gate.health() == 500 && gate.maxHealth() == 500,
                "New large gates start in automatic mode with shared 500 HP");
        fixture.assertBody();

        IronGolem[] golem = new IronGolem[1];
        Mob[] threat = new Mob[1];
        test.startSequence().thenWaitUntil(() -> {
            int lift = fixture.read().lift();
            test.assertTrue(lift > 0 && lift < LIFT, "Peaceful day visibly raises the real panel through intermediate rows");
            fixture.assertBody();
        }).thenWaitUntil(() -> fixture.assertLift(LIFT, "Clear daytime passage"))
                .thenExecute(() -> {
                    var outsider = fixture.player(fixture.ground.south(4).above(), GameType.CREATIVE);
                    rejects(test, () -> fixture.service.close(outsider, fixture.gate), "An unrelated player's manual order");
                    golem[0] = fixture.spawn(EntityTypes.IRON_GOLEM, fixture.ground.south(3).above());
                    Vec3 across = Vec3.atBottomCenterOf(fixture.ground.north(2).above());
                    golem[0].move(MoverType.SELF, across.subtract(golem[0].position()));
                    test.assertTrue(golem[0].getZ() < fixture.ground.getZ(), "A real Iron Golem crosses the opened physical passage");
                    golem[0].snapTo(Vec3.atBottomCenterOf(fixture.ground.above()));
                    fixture.service.close(fixture.owner, fixture.gate);
                    test.assertValueEqual(fixture.read().mode(), GateService.Mode.CLOSED, "The authorized manual close order is held");
                }).thenIdle(55).thenExecute(() -> {
                    test.assertTrue(fixture.read().lift() > 0 && fixture.level.noCollision(golem[0])
                                    && golem[0].getHealth() == golem[0].getMaxHealth(),
                            "The descending gate pauses before any section can intersect or crush a golem");
                    fixture.assertBody();
                    golem[0].discard();
                }).thenWaitUntil(() -> fixture.assertLift(0, "Manual closing completes once the sweep is clear"))
                .thenExecute(() -> fixture.service.automatic(fixture.owner, fixture.gate))
                .thenWaitUntil(() -> fixture.assertLift(LIFT, "Automatic operation resumes after manual control"))
                .thenExecute(() -> test.setTime(18_000L)).thenIdle(5)
                .thenExecute(() -> {
                    fixture.assertLift(LIFT, "A transient night signal does not flap the raised panel");
                    test.setTime(6_000L);
                }).thenIdle(12).thenExecute(() -> {
                    fixture.assertLift(LIFT, "The gate remains open when daylight returns immediately");
                    test.setTime(18_000L);
                }).thenWaitUntil(() -> fixture.assertLift(0, "Sustained night fully lowers the panel"))
                .thenExecute(() -> test.setTime(1_000L))
                .thenWaitUntil(() -> fixture.assertLift(LIFT, "Safe morning reopens the gate"))
                .thenExecute(() -> {
                    fixture.service.open(fixture.owner, fixture.gate);
                    threat[0] = fixture.spawn(EntityTypes.PILLAGER, fixture.ground.south(4).above());
                }).thenWaitUntil(() -> {
                    fixture.assertLift(0, "A real hostile overrides the daytime manual open order");
                    test.assertValueEqual(fixture.read().mode(), GateService.Mode.OPEN, "The extra safety state preserves the manual choice");
                }).thenExecute(() -> threat[0].discard()).thenIdle(10)
                .thenExecute(() -> fixture.assertLift(0, "A brief clear scan retains the threat hold"))
                .thenWaitUntil(() -> fixture.assertLift(LIFT, "Safe daytime opening returns after the threat hold"))
                .thenSucceed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena",
            environment = "kingdoms_game_test:overworld_large_gate_breach", maxTicks = 450)
    public void largeGateBreachAndRebuildShareOneHealthPool(GameTestHelper test) {
        var fixture = new Fixture(test);
        var enemy = fixture.player(fixture.ground.south(3).above(), GameType.CREATIVE);
        enemy.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_AXE));
        fixture.session.kingdoms.create(enemy.getUUID(), "Sieger" + enemy.getUUID().toString().substring(0, 8));
        fixture.opposingRealms.add(enemy.getUUID());

        var siege = test.startSequence().thenWaitUntil(() -> fixture.assertLift(LIFT, "Peace raises the actual panel"))
                .thenExecute(() -> {
                    fixture.service.open(fixture.owner, fixture.gate);
                    test.assertFalse(fixture.level.destroyBlock(fixture.ground.above(LIFT + 1), true),
                            "Direct block breaking cannot remove a raised panel part");
                    enemy.setGameMode(GameType.SURVIVAL);
                    test.assertTrue(fixture.service.damage(enemy, fixture.ground), "Peacetime hits on the raised threshold are intercepted");
                    test.assertValueEqual(fixture.read().health(), 500, "No damage in peace");
                    String defender = fixture.session.kingdoms.realm(fixture.owner.getUUID()).orElseThrow().name();
                    fixture.session.kingdoms.war(enemy.getUUID(), defender);
                    test.assertTrue(fixture.service.damage(enemy, fixture.ground), "A siege axe can attack the raised threshold");
                    test.assertValueEqual(fixture.read().health(), 460, "The raised threshold damages the same pool");
                    fixture.service.damage(enemy, fixture.ground);
                    test.assertValueEqual(fixture.read().health(), 460, "Another hit on the same tick leaves HP unchanged");
                }).thenWaitUntil(() -> fixture.assertLift(0, "A real siege attack overrides the held open order"))
                .thenExecute(() -> test.assertValueEqual(fixture.service.ward(fixture.level, fixture.territory), GateService.Ward.SEALED,
                        "The damaged living gate still protects its territory"));
        for (int hit = 0; hit < 12; hit++) {
            siege.thenIdle(11).thenExecute(() -> {
                int health = fixture.read().health();
                test.assertTrue(fixture.service.damage(enemy, fixture.ground.above()), "The native axe hit was handled");
                test.assertValueEqual(fixture.read().health(), Math.max(0, health - 40), "Each timed strike takes 40 common HP");
            });
        }
        siege.thenExecute(() -> {
            fixture.assertBroken();
            rejects(test, () -> fixture.service.close(fixture.owner, fixture.gate), "A close order on a destroyed gate");
            test.setTime(18_000L);
        }).thenIdle(50).thenExecute(() -> {
            fixture.assertBroken();
            test.setTime(6_000L);
        }).thenIdle(50).thenExecute(() -> {
            fixture.assertBroken();
            var ordinary = new ItemStack(GateKit.ITEM);
            fixture.owner.setItemInHand(InteractionHand.MAIN_HAND, ordinary);
            rejects(test, () -> fixture.service.repair(fixture.owner, fixture.gate), "Rebuilding a Large Gate with the basic kit");
            test.assertValueEqual(ordinary.getCount(), 1, "The wrong kit remains intact");

            var exact = new ItemStack(GateKit.LARGE_ITEM, 2);
            fixture.owner.setItemInHand(InteractionHand.MAIN_HAND, exact);
            var blocker = fixture.spawn(EntityTypes.IRON_GOLEM, fixture.ground.above());
            rejects(test, () -> fixture.service.repair(fixture.owner, fixture.gate), "Rebuilding through a real occupant");
            test.assertValueEqual(exact.getCount(), 2, "Obstructed rebuilding keeps both kits");
            fixture.assertBroken();
            blocker.discard();
            var restored = fixture.service.repair(fixture.owner, fixture.gate);
            test.assertTrue(restored.id().equals(fixture.gate) && restored.large() && restored.health() == 500,
                    "The right kit restores the same large gate with 500 HP");
            test.assertValueEqual(exact.getCount(), 1, "One successful rebuild consumes exactly one kit");
            rejects(test, () -> fixture.service.repair(fixture.owner, fixture.gate), "A second rebuild on the same tick");
            test.assertValueEqual(exact.getCount(), 1, "The later repair attempt keeps its kit");
            test.assertValueEqual(fixture.service.ward(fixture.level, fixture.territory), GateService.Ward.SEALED,
                    "The rebuilt Large Gate restores the ward");
            fixture.assertLift(0, "Successful rebuilding restores all closed physical rows");
        }).thenSucceed();
    }

    private static void rejects(GameTestHelper test, Runnable action, String message) {
        try {
            action.run();
        } catch (IllegalArgumentException | IllegalStateException expected) {
            return;
        }
        throw test.assertionException(message + " was accepted unexpectedly");
    }

    private static final class Fixture {
        private final GameTestHelper test;
        private final ServerLevel level;
        private final Session session;
        private final GateService service;
        private final TerritoryService territories;
        private final BlockPos ground;
        private final List<ServerPlayer> players = new ArrayList<>();
        private final List<Mob> mobs = new ArrayList<>();
        private final List<UUID> opposingRealms = new ArrayList<>();
        private final ServerPlayer owner;
        private final Territory territory;
        private UUID gate;

        Fixture(GameTestHelper test) {
            this.test = test;
            level = test.getLevel();
            session = KingdomsMod.active(level.getServer());
            service = GateService.active(level);
            territories = KingdomsMod.territories(level.getServer());
            ground = test.absolutePos(new BlockPos(8, 0, 8));
            for (int x = -7; x <= 7; x++) {
                for (int z = -4; z <= 4; z++) level.setBlockAndUpdate(ground.offset(x, 0, z), Blocks.STONE.defaultBlockState());
            }
            for (int x = -HALF_WIDTH; x <= HALF_WIDTH; x++) {
                for (int y = 1; y <= BODY + LIFT; y++) level.setBlockAndUpdate(ground.offset(x, y, 0), Blocks.AIR.defaultBlockState());
            }
            owner = player(ground.north(3).above(), GameType.SURVIVAL);
            var bounds = TerritoryBounds.between(level.dimension().identifier(), ground.offset(-7, 0, -4),
                    ground.offset(7, 0, 4), false);
            territory = territories.found(level, owner.getUUID(), "Large" + owner.getUUID().toString().substring(0, 8),
                    "Large gate fixture", bounds, RealmStyle.DEFAULT);
            test.runBeforeTestEnd(this::cleanup);

            var recipe = (CraftingRecipe) level.getServer().getRecipeManager()
                    .byKey(ResourceKey.create(Registries.RECIPE, GateKit.LARGE_ID)).orElseThrow().value();
            var ingot = new ItemStack(Items.IRON_INGOT);
            var bars = new ItemStack(Items.IRON_BARS);
            var planks = new ItemStack(Items.SPRUCE_PLANKS);
            var ingredients = CraftingInput.of(3, 3, List.of(ingot, bars, ingot, bars, new ItemStack(GateKit.ITEM),
                    bars, planks, planks, planks));
            test.assertTrue(recipe.matches(ingredients, level), "Large recipe accepts the basic kit and tagged spruce planks");
            var kit = recipe.assemble(ingredients);
            test.assertTrue(kit.is(GateKit.LARGE_ITEM) && kit.getCount() == 1,
                    "The registered recipe creates exactly one separate Large Gate item");
            owner.setItemInHand(InteractionHand.MAIN_HAND, kit);
            var hit = new BlockHitResult(Vec3.atBottomCenterOf(ground.above()), Direction.UP, ground, false);
            test.assertTrue(owner.gameMode.useItemOn(owner, level, kit, InteractionHand.MAIN_HAND, hit).consumesAction()
                            && kit.isEmpty(), "Right-clicking a supported frame with the Large Gate kit consumes it in Survival");
            gate = service.gates(owner).stream().filter(entry -> entry.territoryId().equals(territory.id()))
                    .findFirst().orElseThrow().id();
        }

        GateService.Gate read() {
            return service.inspect(owner, gate).orElseThrow();
        }

        void assertLift(int value, String message) {
            test.assertValueEqual(read().lift(), value, message);
            assertBody();
        }

        void assertBody() {
            int lift = read().lift();
            for (int x = -HALF_WIDTH; x <= HALF_WIDTH; x++) {
                for (int y = 1; y <= BODY + LIFT; y++) {
                    BlockPos pos = ground.offset(x, y, 0);
                    boolean visible = y > lift && y <= lift + BODY;
                    test.assertTrue(service.isPanel(level, pos) && level.getBlockState(pos).isAir() != visible,
                            "Every reserved cell agrees with the contiguous physical panel at " + pos + " and lift " + lift);
                }
            }
        }

        void assertBroken() {
            var current = read();
            test.assertTrue(current.state() == GateService.State.DESTROYED && current.health() == 0,
                    "The destroyed gate remains registered at zero HP");
            test.assertValueEqual(service.ward(level, territory), GateService.Ward.BREACHED, "The ward records the actual breach");
            for (int x = -HALF_WIDTH; x <= HALF_WIDTH; x++) {
                for (int y = 1; y <= BODY + LIFT; y++) {
                    test.assertTrue(level.getBlockState(ground.offset(x, y, 0)).isAir(), "A broken gate leaves its full sweep clear");
                }
            }
        }

        ServerPlayer player(BlockPos at, GameType mode) {
            UUID id = UUID.randomUUID();
            var profile = new GameProfile(id, "LargeGate" + id.toString().substring(0, 6));
            var cookie = CommonListenerCookie.createInitial(profile, false);
            var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
            var connection = new Connection(PacketFlow.SERVERBOUND);
            new EmbeddedChannel(connection);
            level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
            player.setGameMode(mode);
            player.snapTo(Vec3.atBottomCenterOf(at), 0, 0);
            players.add(player);
            return player;
        }

        <T extends Mob> T spawn(net.minecraft.world.entity.EntityType<T> type, BlockPos at) {
            var actor = type.create(level, EntitySpawnReason.COMMAND);
            if (actor == null) throw test.assertionException("Unable to create the native gate test actor");
            actor.setNoAi(true);
            actor.setNoGravity(true);
            actor.snapTo(Vec3.atBottomCenterOf(at));
            test.assertTrue(level.addFreshEntity(actor), "The native gate test actor joined the level");
            mobs.add(actor);
            return actor;
        }

        private void cleanup() {
            mobs.forEach(Mob::discard);
            for (var entry : service.gates(owner)) {
                if (entry.territoryId().equals(territory.id()) && entry.state() != GateService.State.DESTROYED) {
                    service.remove(owner, entry.id());
                }
            }
            territories.removeRealm(owner.getUUID());
            for (UUID realm : opposingRealms) session.kingdoms.disband(realm);
            for (var player : players) level.getServer().getPlayerList().remove(player);
        }
    }
}
