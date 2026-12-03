package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.core.Kingdoms.Land;
import dev.kingdomsofmc.fabric.castle.Castles;
import dev.kingdomsofmc.fabric.medieval.settlement.SettlementService;
import dev.kingdomsofmc.simulation.NpcRoster;
import dev.kingdomsofmc.fabric.badge.BadgePresentation;
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.fabric.territory.TerritoryService;
import dev.kingdomsofmc.fabric.territory.gate.GateService;
import dev.kingdomsofmc.fabric.territory.defense.BorderDefense;
import dev.kingdomsofmc.fabric.recruitment.RecruitmentService;
import dev.kingdomsofmc.fabric.wanderer.Wanderers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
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
    final BlueprintConstruction blueprints;
    final ArmyOrders army;
    final Castles castles = new Castles();
    final SettlementService settlements;
    final TerritoryService territories;
    final GateService gates;
    final BorderDefense defense;
    final Wanderers wanderers;
    final RecruitmentService recruitment;
    final RealmProgression progression;
    final RealmWarehouse warehouse;
    final Campaigns campaigns;
    final GameplayActions actions;
    final ManagementService management;
    final FoundingTerrain foundingTerrain;
    private final LinkedHashMap<UUID, LivingEntity> badgeCandidates = new LinkedHashMap<>();
    private final Families families = new Families();
    private final Path storage;
    private final Set<LivingEntity> pendingDeaths = new HashSet<>();
    private final ExecutorService disk = Executors.newSingleThreadExecutor(Thread.ofPlatform()
            .daemon(true).name("kingdomsofmc-save").factory());
    private CompletableFuture<Void> pendingSave = CompletableFuture.completedFuture(null);
    private long savedRevision;
    private long savedTerritoryRevision;

    Session(MinecraftServer server) throws IOException {
        this.server = server;
        army = server.overworld().getDataStorage().computeIfAbsent(ArmyOrders.TYPE);
        progression = server.overworld().getDataStorage().computeIfAbsent(RealmProgression.TYPE);
        Path root = server.getWorldPath(LevelResource.ROOT);
        var data = server.overworld().getDataStorage();
        var existingWarehouse = data.get(RealmWarehouse.TYPE);
        if (existingWarehouse == null) {
            Path folder = DimensionType.getStorageFolder(server.overworld().dimension(), root).resolve("data");
            Path file = RealmWarehouse.TYPE.id().withSuffix(".dat").resolveAgainst(folder);
            if (Files.exists(file)) throw new IOException("Could not load warehouse and construction together from " + file);
        }
        warehouse = existingWarehouse == null ? data.computeIfAbsent(RealmWarehouse.TYPE) : existingWarehouse;
        foundingTerrain = server.overworld().getDataStorage().computeIfAbsent(FoundingTerrain.TYPE);
        storage = root.resolve("kingdomsofmc");
        kingdoms = Kingdoms.load(storage.resolve("realms.dat"));
        roster = NpcRoster.load(storage.resolve("citizens.dat"));
        work = WorldTasks.load(storage.resolve("work.dat"));
        blueprints = warehouse.loadConstruction(storage.resolve("blueprints.dat"));
        wanderers = new Wanderers(server, kingdoms, roster);
        settlements = new SettlementService(server, kingdoms, roster);
        territories = TerritoryService.load(storage.resolve("territory.dat"), kingdoms, roster);
        territories.configure(Settings.current().territoryLimits());
        settlements.territories(territories);
        settlements.setOccupationStock(warehouse::canAbsorb, (winner, loser) -> {
            warehouse.absorb(winner, loser);
            blueprints.transferCompleted(this, loser, winner);
            reconcileBuilderLimit(winner);
            if (!kingdoms.hasRealm(loser)) progression.remove(loser);
        });
        settlements.assignedProject(villager -> blueprints.hasAssignment(villager, this));
        territories.setNpcIdentity(settlements::npcIdentity);
        territories.setCombatNpcIdentity(settlements::npcIdentity);
        territories.setNativeArmy(settlements::militaryIds);
        campaigns = new Campaigns(this);
        defense = new BorderDefense(server, territories, () -> Settings.current().defense());
        gates = new GateService(server, kingdoms, roster, territories, settlements, () -> Settings.current().gates());
        settlements.manualFollow(wanderers::hasActiveFollow);
        actions = new GameplayActions(this);
        recruitment = new RecruitmentService(server, kingdoms, roster, wanderers, territories,
                () -> Settings.current().recruiting());
        management = new ManagementService(this);
        wanderers.access(new Wanderers.Access() {
            @Override public UUID employer(ServerPlayer player) {
                return territories.realmOf(player.getUUID())
                        .filter(realm -> territories.mayRealm(player.getUUID(), realm, Permission.RECRUIT)).orElse(null);
            }
            @Override public boolean workerEligible(UUID owner, Villager actor) {
                return territories.badge(actor).filter(badge -> badge.active() && badge.realmId().equals(owner)
                        && badge.rank().isAtLeast(Rank.COPPER)).isPresent();
            }
            @Override public boolean withinWorkHours(Villager actor) {
                return settlements.permitsCivilianWork(actor);
            }
            @Override public boolean ownsWorksite(UUID owner, ServerLevel level, BlockPos pos) {
                return territories.owns(level, pos, owner);
            }
            @Override public boolean registeredBase(UUID owner, GlobalPos base) {
                var level = server.getLevel(base.dimension());
                return level != null && territories.owns(level, base.pos(), owner);
            }
        });
        kingdoms.all().forEach(realm -> wanderers.reconcileBuilderLimit(realm, blueprints::hasBuilderReservation));
        savedRevision = kingdoms.revision();
        savedTerritoryRevision = territories.revision();
    }

    long time() {
        return server.overworld().getGameTime();
    }

    void reconcileBuilderLimit(UUID owner) {
        kingdoms.realm(owner).ifPresent(realm -> wanderers.reconcileBuilderLimit(realm, blueprints::hasBuilderReservation));
    }

    static Land land(ServerLevel level, BlockPos position) {
        return new Land(level.dimension().identifier().toString(), position.getX() >> 4, position.getZ() >> 4);
    }

    void loadBadge(LivingEntity entity) {
        if (entity instanceof ServerPlayer || entity instanceof Villager || entity instanceof IronGolem) {
            badgeCandidates.put(entity.getUUID(), entity);
            BadgePresentation.refresh(entity, territories);
        }
    }

    void unloadBadge(LivingEntity entity) {
        badgeCandidates.remove(entity.getUUID(), entity);
    }

    private void refreshBadges(int phase) {
        int batch = Math.min(badgeCandidates.size(), 64);
        int updates = (phase + 1) * batch / 20 - phase * batch / 20;
        for (int count = updates; count > 0; count--) {
            var entry = badgeCandidates.pollFirstEntry();
            if (!entry.getValue().isRemoved()) {
                BadgePresentation.refresh(entry.getValue(), territories);
                badgeCandidates.putLast(entry.getKey(), entry.getValue());
            }
        }
    }

    void queueDeath(LivingEntity entity) {
        if (entity instanceof Villager && kingdoms.citizenRealm(entity.getUUID()).isPresent()) {
            pendingDeaths.add(entity);
        }
    }

    void tick() {
        flushDeaths();
        long now = time();
        foundingTerrain.tick(this);
        management.tick(now);
        gates.tick(now);
        defense.tick(now);
        settlements.tickCivilians(now);
        wanderers.tick(now);
        int phase = Math.floorMod(now, 20);
        refreshBadges(phase);
        blueprints.tick(this, now);
        warehouse.constructionChanged();
        if (Settings.current().army()) army.tick(this, now);
        if (phase != 0) {
            return;
        }
        territories.tick();
        roster.advance(now);
        settlements.tick(now);
        campaigns.tick(now);
        if (Settings.current().families()) {
            families.tick(this, now);
        }
        castles.tick(server, kingdoms, now, Settings.current().castles() && Settings.current().capture());
        if (now % AUTOSAVE_TICKS == 0 && pendingSave.isDone()) {
            save(false);
        }
    }

    private void flushDeaths() {
        for (LivingEntity npc : pendingDeaths) {
            if (!npc.isAlive()) {
                territories.withdrawDeceasedCitizen(npc.getUUID());
                kingdoms.citizenRealm(npc.getUUID()).ifPresent(realm ->
                        kingdoms.release(realm.owner(), npc.getUUID()));
                roster.remove(npc.getUUID());
            }
        }
        pendingDeaths.clear();
    }

    private void save(boolean force) {
        long revision = kingdoms.revision();
        long territoryRevision = territories.revision();
        if (!force && revision == savedRevision && territoryRevision == savedTerritoryRevision && !roster.dirty() && !work.dirty()
                && !pendingSave.isCompletedExceptionally()) {
            return;
        }
        var realmSnapshot = kingdoms.snapshot();
        var rosterSnapshot = roster.takeSnapshot();
        var workSnapshot = work.snapshot();
        var territorySnapshot = territories.snapshot();
        work.markClean();
        savedRevision = revision;
        savedTerritoryRevision = territoryRevision;
        pendingSave = CompletableFuture.runAsync(() -> {
            try {
                realmSnapshot.save(storage.resolve("realms.dat"));
                rosterSnapshot.save(storage.resolve("citizens.dat"));
                workSnapshot.save(storage.resolve("work.dat"));
                territorySnapshot.save(storage.resolve("territory.dat"));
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
        warehouse.constructionChanged();
        save(true);
        try {
            pendingSave.join();
        } catch (java.util.concurrent.CompletionException ex) {
            // The completion handler already logged the I/O failure.
        } finally {
            disk.shutdown();
        }
    }
}
