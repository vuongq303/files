package dev.kingdomsofmc.fabric;

import com.mojang.authlib.GameProfile;
import dev.kingdomsofmc.fabric.badge.BadgePresentation;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Page;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Request;
import dev.kingdomsofmc.fabric.recruitment.RecruitmentService;
import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.fabric.territory.RealmStyle;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import dev.kingdomsofmc.fabric.wanderer.Wanderers;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import io.netty.channel.embedded.EmbeddedChannel;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.structures.BuriedTreasurePieces.BuriedTreasurePiece;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.List;
import java.util.UUID;

public final class DirectRecruitmentSmoke {
    @GameTest(structure = "kingdoms_game_test:recruitment_arena", maxTicks = 350, skyAccess = true)
    public void villageVillagerWalksIntoBarracksAndJoinsOnlyAfterSelectingABed(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        for (int x = 3; x <= 27; x++) for (int z = 4; z <= 10; z++) {
            test.setBlock(x, 0, z, Blocks.STONE);
            for (int y = 1; y <= 4; y++) test.setBlock(x, y, z, Blocks.AIR);
            if (x >= 19) test.setBlock(x, 4, z, Blocks.STONE);
        }
        var source = test.absolutePos(new BlockPos(5, 1, 7));
        markVillageStart(test, source);
        var resident = test.spawn(EntityTypes.VILLAGER, new BlockPos(5, 1, 7));
        resident.setVillagerData(resident.getVillagerData().withProfession(level.registryAccess(), VillagerProfession.FARMER));
        var id = resident.getUUID();
        var player = connect(test);
        var owner = player.getUUID();
        var recruitment = session.recruitment;
        var bell = test.absolutePos(new BlockPos(23, 1, 5));
        var bed = test.absolutePos(new BlockPos(24, 1, 8));
        var foot = bed.south();
        level.setBlockAndUpdate(bell, Blocks.BELL.defaultBlockState());
        var color = Blocks.BED.white().defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH);
        level.setBlockAndUpdate(foot, color.setValue(BedBlock.PART, BedPart.FOOT));
        level.setBlockAndUpdate(bed, color.setValue(BedBlock.PART, BedPart.HEAD));
        var arrival = test.absolutePos(new BlockPos(24, 1, 7));
        var residentArea = new AABB(test.absolutePos(new BlockPos(3, 0, 3))).expandTowards(26, 6, 10);

        player.snapTo(Vec3.atBottomCenterOf(source.west()));
        player.getInventory().setItem(0, new ItemStack(IronChains.ITEM));
        player.getInventory().setItem(1, new ItemStack(Items.EMERALD, 6));
        player.getInventory().setItem(11, new ItemStack(Items.EMERALD, 5));
        test.assertValueEqual(recruitment.directRecruitIssue(player, resident), "kingdomsofmc.recruitment.unauthorized",
                "A player without a realm cannot enlist a villager");
        test.runBeforeTestEnd(() -> {
            session.settlements.onDeath(resident);
            session.roster.remove(id);
            session.territories.removeRealm(owner);
            session.kingdoms.disband(owner);
            resident.discard();
        });
        session.territories.found(level, owner, "Recruit" + owner.toString().substring(0, 6), "Practice barracks",
                TerritoryBounds.between(level.dimension().identifier(), test.absolutePos(new BlockPos(18, 0, 4)),
                        test.absolutePos(new BlockPos(28, 0, 11)), false), RealmStyle.DEFAULT);
        test.assertValueEqual(recruitment.directRecruitIssue(player, resident), "kingdomsofmc.recruitment.transport_from_village",
                "An unchained resident still cannot join");

