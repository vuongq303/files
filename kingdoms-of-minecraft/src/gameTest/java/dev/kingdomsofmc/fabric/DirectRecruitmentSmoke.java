package dev.kingdomsofmc.fabric;

import com.mojang.authlib.GameProfile;
import dev.kingdomsofmc.fabric.badge.BadgePresentation;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Action;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Page;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Request;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Snapshot;
import dev.kingdomsofmc.fabric.recruitment.RecruitmentService;
import dev.kingdomsofmc.fabric.recruitment.RecruitmentService.Kind;
import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import dev.kingdomsofmc.simulation.NpcRoster.Stage;
import io.netty.channel.embedded.EmbeddedChannel;

import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.fabric.impl.networking.RegistrationPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import static dev.kingdomsofmc.fabric.management.net.ManagementPayloads.text;

public final class DirectRecruitmentSmoke {
    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void oneActionRecruitsTheSameUnownedResidentForTenEmeralds(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        for (int x = 3; x <= 10; x++) {
            for (int z = 3; z <= 7; z++) {
                test.setBlock(x, 0, z, Blocks.STONE);
                for (int y = 1; y <= 4; y++) test.setBlock(x, y, z, Blocks.AIR);
            }
        }
        var connected = connect(test);
        var player = connected.player();
        player.getInventory().setItem(0, new ItemStack(CommandStick.ITEM));
        var owner = player.getUUID();
        test.runBeforeTestEnd(() -> {
            if (session.kingdoms.hasRealm(owner)) session.kingdoms.disband(owner);
            level.getServer().getPlayerList().remove(player);
            connected.channel().finishAndReleaseAll();
        });
        var resident = test.spawn(EntityTypes.VILLAGER, new BlockPos(7, 1, 5));
        resident.setHealth(2.0F);
        resident.setVillagerData(resident.getVillagerData().withProfession(level.registryAccess(), VillagerProfession.FARMER));
        var id = resident.getUUID();
        Vec3 before = resident.position();
        var nearby = new AABB(resident.blockPosition()).inflate(5);
        int residentsBefore = level.getEntitiesOfClass(Villager.class, nearby).size();
        test.runBeforeTestEnd(() -> {
            session.roster.remove(id);
            resident.discard();
        });
        var recruitment = session.recruitment;
        int civilianPrice = recruitment.price(Kind.CIVILIAN);
        int wandererPrice = recruitment.price(Kind.WANDERER);
        player.getInventory().setItem(1, new ItemStack(Items.EMERALD, 10));
        reject(test, "unauthorized", () -> recruitment.recruitExistingCivilian(player, resident));
        test.assertValueEqual(player.getInventory().countItem(Items.EMERALD), 10, "A player without recruitment permission pays nothing");

        session.kingdoms.create(owner, "Direct" + owner.toString().substring(0, 7));
        test.assertTrue(session.territories.list(owner).isEmpty(), "The realm has no claim, bed, worksite or reception building");
        player.getInventory().setItem(1, new ItemStack(Items.EMERALD, 9));
        session.management.open(player, resident, false);
        test.assertTrue(!recruitAction(test, snapshot(test, connected), resident).lockReason().getString().isEmpty(),
                "The same one-step button explains insufficient Emeralds");
        reject(test, "insufficient_emerald", () -> recruitment.recruitExistingCivilian(player, resident));
        test.assertTrue(session.kingdoms.citizenOwner(id).isEmpty()
                && player.getInventory().countItem(Items.EMERALD) == 9, "A failed payment changes neither affiliation nor inventory");

        player.getInventory().setItem(1, new ItemStack(Items.EMERALD, 6));
        player.getInventory().setItem(11, new ItemStack(Items.EMERALD, 5));
        player.getInventory().setItem(2, new ItemStack(Items.DIAMOND, 1));
        session.management.open(player, resident, false);
        var view = snapshot(test, connected);
        var direct = recruitAction(test, view, resident);
        test.assertValueEqual(direct.label(), text("recruitment.recruit_existing", RecruitmentService.DIRECT_VILLAGER_PRICE),
                "The button advertises the fixed price");
        var request = new Request(view.session(), view.revision(), 1, direct.id(), id.toString(), List.of(), false);
        test.assertTrue(ManagementService.accepted(direct, request), "One click works without selecting options or confirming");
        test.assertTrue(!ManagementService.accepted(direct,
                        new Request(view.session(), view.revision(), 1, direct.id(), id.toString(), List.of("1"), false)),
                "The one-click action accepts no client-supplied price");
        session.management.request(player, new Request(owner, view.revision(), 1, direct.id(), id.toString(), List.of(), false));
        test.assertTrue(session.kingdoms.citizenOwner(id).isEmpty() && player.getInventory().countItem(Items.EMERALD) == 11,
                "A fabricated menu token charges nothing");
        session.management.request(player, request);
        test.assertValueEqual(player.getInventory().countItem(Items.EMERALD), 1, "Success charges ten Emeralds across stacks");
        test.assertValueEqual(player.getInventory().countItem(Items.DIAMOND), 1, "Other inventory is untouched");
        test.assertTrue(level.getEntity(id) == resident && resident.position().equals(before) && resident.getHealth() == 2.0F,
                "The same wounded resident remains at the same position");
        test.assertValueEqual(level.getEntitiesOfClass(Villager.class, nearby).size(), residentsBefore,
                "Recruiting does not spawn or duplicate any villager");
        test.assertValueEqual(session.kingdoms.citizenOwner(id).orElseThrow(), owner, "The original UUID gains membership");
        test.assertValueEqual(session.roster.find(id).orElseThrow().role(), Role.CIVILIAN, "The villager is a civilian");
        test.assertValueEqual(BadgePresentation.display(resident).rank(), Rank.COPPER, "The native villager shows a Copper badge immediately");
        var next = snapshot(test, connected).sections().getFirst().rows().getFirst();
        test.assertTrue(next.actions().size() == 1 && next.actions().getFirst().id().equals("choose_resident_profession"),
                "A recruited former farmer starts with the unassigned profession button");

        player.getInventory().setItem(3, new ItemStack(Items.EMERALD, 10));
        session.management.request(player, request);
        reject(test, "candidate_missing", () -> recruitment.recruitExistingCivilian(player, resident));
        test.assertValueEqual(player.getInventory().countItem(Items.EMERALD), 11, "Submitting recruitment twice cannot recharge the player");
        test.assertValueEqual(recruitment.price(Kind.CIVILIAN), civilianPrice, "The catalog civilian price is unchanged");
        test.assertValueEqual(recruitment.price(Kind.WANDERER), wandererPrice, "The specialized Wanderer price is unchanged");
        test.succeed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void youngResidentKeepsTheirAgeAfterRecruitment(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        for (int x = 4; x <= 7; x++) {
            test.setBlock(x, 0, 5, Blocks.STONE);
            for (int y = 1; y <= 3; y++) test.setBlock(x, y, 5, Blocks.AIR);
        }
        var player = test.makeMockServerPlayerInLevel();
        var owner = player.getUUID();
        player.snapTo(at(test, 5, 5));
        player.getInventory().setItem(0, new ItemStack(Items.EMERALD, 10));
        test.runBeforeTestEnd(() -> {
            if (session.kingdoms.hasRealm(owner)) session.kingdoms.disband(owner);
            level.getServer().getPlayerList().remove(player);
        });
        session.kingdoms.create(owner, "Young" + owner.toString().substring(0, 7));
        var child = EntityTypes.VILLAGER.create(level, EntitySpawnReason.COMMAND);
        if (child == null) throw test.assertionException("Could not create young villager");
        child.setAge(-16_000);
        child.snapTo(at(test, 7, 5));
        test.assertTrue(level.addFreshEntity(child), "The child is loaded into the fixture");
        var id = child.getUUID();
        test.runBeforeTestEnd(() -> {
            session.roster.remove(id);
            child.discard();
        });

        session.recruitment.recruitExistingCivilian(player, child);
        var profile = session.roster.find(id).orElseThrow();
        test.assertTrue(child.getAge() == -16_000 && profile.stage() == Stage.CHILD && profile.role() == Role.CIVILIAN,
                "A young civilian joins without becoming an adult");
        test.assertValueEqual(session.territories.badge(child).orElseThrow().rank(), Rank.COPPER, "Young civilians receive a Copper badge");
        test.assertValueEqual(player.getInventory().countItem(Items.EMERALD), 0, "The same fixed price applies");
        test.succeed();
    }

    private static Action recruitAction(GameTestHelper test, Snapshot snapshot, Villager resident) {
        test.assertTrue(snapshot.sections().size() == 1 && snapshot.initial() == Page.CONTEXT,
                "The independent Villager screen only exposes the target context");
        var section = snapshot.sections().getFirst();
        var row = section.rows().getFirst();
        test.assertValueEqual(row.id(), resident.getUUID().toString(), "The context refers to the inspected villager");
        test.assertTrue(section.hint().getString().isEmpty() && section.actions().isEmpty()
                && row.title().getString().isEmpty() && row.details().isEmpty() && row.actions().size() == 1
                && row.actions().getFirst().id().equals("recruit_existing"), "An unowned resident has exactly one context action");
        return row.actions().getFirst();
    }

    private record Connected(ServerPlayer player, EmbeddedChannel channel) {}

    private static Connected connect(GameTestHelper test) {
        var level = test.getLevel();
        var server = level.getServer();
        UUID id = UUID.randomUUID();
        var profile = new GameProfile(id, "Direct" + id.toString().substring(0, 8));
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(server, level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        var channel = new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        player.snapTo(at(test, 5, 5));
        var registration = new RegistrationPayload(RegistrationPayload.REGISTER, List.of(Snapshot.TYPE.id()));
        player.connection.handleCustomPayload(new ServerboundCustomPayloadPacket(registration));
        return new Connected(player, channel);
    }

    private static Snapshot snapshot(GameTestHelper test, Connected connection) {
        connection.channel().runPendingTasks();
        Snapshot latest = null;
        Object packet;
        while ((packet = connection.channel().readOutbound()) != null) {
            if (packet instanceof ClientboundCustomPayloadPacket payload && payload.payload() instanceof Snapshot view) latest = view;
        }
        if (latest == null) throw test.assertionException("No authenticated management snapshot reached the connected player");
        return latest;
    }

    private static void reject(GameTestHelper test, String issue, Runnable action) {
        try {
            action.run();
        } catch (IllegalStateException expected) {
            test.assertValueEqual(expected.getMessage(), "kingdomsofmc.recruitment." + issue, "The server explains why recruitment failed");
            return;
        }
        throw test.assertionException("The invalid direct recruitment must fail");
    }

    private static Vec3 at(GameTestHelper test, int x, int z) {
        return Vec3.atBottomCenterOf(test.absolutePos(new BlockPos(x, 1, z)));
    }
}
