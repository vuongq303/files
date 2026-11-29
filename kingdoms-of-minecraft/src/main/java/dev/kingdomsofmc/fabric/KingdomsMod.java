package dev.kingdomsofmc.fabric;

import com.mojang.logging.LogUtils;
import dev.kingdomsofmc.fabric.castle.Castles;
import dev.kingdomsofmc.fabric.items.ItemRules;
import dev.kingdomsofmc.fabric.undead.UndeadEquipment;
import dev.kingdomsofmc.simulation.NpcRoster;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.villager.Villager;
import org.slf4j.Logger;

import java.io.IOException;

public final class KingdomsMod implements ModInitializer {
    static final Logger LOGGER = LogUtils.getLogger();
    private Session session;

    @Override
    public void onInitialize() {
        Settings.load(FabricLoader.getInstance().getConfigDir().resolve("kingdomsofmc.json"));
        Castles.registerWorldgen(() -> Settings.current().castles());

        CommandRegistrationCallback.EVENT.register((dispatcher, context, environment) ->
                KingdomCommands.register(dispatcher, () -> session));
        ServerLifecycleEvents.SERVER_STARTING.register(server -> ItemRules.activate());
        ServerLifecycleEvents.SERVER_STARTED.register(this::start);
        ServerLifecycleEvents.SERVER_STOPPING.register(this::stop);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            UndeadEquipment.clear(server);
            ItemRules.deactivate();
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            UndeadEquipment.tick(server);
            if (session != null && session.server == server) {
                session.tick();
            }
        });

        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            UndeadEquipment.onLoad(entity, level);
            Castles.guardLoaded(entity);
            if (entity instanceof Villager villager && !villager.hasCustomName()) {
                String name = session == null
                        ? NpcRoster.defaultName(villager.getUUID())
                        : session.roster.find(villager.getUUID()).map(NpcRoster.Profile::name)
                                .orElseGet(() -> NpcRoster.defaultName(villager.getUUID()));
                villager.setCustomName(Component.literal(name));
            }
        });
        ServerEntityEvents.ENTITY_UNLOAD.register(UndeadEquipment::onUnload);
        ServerEntityEvents.EQUIPMENT_CHANGE.register(UndeadEquipment::onEquipmentChange);
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, damageSource) -> {
            if (session != null && entity.level() instanceof ServerLevel level && session.server == level.getServer()) {
                session.queueDeath(entity);
            }
        });
    }

    private void start(MinecraftServer server) {
        try {
            session = new Session(server);
            LOGGER.info("Kingdoms of Minecraft world data loaded");
        } catch (IOException | IllegalArgumentException ex) {
            LOGGER.error("Kingdom commands have been disabled. Inspect world/kingdomsofmc and restore a known-good backup.", ex);
        }
    }

    private void stop(MinecraftServer server) {
        if (session != null && session.server == server) {
            session.close();
            session = null;
        }
    }
}
