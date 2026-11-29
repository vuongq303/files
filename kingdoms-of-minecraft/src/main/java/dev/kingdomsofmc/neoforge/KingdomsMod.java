package dev.kingdomsofmc.neoforge;

import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import java.io.IOException;

@Mod("kingdomsofmc")
public final class KingdomsMod {
    static final Logger LOGGER = LogUtils.getLogger();
    private Session session;

    public KingdomsMod(ModContainer container) {
        container.registerConfig(ModConfig.Type.LOCAL, Settings.SPEC, "kingdomsofmc-server.toml");

        var bus = NeoForge.EVENT_BUS;
        bus.addListener(this::registerCommands);
        bus.addListener(this::start);
        bus.addListener(this::stop);
        bus.addListener(this::tick);
        bus.addListener(EventPriority.LOWEST, this::queueDeath);
        bus.addListener(EventPriority.LOWEST, this::equipZombie);
    }

    private void registerCommands(RegisterCommandsEvent event) {
        KingdomCommands.register(event.getDispatcher(), () -> session);
    }

    private void tick(ServerTickEvent.Post event) {
        if (session != null && session.server == event.getServer()) {
            session.tick();
        }
    }

    private void queueDeath(LivingDeathEvent event) {
        if (session != null && event.getEntity().level() instanceof ServerLevel level
                && session.server == level.getServer()) {
            session.queueDeath(event.getEntity());
        }
    }

    private void equipZombie(EntityJoinLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel && Settings.SPEC.isLoaded()
                && Settings.ARMED_ZOMBIES.get()
                && event.getEntity() instanceof Zombie zombie && zombie.getType() == EntityTypes.ZOMBIE) {
            ArmedZombies.ensureWeapon(zombie);
        }
    }

    private void start(ServerStartedEvent event) {
        try {
            session = new Session(event.getServer());
            LOGGER.info("Kingdoms of Minecraft world data loaded");
        } catch (IOException | IllegalArgumentException ex) {
            LOGGER.error("Kingdom commands have been disabled. Inspect world/kingdomsofmc and restore a known-good backup.", ex);
        }
    }

    private void stop(ServerStoppingEvent event) {
        if (session != null && session.server == event.getServer()) {
            session.close();
            session = null;
        }
    }
}
