package dev.kingdomsofmc.forge;

import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;

import java.io.IOException;

@Mod("kingdomsofmc")
public final class KingdomsMod {
    static final Logger LOGGER = LogUtils.getLogger();
    private Session session;

    public KingdomsMod(FMLJavaModLoadingContext context) {
        context.registerConfig(ModConfig.Type.SERVER, Settings.SPEC);
        RegisterCommandsEvent.BUS.addListener(event ->
                KingdomCommands.register(event.getDispatcher(), () -> session));
        ServerStartedEvent.BUS.addListener(this::start);
        ServerStoppingEvent.BUS.addListener(this::stop);
        TickEvent.ServerTickEvent.Post.BUS.addListener(event -> {
            if (session != null && session.server == event.server()) {
                session.tick();
            }
        });
        LivingDeathEvent.BUS.addListener(event -> {
            if (session != null && event.getEntity().level() instanceof ServerLevel level
                    && session.server == level.getServer()) {
                session.queueDeath(event.getEntity());
            }
            return false;
        });
        EntityJoinLevelEvent.BUS.addListener(event -> {
            if (event.getLevel() instanceof ServerLevel && Settings.SPEC.isLoaded()
                    && Settings.ARMED_ZOMBIES.get()
                    && event.getEntity() instanceof Zombie zombie && zombie.getType() == EntityTypes.ZOMBIE) {
                ArmedZombies.ensureWeapon(zombie);
            }
            return false;
        });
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
