package dev.kingdomsofmc.fabric;

import com.mojang.authlib.GameProfile;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.simulation.NpcRoster;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class MilitaryImpactSmoke {
    private static final Set<SoundEvent> METALLIC = Set.of(SoundEvents.ANVIL_HIT, SoundEvents.SHIELD_BLOCK.value(),
            SoundEvents.IRON_GOLEM_HURT, SoundEvents.ARMOR_EQUIP_IRON.value());

    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void actualHurtReplacesMilitaryVoiceOnly(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        var audience = listen(test);
        var civilian = villager(test, new BlockPos(5, 1, 5));
        var royal = villager(test, new BlockPos(6, 1, 5));
        VillageDefense.assignGuard(royal, UUID.randomUUID(), VillageDefense.Role.ROYAL_GUARD, royal.blockPosition(), List.of());
        var soldier = villager(test, new BlockPos(7, 1, 5));
        TestManagement.createLegacy(audience.player(), "Audio" + audience.player().getUUID().toString().substring(0, 8));
        TestManagement.recruit(audience.player(), soldier);
        session.roster.commission(soldier.getUUID(), NpcRoster.Role.INFANTRY);
        audience.drain();
        damage(test, civilian);
        test.assertValueEqual(audience.drain().stream().map(packet -> packet.getSound().value()).toList(),
                List.of(SoundEvents.VILLAGER_HURT), "A civilian sends exactly its original hurt sound");
        damage(test, royal);
        test.assertTrue(royal.hurtTime > 0, "The royal guard still receives its actual vanilla hurt animation");
        checkMetal(test, audience.drain(), "Generated royal guard");
        test.runAfterDelay(5, () -> {
            try {
                audience.drain();
                damage(test, soldier);
                checkMetal(test, audience.drain(), "Player-trained soldier without a city assignment");
            } finally {
                civilian.discard();
                royal.discard();
                soldier.discard();
                session.roster.remove(soldier.getUUID());
                session.kingdoms.disband(audience.player().getUUID());
                audience.close();
            }
            test.succeed();
        });
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", setupTicks = 12)
    public void simultaneousCrowdHitsUseOneLocalImpact(GameTestHelper test) {
        var audience = listen(test);
        var soldiers = new ArrayList<Villager>();
        var center = new BlockPos(5, 1, 5);
        UUID unit = UUID.randomUUID();
        for (int index = 0; index < 80; index++) {
            var soldier = villager(test, center);
            VillageDefense.assignGuard(soldier, unit, VillageDefense.Role.INFANTRY, soldier.blockPosition(), List.of());
            soldiers.add(soldier);
        }
        audience.drain();
        for (Villager soldier : soldiers) damage(test, soldier);
        checkMetal(test, audience.drain(), "Eighty military villagers hurt in the same village block in one tick");
        soldiers.forEach(Villager::discard);

        var silent = villager(test, center);
        VillageDefense.assignGuard(silent, unit, VillageDefense.Role.ROYAL_GUARD, silent.blockPosition(), List.of());
        silent.setSilent(true);
        test.runAfterDelay(5, () -> {
            try {
                audience.drain();
                damage(test, silent);
                test.assertTrue(audience.drain().isEmpty(), "A silent military villager keeps its native silence");
            } finally {
                silent.discard();
                audience.close();
            }
            test.succeed();
        });
    }

    private static void checkMetal(GameTestHelper test, List<ClientboundSoundPacket> sounds, String scenario) {
        test.assertValueEqual(sounds.size(), 1, scenario + " sends one audible packet");
        var sound = sounds.getFirst();
        test.assertTrue(METALLIC.contains(sound.getSound().value()) && sound.getVolume() == 0.65F
                && sound.getPitch() >= 0.90F && sound.getPitch() <= 1.15F, scenario + " sends a bounded metallic impact");
    }

    private static void damage(GameTestHelper test, Villager villager) {
        var level = test.getLevel();
        float health = villager.getHealth();
        test.assertTrue(villager.hurtServer(level, level.damageSources().generic(), 2) && villager.getHealth() < health,
                "The sound limiter does not limit actual damage");
    }

    private static Villager villager(GameTestHelper test, BlockPos position) {
        var villager = test.spawn(EntityTypes.VILLAGER, position);
        villager.setAge(0);
        villager.setNoAi(true);
        return villager;
    }

    private static ListeningPlayer listen(GameTestHelper test) {
        var level = test.getLevel();
        var server = level.getServer();
        UUID id = UUID.randomUUID();
        var profile = new GameProfile(id, "Sound" + id.toString().substring(0, 8));
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(server, level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        var channel = new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        player.snapTo(Vec3.atBottomCenterOf(test.absolutePos(new BlockPos(5, 1, 7))));
        return new ListeningPlayer(player, channel);
    }

    private record ListeningPlayer(ServerPlayer player, EmbeddedChannel channel) {
        void close() {
            player.level().getServer().getPlayerList().remove(player);
        }

        List<ClientboundSoundPacket> drain() {
            channel.runPendingTasks();
            channel.flushOutbound();
            var sounds = new ArrayList<ClientboundSoundPacket>();
            Object packet;
            while ((packet = channel.readOutbound()) != null) {
                if (packet instanceof ClientboundSoundPacket sound) sounds.add(sound);
            }
            return sounds;
        }
    }
}
