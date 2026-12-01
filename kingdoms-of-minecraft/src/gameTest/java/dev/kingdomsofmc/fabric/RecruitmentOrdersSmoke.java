package dev.kingdomsofmc.fabric;

import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import dev.kingdomsofmc.core.Kingdoms.Resource;
import dev.kingdomsofmc.fabric.badge.BadgePresentation;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Page;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.recruitment.RecruitmentService.Kind;
import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.fabric.villager.VillagerPresentation;
import dev.kingdomsofmc.fabric.wanderer.Wanderers;
import dev.kingdomsofmc.fabric.wanderer.Wanderers.Career;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class RecruitmentOrdersSmoke {
    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 260)
    public void ownedResidentCareerRunsRealWorkAndIssuesNoEquipment(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        var owner = UUID.randomUUID();
        var profile = new GameProfile(owner, "Career" + owner.toString().substring(0, 7));
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        var channel = new EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        for (int x = 4; x <= 12; x++) for (int z = 4; z <= 12; z++) {
            test.setBlock(x, 0, z, Blocks.STONE);
            for (int y = 1; y <= 4; y++) test.setBlock(x, y, z, Blocks.AIR);
        }
        var center = test.absolutePos(new BlockPos(6, 1, 8));
        player.snapTo(Vec3.atBottomCenterOf(center));
        session.kingdoms.create(owner, "Career" + owner.toString().substring(0, 6));
        var worker = test.spawn(EntityTypes.VILLAGER, new BlockPos(8, 1, 8));
        var ore = test.absolutePos(new BlockPos(8, 1, 9));
        var lectern = test.absolutePos(new BlockPos(9, 1, 8));
        level.setBlockAndUpdate(ore, Blocks.IRON_ORE.defaultBlockState());
        level.setBlockAndUpdate(lectern, Blocks.LECTERN.defaultBlockState());
        for (var land : java.util.stream.Stream.of(worker.blockPosition(), ore, lectern)
                .map(pos -> Session.land(level, pos)).distinct().toList()) session.kingdoms.claim(owner, land);
        test.runBeforeTestEnd(() -> {
            worker.discard();
            session.roster.remove(worker.getUUID());
            session.army.remove(owner);
            session.kingdoms.disband(owner);
            level.getServer().getPlayerList().remove(player);
            channel.finishAndReleaseAll();
        });
        worker.setVillagerData(worker.getVillagerData().withProfession(level.registryAccess(), VillagerProfession.FARMER));
        player.getInventory().setItem(0, new ItemStack(Items.EMERALD, 10));
        session.recruitment.recruitExistingCivilian(player, worker);
        test.assertTrue(Wanderers.careerPending(worker) && session.actions.career(worker) == null
                        && worker.getBrain().getMemory(MemoryModuleType.JOB_SITE).isEmpty(),
                "A hired former farmer enters career selection without its old workplace");
        var view = session.management.openView(player, worker, false);
        var first = new ManagementPages(session, player, view).snapshot(1, Page.CONTEXT);
        test.assertValueEqual(first.sections().size(), 1, "The owned resident has a dedicated context");
        test.assertValueEqual(first.sections().getFirst().rows().getFirst().actions().stream().map(action -> action.id()).toList(),
                List.of("choose_resident_profession"), "Picking a career is the only initial action");
        view.choosingCareer = true;
        var choices = new ManagementPages(session, player, view).snapshot(2, Page.CONTEXT).sections().getFirst().rows();
        test.assertValueEqual(choices.size(), Career.values().length, "All mod work, native work and military roles are offered");
        view.choosingCareer = false;

        test.startSequence().thenIdle(2).thenExecute(() -> {
            session.actions.changeCareer(player, worker, Career.MINER);
            session.wanderers.chooseCareerSite(player, worker, Career.MINER, GlobalPos.of(level.dimension(), ore), null);
            test.assertValueEqual(VillagerPresentation.professionLook(worker), VillagerPresentation.ProfessionLook.MINER,
                    "Mining equips a synchronized visual profession");
            test.assertTrue(worker.getMainHandItem().isEmpty(), "The visual pickaxe never occupies the NPC equipment slot");
            long time = level.getDefaultClockTime();
            try {
                test.setTime(6_000);
                session.wanderers.tick(level.getGameTime());
            } finally {
                test.setTime(time);
            }
            test.assertTrue(level.getBlockState(ore).isAir()
                            && session.kingdoms.realm(owner).orElseThrow().balance(Resource.IRON) == 1,
                    "The miner consumes actual ore at its assigned job site and deposits iron");

            session.actions.changeCareer(player, worker, Career.LIBRARIAN);
            session.wanderers.chooseCareerSite(player, worker, Career.LIBRARIAN, GlobalPos.of(level.dimension(), lectern), null);
            test.assertTrue(worker.getVillagerData().profession().is(VillagerProfession.LIBRARIAN)
                            && worker.getBrain().getMemory(MemoryModuleType.JOB_SITE)
                            .filter(job -> job.pos().equals(lectern)).isPresent(),
                    "A native librarian gets an owned villager POI and its native work goal");

            session.actions.changeCareer(player, worker, Career.CROSSBOWMAN);
            test.assertValueEqual(VillageDefense.militaryRole(worker), VillageDefense.Role.CROSSBOWMAN,
                    "The existing native combat service receives the new military role");
        }).thenIdle(140).thenExecute(() -> {
            test.assertTrue(VillageDefense.selfEquipped(worker) && worker.getMainHandItem().isEmpty()
                            && List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET)
                            .stream().allMatch(slot -> worker.getItemBySlot(slot).isEmpty()),
                    "A volunteer remains unarmored and holds no physical weapon after shared defense equipment maintenance");
            test.assertTrue(level.getEntity(worker.getUUID()) == worker, "Every profession uses the original owned NPC UUID");
        }).thenSucceed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 350)
    public void unassignedSoldierWaitsAndPatrolOrderRoundTrips(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        var player = test.makeMockServerPlayerInLevel();
        var owner = player.getUUID();
        var center = test.absolutePos(new BlockPos(8, 1, 8));
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-7, -1, -7), center.offset(7, -1, 7))) {
            level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
        }
        player.setGameMode(GameType.SURVIVAL);
        player.snapTo(Vec3.atBottomCenterOf(center));
        player.setYRot(0);
        session.kingdoms.create(owner, "Patrol" + owner.toString().substring(0, 6));
        test.runBeforeTestEnd(() -> {
            session.army.remove(owner);
            session.kingdoms.disband(owner);
            level.getServer().getPlayerList().remove(player);
        });
        player.getInventory().setItem(0, new ItemStack(Items.EMERALD, 24));
        var id = session.recruitment.recruitFromInventory(player, Kind.INFANTRY, 1, null).getFirst();
        var soldier = (Villager) level.getEntity(id);
        var standby = soldier.position();
        test.runBeforeTestEnd(() -> {
            session.roster.remove(id);
            soldier.discard();
        });
        test.startSequence().thenIdle(90).thenExecute(() -> {
            test.assertTrue(soldier.distanceToSqr(standby) <= 2.25, "The unassigned soldier stays at its standby post");
            session.army.issue(session, player, owner, ArmyOrders.Mode.PATROL, null, center, id, null);
            var codec = ArmyOrders.TYPE.codec();
            var saved = codec.encodeStart(JsonOps.INSTANCE, session.army).getOrThrow();
            var restored = codec.parse(JsonOps.INSTANCE, saved).getOrThrow();
            test.assertValueEqual(codec.encodeStart(JsonOps.INSTANCE, restored).getOrThrow(), saved,
                    "The native saved order retains its patrol waypoint, soldier and destination");
        }).thenWaitUntil(() -> test.assertTrue(soldier.distanceToSqr(standby) > 3 * 3,
                "A soldier actually walks on its new assigned patrol route from " + standby
                        + " to " + soldier.position())).thenSucceed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void emeraldHiresCreateCommandReadyVillagersWithoutBuildings(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        var player = test.makeMockServerPlayerInLevel();
        var owner = player.getUUID();
        var center = test.absolutePos(new BlockPos(8, 3, 8));
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-6, -1, -6), center.offset(6, -1, 6))) {
            level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
        }
        player.setGameMode(GameType.SURVIVAL);
        player.snapTo(Vec3.atBottomCenterOf(center));
        session.kingdoms.create(owner, "Hiring" + owner.toString().substring(0, 6));
        var service = session.recruitment;
        var spawned = new ArrayList<Villager>();
        try {
            test.assertTrue(session.territories.list(owner).isEmpty(), "Hiring starts without a claim or recruiting building");
            test.assertValueEqual(service.price(Kind.CIVILIAN), 5, "The existing civilian price remains five Emeralds");
            test.assertValueEqual(service.price(Kind.CROSSBOWMAN), 32, "The existing crossbow price remains 32 Emeralds");
            player.getInventory().setItem(0, new ItemStack(Items.EMERALD, 5));
            var civilianIds = service.recruitFromInventory(player, Kind.CIVILIAN, 1, null);
            test.assertValueEqual(civilianIds.size(), 1, "Catalog purchase creates exactly one civilian");
            var civilian = (Villager) level.getEntity(civilianIds.getFirst());
            test.assertTrue(civilian != null, "The new civilian is present immediately");
            spawned.add(civilian);
            test.assertValueEqual(BadgePresentation.display(civilian).rank(), Rank.COPPER, "The civilian shows a Copper badge immediately");

            player.getInventory().setItem(0, new ItemStack(Items.EMERALD, 40));
            player.getInventory().setItem(8, new ItemStack(Items.EMERALD, 24));
            player.getInventory().setItem(2, new ItemStack(Items.DIAMOND, 3));
            var soldiers = service.recruitFromInventory(player, Kind.CROSSBOWMAN, 2, null);
            test.assertTrue(soldiers.size() == 2 && new HashSet<>(soldiers).size() == 2
                            && !soldiers.contains(civilian.getUUID()), "Two distinct new soldiers are placed");
            test.assertValueEqual(player.getInventory().countItem(Items.EMERALD), 0, "The batch consumes exactly 64 Emeralds across stacks");
            test.assertValueEqual(player.getInventory().countItem(Items.DIAMOND), 3, "Other player inventory is untouched");
            for (var id : soldiers) {
                var actor = level.getEntity(id);
                test.assertTrue(actor instanceof Villager && actor.isAlive(), "The new soldier is live in the same world");
                var soldier = (Villager) actor;
                spawned.add(soldier);
                var profile = session.roster.find(id).orElseThrow();
                test.assertTrue(profile.role() == Role.CROSSBOWMAN && profile.training() == null,
                        "Fresh crossbow recruits start in their active role");
                test.assertValueEqual(VillageDefense.militaryRole(soldier), VillageDefense.Role.CROSSBOWMAN,
                        "The existing defense service sees the native crossbow role");
                test.assertValueEqual(BadgePresentation.display(soldier).rank(), Rank.SILVER, "The soldier shows its Silver badge immediately");
                test.assertTrue(VillageDefense.selfEquipped(soldier) && soldier.getMainHandItem().isEmpty() && soldier.getOffhandItem().isEmpty()
                                && List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET)
                                .stream().allMatch(slot -> soldier.getItemBySlot(slot).isEmpty()),
                        "Player purchases create their intended military role without any free equipment");
                test.assertTrue(ArmyOrders.canCommand(session, owner, owner, id), "The new soldier accepts current army authority");
                session.army.issue(session, player, owner, ArmyOrders.Mode.FOLLOW, null, center, id, null);
            }
            test.assertTrue(spawned.stream().map(Villager::blockPosition).distinct().count() == spawned.size(),
                    "Fresh NPCs occupy separate positions");
            for (var npc : spawned) {
                var feet = npc.blockPosition();
                test.assertTrue(feet.distSqr(center) < 100.0D
                                && level.getBlockState(feet.below()).isFaceSturdy(level, feet.below(), Direction.UP),
                        "The server puts the NPC close by on a supported safe position");
            }
            test.assertValueEqual(session.kingdoms.realm(owner).orElseThrow().balance(Resource.FOOD), 0, "Hiring does not withdraw food");
            test.assertValueEqual(session.kingdoms.realm(owner).orElseThrow().balance(Resource.IRON), 0, "Hiring does not withdraw iron");

            BlockPos high = center.above(130);
            level.setBlockAndUpdate(high.east(3).below(), Blocks.STONE.defaultBlockState());
            player.snapTo(Vec3.atBottomCenterOf(high));
            player.getInventory().setItem(0, new ItemStack(Items.EMERALD, 10));
            int profiles = session.roster.remainingCapacity();
            var citizens = session.kingdoms.realm(owner).orElseThrow().citizens();
            test.assertTrue(service.quote(player, Kind.CIVILIAN, 1, null).ready(), "The isolated pad fits one candidate");
            reject(test, () -> service.recruitFromInventory(player, Kind.CIVILIAN, 2, null));
            test.assertValueEqual(player.getInventory().countItem(Items.EMERALD), 10, "Unsafe batch rejection charges nothing");
            test.assertValueEqual(session.kingdoms.realm(owner).orElseThrow().citizens(), citizens, "No partial membership is recorded");
            test.assertValueEqual(session.roster.remainingCapacity(), profiles, "No partial roster profile is recorded");
            test.assertTrue(level.getEntitiesOfClass(Villager.class, new AABB(high).inflate(12)).isEmpty(), "No partial entity remains");
            test.succeed();
        } finally {
            for (var npc : spawned) {
                session.roster.remove(npc.getUUID());
                npc.discard();
            }
            session.army.remove(owner);
            session.territories.removeRealm(owner);
            session.kingdoms.disband(owner);
            level.getServer().getPlayerList().remove(player);
        }
    }

    private static void reject(GameTestHelper test, Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException | IllegalStateException expected) {
            return;
        }
        throw test.assertionException("The two-recruit batch must be rejected when only one safe position exists");
    }
}
