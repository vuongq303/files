package dev.kingdomsofmc.fabric;

import com.mojang.logging.LogUtils;
import dev.kingdomsofmc.fabric.castle.Castles;
import dev.kingdomsofmc.fabric.badge.BadgePresentation;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads;
import dev.kingdomsofmc.fabric.territory.TerritoryService;
import dev.kingdomsofmc.fabric.territory.gate.GateService;
import dev.kingdomsofmc.fabric.territory.gate.GateKit;
import dev.kingdomsofmc.fabric.territory.defense.BorderDefense;
import dev.kingdomsofmc.fabric.medieval.world.BuilderScaffolding;
import dev.kingdomsofmc.fabric.medieval.world.KingdomMine;
import dev.kingdomsofmc.fabric.recruitment.RecruitmentService;
import dev.kingdomsofmc.fabric.territory.protection.TerritoryProtection;
import dev.kingdomsofmc.fabric.wanderer.Wanderers;
import dev.kingdomsofmc.fabric.items.ItemRules;
import dev.kingdomsofmc.fabric.items.NaturalKingdomLoot;
import dev.kingdomsofmc.fabric.medieval.golem.GolemController;
import dev.kingdomsofmc.fabric.medieval.golem.GolemSupport;
import dev.kingdomsofmc.fabric.medieval.world.MedievalVillageWorld;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.undead.UndeadEquipment;
import dev.kingdomsofmc.fabric.undead.ZombieTactics;
import dev.kingdomsofmc.fabric.villager.ProfessionActions;
import dev.kingdomsofmc.fabric.villager.VillagerPresentation;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.LivingEntity;
import org.slf4j.Logger;

import java.io.IOException;

public final class KingdomsMod implements ModInitializer {
    static final Logger LOGGER = LogUtils.getLogger();
    private static volatile Session session;

    static Session active(MinecraftServer server) {
        return session != null && session.server == server ? session : null;
    }

    public static TerritoryService territories(MinecraftServer server) {
        var running = active(server);
        return running == null ? null : running.territories;
    }

    public static BlueprintConstruction blueprints(MinecraftServer server) {
        var running = active(server);
        return running == null ? null : running.blueprints;
    }

    public static RealmWarehouse warehouse(MinecraftServer server) {
        var running = active(server);
        return running == null ? null : running.warehouse;
    }

    public static RealmProgression progression(MinecraftServer server) {
        var running = active(server);
        return running == null ? null : running.progression;
    }

    public static Wanderers wanderers(MinecraftServer server) {
        var running = active(server);
        return running == null ? null : running.wanderers;
    }

    public static boolean rescueMiner(ServerLevel level, Villager miner, BlueprintConstruction.Worksite site,
                                      BlockPos safe, long now) {
        var running = active(level.getServer());
        return running != null && running.blueprints.rescueMiner(level, miner, site, safe);
    }

    public static boolean managesCivilianShelter(Villager villager) {
        if (!(villager.level() instanceof ServerLevel level)) return false;
        var running = active(level.getServer());
        return running != null && running.settlements.managesCivilianShelter(villager);
    }

    public static boolean protectsExistingCity(ServerLevel level, BlockPos center) {
        var running = active(level.getServer());
        return running != null && running.settlements.protectsExistingCity(level, center);
    }

