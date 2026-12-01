package dev.kingdomsofmc.fabric;

import com.mojang.authlib.GameProfile;
import dev.kingdomsofmc.fabric.badge.BadgePresentation;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Action;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Page;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Request;
import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.fabric.territory.RealmStyle;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import dev.kingdomsofmc.fabric.wanderer.Wanderers;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

public final class DirectRecruitmentSmoke {
    @GameTest(structure = "kingdoms_game_test:recruitment_arena", maxTicks = 100, skyAccess = true)
    public void onlyTheResidentMustBeOnOwnedLandAndOneClickFinalizesRecruitment(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        for (int x = 13; x <= 24; x++) {
            for (int z = 4; z <= 10; z++) {
                test.setBlock(x, 0, z, Blocks.STONE);
                for (int y = 1; y <= 4; y++) test.setBlock(x, y, z, Blocks.AIR);
            }
        }

        var inside = test.absolutePos(new BlockPos(18, 1, 7));
        var outside = test.absolutePos(new BlockPos(16, 1, 7));
        var resident = test.spawn(EntityTypes.VILLAGER, new BlockPos(18, 1, 7));
        resident.setVillagerData(resident.getVillagerData().withProfession(level.registryAccess(), VillagerProfession.FARMER));
        var id = resident.getUUID();
        var player = connect(test);
        var owner = player.getUUID();
        var area = new AABB(inside).inflate(5);

        player.snapTo(Vec3.atBottomCenterOf(outside));
        player.getInventory().setItem(0, new ItemStack(CommandStick.ITEM));
        player.getInventory().setItem(1, new ItemStack(Items.EMERALD, 6));
        player.getInventory().setItem(11, new ItemStack(Items.EMERALD, 5));
        test.assertValueEqual(session.recruitment.directRecruitIssue(player, resident), "kingdomsofmc.recruitment.unauthorized",
                "A player without a realm cannot enlist a villager");
        test.runBeforeTestEnd(() -> {
            session.settlements.onDeath(resident);
            session.roster.remove(id);
            session.territories.removeRealm(owner);
            session.kingdoms.disband(owner);
            resident.discard();
        });
        session.territories.found(level, owner, "Recruit" + owner.toString().substring(0, 6), "Open field",
                TerritoryBounds.between(level.dimension().identifier(), test.absolutePos(new BlockPos(17, 0, 4)),
                        test.absolutePos(new BlockPos(24, 0, 10)), false), RealmStyle.DEFAULT);

        test.startSequence().thenWaitUntil(() -> {
            test.assertTrue(level.getEntity(id) == resident, "The native villager must be registered before interaction");
            test.assertTrue(level.canSeeSky(inside.above()), "The test field has no shelter");
        }).thenExecute(() -> {
            test.assertTrue(!IronChains.isLinked(resident) && !session.settlements.hasAssignedHome(resident)
                            && !session.territories.owns(level, player.blockPosition(), owner),
                    "The candidate has no rope or home and the actor is still outside their own territory");
            var view = session.management.openView(player, resident, false);
            var offer = recruitAction(session, player, view);
            test.assertTrue(offer.lockReason().getString().isEmpty() && offer.confirmation().getString().isEmpty()
                            && offer.fields().isEmpty(),
                    "An independent resident on owned land is eligible for direct recruitment");
            var request = new Request(view.token, view.revision, 1, "recruit_existing", id.toString(), List.of(), false);

            resident.snapTo(Vec3.atBottomCenterOf(outside.north()));
            session.management.request(player, request);
            test.assertTrue(session.kingdoms.citizenOwner(id).isEmpty() && session.roster.find(id).isEmpty()
                            && player.getInventory().countItem(Items.EMERALD) == 11,
                    "The server rechecks the villager's territory before charging a visible offer");

            player.getInventory().setItem(1, new ItemStack(Items.EMERALD, 4));
            resident.snapTo(Vec3.atBottomCenterOf(inside));
            view = session.management.openView(player, resident, false);
            test.assertTrue(!recruitAction(session, player, view).lockReason().getString().isEmpty(),
                    "Nine Emeralds leave the offer disabled");
            session.management.request(player,
                    new Request(view.token, view.revision, 1, "recruit_existing", id.toString(), List.of(), false));
            test.assertTrue(session.kingdoms.citizenOwner(id).isEmpty() && session.roster.find(id).isEmpty()
                            && player.getInventory().countItem(Items.EMERALD) == 9,
                    "Insufficient Emeralds change neither citizenship nor the inventory");

            player.getInventory().setItem(1, new ItemStack(Items.EMERALD, 6));
            int before = level.getEntitiesOfClass(Villager.class, area).size();
            view = session.management.openView(player, resident, false);
            test.assertTrue(recruitAction(session, player, view).lockReason().getString().isEmpty(),
                    "The same NPC may now join without housing or transport");
            request = new Request(view.token, view.revision, 1, "recruit_existing", id.toString(), List.of(), false);
            session.management.request(player, request);
            test.assertValueEqual(player.getInventory().countItem(Items.EMERALD), 1, "Recruitment spends exactly ten Emeralds");
            test.assertTrue(level.getEntity(id) == resident && level.getEntitiesOfClass(Villager.class, area).size() == before,
                    "Recruitment retains the original resident and creates no duplicate");
            test.assertValueEqual(session.kingdoms.citizenOwner(id).orElseThrow(), owner, "The original UUID joins this kingdom");
            test.assertValueEqual(session.roster.find(id).orElseThrow().role(), Role.CIVILIAN, "The recruit begins as a civilian");
            test.assertValueEqual(BadgePresentation.display(resident).rank(), Rank.COPPER, "The Copper badge is visible immediately");
            test.assertTrue(Wanderers.careerPending(resident) && Wanderers.selectedCareer(resident) == null
                            && !session.settlements.hasAssignedHome(resident),
                    "The civilian can receive their first home and profession after joining");

            player.getInventory().setItem(2, new ItemStack(Items.EMERALD, 10));
            session.management.request(player, request);
            test.assertValueEqual(player.getInventory().countItem(Items.EMERALD), 11, "The same request cannot charge twice");
        }).thenSucceed();
    }

    private static Action recruitAction(Session session, ServerPlayer player, ManagementService.View view) {
        return session.management.update(player, view, Page.CONTEXT).sections().getFirst().rows().getFirst().actions().stream()
                .filter(action -> action.id().equals("recruit_existing")).findFirst().orElseThrow();
    }

    private static ServerPlayer connect(GameTestHelper test) {
        var level = test.getLevel();
        var server = level.getServer();
        var id = UUID.randomUUID();
        var profile = new GameProfile(id, "Recruit" + id.toString().substring(0, 8));
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(server, level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        var channel = new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        test.runBeforeTestEnd(() -> {
            server.getPlayerList().remove(player);
            channel.finishAndReleaseAll();
        });
        return player;
    }
}
