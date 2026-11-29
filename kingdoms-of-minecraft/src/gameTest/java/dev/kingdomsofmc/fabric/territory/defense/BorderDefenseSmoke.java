package dev.kingdomsofmc.fabric.territory.defense;

import com.mojang.authlib.GameProfile;
import dev.kingdomsofmc.fabric.KingdomsMod;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.fabric.territory.RealmStyle;
import dev.kingdomsofmc.fabric.territory.Territory;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import dev.kingdomsofmc.fabric.territory.TerritoryService;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

public final class BorderDefenseSmoke {
    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 200)
    public void spatialWallRegistrationAndNaturalSegments(GameTestHelper test) {
        var fixture = new Fixture(test);
        var nearOutside = fixture.position(18, 1, 11);
        var beyond = fixture.position(20, 1, 11);
        var inside = fixture.position(2, 1, 4);
        var realm = fixture.owner.getUUID();

        test.assertTrue(fixture.defense.physicalSite(fixture.level, realm, nearOutside, 10).isPresent(),
                "The far end of the registered wall detects an exterior point in range");
        test.assertTrue(fixture.defense.physicalSite(fixture.level, realm, inside, 10).isPresent(),
                "The same physical wall detects its inside edge");
        test.assertTrue(fixture.defense.physicalSite(fixture.level, realm, beyond, 10).isEmpty(),
                "An exterior point farther from the wall is out of range");
        fixture.defense.setDetectionRange(fixture.owner, 12);
        test.assertValueEqual(fixture.defense.detectionRange(fixture.owner), 12, "Authorized realm range is configurable");
        fixture.defense.setDetectionRange(fixture.owner, 10);

        for (int x = 3; x <= 7; x++) {
            test.setBlock(x, 1, 2, Blocks.STONE);
            test.setBlock(x, 2, 2, Blocks.STONE);
        }
        var marker = EntityTypes.MARKER.create(fixture.level, EntitySpawnReason.STRUCTURE);
        if (marker == null) throw test.assertionException("Could not create a native wall marker");
        marker.addTag(BorderDefense.WALL_MARKER);
        marker.addTag(BorderDefense.WALL_MARKER + ".span.east.5.2");
        marker.snapTo(fixture.position(3, 1, 2));
        test.assertTrue(fixture.level.addFreshEntity(marker), "Generated marker joins the world");
        test.startSequence().thenWaitUntil(() -> {
            var natural = fixture.defense.walls(fixture.owner).stream().filter(BorderDefense.Wall::natural)
                    .findFirst().orElse(null);
            test.assertTrue(natural != null, "The generated marker registers its actual wall segment");
            test.assertValueEqual(natural.first(), fixture.block(3, 1, 2), "Natural segment starts on the first wall block");
            test.assertValueEqual(natural.second(), fixture.block(7, 1, 2), "Natural span reaches the last wall block");
            fixture.defense.remove(fixture.owner, natural.id());
            fixture.defense.remove(fixture.owner, fixture.wall.id());
            marker.discard();
            fixture.close();
        }).thenSucceed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", environment = "kingdoms_game_test:overworld_night", maxTicks = 250)
    public void postedGuardDefendsAgainstRealThreatsAndRespectsLiveAccess(GameTestHelper test) {
        var fixture = new Fixture(test);
        var guest = player(test, fixture.position(10, 1, 5));
        var health = guest.getAttribute(Attributes.MAX_HEALTH);
        if (health == null) throw test.assertionException("Player max health attribute");
        health.setBaseValue(100);
        guest.setHealth(100);
        var guard = spawn(test, EntityTypes.VILLAGER, fixture.position(4, 1, 5));
        guard.setNoAi(false);
        var cow = spawn(test, EntityTypes.COW, fixture.position(5, 1, 6));
        float cowHealth = cow.getHealth();
        var neutral = spawn(test, EntityTypes.VILLAGER, fixture.position(3, 1, 6));
        float neutralHealth = neutral.getHealth();
        var allied = spawn(test, EntityTypes.VILLAGER, fixture.position(5, 1, 3));
        float alliedHealth = allied.getHealth();
        UUID realm = fixture.owner.getUUID();
        fixture.territories.appoint(realm, realm, guard.getUUID(), Rank.SILVER);
        fixture.territories.appoint(realm, realm, allied.getUUID(), Rank.COPPER);
        BlockPos station = fixture.block(4, 1, 5);
        VillageDefense.assignGuard(guard, realm, VillageDefense.Role.INFANTRY, station, List.of(), BorderDefense.PostKind.WALL);

        var guestBaseline = new float[1];
        var revokedBaseline = new float[1];
        var permit = new UUID[1];
        var zombie = new Mob[1];
        var skeleton = new Mob[1];
        var zombieBaseline = new float[1];
        var skeletonBaseline = new float[1];
        test.startSequence().thenWaitUntil(() ->
                test.assertTrue(guest.getHealth() < 100, "A real guard pursues the unauthorized player outside the wall"))
                .thenExecute(() -> {
                    guestBaseline[0] = guest.getHealth();
                    permit[0] = fixture.territories.grantAccess(realm, realm, fixture.territory.id(),
                            List.of(guest.getUUID()), 60).getFirst().id();
                    test.assertFalse(fixture.defense.shouldEngage(fixture.level, guard, VillageDefense.assignment(guard), guest),
                            "Approved access takes effect immediately on a selected target");
                    zombie[0] = spawn(test, EntityTypes.ZOMBIE, fixture.position(6, 1, 5));
                    zombieBaseline[0] = zombie[0].getHealth();
                }).thenWaitUntil(() ->
                    test.assertTrue(zombie[0].getHealth() < zombieBaseline[0], "The posted guard hurts a real Zombie"))
                .thenExecute(() -> {
                    zombie[0].discard();
                    skeleton[0] = spawn(test, EntityTypes.SKELETON, fixture.position(6, 1, 5));
                    skeletonBaseline[0] = skeleton[0].getHealth();
                }).thenWaitUntil(() ->
                    test.assertTrue(skeleton[0].getHealth() < skeletonBaseline[0], "The same guard hurts a real Skeleton"))
                .thenExecute(() -> {
                    skeleton[0].discard();
                    test.assertTrue(guest.getHealth() >= guestBaseline[0], "The approved guest takes no additional hits");
                    test.assertValueEqual(cow.getHealth(), cowHealth, "Harmless animal takes no damage");
                    test.assertValueEqual(neutral.getHealth(), neutralHealth, "Unaffiliated civilian takes no damage");
                    test.assertValueEqual(allied.getHealth(), alliedHealth, "Allied civilian takes no damage");
                    guest.snapTo(fixture.position(10, 1, 5));
                    revokedBaseline[0] = guest.getHealth();
                    fixture.territories.revokeAccess(realm, permit[0]);
                    test.assertTrue(fixture.defense.shouldEngage(fixture.level, guard, VillageDefense.assignment(guard), guest),
                            "Revoking access immediately changes the guard's classification");
                }).thenWaitUntil(() ->
                    test.assertTrue(guest.getHealth() < revokedBaseline[0], "A real guard resumes pursuing the revoked visitor"))
                .thenExecute(() -> {
                    fixture.territories.grantAccess(realm, realm, fixture.territory.id(), List.of(guest.getUUID()), 60);
                    fixture.defense.onAttackAttempt(fixture.level, guest, allied);
                    test.assertTrue(fixture.defense.shouldEngage(fixture.level, guard, VillageDefense.assignment(guard), guest),
                            "Entry approval provides no immunity when attacking a citizen");
                    test.assertTrue(guard.distanceToSqr(Vec3.atBottomCenterOf(station)) <= 32 * 32,
                            "The default pursuit leash is measured from the assigned post");
                    fixture.defense.remove(fixture.owner, fixture.wall.id());
                    guard.discard();
                    cow.discard();
                    neutral.discard();
                    allied.discard();
                    fixture.level.getServer().getPlayerList().remove(guest);
                    fixture.close();
                }).thenSucceed();
    }

    private static ServerPlayer player(GameTestHelper test, Vec3 position) {
        var level = test.getLevel();
        UUID id = UUID.randomUUID();
        var profile = new GameProfile(id, "WallTest" + id.toString().substring(0, 6));
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        player.snapTo(position);
        return player;
    }

    private static <T extends Mob> T spawn(GameTestHelper test, EntityType<T> type, Vec3 position) {
        var entity = type.create(test.getLevel(), EntitySpawnReason.COMMAND);
        if (entity == null) throw test.assertionException("Could not create defense test unit");
        entity.setNoAi(true);
        entity.setPersistenceRequired();
        entity.snapTo(position);
        test.assertTrue(test.getLevel().addFreshEntity(entity), "Defense test unit joined");
        return entity;
    }

    private static final class Fixture {
        final GameTestHelper helper;
        final net.minecraft.server.level.ServerLevel level;
        final TerritoryService territories;
        final BorderDefense defense;
        final ServerPlayer owner;
        final Territory territory;
        final BorderDefense.Wall wall;

        Fixture(GameTestHelper helper) {
            this.helper = helper;
            level = helper.getLevel();
            territories = KingdomsMod.territories(level.getServer());
            defense = BorderDefense.active(level);
            if (territories == null || defense == null) throw helper.assertionException("Missing live defense session");
            for (int x = 1; x <= 15; x++) {
                for (int z = 1; z <= 15; z++) helper.setBlock(x, 0, z, Blocks.STONE);
            }
            for (int z = 2; z <= 12; z++) {
                helper.setBlock(8, 1, z, Blocks.STONE);
                helper.setBlock(8, 2, z, Blocks.STONE);
            }
            helper.setBlock(8, 1, 5, Blocks.OAK_FENCE_GATE.defaultBlockState()
                    .setValue(HorizontalDirectionalBlock.FACING, Direction.WEST).setValue(FenceGateBlock.OPEN, true));
            helper.setBlock(8, 2, 5, Blocks.AIR);
            owner = player(helper, position(3, 1, 9));
            territory = territories.found(level, owner.getUUID(), "Rampart" + owner.getUUID().toString().substring(0, 6),
                    "Rampart", TerritoryBounds.between(level.dimension().identifier(), block(1, 1, 1),
                    block(9, 1, 13), false), RealmStyle.DEFAULT);
            wall = defense.register(owner, "East wall", block(8, 1, 2), block(8, 1, 12));
        }

        BlockPos block(int x, int y, int z) {
            return helper.absolutePos(new BlockPos(x, y, z));
        }

        Vec3 position(int x, int y, int z) {
            return Vec3.atBottomCenterOf(block(x, y, z));
        }

        void close() {
            territories.abandon(owner.getUUID(), territory.id());
            level.getServer().getPlayerList().remove(owner);
        }
    }
}
