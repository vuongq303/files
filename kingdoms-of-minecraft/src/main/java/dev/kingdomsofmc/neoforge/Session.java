package dev.kingdomsofmc.neoforge;

import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.core.Kingdoms.Land;
import dev.kingdomsofmc.simulation.NpcRoster;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class Session {
    private static final int AUTOSAVE_TICKS = 1200;

    final MinecraftServer server;
    final Kingdoms kingdoms;
    final NpcRoster roster;
    final WorldTasks work;
    final ArmyOrders army = new ArmyOrders();
    private final Families families = new Families();
    private final Path storage;
    private final Set<UUID> vietnamese = new HashSet<>();
    private final Set<LivingEntity> pendingDeaths = new HashSet<>();
    private final ExecutorService disk = Executors.newSingleThreadExecutor(Thread.ofPlatform()
            .daemon(true).name("kingdomsofmc-save").factory());
    private CompletableFuture<Void> pendingSave = CompletableFuture.completedFuture(null);
    private long savedRevision;
    private final Set<Zombie> recentlyChecked = new HashSet<>();

    Session(MinecraftServer server) throws IOException {
        this.server = server;
        storage = server.getWorldPath(LevelResource.ROOT).resolve("kingdomsofmc");
        kingdoms = Kingdoms.load(storage.resolve("realms.dat"));
        roster = NpcRoster.load(storage.resolve("citizens.dat"));
        work = WorldTasks.load(storage.resolve("work.dat"));
        savedRevision = kingdoms.revision();
    }

    long time() {
        return server.overworld().getGameTime();
    }

    static Land land(ServerLevel level, BlockPos position) {
        return new Land(level.dimension().identifier().toString(), position.getX() >> 4, position.getZ() >> 4);
    }

    void setVietnamese(UUID player, boolean value) {
        if (value) {
            vietnamese.add(player);
        } else {
            vietnamese.remove(player);
        }
    }

    Component text(ServerPlayer player, String english, String vietnameseText) {
        return Component.literal(vietnamese.contains(player.getUUID()) ? vietnameseText : english);
    }

    void queueDeath(LivingEntity entity) {
        if (entity instanceof Villager && kingdoms.citizenRealm(entity.getUUID()).isPresent()) {
            pendingDeaths.add(entity);
        }
    }

    void tick() {
        flushDeaths();
        long now = time();
        if (now % 20 != 0) {
            return;
        }
        roster.advance(now);
        if (Settings.FAMILIES.get()) {
            families.tick(this, now);
        }
        if (Settings.WORK.get()) {
            work.tick(server, kingdoms, roster, now);
        }
        if (Settings.ARMY.get()) {
            army.tick(this, now);
        }
        if (Settings.ARMED_ZOMBIES.get()) {
            checkNearbyZombies();
        }
        if (now % AUTOSAVE_TICKS == 0 && pendingSave.isDone()) {
            save(false);
        }
    }

    private void flushDeaths() {
        for (LivingEntity npc : pendingDeaths) {
            if (!npc.isAlive()) {
                kingdoms.citizenRealm(npc.getUUID()).ifPresent(realm ->
                        kingdoms.release(realm.owner(), npc.getUUID()));
                roster.remove(npc.getUUID());
            }
        }
        pendingDeaths.clear();
    }

    private void checkNearbyZombies() {
        recentlyChecked.clear();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            for (Zombie zombie : player.level().getEntitiesOfClass(Zombie.class,
                    player.getBoundingBox().inflate(32), entity -> entity.getType() == EntityTypes.ZOMBIE)) {
                if (recentlyChecked.add(zombie)) {
                    ArmedZombies.ensureWeapon(zombie);
                }
                if (recentlyChecked.size() >= 128) {
                    recentlyChecked.clear();
                    return;
                }
            }
        }
        recentlyChecked.clear();
    }

    private void save(boolean force) {
        long revision = kingdoms.revision();
        if (!force && revision == savedRevision && !roster.dirty() && !work.dirty()
                && !pendingSave.isCompletedExceptionally()) {
            return;
        }
        var realmSnapshot = kingdoms.snapshot();
        var rosterSnapshot = roster.takeSnapshot();
        var workSnapshot = work.snapshot();
        work.markClean();
        savedRevision = revision;
        pendingSave = CompletableFuture.runAsync(() -> {
            try {
                realmSnapshot.save(storage.resolve("realms.dat"));
                rosterSnapshot.save(storage.resolve("citizens.dat"));
                workSnapshot.save(storage.resolve("work.dat"));
            } catch (IOException ex) {
                throw new java.io.UncheckedIOException(ex);
            }
        }, disk).whenComplete((ignored, error) -> {
            if (error != null) {
                KingdomsMod.LOGGER.error("Could not save Kingdoms of Minecraft world data", error);
            }
        });
    }

    void close() {
        flushDeaths();
        save(true);
        try {
            pendingSave.join();
        } catch (java.util.concurrent.CompletionException ex) {
            // The completion handler already logged the I/O failure.
        } finally {
            disk.shutdown();
            army.clear();
        }
    }
}
