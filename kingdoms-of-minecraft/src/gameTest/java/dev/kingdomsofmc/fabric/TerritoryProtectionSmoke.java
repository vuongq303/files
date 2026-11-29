package dev.kingdomsofmc.fabric;

import com.mojang.authlib.GameProfile;
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.fabric.territory.RealmStyle;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import dev.kingdomsofmc.fabric.territory.TerritoryService.AccessStatus;
import dev.kingdomsofmc.fabric.territory.gate.GateKit;
import dev.kingdomsofmc.fabric.territory.gate.GateService;
import dev.kingdomsofmc.fabric.territory.protection.TerritoryProtection;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

public final class TerritoryProtectionSmoke {
    @GameTest(structure = "kingdoms_game_test:castle_arena", environment = "kingdoms_game_test:overworld_night", maxTicks = 100)
    public void physicalBorderMovementAndTeleport(GameTestHelper test) {
        var level = test.getLevel();
        var territories = KingdomsMod.territories(level.getServer());
        UUID owner = UUID.randomUUID();
        var outsider = test.makeMockServerPlayerInLevel();
        Vec3 outside = at(test, 6, 2, 6);
        Vec3 inside = at(test, 9, 2, 6);
        Vec3 crossing = inside.subtract(outside);
        var claim = territories.found(level, owner, name(owner), "Border", bounds(test), RealmStyle.DEFAULT);
        Runnable cleanup = () -> {
            territories.removeRealm(owner);
            level.removePlayerImmediately(outsider, Entity.RemovalReason.DISCARDED);
        };
        try {
            outsider.snapTo(outside);
            outsider.move(MoverType.SELF, crossing);
            test.assertTrue(claim.bounds().contains(outsider.blockPosition()), "An outsider can walk into an open claim");
            test.assertTrue(territories.access(owner, outsider, claim.id()) == AccessStatus.UNAUTHORIZED,
                    "Walking into a claim does not grant entry credentials");
            outsider.move(MoverType.SELF, crossing.scale(-1));
            test.assertTrue(outsider.position().equals(outside), "An outsider can walk back out");

            outsider.snapTo(outside.add(0, 25, 0));
            outsider.move(MoverType.SELF, crossing);
            test.assertTrue(claim.bounds().contains(outsider.blockPosition()), "The border permits flight above a claim");
            for (int x = 6; x <= 10; x++) {
                for (int y = -2; y <= 0; y++) {
                    level.setBlockAndUpdate(test.absolutePos(new BlockPos(x, y, 6)), Blocks.AIR.defaultBlockState());
                }
            }
            outsider.snapTo(outside.add(0, -4, 0));
            outsider.move(MoverType.SELF, crossing);
            test.assertTrue(claim.bounds().contains(outsider.blockPosition()), "An open tunnel can cross a claim");

            outsider.snapTo(outside);
            var transition = new TeleportTransition(level, inside, Vec3.ZERO, 0f, 0f,
                    TeleportTransition.DO_NOTHING);
            test.assertTrue(outsider.teleport(transition) != null && outsider.position().equals(inside),
                    "Native teleport works without entry credentials");

            var horse = EntityTypes.HORSE.create(level, EntitySpawnReason.COMMAND);
            test.assertTrue(horse != null, "Mount was created");
            horse.snapTo(outside);
            outsider.snapTo(outside);
            test.assertTrue(outsider.startRiding(horse, true, false), "Test player mounted the unregistered horse");
            horse.move(MoverType.SELF, crossing);
            horse.positionRider(outsider);
            test.assertTrue(claim.bounds().contains(horse.blockPosition())
                            && claim.bounds().contains(outsider.blockPosition()),
                    "An unregistered mount and its outsider rider can both cross");
            outsider.stopRiding();
            horse.discard();

            for (var type : List.of(EntityTypes.ZOMBIE, EntityTypes.SKELETON)) {
                var hostile = type.create(level, EntitySpawnReason.COMMAND);
                test.assertTrue(hostile != null, "Hostile mob was created");
                hostile.snapTo(outside);
                hostile.move(MoverType.SELF, crossing);
                test.assertTrue(claim.bounds().contains(hostile.blockPosition()),
                        "Hostiles can physically enter an open claim");
                hostile.discard();
            }

            outsider.snapTo(outside);
            BlockPos enderImpact = test.absolutePos(new BlockPos(11, 2, 6));
            level.setBlockAndUpdate(enderImpact, Blocks.STONE.defaultBlockState());
            var pearl = EntityTypes.ENDER_PEARL.create(level, EntitySpawnReason.COMMAND);
            test.assertTrue(pearl != null, "Ender pearl was created");
            pearl.snapTo(at(test, 7, 2, 6).add(0, 0.5, 0));
            pearl.setOwner(outsider);
            pearl.shoot(1, 0, 0, 2, 0);
            test.assertTrue(level.addFreshEntity(pearl), "Ender pearl was thrown");
            for (int i = 0; i < 4 && !pearl.isRemoved(); i++) {
                level.tickNonPassenger(pearl);
            }
            test.assertTrue(pearl.isRemoved() && claim.bounds().contains(outsider.blockPosition()),
                    "An ender pearl striking a claimed block still teleports its owner");

            territories.appoint(owner, owner, outsider.getUUID(), Rank.COPPER);
            test.assertTrue(territories.access(owner, outsider, claim.id()) == AccessStatus.MEMBER,
                    "An authentic member is recognized inside the claim");
            territories.revoke(owner, outsider.getUUID());
            test.assertTrue(territories.access(owner, outsider, claim.id()) == AccessStatus.UNAUTHORIZED,
                    "Revocation immediately removes recognized access");
        } catch (RuntimeException | Error failure) {
            cleanup.run();
            throw failure;
        }
        test.runAfterDelay(45, () -> {
            try {
                test.assertTrue(claim.bounds().contains(outsider.blockPosition()),
                        "Revoking access does not teleport the resident out");
                test.succeed();
            } finally {
                cleanup.run();
            }
        });
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void assetsRejectNativeUseDamageArrowsAndExplosion(GameTestHelper test) {
        var level = test.getLevel();
        var territories = KingdomsMod.territories(level.getServer());
        UUID owner = UUID.randomUUID();
        var outsider = test.makeMockServerPlayerInLevel();
        Vec3 outside = at(test, 7, 2, 6);
        BlockPos barrel = test.absolutePos(new BlockPos(8, 2, 6));
        territories.found(level, owner, name(owner), "Protection", bounds(test), RealmStyle.DEFAULT);
        try {
            outsider.snapTo(outside);
            outsider.move(MoverType.SELF, new Vec3(2, 0, 0));
            test.assertTrue(outsider.getX() > outside.x, "A trespasser can reach the inside of the claim");
            level.setBlockAndUpdate(barrel, Blocks.BARREL.defaultBlockState());
            var hit = new BlockHitResult(Vec3.atCenterOf(barrel), Direction.WEST, barrel, false);
            var empty = outsider.gameMode.useItemOn(outsider, level, ItemStack.EMPTY, InteractionHand.MAIN_HAND, hit);
            test.assertTrue(empty == InteractionResult.FAIL, "Trespass does not grant access to the barrel");
            test.assertTrue(!outsider.gameMode.destroyBlock(barrel), "Trespass does not grant permission to break an owned barrel");

            BlockPos column = test.absolutePos(new BlockPos(11, 2, 10));
            var chunks = level.getChunkSource();
            int naturalSurface = chunks.getGenerator().getBaseHeight(column.getX(), column.getZ(),
                    Heightmap.Types.OCEAN_FLOOR_WG, level, chunks.randomState());
            BlockPos tunnel = column.atY(naturalSurface - 3);
            test.assertTrue(!level.isOutsideBuildHeight(tunnel), "The terrain has a natural excavation layer");
            level.setBlockAndUpdate(column, Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(tunnel, Blocks.STONE.defaultBlockState());
            test.assertTrue(outsider.gameMode.destroyBlock(tunnel), "Natural substrate can be excavated below the surface");
            test.assertTrue(!outsider.gameMode.destroyBlock(column), "Raw stone above the natural surface stays protected");
            level.setBlockAndUpdate(tunnel, Blocks.STONE_BRICKS.defaultBlockState());
            test.assertTrue(!outsider.gameMode.destroyBlock(tunnel), "Crafted blocks remain protected at excavation depth");

            outsider.snapTo(outside);
            BlockPos support = test.absolutePos(new BlockPos(7, 2, 5));
            BlockPos placement = support.east();
            level.setBlockAndUpdate(support, Blocks.STONE.defaultBlockState());
            var place = new ItemStack(Items.OAK_PLANKS);
            outsider.setItemInHand(InteractionHand.MAIN_HAND, place);
            var face = new BlockHitResult(Vec3.atCenterOf(support), Direction.EAST, support, false);
            outsider.gameMode.useItemOn(outsider, level, place, InteractionHand.MAIN_HAND, face);
            test.assertTrue(level.getBlockState(placement).isAir(), "Placement through an outside block face is denied");

            var villager = test.spawn(EntityTypes.VILLAGER, new BlockPos(9, 2, 7));
            float health = villager.getHealth();
            test.assertTrue(!villager.hurtServer(level, villager.damageSources().playerAttack(outsider), 6F)
                    && villager.getHealth() == health, "Outsider cannot hurt a villager across the border");
            var target = test.spawn(EntityTypes.VILLAGER, new BlockPos(11, 2, 8));
            target.setNoAi(true);
            float targetHealth = target.getHealth();
            var arrow = EntityTypes.ARROW.create(level, EntitySpawnReason.COMMAND);
            test.assertTrue(arrow != null, "Arrow was created");
            arrow.snapTo(at(test, 7, 3, 8));
            arrow.setOwner(outsider);
            arrow.shoot(1, 0, 0, 2, 0);
            test.assertTrue(level.addFreshEntity(arrow), "Arrow was launched into the server level");
            level.tickNonPassenger(arrow);
            test.assertTrue(!arrow.isRemoved() && arrow.getX() >= barrel.getX(),
                    "The live arrow crosses the claim line without vanishing");
            for (int i = 0; i < 3 && !arrow.isRemoved(); i++) {
                level.tickNonPassenger(arrow);
            }
            test.assertTrue(arrow.isRemoved() && target.getHealth() == targetHealth,
                    "A forbidden projectile impact cannot injure a protected resident");

            BlockPos wildernessBlock = test.absolutePos(new BlockPos(7, 2, 9));
            BlockPos protectedBlock = test.absolutePos(new BlockPos(8, 2, 9));
            level.setBlockAndUpdate(wildernessBlock, Blocks.DIRT.defaultBlockState());
            level.setBlockAndUpdate(protectedBlock, Blocks.DIRT.defaultBlockState());
            Vec3 blast = at(test, 7, 2, 9);
            level.explode(outsider, blast.x, blast.y + 0.5D, blast.z, 5F, Level.ExplosionInteraction.TNT);
            test.assertTrue(level.getBlockState(wildernessBlock).isAir(), "Explosion still affects wilderness blocks");
            test.assertTrue(level.getBlockState(protectedBlock).is(Blocks.DIRT),
                    "Same explosion cannot damage protected blocks");
            test.succeed();
        } finally {
            territories.removeRealm(owner);
            level.removePlayerImmediately(outsider, Entity.RemovalReason.DISCARDED);
        }
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 1_300)
    public void physicalGateWardUnlocksOnlyWarRaidsUntilRebuilt(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        var owner = siegePlayer(test);
        var enemy = siegePlayer(test);
        var outsider = siegePlayer(test);
        UUID defender = owner.getUUID();
        UUID attacker = enemy.getUUID();
        String defendingName = name(defender);
        String attackingName = name(attacker);
        var gateSupport = test.absolutePos(new BlockPos(8, 0, 10));
        var gateCenter = gateSupport.above();
        for (int x = 3; x <= 14; x++) {
            for (int z = 4; z <= 13; z++) test.setBlock(x, 0, z, Blocks.STONE);
        }
        for (int dx = -3; dx <= 3; dx++) {
            for (int y = 1; y <= 5; y++) {
                level.setBlockAndUpdate(gateSupport.offset(dx, y, 0), Blocks.AIR.defaultBlockState());
            }
        }
        var main = session.territories.found(level, defender, defendingName, "Siege Market", TerritoryBounds.between(
                level.dimension().identifier(), test.absolutePos(new BlockPos(4, 0, 4)),
                test.absolutePos(new BlockPos(11, 6, 10)), false), RealmStyle.DEFAULT);
        var reserves = session.territories.claim(level, defender, defender, "Ungated Reserve", TerritoryBounds.between(
                level.dimension().identifier(), test.absolutePos(new BlockPos(12, 0, 4)),
                test.absolutePos(new BlockPos(14, 6, 10)), false));
        session.kingdoms.create(attacker, attackingName);
        session.kingdoms.war(attacker, defendingName);
        test.runBeforeTestEnd(() -> {
            session.territories.removeRealm(defender);
            session.kingdoms.disband(defender);
            session.kingdoms.disband(attacker);
            for (var player : List.of(owner, enemy, outsider)) level.getServer().getPlayerList().remove(player);
        });

        owner.snapTo(Vec3.atBottomCenterOf(gateCenter.north(2)));
        enemy.snapTo(Vec3.atBottomCenterOf(gateCenter.south(2)));
        outsider.snapTo(Vec3.atBottomCenterOf(gateCenter.south(2).east()));
        owner.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(GateKit.ITEM, 2));
        enemy.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_AXE));
        var gate = session.gates.place(owner, gateSupport, Direction.SOUTH);
        var civilian = test.spawn(EntityTypes.VILLAGER, new BlockPos(7, 1, 6));
        var guard = test.spawn(EntityTypes.VILLAGER, new BlockPos(9, 1, 6));
        var reserveGuard = test.spawn(EntityTypes.VILLAGER, new BlockPos(13, 1, 6));
        var golem = test.spawn(EntityTypes.IRON_GOLEM, new BlockPos(6, 1, 7));
        for (var npc : List.of(civilian, guard, reserveGuard, golem)) npc.setNoAi(true);
        for (var npc : List.of(civilian, guard, reserveGuard)) {
            session.kingdoms.recruit(defender, npc.getUUID());
            session.roster.register(npc.getUUID(), null, true);
        }
        session.roster.commission(guard.getUUID(), Role.INFANTRY);
        session.roster.commission(reserveGuard.getUUID(), Role.INFANTRY);
        golem.setPlayerCreated(true);
        session.territories.registerAnimal(defender, defender, golem);