        IronChains.interact(player, InteractionHand.MAIN_HAND, resident);
        test.assertTrue(IronChains.isVillageTransport(player, resident) && player.getMainHandItem().isEmpty(),
                "A real Chain Rope records the native village start and pays for one link");
        test.assertValueEqual(recruitment.directRecruitIssue(player, resident), "kingdomsofmc.recruitment.need_barracks",
                "A villager cannot be recruited while still in the village");
        player.getInventory().setItem(0, new ItemStack(CommandStick.ITEM));
        player.snapTo(Vec3.atBottomCenterOf(arrival));
        test.startSequence().thenWaitUntil(() -> {
            test.assertTrue(!level.canSeeSky(bell.above()) && !level.canSeeSky(bed.above())
                            && level.getPoiManager().existsAtPosition(PoiTypes.HOME, bed),
                    "The starter building has shelter and a complete native bed");
        }).thenExecute(() -> recruitment.designateBarracks(player, bell)).thenWaitUntil(() ->
                test.assertTrue(recruitment.directRecruitIssue(player, resident).isEmpty(),
                        "The chained villager walks from the village into the registered barracks"))
                .thenExecute(() -> {
                    test.assertTrue(source.distSqr(resident.blockPosition()) > 10 * 10,
                            "The original villager traveled to the barracks under chain navigation");
                    int before = level.getEntitiesOfClass(Villager.class, residentArea).size();
                    var view = session.management.openView(player, resident, false);
                    var snapshot = session.management.update(player, view, Page.CONTEXT);
                    var action = snapshot.sections().getFirst().rows().getFirst().actions().stream()
                            .filter(button -> button.id().equals("recruit_existing")).findFirst().orElseThrow();
                    test.assertTrue(action.lockReason().getString().isEmpty(), "The Command Stick offers the physical arrival");
                    var request = new Request(view.token, view.revision, 1, "recruit_existing", id.toString(), List.of(), false);
                    session.management.request(player, request);
                    test.assertTrue(view.mode == ManagementService.Mode.RECRUIT_BED && view.recruitment != null
                                    && player.getInventory().countItem(Items.EMERALD) == 11 && session.kingdoms.citizenOwner(id).isEmpty(),
                            "Choosing recruitment only begins bed selection and pays nothing");
                    session.management.block(player, bell, false);
                    test.assertTrue(view.mode == ManagementService.Mode.RECRUIT_BED && session.kingdoms.citizenOwner(id).isEmpty()
                                    && player.getInventory().countItem(Items.EMERALD) == 11,
                            "A non-bed click preserves money, membership and the pending selection");
                    RecruitmentService.Arrival ticket = view.recruitment;
                    session.management.block(player, foot, false);
                    test.assertValueEqual(player.getInventory().countItem(Items.EMERALD), 1, "The successful assignment withdraws exactly ten Emeralds");
                    test.assertValueEqual(player.getInventory().countItem(IronChains.ITEM), 1, "The same paid chain is returned once");
                    test.assertTrue(level.getEntity(id) == resident && level.getEntitiesOfClass(Villager.class,
                            residentArea).size() == before && !IronChains.isLinked(resident), "The original NPC joins without a duplicate or an active chain");
                    test.assertValueEqual(session.kingdoms.citizenOwner(id).orElseThrow(), owner, "The original UUID joined this kingdom");
                    test.assertValueEqual(session.roster.find(id).orElseThrow().role(), Role.CIVILIAN, "The resident starts as a civilian");
                    test.assertValueEqual(BadgePresentation.display(resident).rank(), Rank.COPPER, "The Copper badge is visible immediately");
                    test.assertTrue(Wanderers.careerPending(resident) && Wanderers.selectedCareer(resident) == null
                                    && session.settlements.hasAssignedHome(resident)
                                    && resident.getBrain().getMemory(MemoryModuleType.HOME).orElseThrow().pos().equals(bed),
                            "The recruit begins without a career and keeps an exclusive home at the head of the selected bed");
                    player.getInventory().setItem(2, new ItemStack(Items.EMERALD, 10));
                    try {
                        recruitment.recruitExistingCivilian(player, ticket, bed);
                        throw test.assertionException("The same arrival was paid twice");
                    } catch (IllegalStateException rejected) {
                        test.assertValueEqual(player.getInventory().countItem(Items.EMERALD), 11, "Replay never charges again");
                    }
                }).thenSucceed();
    }

    private static void markVillageStart(GameTestHelper test, BlockPos source) {
        var level = test.getLevel();
        var village = level.registryAccess().lookupOrThrow(Registries.STRUCTURE)
                .getOrThrow(ResourceKey.create(Registries.STRUCTURE, Identifier.withDefaultNamespace("village_plains"))).value();
        var chunkPos = ChunkPos.containing(source);
        var chunk = level.getChunkSource().getChunkNow(chunkPos.x(), chunkPos.z());
        if (chunk == null) throw test.assertionException("The native village source chunk must be loaded");
        var starts = new HashMap<>(chunk.getAllStarts());
        var references = new HashMap<>(chunk.getAllReferences());
        references.computeIfPresent(village, (type, record) -> new LongOpenHashSet(record));
        chunk.setStartForStructure(village,
                new StructureStart(village, chunkPos, 0, new PiecesContainer(List.of(new BuriedTreasurePiece(source)))));
        chunk.addReferenceForStructure(village, chunkPos.pack());
        test.runBeforeTestEnd(() -> {
            chunk.setAllStarts(starts);
            chunk.setAllReferences(references);
        });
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
