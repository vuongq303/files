package dev.kingdomsofmc.fabric;

import com.mojang.logging.LogUtils;
import dev.kingdomsofmc.fabric.castle.Castles;
import dev.kingdomsofmc.fabric.items.ItemRules;
import dev.kingdomsofmc.fabric.medieval.golem.GolemController;
import dev.kingdomsofmc.fabric.medieval.golem.GolemSupport;
import dev.kingdomsofmc.fabric.medieval.world.MedievalVillageWorld;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.undead.UndeadEquipment;
import dev.kingdomsofmc.fabric.villager.VillagerPresentation;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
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
        MedievalVillageWorld.register();
        VillageDefense.register(this::trainedRole);
        GolemController.register(() -> Settings.current().golems(), server ->
                session != null && session.server == server ? session.settlements : GolemSupport.NONE);

        CommandRegistrationCallback.EVENT.register((dispatcher, context, environment) -> {
            KingdomCommands.register(dispatcher, () -> session);
            MedievalCommands.register(dispatcher, () -> session);
        });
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
            if (entity instanceof Villager villager) {
                VillagerPresentation.onLoad(villager);
            }
            if (session != null && session.server == level.getServer()) {
                session.settlements.onLoad(entity, level);
            }
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            UndeadEquipment.onUnload(entity, level);
            if (session != null && session.server == level.getServer()) {
                session.settlements.onUnload(entity, level);
            }
        });
        ServerEntityEvents.EQUIPMENT_CHANGE.register(UndeadEquipment::onEquipmentChange);
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamage, damageTaken, blocked) -> {
            if (!blocked && damageTaken > 0 && Settings.current().war() && session != null
                    && entity.level() instanceof ServerLevel level && session.server == level.getServer()) {
                session.settlements.onDamage(entity, source);
            }
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, damageSource) -> {
            if (session != null && entity.level() instanceof ServerLevel level && session.server == level.getServer()) {
                session.settlements.onDeath(entity);
                session.queueDeath(entity);
            }
        });
    }

    private void start(MinecraftServer server) {
        try {
            session = new Session(server);
            session.settlements.discoverLoaded();
            LOGGER.info("Kingdoms of Minecraft world data loaded");
        } catch (IOException | IllegalArgumentException ex) {
            LOGGER.error("Kingdom commands have been disabled. Inspect world/kingdomsofmc and restore a known-good backup.", ex);
        }
    }

    private VillageDefense.Role trainedRole(Villager villager) {
        if (session == null || !(villager.level() instanceof ServerLevel level) || session.server != level.getServer()
                || villager.isBaby() || !Settings.current().army()) {
            return null;
        }
        return session.roster.find(villager.getUUID()).map(profile -> switch (profile.role()) {
            case GUARD -> VillageDefense.Role.GATE_GUARD;
            case INFANTRY -> VillageDefense.Role.INFANTRY;
            case ARCHER -> VillageDefense.Role.ARCHER;
            default -> null;
        }).orElse(null);
    }

    private void stop(MinecraftServer server) {
        if (session != null && session.server == server) {
            session.close();
            session = null;
        }
    }
}
