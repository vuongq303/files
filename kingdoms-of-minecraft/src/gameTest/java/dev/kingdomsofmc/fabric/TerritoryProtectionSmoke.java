package dev.kingdomsofmc.fabric;

import com.mojang.authlib.GameProfile;
import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.fabric.territory.RealmStyle;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import dev.kingdomsofmc.fabric.territory.TerritoryService.AccessStatus;
import dev.kingdomsofmc.fabric.territory.gate.GateKit;
import dev.kingdomsofmc.fabric.territory.gate.GateService;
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
import net.minecraft.world.level.block.Blocks;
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
    public void normalWorldInteractionsCrossClaimBoundaries(GameTestHelper test) {
        var level = test.getLevel();
        var territories = KingdomsMod.territories(level.getServer());
        UUID owner = UUID.randomUUID();
        var outsider = testPlayer(test);
        var claim = territories.found(level, owner, name(owner), "Unlocked land", bounds(test), RealmStyle.DEFAULT);
        test.runBeforeTestEnd(() -> {
            territories.removeRealm(owner);
            level.getServer().getPlayerList().remove(outsider);
        });

        outsider.snapTo(at(test, 8, 2, 7));
        test.assertTrue(territories.access(owner, outsider, claim.id()) == AccessStatus.UNAUTHORIZED,
                "Ordinary interactions work without a badge, rank, or permit");
        BlockPos barrel = test.absolutePos(new BlockPos(9, 2, 6));
        level.setBlockAndUpdate(barrel, Blocks.BARREL.defaultBlockState());
        var supplies = (net.minecraft.world.level.block.entity.BarrelBlockEntity) level.getBlockEntity(barrel);
        supplies.setItem(0, new ItemStack(Items.APPLE));
        test.assertTrue(use(outsider, barrel, Direction.WEST, ItemStack.EMPTY) != InteractionResult.FAIL
                        && outsider.containerMenu != outsider.inventoryMenu
                        && outsider.containerMenu.getSlot(0).getItem().is(Items.APPLE),
                "An outsider opens a real vanilla container and sees its contents");
        outsider.closeContainer();
        test.assertTrue(outsider.gameMode.destroyBlock(barrel) && level.getBlockState(barrel).isAir(),
                "An outsider also breaks a claimed container normally");

        BlockPos support = test.absolutePos(new BlockPos(7, 2, 5));
        BlockPos placement = support.east();
        level.setBlockAndUpdate(support, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(placement, Blocks.AIR.defaultBlockState());
        use(outsider, support, Direction.EAST, new ItemStack(Items.OAK_PLANKS));
        test.assertTrue(level.getBlockState(placement).is(Blocks.OAK_PLANKS)
                        && outsider.gameMode.destroyBlock(placement),
                "A claimed block can be placed from an unclaimed face and broken again");

        BlockPos furniture = test.absolutePos(new BlockPos(8, 2, 8));
        level.setBlockAndUpdate(furniture.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(furniture, Blocks.AIR.defaultBlockState());
        use(outsider, furniture.below(), Direction.UP, new ItemStack(Items.LANTERN));
        test.assertTrue(level.getBlockState(furniture).is(Blocks.LANTERN)
                        && outsider.gameMode.destroyBlock(furniture),
                "A vanilla lantern can be placed and removed on claimed land");

        BlockPos bedFoot = test.absolutePos(new BlockPos(7, 2, 8));
        level.setBlockAndUpdate(bedFoot.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(bedFoot, Blocks.AIR.defaultBlockState());
        outsider.snapTo(at(test, 6, 2, 8), -90F, 0F);
        var bed = Blocks.BED.red();
        use(outsider, bedFoot.below(), Direction.UP, new ItemStack(bed.asItem()));
        test.assertTrue(level.getBlockState(bedFoot).is(bed)
                        && level.getBlockState(furniture).is(bed)
                        && outsider.gameMode.destroyBlock(furniture) && level.getBlockState(bedFoot).isAir(),
                "Both parts of a bed follow normal placement and removal across a claim line");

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
        test.assertTrue(!arrow.isRemoved() && arrow.getX() >= barrel.getX() - 1.0,
                "A live arrow crosses the claim line without vanishing");
        for (int i = 0; i < 3 && !arrow.isRemoved(); i++) level.tickNonPassenger(arrow);
        test.assertTrue(target.getHealth() < targetHealth, "A vanilla projectile injures the target inside the claim");

        BlockPos wildernessBlock = test.absolutePos(new BlockPos(7, 2, 9));
        BlockPos claimedBlock = wildernessBlock.east();
        level.setBlockAndUpdate(wildernessBlock, Blocks.DIRT.defaultBlockState());
        level.setBlockAndUpdate(claimedBlock, Blocks.DIRT.defaultBlockState());
        Vec3 blast = at(test, 7, 2, 9);
        level.explode(outsider, blast.x, blast.y + 0.5D, blast.z, 5F, Level.ExplosionInteraction.TNT);
        test.assertTrue(level.getBlockState(wildernessBlock).isAir() && level.getBlockState(claimedBlock).isAir(),
                "The same explosion affects blocks on either side of the claim line");
        test.succeed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void combatAndLootAreIndependentOfClaimOrPhysicalGate(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        var owner = testPlayer(test);
        var enemy = testPlayer(test);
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
        session.territories.found(level, defender, defendingName, "Siege Market", TerritoryBounds.between(
                level.dimension().identifier(), test.absolutePos(new BlockPos(4, 0, 4)),
                test.absolutePos(new BlockPos(11, 6, 10)), false), RealmStyle.DEFAULT);
        session.territories.claim(level, defender, defender, "Ungated Reserve", TerritoryBounds.between(
                level.dimension().identifier(), test.absolutePos(new BlockPos(12, 0, 4)),
                test.absolutePos(new BlockPos(14, 6, 10)), false));
        session.kingdoms.create(attacker, attackingName);
        test.runBeforeTestEnd(() -> {
            session.territories.removeRealm(defender);
            session.kingdoms.disband(defender);
            session.kingdoms.disband(attacker);
            for (var player : List.of(owner, enemy)) level.getServer().getPlayerList().remove(player);
        });

        owner.snapTo(Vec3.atBottomCenterOf(gateCenter.north(2)));
        enemy.snapTo(Vec3.atBottomCenterOf(gateCenter.south(2)));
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
        session.gates.setLockdown(owner, gate.id(), true);
        test.assertTrue(!session.kingdoms.atWar(attackingName, defendingName)
                        && !level.getBlockState(gateCenter).isAir(),
                "The gate is physically intact and neither side has declared war");
        float health = civilian.getHealth();
        test.assertTrue(civilian.hurtServer(level, civilian.damageSources().playerAttack(enemy), 4F)
                        && civilian.getHealth() < health
                        && guard.hurtServer(level, guard.damageSources().playerAttack(enemy), 4F)
                        && golem.hurtServer(level, golem.damageSources().playerAttack(enemy), 4F),
                "Opponents can damage a civilian, soldier and Warden Golem inside the intact gate");
        health = civilian.getHealth();
        test.assertTrue(!civilian.hurtServer(level, civilian.damageSources().playerAttack(enemy), 4F)
                        && civilian.getHealth() == health,
                "Native post-hit invulnerability still rejects an immediate identical hit");
        test.assertTrue(reserveGuard.hurtServer(level, reserveGuard.damageSources().playerAttack(enemy), 4F),
                "Other claims use the same vanilla damage rules");

        for (BlockPos storage : List.of(barrel, reserveBarrel)) {
            var container = (net.minecraft.world.level.block.entity.BarrelBlockEntity) level.getBlockEntity(storage);
            container.setItem(0, new ItemStack(Items.EMERALD));
            enemy.snapTo(Vec3.atBottomCenterOf(storage.south(2)));
            use(enemy, storage, Direction.SOUTH, ItemStack.EMPTY);
            test.assertTrue(enemy.containerMenu != enemy.inventoryMenu
                            && enemy.containerMenu.getSlot(0).getItem().is(Items.EMERALD),
                    "A native menu exposes real resources in either claim while the closed gate is intact");
            enemy.closeContainer();
        }
        test.assertTrue(enemy.gameMode.destroyBlock(gateCenter.above(4)), "A gate panel may be mined normally");
        session.gates.remove(owner, gate.id());
        test.succeed();
    }

    private static InteractionResult use(ServerPlayer player, BlockPos pos, Direction side, ItemStack stack) {
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), side, pos, false);
        return player.gameMode.useItemOn(player, player.level(), stack, InteractionHand.MAIN_HAND, hit);
    }

    private static ServerPlayer testPlayer(GameTestHelper test) {
        var level = test.getLevel();
        UUID id = UUID.randomUUID();
        var profile = new GameProfile(id, "Claim" + id.toString().substring(0, 8));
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