        BlockPos barrel = test.absolutePos(new BlockPos(7, 1, 5));
        BlockPos reserveBarrel = test.absolutePos(new BlockPos(13, 1, 5));
        level.setBlockAndUpdate(barrel, Blocks.BARREL.defaultBlockState());
        level.setBlockAndUpdate(reserveBarrel, Blocks.BARREL.defaultBlockState());
        test.assertTrue(session.gates.ward(level, main) == GateService.Ward.SEALED
                        && session.gates.ward(level, reserves) == GateService.Ward.NONE,
                "The intact gate seals only its registered parcel");
        test.assertTrue(!TerritoryProtection.mayUseBlock(level, enemy, barrel, false)
                        && !enemy.gameMode.destroyBlock(barrel)
                        && !TerritoryProtection.mayExplodeBlock(level, enemy, barrel),
                "An intact ward denies hostile looting and destructive block actions");
        for (var npc : List.of(civilian, guard, golem)) {
            test.assertFalse(TerritoryProtection.mayAttackEntity(level, enemy, npc), "An intact gate protects every defended NPC type");
        }
        test.assertTrue(TerritoryProtection.mayAttackEntity(level, enemy, owner)
                        && TerritoryProtection.mayAttackEntity(level, enemy, reserveGuard),
                "PvP and ordinary combat in an ungated parcel retain their previous rules");
        test.assertFalse(owner.gameMode.destroyBlock(gateCenter.above(4)), "Even the ruler must use gate action for any panel row");
        test.assertFalse(TerritoryProtection.mayTransfer(level, gateSupport, gateSupport.north()),
                "Automation cannot move a managed support out of place");
        test.assertTrue(session.gates.damage(enemy, gateCenter)
                        && session.gates.inspect(owner, gate.id()).orElseThrow().health() < gate.health(),
                "A Survival attacker from an opposing kingdom damages the gate");