    @Override
    public void onInitialize() {
        Settings.load(FabricLoader.getInstance().getConfigDir().resolve("kingdomsofmc.json"));
        NaturalKingdomLoot.register();
        KingdomMine.register();
        BuilderScaffolding.register();
        BuilderRescue.register();
        ManagementPayloads.registerTypes();
        ManagementService.initialize();
        FoundingTerrain.initialize();
        IronChains.initialize();
        CommandStick.register();
        BadgePresentation.initialize();
        ProfessionActions.initialize();
        Wanderers.register();
        GateService.install(server -> active(server) == null ? null : active(server).gates);
        GateKit.register();
        ZombieTactics.register(() -> Settings.current().zombieTactics());
        BorderDefense.install(server -> active(server) == null ? null : active(server).defense);
        TerritoryProtection.register(KingdomsMod::territories, (level, attacker, victim) -> {
            var running = active(level.getServer());
            if (running != null) {
                running.territories.at(level, victim.blockPosition())
                        .filter(land -> running.territories.belongsTo(victim, land))
                        .ifPresent(land -> {
                            running.defense.onAttackAttempt(level, attacker, victim);
                            running.gates.onHostileAttack(level, attacker, victim);
                        });
            }
        }, () -> Settings.current().preventNaturalHostileSpawns());
        Castles.registerWorldgen(() -> Settings.current().castles());
        MedievalVillageWorld.register();
        VillageDefense.register(this::trainedRole, (villager, assignment) -> {
            if (!(villager.level() instanceof ServerLevel level)) return null;
            var running = active(level.getServer());
            return running == null ? null : running.settlements.generatedPatrol(villager, assignment);
        });
        GolemController.register(() -> Settings.current().golems(), server ->
                session != null && session.server == server ? session.settlements : GolemSupport.NONE);

        CommandRegistrationCallback.EVENT.register((dispatcher, context, environment) -> {
            KingdomCommands.register(dispatcher, () -> session);
            MedievalCommands.register(dispatcher, () -> session);
        });
        ServerLifecycleEvents.SERVER_STARTING.register(server -> ItemRules.activate());
        ServerLifecycleEvents.SERVER_STARTED.register(this::start);
        ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server, resources, succeeded) -> {
            if (succeeded) server.execute(() -> {
                var running = active(server);
                if (running != null) running.warehouse.invalidateBlueprintGroups();
            });
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(this::stop);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> ItemRules.deactivate());
        ServerTickEvents.END_SERVER_TICK.register(server -> {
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
                session.gates.onLoad(entity, level);
                session.defense.onLoad(entity, level);
                if (entity instanceof Villager villager) {
                    session.wanderers.onLoad(villager);
                    session.campaigns.onLoad(villager);
                }
                if (entity instanceof LivingEntity living) session.loadBadge(living);
            }
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (session != null && session.server == level.getServer()) {
                session.settlements.onUnload(entity, level);
                session.gates.onUnload(entity, level);
                session.defense.onUnload(entity, level);
                if (entity instanceof Villager villager) session.wanderers.onUnload(villager);
                if (entity instanceof LivingEntity living) session.unloadBadge(living);
            }
        });
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamage, damageTaken, blocked) -> {
            if (!blocked && damageTaken > 0 && session != null
                    && entity.level() instanceof ServerLevel level && session.server == level.getServer()) {
                session.defense.onDamage(entity, source);
                if (Settings.current().war()) session.settlements.onDamage(entity, source);
            }
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, damageSource) -> {
            if (session != null && entity.level() instanceof ServerLevel level && session.server == level.getServer()) {
                session.campaigns.onMonarchKilled(entity, damageSource);
                session.settlements.onDeath(entity);
                session.gates.onDeath(entity);
                session.campaigns.onDeath(entity);
                if (entity instanceof Villager villager) session.wanderers.onDeath(villager);
                session.queueDeath(entity);
            }
        });
    }

    private void start(MinecraftServer server) {
        try {
            session = new Session(server);
            session.settlements.discoverLoaded();
            session.gates.discoverLoaded();
            session.defense.discoverLoaded();
            session.wanderers.discoverLoaded();
            for (var level : server.getAllLevels()) {
                for (var entity : level.getAllEntities()) {
                    if (entity instanceof LivingEntity living) session.loadBadge(living);
                    if (entity instanceof Villager npc) {
                        session.settlements.trackCivilian(npc);
                        session.campaigns.onLoad(npc);
                    }
                }
            }
            LOGGER.info("Kingdoms of Minecraft world data loaded");
        } catch (IOException | IllegalArgumentException ex) {
            LOGGER.error("Kingdom data could not be loaded safely. Restore a known-good backup under world/kingdomsofmc before restarting.", ex);
            server.halt(false);
        }
    }

    private VillageDefense.Role trainedRole(Villager villager) {
        if (session == null || !(villager.level() instanceof ServerLevel level) || session.server != level.getServer()
                || villager.isBaby() || !Settings.current().army()) {
            return null;
        }
        return session.roster.find(villager.getUUID()).map(profile -> RecruitmentService.combatRole(profile.role())).orElse(null);
    }

    private void stop(MinecraftServer server) {
        if (session != null && session.server == server) {
            session.close();
            session = null;
        }
    }
}
