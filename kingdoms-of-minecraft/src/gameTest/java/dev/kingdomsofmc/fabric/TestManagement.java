package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.core.Kingdoms.Resource;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.npc.villager.Villager;

public final class TestManagement {
    private TestManagement() { }

    private static Session session(ServerPlayer player) {
        return KingdomsMod.active(player.level().getServer());
    }

    public static void createLegacy(ServerPlayer player, String name) {
        session(player).kingdoms.create(player.getUUID(), name);
    }

    public static void claimLegacy(ServerPlayer player) {
        session(player).kingdoms.claim(player.getUUID(), Session.land(player.level(), player.blockPosition()));
    }

    public static void recruit(ServerPlayer player, Villager villager) {
        var session = session(player);
        session.kingdoms.recruit(player.getUUID(), villager.getUUID());
        session.roster.register(villager.getUUID(), null, !villager.isBaby());
    }

    public static void linkForge(ServerPlayer player, BlockPos position) {
        MedievalCommands.link(session(player), player.createCommandSourceStack().withSuppressedOutput(), position);
    }

    public static void registerGolem(ServerPlayer player, IronGolem golem) {
        session(player).territories.registerAnimal(player.getUUID(), player.getUUID(), golem);
    }

    public static void unregisterGolem(ServerPlayer player, IronGolem golem) {
        session(player).territories.unregisterAnimal(player.getUUID(), player.getUUID(), golem.getUUID());
    }

    public static void depositIron(ServerPlayer player, int amount) {
        session(player).actions.deposit(player, Resource.IRON, amount);
    }

    public static void dissolve(ServerPlayer player) {
        session(player).actions.disband(player);
    }
}