        boolean[] attacking = {true};
        test.onEachTick(() -> {
            if (attacking[0] && session.gates.ward(level, main) != GateService.Ward.BREACHED) {
                session.gates.damage(enemy, gateCenter);
            }
        });
        test.startSequence().thenWaitUntil(() -> test.assertTrue(session.gates.ward(level, main) == GateService.Ward.BREACHED,
                "Real hostile damage should reduce gate HP to zero")).thenExecute(() -> {
            attacking[0] = false;
            test.assertTrue(level.getBlockState(gateCenter).isAir() && level.getBlockState(gateCenter.above(4)).isAir(),
                    "The breached gate exposes its entire physical aperture");
            float health = civilian.getHealth();
            test.assertTrue(civilian.hurtServer(level, civilian.damageSources().playerAttack(enemy), 4F)
                            && civilian.getHealth() < health && TerritoryProtection.mayAttackEntity(level, enemy, guard),
                    "The wartime attacker can damage civilian and military NPCs after breach");
            test.assertTrue(TerritoryProtection.mayUseBlock(level, enemy, barrel, false)
                            && TerritoryProtection.mayExplodeBlock(level, enemy, barrel)
                            && !TerritoryProtection.mayAct(level, enemy, barrel, Permission.BUILD),
                    "Raiding permits looting and destructive actions while ordinary construction stays protected");
            test.assertFalse(TerritoryProtection.mayUseBlock(level, outsider, barrel, false)
                            || TerritoryProtection.mayUseBlock(level, enemy, reserveBarrel, false),
                    "A neutral visitor and another parcel do not inherit raid permissions");

            BlockPos exteriorHalf = test.absolutePos(new BlockPos(3, 1, 6));
            BlockPos interiorHalf = exteriorHalf.east();
            var outsideChest = Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH)
                    .setValue(ChestBlock.TYPE, ChestType.LEFT);
            if (ChestBlock.getConnectedDirection(outsideChest) != Direction.EAST) {
                outsideChest = outsideChest.setValue(ChestBlock.TYPE, ChestType.RIGHT);
            }
            var insideType = outsideChest.getValue(ChestBlock.TYPE) == ChestType.LEFT ? ChestType.RIGHT : ChestType.LEFT;
            level.setBlock(exteriorHalf, outsideChest, Block.UPDATE_CLIENTS);
            level.setBlock(interiorHalf, outsideChest.setValue(ChestBlock.TYPE, insideType), Block.UPDATE_CLIENTS);
            enemy.snapTo(at(test, 3, 1, 7));
            var hit = new BlockHitResult(Vec3.atCenterOf(exteriorHalf), Direction.SOUTH, exteriorHalf, false);
            enemy.gameMode.useItemOn(enemy, level, ItemStack.EMPTY, InteractionHand.MAIN_HAND, hit);
            test.assertTrue(enemy.containerMenu.slots.size() == 90 && TerritoryProtection.verifyMenu(enemy),
                    "A menu opened on the exterior half can access its two halves while the parcel is breached");
            session.gates.repair(owner, gate.id());
            test.assertTrue(session.gates.ward(level, main) == GateService.Ward.SEALED
                            && !TerritoryProtection.verifyMenu(enemy) && enemy.containerMenu == enemy.inventoryMenu
                            && !TerritoryProtection.mayAttackEntity(level, enemy, guard),
                    "Rebuilding reseals the guarded half and closes the open double chest from the exterior half");
            var cart = test.spawn(EntityTypes.CHEST_MINECART, new BlockPos(3, 1, 8));
            enemy.interactOn(cart, InteractionHand.MAIN_HAND, Vec3.ZERO);
            test.assertTrue(enemy.containerMenu != enemy.inventoryMenu && TerritoryProtection.verifyMenu(enemy),
                    "A chest minecart in unclaimed ground can be opened normally");
            cart.snapTo(at(test, 4, 1, 8));
            test.assertTrue(!TerritoryProtection.verifyMenu(enemy) && enemy.containerMenu == enemy.inventoryMenu,
                    "Moving the open entity container into the sealed area revokes access");
            cart.discard();
            session.gates.remove(owner, gate.id());
        }).thenSucceed();
    }

    private static ServerPlayer siegePlayer(GameTestHelper test) {
        var level = test.getLevel();
        UUID id = UUID.randomUUID();
        var profile = new GameProfile(id, "Ward" + id.toString().substring(0, 8));
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        return player;
    }

    private static TerritoryBounds bounds(GameTestHelper test) {
        return TerritoryBounds.between(test.getLevel().dimension().identifier(),
                test.absolutePos(new BlockPos(8, 0, 4)), test.absolutePos(new BlockPos(12, 6, 11)), false);
    }

    private static Vec3 at(GameTestHelper test, int x, int y, int z) {
        return Vec3.atBottomCenterOf(test.absolutePos(new BlockPos(x, y, z)));
    }

    private static String name(UUID realm) {
        return "Border" + realm.toString().substring(0, 8);
    }
}
