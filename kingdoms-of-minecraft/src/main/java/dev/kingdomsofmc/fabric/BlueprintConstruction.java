package dev.kingdomsofmc.fabric;

import com.mojang.logging.LogUtils;
import dev.kingdomsofmc.fabric.medieval.world.Blueprint;
import dev.kingdomsofmc.fabric.medieval.world.BlueprintCatalog;
import dev.kingdomsofmc.fabric.medieval.world.BlueprintPlan;
import dev.kingdomsofmc.fabric.medieval.world.BlueprintPlan.Cell;
import dev.kingdomsofmc.fabric.medieval.world.BlueprintPlan.Phase;
import dev.kingdomsofmc.fabric.medieval.world.BlueprintPlan.Plan;
import dev.kingdomsofmc.fabric.medieval.world.BlueprintPlan.Step;
import dev.kingdomsofmc.fabric.medieval.world.BuilderScaffolding;
import dev.kingdomsofmc.fabric.medieval.world.KingdomMine;
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.villager.BuilderFocus;
import dev.kingdomsofmc.fabric.villager.BuilderMotion;
import dev.kingdomsofmc.fabric.villager.ProfessionActions;
import dev.kingdomsofmc.fabric.wanderer.Wanderers;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.Container;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.schedule.Activity;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.ShelfBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/** Server-thread project ledger and physical work for player-selected structure blueprints. */
public final class BlueprintConstruction {
    private static final Logger LOGGER = LogUtils.getLogger();
    public enum Status { ACTIVE, PAUSED, WAITING_MATERIALS, WAITING_BUILDERS, BLOCKED, REPAIRING, COMPLETE, CANCELLED }
    public enum Action { PAUSE, RESUME, CANCEL, REPAIR, DEPOSIT, REFUND }
    public enum WorkStage { MOBILIZING, TRAVELLING, CLEARING, BUILDING }

    public record Quote(Blueprint blueprint, Plan plan, boolean valid, String reasonKey, int grading,
                        Map<Item, Integer> required) {}

    public record View(UUID id, Identifier blueprint, String province, GlobalPos site, Rotation rotation,
                       int completed, int total, Status status, String reasonKey, Map<Item, Integer> missing,
                       List<UUID> builders, int builderLimit, int priority, Map<Item, Integer> stock, Phase phase,
                       WorkStage stage) {
        public BlockPos origin() { return site.pos(); }
    }

    public record Worksite(UUID project, GlobalPos entrance, GlobalPos station) {}

    private record Model(Blueprint blueprint, Plan plan, Map<BlockPos, Integer> stepsByPosition, Map<Block, List<BlockPos>> stations,
                         List<Blueprint.Block> integrity, Map<BlockPos, BlockState> blocks, List<BlockPos> clearance,
                         Set<BlockPos> clearanceCells, boolean underground) {}
    private record Style(Identifier id, String province, Rotation rotation) {}
    private record Candidate(int index, Villager actor) {}
    private record WorkAim(BlockPos position, boolean clearing, int index) {}
    private record Change(Cell cell, BlockPos position, BlockState previous, BlockState placed) {}
    private record ClearingStroke(BlockPos target, BlockState state, long impactAt) {}
    private record PlacementStroke(int index, BlockPos target, long impactAt) {}
    private record PlacementProgress(int placed, boolean blocked) {}
    private record Approach(BlockPos stand, net.minecraft.world.level.pathfinder.Path path) {}
    private enum PlacementResult { WAITING, PLACED, BLOCKED }

    private static final int FORMAT = 7;
    private static final int MAX_SAVED_PROJECTS = 1_000_000;
    private static final int MAX_REALM_ACTIVE = 8;
    private static final int MAX_BUILDERS = Wanderers.MAX_BUILDERS_PER_REALM;
    private static final int PROJECT_BUILDERS = 1;
    private static final int MAX_LEGACY_BUILDERS = 8;
    private static final int WORK_UNITS_PER_MEAL = 24;
    private static final int MAX_PRIORITY = 4;
    private static final Set<String> BARRACKS_DESIGNS = Set.of("barracks", "barracks_wide");
    private static final int MAX_CHECKPOINT = 450_000;
    private static final int MAX_STOCK_ENTRIES = 2_048;
    private static final int MAX_STOCK_PER_ITEM = 450_000;
    private static final int SCAN_WINDOW = 32;
    private static final int ACCESS_WINDOW = 96;
    private static final int TEMPORARY_APPROACH_MARGIN = 24;
    private static final int BLOCKS_PER_TICK = 12;
    private static final int PROJECTS_PER_TICK = 4;
    private static final int SCHEDULE_PROBES_PER_TICK = 32;
    private static final int PROBE_STEPS_PER_TICK = 96;
    private static final int TERRAIN_SAMPLES_PER_PROJECT = 224;
    private static final int TERRAIN_SAMPLES_PER_TICK = 672;
    private static final int TERRAIN_RECHECK_TICKS = 64;
    private static final int CLEAR_WINDUP_TICKS = 7;
    private static final int CLEAR_RECOVERY_TICKS = 24;
    private static final int PLACE_WINDUP_TICKS = 5;
    private static final int ACCESS_STALL_TICKS = 140;
    private static final int LOCAL_WORK_STALL_TICKS = 115;
    private static final int SCAFFOLD_SURVEY_TICKS = 28;
    private static final int ACCESS_RETRY_TICKS = 76;
    private static final int STROKE_LIMIT_TICKS = 24;
    private static final int BUSY_TILE_RETRY_TICKS = 16;
    private static final int MAX_BUSY_TILES = 64;
    private static final double LOCAL_WORK_DISTANCE_SQUARED = 10D * 10D;
    private static final int WORK_REACH = 3;
    private static final int ROUTE_ALTERNATIVES = 12;
    private static final int WORK_TARGET_ALTERNATIVES = 6;
    static final double WORK_REACH_SQUARED = WORK_REACH * WORK_REACH;
    private static final Set<String> CONNECTION_PROPERTIES = Set.of("north", "east", "south", "west", "up", "down",
            "shape", "powered", "open", "occupied", "lit", "slot_0_occupied", "slot_1_occupied", "slot_2_occupied",
            "slot_3_occupied", "slot_4_occupied", "slot_5_occupied", "distance", "bottom", "age", "moisture", "snowy");

    private final Map<UUID, Project> projects = new LinkedHashMap<>();
    private final Map<UUID, Set<Project>> completed = new HashMap<>();
    private final List<Project> schedule = new ArrayList<>();
    private final List<Project> mines = new ArrayList<>();
    private final Set<Project> scaffoldProjects = new LinkedHashSet<>();
    private final Map<UUID, UUID> builderAssignments = new HashMap<>();
    private final Map<UUID, UUID> evacuatingBuilders = new HashMap<>();
    private final Map<UUID, Project> recoveringWorkers = new HashMap<>();
    private final Map<UUID, Set<UUID>> realmBuilders = new HashMap<>();
    private final Map<UUID, Walk> walks = new HashMap<>();
    private final LinkedHashMap<Style, Model> models = new LinkedHashMap<>(32, 0.75F, true);
    private boolean dirty;
    private int cursor;
    private int mineCursor;
    private int terrainSamples;

    private static final class Project {
        final UUID id;
        UUID realm;
        UUID manager;
        final GlobalPos site;
        final Style style;
        final String fingerprint;
        final List<BlueprintSite.Cut> cuts;
        final BitSet completed = new BitSet();
        final BitSet repairs = new BitSet();
        final BitSet clearances = new BitSet();
        final List<UUID> builders = new ArrayList<>();
        final Set<UUID> evacuating = new LinkedHashSet<>();
        final Map<Item, Integer> stock = new HashMap<>();
        Map<Item, List<Item>> stockVariants;
        final Map<UUID, ClearingStroke> clearStrokes = new HashMap<>();
        final Map<UUID, PlacementStroke> placeStrokes = new HashMap<>();
        final LinkedHashMap<BlockPos, Long> busyTiles = new LinkedHashMap<>();
        final LinkedHashMap<BlockPos, Long> delayedAccess = new LinkedHashMap<>();
        final Set<BlockPos> scaffolds = new LinkedHashSet<>();
        final Set<BlockPos> rescueBlocks = new LinkedHashSet<>();
        final Map<UUID, Long> descending = new HashMap<>();
        final BuilderScaffoldAccess access = new BuilderScaffoldAccess();
        final BuilderScaffoldCleanup cleanup = new BuilderScaffoldCleanup();
        final BuilderGapAccess gap = new BuilderGapAccess();
        final BuilderWaterAccess water = new BuilderWaterAccess();
        final BuilderRescue rescue = new BuilderRescue();
        final BuilderTerrainRetreat terrainRetreat = new BuilderTerrainRetreat();
        UndergroundSurvey.Scan terrainScan;
        UndergroundSurvey.Result terrainFailure;
        final Set<BlockPos> terrainImpactPending = new HashSet<>();
        Set<BlockPos> terrainImpactChecked = Set.of();
        long terrainImpactExpires;
        boolean buried;
        boolean terrainChecked;
        long nextTerrainSurvey;
        UUID rescueWorker;
        BlockPos rescueExit;
        BlockPos lastFooting;
        long nextRescueAttempt;
        BlockPos accessTarget;
        WorkAim scaffoldWork;
        WorkAim waterWork;
        BlockPos lastScaffoldTarget;
        long nextScaffoldSurvey;
        long nextLateralEgress;
        boolean clearingScaffolds;
        int grading;
        int foodCredit;
        int priority = 2;
        int inspection = -1;
        int repairTotal;
        int accessCursor;
        int clearanceCursor;
        int scanFirst = -1;
        int scanFrom;
        Phase scanPhase;
        long nextWorkWindow;
        long accessSince = -1;
        long lastPhysicalWork = -1;
        boolean prepaid;
        boolean repairing;
        Status status = Status.ACTIVE;
        WorkStage stage = WorkStage.MOBILIZING;
        String reason;
        long nextUpdate;
        long nextBuilders;
        int displayedMineLevel = -1;
        List<BlockPos> mineRoute;

        Project(UUID id, UUID realm, UUID manager, GlobalPos site, Style style, String fingerprint, List<BlueprintSite.Cut> cuts) {
            this.id = id;
            this.realm = realm;
            this.manager = manager;
            this.site = site;
            this.style = style;
            this.fingerprint = fingerprint;
            this.cuts = new ArrayList<>(cuts);
        }

        boolean running() {
            return status != Status.PAUSED && status != Status.COMPLETE && status != Status.CANCELLED;
        }

        List<Item> variants(Item group) {
            if (stockVariants == null) {
                stockVariants = new HashMap<>();
                for (Item item : stock.keySet().stream().sorted(BuildMaterials.ITEM_ORDER).toList()) {
                    stockVariants.computeIfAbsent(BuildMaterials.group(item), ignored -> new ArrayList<>()).add(item);
                }
            }
            return stockVariants.getOrDefault(group, List.of());
        }
    }

    private record Walk(WorkAim work, BlockPos stand, WalkTarget order, long retryAt, long expiresAt,
                        Vec3 checkedPosition, long movedAt, int node, int attempts) {}

    static final class Admission {
        private final UUID actor;
        private final UUID realm;
        private final GlobalPos site;
        private final Style style;
        private final Quote preliminary;
        private final UndergroundSurvey.Scan terrain;
        private final boolean buried;

        private Admission(ServerPlayer actor, UUID realm, BlockPos origin, Style style, Quote preliminary,
                          UndergroundSurvey.Scan terrain, boolean buried) {
            this.actor = actor.getUUID();
            this.realm = realm;
            this.site = GlobalPos.of(actor.level().dimension(), origin.immutable());
            this.style = style;
            this.preliminary = preliminary;
            this.terrain = terrain;
            this.buried = buried;
        }

        boolean pending() {
            return terrain != null && terrain.result() == null;
        }

        void advance(ServerLevel level, int budget) {
            if (pending() && site.dimension().equals(level.dimension())) terrain.advance(level, budget);
        }

        Quote quote() {
            String reason = pending() ? "underground_scanning" : terrain == null ? null : terrain.result().issue();
            return reason == null ? preliminary : new Quote(preliminary.blueprint(), preliminary.plan(),
                    false, key(reason), preliminary.grading(), preliminary.required());
        }
    }

    Admission review(Session session, ServerPlayer actor, UUID realm, String blueprint, String province,
                     BlockPos origin, Rotation rotation) {
        Style style = style(blueprint, province, rotation);
        Model model = model(style);
        if (model == null) return new Admission(actor, realm, origin, style,
                new Quote(null, null, false, key("invalid_blueprint"), 0, Map.of()), null, false);
        String issue = realmMember(session, actor, realm) ? siteCollision(actor.level(), model.blueprint(), origin) : "realm";
        if (issue != null) return new Admission(actor, realm, origin, style, quote(model, issue, 0), null, false);
        var survey = BlueprintSite.inspect(session, actor, model.blueprint(), origin, rotation, model.blocks(), model.clearanceCells());
        var quote = quote(model, survey.issue(), survey.cuts().size());
        boolean buried = quote.valid() && UndergroundSurvey.buried(actor.level(), model.blueprint(), origin);
        var terrain = quote.valid() && (buried || UndergroundSurvey.applies(model.blueprint()))
                ? UndergroundSurvey.begin(model.blueprint(), origin, Settings.current().undergroundTerrain(), buried) : null;
        return new Admission(actor, realm, origin, style, quote, terrain, buried);
    }

    // GameTests can drive the same safety verdict synchronously. The menu advances reviews on server ticks.
    Quote quote(Session session, ServerPlayer actor, UUID realm, String blueprint, String province,
                BlockPos origin, Rotation rotation, boolean grade) {
        var admission = review(session, actor, realm, blueprint, province, origin, rotation);
        while (admission.pending()) admission.advance(actor.level(), 512);
        return admission.quote();
    }

    private static Quote quote(Model model, String issue, int grading) {
        return new Quote(model.blueprint(), model.plan(), issue == null, issue == null ? null : key(issue),
                grading, model.plan().required());
    }

    UUID start(Session session, ServerPlayer actor, UUID realm, String blueprint, String province,
               BlockPos origin, Rotation rotation, boolean grade) {
        if (!Settings.current().work()) throw new IllegalStateException("kingdomsofmc.panel.work_disabled");
        var admission = review(session, actor, realm, blueprint, province, origin, rotation);
        while (admission.pending()) admission.advance(actor.level(), 512);
        return startReviewed(session, actor, realm, admission);
    }

    UUID startReviewed(Session session, ServerPlayer actor, UUID realm, Admission admission) {
        if (!Settings.current().work()) throw new IllegalStateException("kingdomsofmc.panel.work_disabled");
        if (!actor.getUUID().equals(admission.actor) || !Objects.equals(realm, admission.realm)
                || !actor.level().dimension().equals(admission.site.dimension()) || !realmMember(session, actor, realm)) {
            throw rejected("realm");
        }
        var result = admission.quote();
        if (!result.valid()) throw new IllegalStateException(result.reasonKey());
        Style style = admission.style;
        BlockPos origin = admission.site.pos();
        Model model = model(style);
        if (model == null) throw rejected("invalid_blueprint");
        String overlap = siteCollision(actor.level(), model.blueprint(), origin);
        if (overlap != null) throw rejected(overlap);
        if (activeCount(realm) >= MAX_REALM_ACTIVE) throw rejected("limit");
        var survey = BlueprintSite.inspect(session, actor, model.blueprint(), origin, style.rotation(),
                model.blocks(), model.clearanceCells());
        if (survey.issue() != null) throw rejected(survey.issue());
        ServerLevel level = actor.level();
        if (UndergroundSurvey.buried(level, model.blueprint(), origin) != admission.buried) {
            throw rejected("underground_unstable");
        }
        var project = new Project(UUID.randomUUID(), realm, actor.getUUID(), GlobalPos.of(level.dimension(), origin.immutable()),
                style, model.plan().fingerprint(), survey.cuts());
        project.buried = admission.buried;
        project.terrainChecked = true;
        project.nextTerrainSurvey = session.time() + TERRAIN_RECHECK_TICKS;
        List<Villager> crew = availableCrew(session, level, project);
        Map<Item, Integer> cost = model.plan().required();
        Map<Item, Integer> groupedCost = BuildMaterials.totals(cost);
        if (!session.warehouse.canWorkBlueprint(realm, groupedCost, 0)) throw rejected("payment");
        if (!session.warehouse.canWorkBlueprint(realm, groupedCost, 1)) throw rejected("food");
        boolean initialized = false;
        try {
            var reserve = session.warehouse.reserveBlueprint(realm, cost, paid -> {
                for (Villager worker : crew) {
                    if (!assign(project, worker.getUUID())) throw rejected("builders_busy");
                    project.builders.add(worker.getUUID());
                }
                project.prepaid = true;
                project.stock.putAll(paid);
                projects.put(project.id, project);
                schedule.add(project);
                dispatchToSite(session, level, project, model, crew);
            });
            if (reserve == null) throw rejected("payment");
            initialized = true;
        } finally {
            if (!initialized) {
                release(project, level);
                schedule.remove(project);
                projects.remove(project.id, project);
                scaffoldProjects.remove(project);
            }
        }
        dirty = true;
        return project.id;
    }

    private List<Villager> availableCrew(Session session, ServerLevel level, Project project) {
        var realm = session.kingdoms.realm(project.realm).orElseThrow(() -> rejected("realm"));
        // Resolve the saved citizen IDs on demand. A newly assigned profession is eligible before the
        // loaded-builder index has seen its next civilian update.
        var builders = realm.citizens().stream().filter(id -> session.roster.find(id)
                .map(profile -> profile.role() == Role.BUILDER).orElse(false)).toList();
        if (builders.isEmpty()) throw rejected("no_builders");
        int vacancies = Math.min(PROJECT_BUILDERS, MAX_BUILDERS - realmBuilders.getOrDefault(project.realm, Set.of()).size());
        if (vacancies <= 0 || builders.stream().allMatch(id -> builderAssignments.containsKey(id)
                || recoveringWorkers.containsKey(id))) throw rejected("builders_busy");
        var crew = builders.stream().filter(id -> !builderAssignments.containsKey(id) && !evacuatingBuilders.containsKey(id)
                        && !recoveringWorkers.containsKey(id))
                .map(level::getEntity)
                .filter(Villager.class::isInstance).map(Villager.class::cast)
                .filter(worker -> qualified(session, project, worker) && canMobilizeBuilder(session, level, worker))
                .sorted(Comparator.comparingDouble((Villager worker) -> project.site.pos().distToCenterSqr(worker.position()))
                        .thenComparing(Villager::getUUID))
                .limit(vacancies).toList();
        if (crew.isEmpty()) throw rejected("builders_unavailable");
        return crew;
    }

    public List<View> projects(UUID realm) {
        return projects.values().stream().filter(project -> project.realm.equals(realm)).map(this::view).toList();
    }

    List<View> projectSummaries(UUID realm) {
        return projects.values().stream().filter(project -> project.realm.equals(realm))
                .map(project -> view(project, false)).toList();
    }

    View project(UUID realm, UUID id) {
        Project project = projects.get(id);
        return project != null && project.realm.equals(realm) ? view(project) : null;
    }

    record ProjectProgress(Status status, WorkStage stage, String reason, int percentage, int builders,
                           int builderLimit, int priority) {}

    ProjectProgress projectProgress(UUID realm, UUID id) {
        Project project = projects.get(id);
        if (project == null || !project.realm.equals(realm)) return null;
        if (project.status == Status.COMPLETE || project.status == Status.CANCELLED) {
            return new ProjectProgress(project.status, project.stage, project.reason,
                    project.status == Status.COMPLETE ? 100 : 0, project.builders.size(), PROJECT_BUILDERS, project.priority);
        }
        int total = project.repairTotal;
        int finished = Math.max(0, total - project.repairs.cardinality());
        if (!project.repairing) {
            Model model = verifiedModel(project);
            total = model == null ? 0 : model.plan().steps().size() + project.cuts.size();
            finished = project.grading + project.completed.cardinality();
        }
        int percentage = total == 0 ? 0 : (int) Math.clamp(100L * finished / total, 0L, 100L);
        return new ProjectProgress(project.status, project.stage, project.reason, percentage,
                project.builders.size(), PROJECT_BUILDERS, project.priority);
    }

    void invalidateBlueprintGroups() {
        for (Project project : projects.values()) project.stockVariants = null;
    }

    BlockPos rallyBarracks(Session session, ServerPlayer player, UUID realm) {
        ServerLevel level = player.level();
        BlockPos nearest = null;
        double nearestDistance = Double.POSITIVE_INFINITY;
        for (Project project : completed.getOrDefault(realm, Set.of())) {
            if (!project.site.dimension().equals(level.dimension())
                    || !BARRACKS_DESIGNS.contains(project.style.id().getPath())) continue;

            // Both authored barracks have a paved approach two blocks inside their entrance anchor.
            Direction inward = project.style.rotation().rotate(Direction.NORTH);
            BlockPos floor = project.site.pos().relative(inward, 2);
            BlockPos stand = floor.above();
            double distance = stand.distToCenterSqr(player.position());
            if (distance >= nearestDistance || !level.hasChunkAt(floor)
                    || !session.territories.owns(level, stand, realm)
                    || !level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP)
                    || !level.getBlockState(stand).getCollisionShape(level, stand).isEmpty()
                    || !level.getBlockState(stand.above()).getCollisionShape(level, stand.above()).isEmpty()
                    || !level.getFluidState(stand).isEmpty()) continue;
            nearest = stand;
            nearestDistance = distance;
        }
        return nearest;
    }

    public Worksite worksite(ServerLevel level, UUID realm, Entity worker, Set<String> blueprintIds,
                             Set<Block> workstationTypes) {
        Worksite nearest = null;
        double distance = Double.POSITIVE_INFINITY;
        for (Project project : completed.getOrDefault(realm, Set.of())) {
            if (!blueprintIds.contains(project.style.id().getPath()) || !intact(level, project)) continue;
            BlockPos entrance = project.site.pos().above();
            var model = verifiedModel(project);
            if (model == null) continue;
            if (mine(project)) {
                BlockPos station = absolute(project, KingdomMine.WORKSTATION);
                double candidate = entrance.distToCenterSqr(worker.position());
                if (candidate < distance && supportedStand(level, station)) {
                    distance = candidate;
                    nearest = site(project, entrance, station);
                }
                continue;
            }
            BlockPos stand = authoredStand(project);
            if (stand != null && workstationTypes.isEmpty()) {
                BlockPos station = absolute(project, stand);
                double candidate = station.distToCenterSqr(worker.position());
                if (candidate < distance && supportedStand(level, station)) {
                    distance = candidate;
                    nearest = site(project, entrance, station);
                }
                continue;
            }
            for (Block block : workstationTypes) {
                for (BlockPos offset : model.stations().getOrDefault(block, List.of())) {
                    BlockPos station = project.site.pos().offset(offset);
                    double candidate = station.distToCenterSqr(worker.position());
                    if (candidate < distance && level.hasChunkAt(station) && level.getBlockState(station).is(block)) {
                        distance = candidate;
                        nearest = site(project, entrance, station);
                    }
                }
            }
        }
        return nearest;
    }

    public boolean worksiteActive(ServerLevel level, Worksite site) {
        var project = projects.get(site.project());
        if (project == null || !intact(level, project)) return false;
        var station = site.station().pos();
        if (!level.hasChunkAt(station)) return false;
        if (mine(project)) return supportedStand(level, station);
        BlockPos stand = authoredStand(project);
        if (stand != null && station.equals(absolute(project, stand))) {
            return supportedStand(level, station);
        }
        var model = verifiedModel(project);
        if (model == null) return false;
        var offset = station.subtract(project.site.pos());
        return model.stations().getOrDefault(level.getBlockState(station).getBlock(), List.of()).contains(offset);
    }

    public List<BlockPos> mineOrePositions(Worksite site) {
        var project = projects.get(site.project());
        if (project == null || !mine(project) || project.status != Status.COMPLETE) return List.of();
        return KingdomMine.sampleOffsets().stream().map(offset -> absolute(project, offset)).toList();
    }

    public List<BlockPos> mineRoute(Worksite site) {
        var project = projects.get(site.project());
        if (project == null || !mine(project) || project.status != Status.COMPLETE) return List.of();
        if (project.mineRoute == null) {
            // Each segment stays inside the native villager's 16-block pathfinding range.
            var route = new ArrayList<BlockPos>();
            route.add(absolute(project, KingdomMine.ENTRANCE));
            for (int step = 4; step <= KingdomMine.DEPTH; step += 4) {
                route.add(absolute(project, new BlockPos(0, 1 - step, -step)));
            }
            route.add(absolute(project, KingdomMine.WORKSTATION));
            project.mineRoute = List.copyOf(route);
        }
        return project.mineRoute;
    }

    private static Worksite site(Project project, BlockPos entrance, BlockPos station) {
        return new Worksite(project.id, GlobalPos.of(project.site.dimension(), entrance),
                GlobalPos.of(project.site.dimension(), station));
    }

    private static Rotation inverse(Rotation rotation) {
        return switch (rotation) {
            case CLOCKWISE_90 -> Rotation.COUNTERCLOCKWISE_90;
            case COUNTERCLOCKWISE_90 -> Rotation.CLOCKWISE_90;
            default -> rotation;
        };
    }

    private static BlockPos absolute(Project project, BlockPos offset) {
        return project.site.pos().offset(KingdomMine.rotate(offset, project.style.rotation()));
    }

    private static boolean mine(Project project) {
        return project.style.id().getPath().equals(KingdomMine.ID);
    }

    private static BlockPos authoredStand(Project project) {
        return switch (project.style.id().getPath()) {
            case "barracks" -> new BlockPos(0, 1, -5);
            case "barracks_wide", "warehouse" -> new BlockPos(0, 1, -14);
            case "farm", "market" -> new BlockPos(0, 1, -2);
            default -> null;
        };
    }

    private boolean intact(ServerLevel level, Project project) {
        if (project.status != Status.COMPLETE || !project.site.dimension().equals(level.dimension())) return false;
        var session = KingdomsMod.active(level.getServer());
        if (session != null && !session.territories.owns(level, project.site.pos(), project.realm)) return false;
        var model = verifiedModel(project);
        if (model == null) return false;
        for (var witness : model.integrity()) {
            BlockPos pos = project.site.pos().offset(witness.position());
            if (!level.hasChunkAt(pos) || !matches(level.getBlockState(pos), witness.state())) return false;
        }
        return true;
    }

    private static boolean supportedStand(ServerLevel level, BlockPos stand) {
        return level.hasChunkAt(stand) && level.getBlockState(stand).isAir()
                && level.getBlockState(stand.above()).isAir()
                && level.getBlockState(stand.below()).isFaceSturdy(level, stand.below(), Direction.UP);
    }

    private View view(Project project) {
        return view(project, true);
    }

    private View view(Project project, boolean materials) {
        Model model = verifiedModel(project);
        Plan plan = model == null ? null : model.plan();
        Phase phase = null;
        int total = 0;
        if (plan != null) {
            total = plan.steps().size() + project.cuts.size();
            phase = project.grading < project.cuts.size() && !project.repairing ? Phase.GRADING : phase(project, plan);
        }
        Map<Item, Integer> missing = materials ? payment(project, remaining(project, plan)).outstanding() : Map.of();
        int completed = project.grading + project.completed.cardinality();
        if (project.repairing) {
            total = project.repairTotal;
            completed = Math.max(0, total - project.repairs.cardinality());
        }
        return new View(project.id, project.style.id(), project.style.province(), project.site, project.style.rotation(),
                completed, total, project.status, project.reason, Map.copyOf(missing),
                List.copyOf(project.builders), PROJECT_BUILDERS, project.priority,
                materials ? Map.copyOf(project.stock) : Map.of(), phase,
                project.stage);
    }

    public boolean action(Session session, ServerPlayer actor, UUID realm, UUID id, Action action) {
        Project project = authorized(session, actor, realm, id);
        switch (action) {
            case PAUSE -> {
                if (!project.running()) return false;
                project.status = Status.PAUSED;
                project.reason = "kingdomsofmc.blueprint.reason.manual_pause";
                release(project, session.server.getLevel(project.site.dimension()));
            }
            case RESUME -> {
                if (project.status != Status.PAUSED && project.status != Status.BLOCKED) return false;
                if (project.rescueWorker != null && terrainRetreat(project)) return false;
                project.manager = actor.getUUID();
                project.status = project.repairing ? Status.REPAIRING : Status.ACTIVE;
                project.stage = WorkStage.MOBILIZING;
                project.reason = null;
                project.nextUpdate = 0;
                project.nextBuilders = 0;
                project.accessSince = -1;
                project.lastPhysicalWork = -1;
                project.terrainChecked = false;
                project.terrainScan = null;
                project.terrainImpactPending.clear();
                project.terrainImpactChecked = Set.of();
                project.terrainImpactExpires = 0;
                project.nextTerrainSurvey = 0;
                if (!schedule.contains(project)) schedule.add(project);
            }
            case CANCEL -> {
                if (project.status == Status.CANCELLED || project.status == Status.COMPLETE) return false;
                project.status = project.repairing ? Status.COMPLETE : Status.CANCELLED;
                project.repairing = false;
                project.inspection = -1;
                project.repairTotal = 0;
                project.repairs.clear();
                if (project.rescueWorker == null || !terrainRetreat(project)) project.reason = null;
                release(project, session.server.getLevel(project.site.dimension()));
                if (project.status == Status.COMPLETE) addCompleted(project);
                if (project.prepaid) refundToWarehouse(session, project);
            }
            case REPAIR -> {
                if (project.status != Status.COMPLETE || verifiedModel(project) == null) return false;
                if (activeCount(realm) >= MAX_REALM_ACTIVE) throw rejected("limit");
                project.manager = actor.getUUID();
                project.repairing = true;
                project.inspection = 0;
                project.repairTotal = 0;
                project.repairs.clear();
                project.status = Status.REPAIRING;
                project.stage = WorkStage.MOBILIZING;
                project.reason = null;
                project.nextUpdate = 0;
                project.nextBuilders = 0;
                project.terrainChecked = false;
                project.terrainScan = null;
                project.terrainImpactPending.clear();
                project.terrainImpactChecked = Set.of();
                project.terrainImpactExpires = 0;
                project.nextTerrainSurvey = 0;
                if (!schedule.contains(project)) schedule.add(project);
                removeCompleted(project);
            }
            case DEPOSIT -> {
                if (project.prepaid && !project.repairing) return false;
                if (!project.running() && project.status != Status.PAUSED) return false;
                Model model = verifiedModel(project);
                if (model == null) throw rejected("changed_blueprint");
                return deposit(project, actor, model.plan());
            }
            case REFUND -> {
                if (project.status != Status.CANCELLED && project.status != Status.COMPLETE) return false;
                return project.prepaid ? refundToWarehouse(session, project) : refund(project, actor);
            }
        }
        dirty = true;
        return true;
    }

    public boolean changePriority(Session session, ServerPlayer actor, UUID realm, UUID projectId, int delta) {
        Project project = authorized(session, actor, realm, projectId);
        if (project.status == Status.CANCELLED) return false;
        int priority = Math.clamp((long) project.priority + delta, 0, MAX_PRIORITY);
        if (project.priority == priority) return false;
        project.priority = priority;
        project.nextUpdate = 0;
        dirty = true;
        return true;
    }

    public boolean hasAssignment(Villager villager, Session session) {
        if (recovering(villager)) return true;
        Project descent = projects.get(evacuatingBuilders.get(villager.getUUID()));
        if (descent != null && descent.site.dimension().equals(villager.level().dimension())
                && (descent.cleanup.controls(villager) || BuilderScaffoldCleanup.dependsOnScaffold(villager, descent.scaffolds))) {
            return true;
        }
        Project project = projects.get(builderAssignments.get(villager.getUUID()));
        if (project == null || !project.running() || !project.site.dimension().equals(villager.level().dimension())) return false;
        if (project.access.controlling(villager) || project.cleanup.controls(villager) || project.gap.controls(villager)
                || project.water.controls(villager)) return true;
        return switch (project.status) {
            case ACTIVE, REPAIRING -> true;
            case BLOCKED -> key("builder_access").equals(project.reason) || key("placement").equals(project.reason)
                    || key("entity").equals(project.reason);
            default -> false;
        };
    }

    boolean recovering(Villager worker) {
        Project project = recoveringWorkers.get(worker.getUUID());
        return project != null && project.site.dimension().equals(worker.level().dimension());
    }

    boolean rescueMiner(ServerLevel level, Villager worker, Worksite site, BlockPos safe) {
        if (recovering(worker)) return true;
        if (site == null || safe == null) return false;
        Project project = projects.get(site.project());
        if (project == null || project.status != Status.COMPLETE || !mine(project)
                || !project.site.dimension().equals(level.dimension())) return false;
        return beginRescue(project, worker, safe);
    }

    private int activeCount(UUID realm) {
        int count = 0;
        for (Project project : projects.values()) {
            if (project.realm.equals(realm) && project.status != Status.COMPLETE && project.status != Status.CANCELLED) count++;
        }
        return count;
    }

    public void tick(Session session, long now) {
        boolean enabled = Settings.current().work();
        terrainSamples = TERRAIN_SAMPLES_PER_TICK;
        tickScaffolds(session, now, enabled);
        if (enabled && now % 20 == 0) updateMineDisplays(session);
        if (!session.server.getPlayerList().getPlayers().isEmpty() && !schedule.isEmpty()) {
            int processed = 0;
            int placed = 0;
            int scanned = 0;
            int scheduled = Math.min(schedule.size(), SCHEDULE_PROBES_PER_TICK);
            while (processed < PROJECTS_PER_TICK && placed < BLOCKS_PER_TICK && scanned < scheduled && !schedule.isEmpty()) {
                Project project = schedule.get(cursor);
                scanned++;
                if (!project.running()) {
                    schedule.remove(cursor);
                    if (cursor >= schedule.size()) cursor = 0;
                    continue;
                }
                cursor = (cursor + 1) % schedule.size();
                if (now < project.nextUpdate) continue;
                processed++;
                project.nextUpdate = now + 13 - project.priority * 2L + Math.floorMod(project.id.hashCode(), 3);
                placed += update(session, project, now, BLOCKS_PER_TICK - placed, enabled);
            }
        }
    }

    private void tickScaffolds(Session session, long now, boolean enabled) {
        var reservations = new HashMap<ResourceKey<Level>, Set<BlockPos>>();
        var indexedScaffolds = new HashMap<ResourceKey<Level>, Set<BlockPos>>();
        for (Project project : scaffoldProjects) {
            if (!project.scaffolds.isEmpty()) {
                indexedScaffolds.computeIfAbsent(project.site.dimension(), ignored -> new HashSet<>()).addAll(project.scaffolds);
            }
            Set<BlockPos> held = project.access.protectedPositions(now);
            Set<BlockPos> crossing = project.gap.protectedPositions();
            Set<BlockPos> escaping = project.rescue.protectedPositions();
            if (held.isEmpty() && crossing.isEmpty() && escaping.isEmpty()) continue;
            var reserved = reservations.computeIfAbsent(project.site.dimension(), ignored -> new HashSet<>());
            reserved.addAll(held);
            reserved.addAll(crossing);
            reserved.addAll(escaping);
        }
        var entries = scaffoldProjects.iterator();
        while (entries.hasNext()) {
            Project project = entries.next();
            ServerLevel level = session.server.getLevel(project.site.dimension());
            if (level == null) continue;
            Set<BlockPos> available = indexedScaffolds.getOrDefault(project.site.dimension(), Set.of());
            var workers = java.util.stream.Stream.concat(project.builders.stream(), project.evacuating.stream())
                    .filter(id -> project.id.equals(builderAssignments.getOrDefault(id, project.id)))
                    .map(level::getEntity).filter(Villager.class::isInstance)
                    .map(Villager.class::cast).filter(Entity::isAlive).toList();
            project.descending.entrySet().removeIf(entry -> {
                if (!(level.getEntity(entry.getKey()) instanceof Villager worker)) return true;
                if (project.cleanup.controls(worker)) return false;
                if (!BuilderScaffoldCleanup.dependsOnScaffold(worker, available)) return true;
                if (now - entry.getValue() < ACCESS_STALL_TICKS) return false;
                project.access.standAndWork(worker, available);
                return true;
            });
            boolean finalCleanup = project.clearingScaffolds || project.status == Status.CANCELLED
                    || project.status == Status.COMPLETE;
            boolean operating = enabled && !finalCleanup && project.running()
                    && project.status != Status.WAITING_MATERIALS && project.status != Status.WAITING_BUILDERS;
            List<Villager> ready = operating ? workers.stream().filter(worker -> qualified(session, project, worker)
                    && !project.evacuating.contains(worker.getUUID())
                    && !project.descending.containsKey(worker.getUUID()) && canMobilizeBuilder(session, level, worker)).toList() : List.of();
            if (!project.gap.protectedPositions().isEmpty() && ready.stream().noneMatch(project.gap::controls)) project.gap.stop();
            if (project.water.active() && workers.stream().noneMatch(project.water::controls)) project.water.stop();
            for (Villager worker : workers) {
                if (recovering(worker) || project.gap.controls(worker) || project.access.controlling(worker)
                        || project.cleanup.controls(worker) || project.descending.containsKey(worker.getUUID())) continue;
                if (project.water.controls(worker)) {
                    boolean active = ready.contains(worker) && !finalCleanup ? project.water.tick(level, worker, now)
                            : project.water.recover(level, worker, project.lastFooting, now);
                    if (!active) project.nextUpdate = now;
                } else if (needsWaterExit(worker) && (!usesScaffold(level, worker) || worker.isEyeInFluid(FluidTags.WATER))
                        && qualified(session, project, worker)) {
                    if (project.water.recover(level, worker, project.lastFooting, now)) {
                        stopTravel(worker, walks.remove(worker.getUUID()));
                    }
                }
            }
            for (Villager worker : ready) {
                if (!recovering(worker) && !project.water.controls(worker)) watchFooting(level, project, worker);
                if (!project.gap.controls(worker) || recovering(worker)) continue;
                Model model = verifiedModel(project);
                if (model != null && !project.gap.tick(level, worker, project.scaffolds, available,
                        pos -> supportPosition(session, level, project, model, pos), now, () -> dirty = true)) {
                    project.nextUpdate = now;
                }
            }
            Set<BlockPos> protectedScaffolds = reservations.getOrDefault(project.site.dimension(), Set.of());
            tickRescue(session, level, project, now, protectedScaffolds);
            var cleanupWorkers = workers.stream().filter(worker -> !recovering(worker) && !project.gap.controls(worker)
                    && !project.water.controls(worker)).toList();
            var departing = cleanupWorkers.stream().filter(worker -> !ready.contains(worker)).toList();
            var walking = ready.stream().filter(worker -> !recovering(worker) && !project.gap.controls(worker)
                    && !project.water.controls(worker)).toList();
            project.access.tickMotion(level, walking, project.scaffolds, available);
            if ((!project.scaffolds.isEmpty() || !project.descending.isEmpty())
                    && project.cleanup.tick(level, project.scaffolds, available, cleanupWorkers,
                    ready.isEmpty() ? null : project.accessTarget, protectedScaffolds, now, finalCleanup, departing) > 0) dirty = true;
            if (project.evacuating.removeIf(id -> {
                Entity actor = level.getEntity(id);
                if (!project.scaffolds.isEmpty() && (actor instanceof Villager worker
                        ? BuilderScaffoldCleanup.dependsOnScaffold(worker, project.scaffolds)
                        : actor == null && session.roster.find(id).isPresent())) return false;
                evacuatingBuilders.remove(id, project.id);
                return true;
            })) dirty = true;
            if (project.scaffolds.isEmpty() && project.access.activeWorker() == null && project.rescueWorker == null
                    && project.rescueBlocks.isEmpty() && project.descending.isEmpty() && !project.water.active()
                    && (!project.running() || project.builders.isEmpty())) entries.remove();
        }
    }

    private static boolean needsWaterExit(Villager worker) {
        return worker.isInWater() && (!worker.onGround() || worker.isEyeInFluid(FluidTags.WATER));
    }

    private void watchFooting(ServerLevel level, Project project, Villager worker) {
        BlockPos feet = worker.blockPosition();
        BlockPos previous = project.lastFooting;
        if (worker.isInWater() || project.cleanup.controls(worker)) return;
        boolean climbing = supportedByClimb(level, feet);
        double drop = previous == null ? 0D : previous.getY() - worker.getY();
        if (worker.onGround() && drop <= 3D) {
            BlockPos support = worker.getOnPos();
            var footing = level.getBlockState(support);
            // A stair or slab can support an actor without exposing a full sturdy upper face.
            // A temporary deck cannot be a recovery destination once it has been removed.
            if (!BuilderScaffolding.isScaffold(footing) && !BuilderRescue.isTemporary(footing)
                    && !footing.getCollisionShape(level, support).isEmpty()) {
                project.lastFooting = feet.immutable();
                return;
            }
        }
        if (previous != null && project.accessTarget != null && drop >= 3D && feet.distManhattan(previous) <= 64 && !climbing) {
            beginRescue(project, worker, previous);
        }
    }

    private static boolean supportedByClimb(ServerLevel level, BlockPos feet) {
        var state = level.getBlockState(feet);
        return BuilderScaffolding.isScaffold(state) || state.is(net.minecraft.tags.BlockTags.CLIMBABLE);
    }

    private boolean beginRescue(Project project, Villager worker, BlockPos safe) {
        if (project.rescueWorker != null || recoveringWorkers.containsKey(worker.getUUID())) return false;
        project.rescueWorker = worker.getUUID();
        project.rescueExit = safe.immutable();
        project.nextRescueAttempt = 0;
        recoveringWorkers.put(project.rescueWorker, project);
        scaffoldProjects.add(project);
        stopWork(project, worker.getUUID(), (ServerLevel) worker.level());
        project.gap.stop();
        worker.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
        worker.getNavigation().stop();
        LOGGER.warn("Worker {} entering {} project={} position={} velocity={} safe={}",
                project.rescueWorker, terrainRetreat(project) ? "terrain evacuation" : "pit recovery", project.id,
                worker.position(), worker.getDeltaMovement(), project.rescueExit);
        dirty = true;
        return true;
    }

    private void tickRescue(Session session, ServerLevel level, Project project, long now, Set<BlockPos> protectedScaffolds) {
        UUID id = project.rescueWorker;
        if (id != null && level.getEntity(id) instanceof Villager worker) {
            if (!worker.isAlive() || worker.isRemoved() || worker.isNoAi()) {
                finishRescue(project, worker, now);
            } else if (level.isPositionEntityTicking(worker.blockPosition())) {
                BlockPos feet = worker.blockPosition();
                if (terrainRetreat(project)) {
                    tickTerrainRetreat(session, level, project, worker, now);
                } else if (!project.rescue.controls(worker) && worker.onGround() && !supportedByClimb(level, feet)
                        && (worker.getY() >= project.rescueExit.getY() - 0.5D || atRescueExit(worker, project.rescue.exit()))) {
                    if (project.builders.contains(id)) project.lastFooting = feet.immutable();
                    finishRescue(project, worker, now);
                } else if (project.rescue.controls(worker) || now >= project.nextRescueAttempt) {
                    Model model = verifiedModel(project);
                    if (model != null) {
                        Predicate<BlockPos> allowed = position -> rescuePosition(session, level, project, model, position);
                        if (project.rescue.controls(worker)) {
                            project.rescue.tickMotion(level, worker, project.rescueBlocks, allowed, now, () -> dirty = true);
                        } else {
                            Set<BlockPos> reservedColumns = peerReservedColumns(level, project);
                            if (!project.rescue.tryReach(level, worker, project.rescueExit, project.rescueBlocks,
                                    pos -> !reservedColumns.contains(pos.atY(0)), allowed, now, () -> dirty = true)) {
                                project.nextRescueAttempt = now + 42 + Math.floorMod(id.hashCode(), 11);
                            }
                        }
                    }
                }
            }
        } else if (id != null) {
            project.rescue.stop();
            if (now % 20 == 0 && (session.roster.find(id).isEmpty() || workerInOtherDimension(session, level, id))) {
                finishRescue(project, null, now);
            }
        }
        if (project.rescueWorker == null && !project.rescueBlocks.isEmpty()
                && project.rescue.cleanup(level, project.rescueBlocks, now, protectedScaffolds) > 0) dirty = true;
    }

    private static boolean terrainRetreat(Project project) {
        return project.reason != null && project.reason.startsWith("kingdomsofmc.blueprint.issue.underground_")
                && (project.status == Status.PAUSED || project.status == Status.CANCELLED || project.status == Status.COMPLETE);
    }

    private void tickTerrainRetreat(Session session, ServerLevel level, Project project, Villager worker, long now) {
        if (project.terrainRetreat.arrived(level, worker, project.rescueExit)) {
            finishRescue(project, worker, now);
            return;
        }
        if (worker.isInWater()) {
            project.terrainRetreat.stop(worker);
            if (project.rescue.controls(worker)) project.rescue.stop(worker);
            project.water.recover(level, worker, project.rescueExit, now);
            return;
        }
        if (project.water.controls(worker)) project.water.stop(worker);
        Direction outward = project.style.rotation().rotate(Direction.SOUTH);
        if (!project.rescue.controls(worker) && project.terrainRetreat.walk(level, worker, project.rescueExit, outward, now)) return;
        if (now < project.nextRescueAttempt) return;
        Model model = verifiedModel(project);
        if (model == null) return;
        BlockPos feet = worker.blockPosition();
        int surface = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, feet.getX(), feet.getZ());
        BlockPos climbGoal = feet.atY(Math.max(surface, project.rescueExit.getY()));
        Predicate<BlockPos> allowed = position -> position.getY() <= climbGoal.getY()
                && lateralDistanceSquared(worker, position) <= 81D
                && BlueprintSite.placementIssue(session, level, position) == null
                && freeTemporaryPosition(level, project, model, position);
        if (project.rescue.controls(worker)) {
            project.rescue.tickMotion(level, worker, project.rescueBlocks, allowed, now, () -> dirty = true);
        } else if (worker.getY() < climbGoal.getY() - 1D) {
            var occupied = peerReservedColumns(level, project);
            if (!project.rescue.tryReach(level, worker, climbGoal, project.rescueBlocks,
                    pos -> !occupied.contains(pos.atY(0)), allowed, now, () -> dirty = true)) {
                project.nextRescueAttempt = now + 42;
            }
        }
    }

    private static boolean atRescueExit(Villager worker, BlockPos exit) {
        BlockPos feet = worker.blockPosition();
        return exit != null && feet.getX() == exit.getX() && feet.getZ() == exit.getZ()
                && worker.getY() >= exit.getY() - 0.6D;
    }

    private static boolean workerInOtherDimension(Session session, ServerLevel current, UUID worker) {
        for (ServerLevel level : session.server.getAllLevels()) {
            if (level != current && level.getEntity(worker) != null) return true;
        }
        return false;
    }

    private void finishRescue(Project project, Villager worker, long now) {
        if (worker != null) {
            project.rescue.stop(worker);
            project.terrainRetreat.stop(worker);
            if (terrainRetreat(project)) project.water.stop(worker);
        }
        else project.rescue.stop();
        recoveringWorkers.remove(project.rescueWorker, project);
        project.rescueWorker = null;
        project.rescueExit = null;
        project.nextRescueAttempt = 0;
        project.nextUpdate = now;
        if (terrainRetreat(project) && project.status != Status.PAUSED) project.reason = null;
        dirty = true;
    }

    private void addCompleted(Project project) {
        if (!completed.computeIfAbsent(project.realm, ignored -> new HashSet<>()).add(project)) return;
        if (mine(project)) {
            project.displayedMineLevel = -1;
            mines.add(project);
        }
    }

    private void removeCompleted(Project project) {
        var owned = completed.get(project.realm);
        if (owned != null && owned.remove(project) && owned.isEmpty()) completed.remove(project.realm);
        if (mine(project)) mines.remove(project);
    }

    public void transferCompleted(Session session, UUID loser, UUID winner) {
        if (loser.equals(winner)) return;
        for (Project project : List.copyOf(completed.getOrDefault(loser, Set.of()))) {
            var level = session.server.getLevel(project.site.dimension());
            if (level == null || !session.territories.owns(level, project.site.pos(), winner)) continue;
            removeCompleted(project);
            project.realm = winner;
            project.manager = winner;
            addCompleted(project);
            dirty = true;
        }
    }

    private void updateMineDisplays(Session session) {
        if (mines.isEmpty()) return;
        for (int count = Math.min(8, mines.size()); count > 0; count--) {
            mineCursor %= mines.size();
            Project project = mines.get(mineCursor++);
            int rank = session.progression.level(project.realm);
            if (rank == project.displayedMineLevel) continue;
            var level = session.server.getLevel(project.site.dimension());
            if (level == null || !intact(level, project)) continue;
            var unlocked = RealmProgression.unlocked(rank);
            var offsets = KingdomMine.sampleOffsets();
            for (int i = 0; i < offsets.size(); i++) {
                BlockPos pos = absolute(project, offsets.get(i));
                if (!level.hasChunkAt(pos)) break;
                var current = level.getBlockState(pos);
                if (matches(current, KingdomMine.CASE) || KingdomMine.isSample(current)) {
                    var expected = i < unlocked.size() ? KingdomMine.display(unlocked.get(i).previewBlock()) : KingdomMine.CASE;
                    if (current != expected) level.setBlock(pos, expected, Block.UPDATE_CLIENTS);
                }
                if (i + 1 == offsets.size()) project.displayedMineLevel = rank;
            }
        }
    }

    private int update(Session session, Project project, long now, int budget, boolean enabled) {
        ServerLevel level = session.server.getLevel(project.site.dimension());
        if (!enabled) return suspend(project, level, Status.BLOCKED, "work_disabled");
        if (level == null || !level.hasChunkAt(project.site.pos())) return suspend(project, level, Status.BLOCKED, "unloaded");
        Model model = verifiedModel(project);
        if (model == null) return suspend(project, level, Status.BLOCKED, "changed_blueprint");
        if (!terrainReady(session, level, project, model, now)) return 0;
        if (project.waterWork != null && !pendingWork(project, model, level, project.waterWork)) project.waterWork = null;
        if (project.rescueWorker != null && project.builders.contains(project.rescueWorker)
                && !relieveRecoveringBuilder(session, level, project, now)) {
            if (project.rescue.active()) working(project, WorkStage.TRAVELLING);
            else waitFor(project, Status.BLOCKED, "builder_access");
            return 0;
        }
        var plan = model.plan();
        if (project.inspection >= 0) return inspectRepairs(session, level, project, plan);
        if (project.grading >= project.cuts.size() && phase(project, plan) == null) {
            if (!project.repairing && project.clearanceCursor < model.clearance().size()) {
                return finishClearance(session, level, project, model, now);
            }
            if (project.builders.stream().map(level::getEntity).filter(Villager.class::isInstance).map(Villager.class::cast)
                    .anyMatch(worker -> needsWaterExit(worker) && project.water.controls(worker) && !project.water.safeAtSurface(worker))) {
                project.clearingScaffolds = true;
                working(project, WorkStage.TRAVELLING);
                return 0;
            }
            if (!project.clearingScaffolds) {
                for (UUID id : project.builders) {
                    if (level.getEntity(id) instanceof Villager worker && usesScaffold(level, worker)) beginDescent(project, worker, now);
                }
            }
            if (!project.scaffolds.isEmpty() || !project.rescueBlocks.isEmpty() || !project.descending.isEmpty()) {
                if (!project.clearingScaffolds) {
                    project.clearingScaffolds = true;
                    for (UUID id : project.builders) stopWork(project, id, level);
                    project.access.stop();
                }
                working(project, WorkStage.CLEARING);
                return 0;
            }
            project.clearingScaffolds = false;
            project.repairing = false;
            project.status = Status.COMPLETE;
            project.reason = null;
            release(project, level);
            addCompleted(project);
            if (project.prepaid) refundToWarehouse(session, project);
            dirty = true;
            return 0;
        }
        if (project.status == Status.WAITING_MATERIALS && key("materials").equals(project.reason)
                && !canResumeConstruction(session, level, project, plan)) return 0;
        var workers = builders(session, level, project, now);
        if (workers.isEmpty()) return waitingForBuilders(project, level);
        if (workers.stream().anyMatch(worker -> project.gap.controls(worker) || project.water.traveling(worker))) {
            working(project, WorkStage.TRAVELLING);
            return 0;
        }
        advanceScaffold(level, project, model, workers, now);
        for (Villager worker : workers) {
            var stroke = project.clearStrokes.get(worker.getUUID());
            if (stroke != null && (now - stroke.impactAt() > CLEAR_RECOVERY_TICKS || !level.hasChunkAt(stroke.target())
                    || !BlueprintSite.obstructs(level.getBlockState(stroke.target()),
                    model.blocks().get(stroke.target().subtract(project.site.pos()))))) {
                project.clearStrokes.remove(worker.getUUID());
                BuilderFocus.clear(worker);
                ProfessionActions.stop(worker);
            }
        }
        int placed = project.grading < project.cuts.size() && !project.repairing
                ? grade(session, level, project, model, workers, now, budget)
                : construct(session, level, project, model, workers, now, budget);
        handleTerrainFailure(session, level, project, model, now);
        return placed;
    }

    private boolean terrainReady(Session session, ServerLevel level, Project project, Model model, long now) {
        if (!project.buried && !model.underground()) return true;
        if (now < project.nextTerrainSurvey && project.terrainScan == null) return project.terrainChecked;
        if (terrainSamples > 0) {
            if (project.terrainScan == null) {
                project.terrainScan = UndergroundSurvey.beginRuntime(model.blueprint(), project.site.pos(),
                        Settings.current().undergroundTerrain(), project.buried);
            }
            terrainSamples -= project.terrainScan.advance(level, Math.min(terrainSamples, TERRAIN_SAMPLES_PER_PROJECT));
            UndergroundSurvey.Result result = project.terrainScan.result();
            if (result != null) {
                project.terrainScan = null;
                if (result.issue() != null) {
                    project.terrainFailure = result;
                    handleTerrainFailure(session, level, project, model, now);
                    return false;
                }
                project.terrainChecked = true;
                project.nextTerrainSurvey = now + TERRAIN_RECHECK_TICKS;
                if (!project.terrainImpactPending.isEmpty()) {
                    project.terrainImpactChecked = Set.copyOf(project.terrainImpactPending);
                    project.terrainImpactPending.clear();
                    project.terrainImpactExpires = now + TERRAIN_RECHECK_TICKS;
                }
                return true;
            }
        }
        if (!project.terrainChecked) {
            waitFor(project, Status.BLOCKED, "underground_scanning");
            project.nextUpdate = Math.min(project.nextUpdate, now + 1);
        }
        return project.terrainChecked;
    }

    private void handleTerrainFailure(Session session, ServerLevel level, Project project, Model model, long now) {
        var failure = project.terrainFailure;
        if (failure == null) return;
        project.terrainFailure = null;
        project.terrainScan = null;
        project.terrainChecked = false;
        project.terrainImpactChecked = Set.of();
        project.terrainImpactExpires = 0;
        project.nextTerrainSurvey = now + 20;
        if ("underground_scanning".equals(failure.issue())) {
            project.nextTerrainSurvey = now;
            waitFor(project, Status.BLOCKED, failure.issue());
            project.nextUpdate = now + 1;
            return;
        }
        project.terrainImpactPending.clear();
        if ("underground_unloaded".equals(failure.issue())) {
            suspend(project, level, Status.BLOCKED, failure.issue());
            return;
        }

        project.status = Status.PAUSED;
        project.reason = key(failure.issue());
        for (UUID id : project.builders) {
            if (!project.id.equals(builderAssignments.get(id)) || !(level.getEntity(id) instanceof Villager worker)) continue;
            BlockPos goal = terrainExit(project, model);
            if (project.rescueWorker == null) beginRescue(project, worker, goal);
            else if (id.equals(project.rescueWorker)) {
                project.rescue.stop(worker);
                project.rescueExit = goal;
                project.nextRescueAttempt = 0;
            }
        }
        release(project, level);
        var manager = session.server.getPlayerList().getPlayer(project.manager);
        if (manager != null) manager.sendSystemMessage(Component.translatable("kingdomsofmc.blueprint.safety_paused",
                Component.translatable(project.reason)));
        LOGGER.info("Paused underground project {} at {} ({})", project.id, failure.position(), failure.issue());
        dirty = true;
    }

    private static BlockPos terrainExit(Project project, Model model) {
        BlockPos origin = project.site.pos();
        Direction outward = project.style.rotation().rotate(Direction.SOUTH);
        var bounds = model.blueprint().bounds();
        int frontage = switch (outward) {
            case NORTH -> -bounds.minZ();
            case SOUTH -> bounds.maxZ();
            case WEST -> -bounds.minX();
            case EAST -> bounds.maxX();
            default -> 0;
        };
        return origin.relative(outward, Math.max(2, frontage + 2)).above();
    }

    private boolean safeImpact(ServerLevel level, Project project, BlockPos target) {
        if (project.terrainFailure != null && !"underground_scanning".equals(project.terrainFailure.issue())) return false;
        Model model = verifiedModel(project);
        if (model == null || !project.buried && !model.underground()) return true;
        var hazard = UndergroundSurvey.hazardAt(level, model.blueprint(), project.site.pos(), target,
                Settings.current().undergroundTerrain(), project.buried);
        if (hazard == null || hazard.issue() == null) return true;
        if ("underground_scanning".equals(hazard.issue())) {
            if (project.terrainImpactExpires > level.getGameTime() && project.terrainImpactChecked.contains(target)) return true;
            project.terrainImpactPending.add(target.immutable());
        }
        project.terrainFailure = hazard;
        return false;
    }

    private boolean relieveRecoveringBuilder(Session session, ServerLevel level, Project project, long now) {
        if (now < project.nextBuilders) return false;
        project.nextBuilders = now + 40 + Math.floorMod(project.id.hashCode(), 7);
        var alternate = session.settlements.loadedBuilders(project.realm).stream()
                .filter(worker -> qualified(session, project, worker) && canMobilizeBuilder(session, level, worker)
                        && !builderAssignments.containsKey(worker.getUUID()) && !recoveringWorkers.containsKey(worker.getUUID())
                        && !evacuatingBuilders.containsKey(worker.getUUID()))
                .min(Comparator.comparingDouble((Villager worker) -> project.site.pos().distToCenterSqr(worker.position()))
                        .thenComparing(Villager::getUUID)).orElse(null);
        if (alternate == null || !assign(project, alternate.getUUID())) return false;
        release(project, project.rescueWorker, level);
        project.builders.set(0, alternate.getUUID());
        project.accessSince = -1;
        project.lastPhysicalWork = -1;
        project.nextScaffoldSurvey = now;
        dirty = true;
        return true;
    }

    private int waitingForBuilders(Project project, ServerLevel level) {
        if (!project.descending.isEmpty()) {
            if (project.descending.values().stream().allMatch(started -> level.getGameTime() - started >= ACCESS_STALL_TICKS)) {
                return waitFor(project, Status.BLOCKED, "builder_access");
            }
            working(project, WorkStage.TRAVELLING);
            return 0;
        }
        boolean present = project.builders.stream().anyMatch(id -> level.getEntity(id) instanceof Villager worker
                && level.isPositionEntityTicking(worker.blockPosition()));
        return suspend(project, level, Status.WAITING_BUILDERS, present ? "builder_schedule" : "workers");
    }

    private int suspend(Project project, ServerLevel level, Status status, String issue) {
        for (UUID id : project.builders) stopWork(project, id, level);
        project.accessSince = -1;
        project.lastPhysicalWork = -1;
        return waitFor(project, status, issue);
    }

    private static boolean canResumeConstruction(Session session, ServerLevel level, Project project, Plan plan) {
        int first = next(project, 0);
        if (first < 0 || first >= plan.steps().size()) return false;
        Phase phase = plan.steps().get(first).phase();
        int stop = Math.min(first + SCAN_WINDOW, plan.steps().size());
        for (int index = first; index >= 0 && index < stop; index = next(project, index + 1)) {
            var step = plan.steps().get(index);
            if (step.phase() != phase) break;
            if (funded(session, project, step.costs())
                    || eligible(session, level, project, step) == null && matchingStep(level, project, step)) return true;
        }
        return false;
    }

    private int inspectRepairs(Session session, ServerLevel level, Project project, Plan plan) {
        int end = Math.min(project.inspection + PROBE_STEPS_PER_TICK, plan.steps().size());
        for (int index = project.inspection; index < end; index++) {
            for (var cell : plan.steps().get(index).cells()) {
                BlockPos position = project.site.pos().offset(cell.offset());
                String issue = BlueprintSite.placementIssue(session, level, position);
                if (issue != null) {
                    project.inspection = index;
                    dirty = true;
                    return waitFor(project, Status.BLOCKED, issue);
                }
                if (!matchesProject(project, level.getBlockState(position), cell.state())) project.repairs.set(index);
            }
        }
        project.inspection = end == plan.steps().size() ? -1 : end;
        if (project.inspection == -1) project.repairTotal = project.repairs.cardinality();
        project.status = Status.REPAIRING;
        project.reason = null;
        dirty = true;
        return 0;
    }

    private int grade(Session session, ServerLevel level, Project project, Model model, List<Villager> workers,
                      long now, int budget) {
        var used = new ArrayList<Villager>();
        var progress = finishPlacements(session, level, project, model.plan(), workers, used, now, budget);
        int placed = progress.placed();
        int start = workWindow(project, Phase.GRADING, project.grading, project.cuts.size(), SCAN_WINDOW, now);
        start = preferAccessWindow(project, workers, start, project.grading, project.cuts.size());
        int end = Math.min(start + SCAN_WINDOW, project.cuts.size());
        var approaches = new ArrayList<WorkAim>(WORK_TARGET_ALTERNATIVES);
        String issue = progress.blocked() ? "placement" : null;
        for (int index = start; index < end && placed < budget; index++) {
            var cut = project.cuts.get(index);
            BlockPos position = cut.position();
            BlockPos local = position.subtract(project.site.pos());
            BlockState expected = model.blocks().get(local);
            if (expected == null && !model.clearanceCells().contains(local)) {
                return waitFor(project, Status.BLOCKED, "changed_blueprint") + placed;
            }
            String placementIssue = BlueprintSite.placementIssue(session, level, position);
            if (placementIssue != null) {
                issue = placementIssue;
                continue;
            }
            var current = level.getBlockState(position);
            if (BuilderScaffolding.isScaffold(current) && !project.scaffolds.contains(position)) {
                issue = "occupied";
                continue;
            }
            if (!BuilderScaffolding.isScaffold(current) && BlueprintSite.obstructs(current, expected)) {
                if (used.size() == workers.size()) continue;
                if (busyTile(project, position, now)) {
                    issue = "entity";
                    continue;
                }
                Villager worker = clearingWorker(project, workers, used, position, index, now);
                if (worker == null) continue;
                if (!canClearAt(worker, position)) {
                    suggestApproach(approaches, position, true, index);
                    continue;
                }
                if (occupiedForClearing(level, position)) {
                    deferTile(project, position, now);
                    moveCrewOffTile(level, project, workers, used, position, now, true);
                    issue = "entity";
                    continue;
                }
                if (!funded(session, project, Map.of())) {
                    return suspend(project, level, Status.WAITING_MATERIALS, "food") + placed;
                }
                used.add(worker);
                String blocked = clear(session, level, project, worker, position, current, now);
                if (blocked != null) {
                    if (!blocked.isEmpty()) issue = blocked;
                    continue;
                }
            }
            // Finish a reachable cut instead of blocking behind one that needs a route.
            // The persisted cut order keeps the existing cursor consistent after reload.
            Collections.swap(project.cuts, project.grading, index);
            project.grading++;
            placed++;
            dirty = true;
        }
        if (placed == 0 && !approaches.isEmpty() && used.isEmpty() && accessDelayed(project, now)) {
            placed += prepareAccess(session, level, project, model, workers, next(project, 0), budget, approaches.getFirst().position());
            if (placed == 0 && !project.placeStrokes.isEmpty()) return clearanceBlocked(project, "");
        }
        if (placed > 0 || !used.isEmpty() && issue == null) {
            if (!approaches.isEmpty()) moveIdleWorkers(project, level, workers, used, approaches, now);
            working(project, WorkStage.CLEARING);
        }
        else if (!approaches.isEmpty()) travel(project, level, workers, used, approaches, now);
        else if (issue != null) waitFor(project, Status.BLOCKED, issue);
        if (project.grading == project.cuts.size()) {
            // Start the next phase from live footing. Old climb orders can pin the second
            // worker to the previous ceiling while the next stair needs ground navigation.
            Set<BlockPos> shared = sharedScaffolds(level, project, false);
            for (Villager worker : workers) project.access.standAndWork(worker, project.scaffolds, shared);
            project.scaffoldWork = null;
            project.lastScaffoldTarget = null;
            project.nextScaffoldSurvey = 0;
        }
        return placed;
    }

    private static int workWindow(Project project, Phase phase, int first, int total, int size, long now) {
        if (project.scanFirst < 0 || first < project.scanFirst || first > project.scanFrom || phase != project.scanPhase) {
            project.scanPhase = phase;
            project.scanFrom = first;
            project.nextWorkWindow = now + LOCAL_WORK_STALL_TICKS;
        } else if (now >= project.nextWorkWindow) {
            int next = project.scanFrom + size;
            project.scanFrom = next < total ? next : first;
            project.nextWorkWindow = now + 52;
        }
        project.scanFirst = first;
        return project.scanFrom;
    }

    private static boolean busyTile(Project project, BlockPos position, long now) {
        var retry = project.busyTiles.get(position);
        if (retry == null || now < retry) return retry != null;
        project.busyTiles.remove(position);
        return false;
    }

    private static void deferTile(Project project, BlockPos position, long now) {
        project.busyTiles.put(position, now + BUSY_TILE_RETRY_TICKS + Math.floorMod(position.hashCode(), 5));
        if (project.busyTiles.size() > MAX_BUSY_TILES) project.busyTiles.pollFirstEntry();
    }

    private int finishClearance(Session session, ServerLevel level, Project project, Model model, long now) {
        int total = model.clearance().size();
        int start = workWindow(project, null, project.clearanceCursor, total, PROBE_STEPS_PER_TICK, now);
        var workers = builders(session, level, project, now);
        if (workers.stream().anyMatch(worker -> project.gap.controls(worker) || project.water.traveling(worker))) {
            working(project, WorkStage.TRAVELLING);
            return 0;
        }
        advanceScaffold(level, project, model, workers, now);
        start = preferAccessWindow(project, workers, start, project.clearanceCursor, total);
        int end = Math.min(start + PROBE_STEPS_PER_TICK, total);
        var approaches = new ArrayList<WorkAim>(WORK_TARGET_ALTERNATIVES);
        String blocked = null;
        for (int index = project.clearances.nextClearBit(start); index < end; index = project.clearances.nextClearBit(index + 1)) {
            BlockPos position = project.site.pos().offset(model.clearance().get(index));
            String issue = BlueprintSite.placementIssue(session, level, position);
            if (issue != null) {
                blocked = issue;
                continue;
            }
            BlockState current = level.getBlockState(position);
            if (!BlueprintSite.obstructs(current, null) || BuilderScaffolding.isScaffold(current) && project.scaffolds.contains(position)) {
                recordClearance(project, index);
                continue;
            }
            if (BuilderScaffolding.isScaffold(current) || busyTile(project, position, now)) {
                blocked = "occupied";
                continue;
            }
            if (!funded(session, project, Map.of())) return suspend(project, level, Status.WAITING_MATERIALS, "food");
            if (workers.isEmpty()) return waitingForBuilders(project, level);
            Villager worker = clearingWorker(project, workers, List.of(), position, index, now);
            if (worker == null || !canClearAt(worker, position)) {
                suggestApproach(approaches, position, true, index);
                continue;
            }
            if (occupiedForClearing(level, position)) {
                deferTile(project, position, now);
                moveCrewOffTile(level, project, workers, List.of(), position, now, true);
                blocked = "entity";
                continue;
            }
            String result = clear(session, level, project, worker, position, current, now);
            if (result != null) return clearanceBlocked(project, result);
            recordClearance(project, index);
            working(project, WorkStage.CLEARING);
            return 1;
        }
        if (!approaches.isEmpty()) return travel(project, level, workers, List.of(), approaches, now);
        return blocked == null ? 0 : waitFor(project, Status.BLOCKED, blocked);
    }

    private static void recordClearance(Project project, int index) {
        project.clearances.set(index);
        project.clearanceCursor = project.clearances.nextClearBit(project.clearanceCursor);
    }

    private int clearanceBlocked(Project project, String issue) {
        if (issue.isEmpty()) {
            working(project, WorkStage.CLEARING);
            return 0;
        }
        return waitFor(project, Status.BLOCKED, issue);
    }

    private int construct(Session session, ServerLevel level, Project project, Model model, List<Villager> workers, long now, int budget) {
        Plan plan = model.plan();
        int first = next(project, 0);
        Phase phase = plan.steps().get(first).phase();
        int start = workWindow(project, phase, first, plan.steps().size(), SCAN_WINDOW, now);
        if (plan.steps().get(start).phase() != phase) {
            start = first;
            project.scanFrom = first;
        }
        int accessStart = preferAccessWindow(project, workers, start, first, plan.steps().size());
        if (plan.steps().get(accessStart).phase() == phase) start = accessStart;
        int end = Math.min(start + SCAN_WINDOW, plan.steps().size());
        boolean funded = false;
        var approaches = new ArrayList<WorkAim>(WORK_TARGET_ALTERNATIVES);
        boolean clearing = false;
        var used = new ArrayList<Villager>();
        var progress = finishPlacements(session, level, project, plan, workers, used, now, budget);
        int placed = progress.placed();
        String issue = progress.blocked() ? "placement" : null;
        for (int index = next(project, start); index >= 0 && index < end && used.size() < workers.size();
             index = next(project, index + 1)) {
            Step unit = plan.steps().get(index);
            if (unit.phase() != phase) break;
            if (unit.cells().size() > budget - placed) break;
            String blocked = eligible(session, level, project, unit);
            if (blocked != null) {
                issue = blocked;
                continue;
            }
            if (matchingStep(level, project, unit)) {
                completeStep(project, index);
                placed += unit.cells().size();
                continue;
            }
            if (!funded(session, project, unit.costs())) continue;
            funded = true;
            BlockPos at = workTarget(level, project, unit);
            boolean obstructed = false;
            for (var cell : unit.cells()) {
                BlockPos position = project.site.pos().offset(cell.offset());
                BlockState current = level.getBlockState(position);
                if (matchesProject(project, current, cell.state())) continue;
                if (busyTile(project, position, now)) {
                    issue = "entity";
                    obstructed = true;
                    break;
                }
                if (!BlueprintSite.obstructs(current, cell.state())) continue;
                obstructed = true;
                if (occupiedForClearing(level, position)) {
                    deferTile(project, position, now);
                    moveCrewOffTile(level, project, workers, used, position, now, true);
                    issue = "entity";
                } else {
                    Villager clearer = clearingWorker(project, workers, used, position, index, now);
                    if (clearer == null || !canClearAt(clearer, position)) {
                        suggestApproach(approaches, position, true, index);
                        break;
                    }
                    String obstructionIssue = clear(session, level, project, clearer, position, current, now);
                    used.add(clearer);
                    clearing = true;
                    if (obstructionIssue == null) placed++;
                    else if (!obstructionIssue.isEmpty()) issue = obstructionIssue;
                }
                break;
            }
            if (obstructed) continue;
            var worker = placementWorker(project, workers, used, at, index);
            if (worker == null) continue;
            if (!reachableForStep(level, project, worker, unit)) {
                suggestApproach(approaches, at, false, index);
                continue;
            }
            PlacementResult result = apply(session, level, project, unit, new Candidate(index, worker));
            if (result != PlacementResult.BLOCKED) used.add(worker);
            if (result == PlacementResult.PLACED) {
                placed += unit.cells().size();
                if (placed >= budget) break;
            } else if (result == PlacementResult.BLOCKED) {
                issue = "placement";
                for (Cell cell : unit.cells()) {
                    BlockPos position = project.site.pos().offset(cell.offset());
                    if (!matchesProject(project, level.getBlockState(position), cell.state())) {
                        moveCrewOffTile(level, project, workers, used, position, now, false);
                    }
                }
            }
        }
        if (placed == 0 && !approaches.isEmpty() && used.isEmpty() && !project.repairing && accessDelayed(project, now)) {
            placed = prepareAccess(session, level, project, model, workers, first, budget, approaches.getFirst().position());
            if (placed == 0 && !project.placeStrokes.isEmpty()) {
                working(project, WorkStage.BUILDING);
                return 0;
            }
        }
        if (placed > 0 || !used.isEmpty() && issue == null) {
            if (!approaches.isEmpty()) moveIdleWorkers(project, level, workers, used, approaches, now);
            working(project, clearing ? WorkStage.CLEARING : WorkStage.BUILDING);
        } else if (!approaches.isEmpty()) {
            return travel(project, level, workers, used, approaches, now);
        } else if (issue != null) {
            waitFor(project, Status.BLOCKED, issue);
        } else if (!funded && used.isEmpty() && start != first) {
            project.scanFrom = first;
        } else if (!funded && used.isEmpty()) {
            if (!funded(session, project, Map.of())) return suspend(project, level, Status.WAITING_MATERIALS, "food");
            if (project.prepaid && !project.repairing) return suspend(project, level, Status.BLOCKED, "escrow");
            return suspend(project, level, Status.WAITING_MATERIALS, "materials");
        }
        return placed;
    }

    private int prepareAccess(Session session, ServerLevel level, Project project, Model model,
                              List<Villager> workers, int first, int budget, BlockPos target) {
        Plan plan = model.plan();
        if (first < 0 || first >= plan.steps().size()) return 0;
        for (Villager worker : workers) {
            BlockPos feet = worker.blockPosition();
            if (!worker.onGround() && !BuilderScaffoldAccess.onPlatform(worker)) continue;
            var nearby = Direction.Plane.HORIZONTAL.stream().map(side -> feet.below().relative(side))
                    .filter(floor -> floor.distSqr(target) < feet.below().distSqr(target))
                    .sorted(Comparator.comparingDouble(floor -> floor.distSqr(target))).toList();
            for (BlockPos floor : nearby) {
                Integer index = model.stepsByPosition().get(floor.subtract(project.site.pos()));
                if (index == null || project.completed.get(index)) continue;
                BlockState intended = model.blocks().get(floor.subtract(project.site.pos()));
                if (intended == null || !level.hasChunkAt(floor) || !intended.isFaceSturdy(level, floor, Direction.UP)
                        || !BlueprintSite.replaceable(level.getBlockState(floor), intended)) continue;
                Step step = plan.steps().get(index);
                PlacementResult result = placeAccessStep(session, level, project, workers, budget, index, step);
                if (result != PlacementResult.BLOCKED) return result == PlacementResult.PLACED ? step.cells().size() : 0;
            }
        }
        int start = Math.max(first, project.accessCursor);
        int end = Math.min(plan.steps().size(), start + ACCESS_WINDOW);
        project.accessCursor = end == plan.steps().size() ? first : end;
        for (int index = project.completed.nextClearBit(start); index < end; index = project.completed.nextClearBit(index + 1)) {
            Step step = plan.steps().get(index);
            var cell = step.cells().getFirst();
            BlockPos position = project.site.pos().offset(cell.offset());
            if (!(cell.state().getBlock() instanceof StairBlock || cell.state().is(Blocks.SCAFFOLDING)
                    || step.phase() == Phase.FLOORS || mineFloorSupport(level, project, cell, position, target))) continue;
            PlacementResult result = placeAccessStep(session, level, project, workers, budget, index, step);
            if (result == PlacementResult.PLACED) return step.cells().size();
            if (result == PlacementResult.WAITING) return 0;
        }
        return 0;
    }

    private PlacementResult placeAccessStep(Session session, ServerLevel level, Project project, List<Villager> workers,
                                            int budget, int index, Step step) {
        if (step.cells().size() > budget || eligible(session, level, project, step) != null
                || !funded(session, project, step.costs())) return PlacementResult.BLOCKED;
        var worker = placementWorker(project, workers, List.of(), workTarget(level, project, step), index);
        if (worker == null || !reachableForStep(level, project, worker, step)) return PlacementResult.BLOCKED;
        return apply(session, level, project, step, new Candidate(index, worker));
    }

    private static boolean mineFloorSupport(ServerLevel level, Project project, Cell cell, BlockPos position,
                                            BlockPos target) {
        // The paid chamber floor can support the staging needed to reach its ceiling before grading ends.
        return mine(project) && cell.offset().getY() == -KingdomMine.DEPTH
                && Math.abs(target.getX() - position.getX()) <= WORK_REACH
                && Math.abs(target.getZ() - position.getZ()) <= WORK_REACH
                && cell.state().isFaceSturdy(level, position, Direction.UP);
    }

    private PlacementProgress finishPlacements(Session session, ServerLevel level, Project project, Plan plan,
                                               List<Villager> workers, List<Villager> used, long now, int budget) {
        int placed = 0;
        boolean blocked = false;
        for (Villager actor : workers) {
            PlacementStroke stroke = project.placeStrokes.get(actor.getUUID());
            if (stroke == null || used.contains(actor)) continue;
            if (stroke.index() != next(project, stroke.index())) {
                project.placeStrokes.remove(actor.getUUID());
                continue;
            }
            Step step = plan.steps().get(stroke.index());
            if (now - stroke.impactAt() > STROKE_LIMIT_TICKS
                    || eligible(session, level, project, step) != null
                    || !workerAvailableFor(project, actor, stroke.target())
                    || !reachableForStep(level, project, actor, step)) {
                project.placeStrokes.remove(actor.getUUID());
                BuilderFocus.clear(actor);
                ProfessionActions.stop(actor);
                deferTile(project, stroke.target(), now);
                continue;
            }
            used.add(actor);
            if (step.cells().size() > budget - placed || now < stroke.impactAt()) {
                project.nextUpdate = Math.min(project.nextUpdate, Math.max(now + 1, stroke.impactAt()));
                continue;
            }
            PlacementResult result = apply(session, level, project, step, new Candidate(stroke.index(), actor));
            if (result == PlacementResult.PLACED) {
                placed += step.cells().size();
            } else if (result == PlacementResult.BLOCKED) {
                blocked = true;
            }
        }
        return new PlacementProgress(placed, blocked);
    }

    private static Villager placementWorker(Project project, List<Villager> workers, List<Villager> used,
                                            BlockPos target, int index) {
        var available = new ArrayList<Villager>();
        for (Villager actor : workers) {
            if (!workerAvailableFor(project, actor, target)) continue;
            PlacementStroke stroke = project.placeStrokes.get(actor.getUUID());
            if (stroke != null && stroke.index() == index) return used.contains(actor) ? null : actor;
            if (stroke == null && !used.contains(actor) && !project.clearStrokes.containsKey(actor.getUUID())) {
                available.add(actor);
            }
        }
        return workerFor(available, List.of(), target, index);
    }

    private static boolean workerAvailableFor(Project project, Villager actor, BlockPos target) {
        UUID holder = project.access.activeWorker();
        if (project.descending.containsKey(actor.getUUID()) || project.cleanup.controls(actor)) return false;
        if (holder == null) return true;
        boolean reserved = target.equals(project.access.activeDestination());
        return holder.equals(actor.getUUID()) ? reserved && project.access.readyToWork(actor) : !reserved;
    }

    private static int preferAccessWindow(Project project, List<Villager> workers, int start, int first, int end) {
        WorkAim submerged = project.waterWork;
        if (submerged != null && submerged.index() >= first && submerged.index() < end
                && workers.stream().anyMatch(BuilderMotion::aquaticWorking)) {
            // Diving takes longer than a scan window. Reopen the selected unit when the swimmer reaches it.
            return submerged.index();
        }
        WorkAim work = project.scaffoldWork;
        UUID holder = project.access.activeWorker();
        if (work == null || holder == null || work.index() < first || work.index() >= end) return start;
        for (Villager worker : workers) {
            if (holder.equals(worker.getUUID()) && project.access.readyToWork(worker)) {
                return Math.max(first, work.index() - 2);
            }
        }
        return start;
    }

    private static String eligible(Session session, ServerLevel level, Project project, Step unit) {
        for (var cell : unit.cells()) {
            BlockPos pos = project.site.pos().offset(cell.offset());
            String issue = BlueprintSite.placementIssue(session, level, pos);
            if (issue != null) return issue;
            var present = level.getBlockState(pos);
            if (BuilderScaffolding.isScaffold(present) || BuilderRescue.isTemporary(present)) return "occupied";
        }
        return null;
    }

    private String clear(Session session, ServerLevel level, Project project, Villager worker, BlockPos position,
                         BlockState current, long now) {
        if (BuilderScaffolding.isScaffold(current) || BuilderRescue.isTemporary(current)) return "occupied";
        if (current.getDestroySpeed(level, position) < 0) return "unbreakable";
        UUID uuid = worker.getUUID();
        ClearingStroke stroke = project.clearStrokes.get(uuid);
        Item tool = ProfessionActions.builderBreakingItem(current);
        focusOn(project, worker, position);
        if (stroke == null || !position.equals(stroke.target()) || current != stroke.state()
                || now - stroke.impactAt() > CLEAR_RECOVERY_TICKS) {
            long impactAt = Math.max(now, stroke == null ? now : stroke.impactAt()) + CLEAR_WINDUP_TICKS;
            project.clearStrokes.put(uuid, new ClearingStroke(position, current, impactAt));
            project.nextUpdate = Math.min(project.nextUpdate, impactAt);
            ProfessionActions.playBuildStroke(worker, ProfessionActions.Action.BUILD_CLEAR, (int) (impactAt - now), position, tool);
            return "";
        }
        if (now < stroke.impactAt()) return "";
        if (!BuilderFocus.facing(worker, position)) {
            project.nextUpdate = Math.min(project.nextUpdate, now + 1);
            return "";
        }
        if (!safeImpact(level, project, position)) return "";

        var blockEntity = level.getBlockEntity(position);
        if (blockEntity instanceof RandomizableContainer container) container.unpackLootTable(null);
        var recovered = new ArrayList<ItemStack>();
        if (level.getGameRules().get(GameRules.BLOCK_DROPS) || blockEntity instanceof ShulkerBoxBlockEntity) {
            recovered.addAll(Block.getDrops(current, level, position, blockEntity, worker, ItemStack.EMPTY));
        }
        if (blockEntity instanceof Container container && !(blockEntity instanceof ShulkerBoxBlockEntity)) {
            for (int slot = 0; slot < container.getContainerSize(); slot++) {
                ItemStack item = container.getItem(slot);
                if (!item.isEmpty()) recovered.add(item.copy());
            }
        }
        // The loot and container stacks have a single destination. Suppress the vanilla second spill and
        // shape updates that could remove attached blocks outside the authored construction cells.
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS;
        if (!paid(session, project, Map.of(), recovered,
                () -> level.setBlock(position, BlueprintSite.afterExcavation(current), flags))) {
            project.nextUpdate = Math.max(project.nextUpdate, now + 40);
            return "warehouse_full";
        }
        project.clearStrokes.remove(uuid);
        project.lastPhysicalWork = now;
        ProfessionActions.playBuildImpact(worker, ProfessionActions.Action.BUILD_CLEAR, position, tool);
        current.getBlock().spawnDestroyParticles(level, position, current);
        level.gameEvent(GameEvent.BLOCK_DESTROY, position, GameEvent.Context.of(worker, current));
        return null;
    }

    private PlacementResult apply(Session session, ServerLevel level, Project project, Step unit, Candidate candidate) {
        var changed = new ArrayList<Change>();
        UUID worker = candidate.actor().getUUID();
        long now = session.time();
        for (var cell : unit.cells()) {
            var pos = project.site.pos().offset(cell.offset());
            var previous = level.getBlockState(pos);
            if (matchesProject(project, previous, cell.state())) continue;
            boolean busy = busyTile(project, pos, now);
            if (!busy && occupied(level, pos)) {
                deferTile(project, pos, now);
                busy = true;
            }
            if (!replaceable(previous, cell.state()) || busy) {
                if (project.placeStrokes.remove(worker) != null) {
                    BuilderFocus.clear(candidate.actor());
                    ProfessionActions.stop(candidate.actor());
                }
                return PlacementResult.BLOCKED;
            }
            changed.add(new Change(cell, pos, previous, BlueprintSite.placementState(previous, cell.state())));
        }

        if (!changed.isEmpty()) {
            var first = changed.getFirst();
            Item item = BlueprintPlan.placementItem(first.cell().state());
            BlockPos target = first.position();
            focusOn(project, candidate.actor(), target);
            PlacementStroke stroke = project.placeStrokes.get(worker);
            if (stroke == null || stroke.index() != candidate.index() || !target.equals(stroke.target())) {
                long impactAt = now + PLACE_WINDUP_TICKS;
                project.placeStrokes.put(worker, new PlacementStroke(candidate.index(), target, impactAt));
                project.nextUpdate = Math.min(project.nextUpdate, impactAt);
                ProfessionActions.playBuildStroke(candidate.actor(), ProfessionActions.Action.BUILD_PLACE, PLACE_WINDUP_TICKS, target, item);
                return PlacementResult.WAITING;
            }
            if (now < stroke.impactAt()) return PlacementResult.WAITING;
            if (!BuilderFocus.facing(candidate.actor(), target)) {
                project.nextUpdate = Math.min(project.nextUpdate, now + 1);
                return PlacementResult.WAITING;
            }
            boolean safe = true;
            for (Change change : changed) safe = safeImpact(level, project, change.position()) && safe;
            if (!safe) return PlacementResult.WAITING;
            if (!paid(session, project, unit.costs(), () -> stage(level, project, changed))) {
                project.placeStrokes.remove(worker);
                BuilderFocus.clear(candidate.actor());
                ProfessionActions.stop(candidate.actor());
                return PlacementResult.BLOCKED;
            }
        }
        project.placeStrokes.remove(worker);
        for (var change : changed) {
            var cell = change.cell();
            var pos = change.position();
            if (level.getBlockEntity(pos) instanceof ShelfBlockEntity shelf) {
                for (int slot = 0; slot < cell.shelfItems().size(); slot++) {
                    shelf.setItem(slot, new ItemStack(cell.shelfItems().get(slot)));
                }
            }
            level.sendBlockUpdated(pos, change.previous(), level.getBlockState(pos), Block.UPDATE_CLIENTS);
            level.updateNeighborsAt(pos, cell.state().getBlock());
        }
        completeStep(project, candidate.index());
        if (!changed.isEmpty()) {
            var first = changed.getFirst();
            var state = first.cell().state();
            project.lastPhysicalWork = session.time();
            ProfessionActions.playBuildImpact(candidate.actor(), ProfessionActions.Action.BUILD_PLACE,
                    first.position(), BlueprintPlan.placementItem(state));
            var sound = state.getSoundType();
            level.playSound(null, first.position(), sound.getPlaceSound(), SoundSource.BLOCKS,
                    (sound.getVolume() + 1F) / 2F, sound.getPitch() * 0.8F);
        }
        return PlacementResult.PLACED;
    }

    private void completeStep(Project project, int index) {
        project.completed.set(index);
        project.repairs.clear(index);
        dirty = true;
    }

    private static boolean matchingStep(ServerLevel level, Project project, Step unit) {
        for (Cell cell : unit.cells()) {
            if (!matchesProject(project, level.getBlockState(project.site.pos().offset(cell.offset())), cell.state())) return false;
        }
        return true;
    }

    private static boolean stage(ServerLevel level, Project project, List<Change> changed) {
        int applied = 0;
        for (var change : changed) {
            if (!level.setBlock(change.position(), change.placed(), Block.UPDATE_KNOWN_SHAPE)) {
                undo(level, changed, applied);
                return false;
            }
            applied++;
        }
        for (var change : changed) {
            var cell = change.cell();
            var pos = change.position();
            if ((!change.placed().canSurvive(level, pos) && !authoredFarmerLantern(level, project, cell, pos))
                    || !cell.shelfItems().isEmpty() && !(level.getBlockEntity(pos) instanceof ShelfBlockEntity)) {
                undo(level, changed, applied);
                return false;
            }
        }

        return true;
    }

    private static boolean authoredFarmerLantern(ServerLevel level, Project project, BlueprintPlan.Cell cell, BlockPos position) {
        if (!project.style.id().getPath().equals("farmer") || cell.offset().getY() != 6 || !cell.state().is(Blocks.LANTERN)) {
            return false;
        }
        // This existing design places its roof light over a bottom slab. Preserve that authored state.
        BlockState roof = level.getBlockState(position.below());
        return roof.is(Blocks.SPRUCE_SLAB) && roof.getValue(SlabBlock.TYPE) == SlabType.BOTTOM;
    }

    private static void undo(ServerLevel level, List<Change> changed, int applied) {
        for (int index = applied - 1; index >= 0; index--) {
            var change = changed.get(index);
            level.setBlock(change.position(), change.previous(), Block.UPDATE_KNOWN_SHAPE);
        }
    }

    static boolean replaceable(BlockState current, BlockState expected) {
        return BlueprintSite.replaceable(current, expected);
    }

    private static boolean matchesProject(Project project, BlockState current, BlockState expected) {
        return (mine(project) && expected.is(KingdomMine.CASE.getBlock()) && KingdomMine.isSample(current))
                || matches(current, expected);
    }

    static boolean matches(BlockState current, BlockState expected) {
        if (current == expected) return true;
        if (!current.is(expected.getBlock())) return false;
        expected = BlueprintSite.placementState(current, expected);
        for (var prop : expected.getProperties()) {
            if (!CONNECTION_PROPERTIES.contains(prop.getName()) && !Objects.equals(current.getValue(prop), expected.getValue(prop))) {
                return false;
            }
        }
        return true;
    }

    private static boolean occupied(ServerLevel level, BlockPos pos) {
        return occupied(level, new AABB(pos), null);
    }

    private static boolean occupiedForClearing(ServerLevel level, BlockPos pos) {
        return occupied(level, clearanceBody(pos), null);
    }

    static boolean occupied(ServerLevel level, AABB area, Villager except) {
        return level.hasEntities(EntityTypeTest.forClass(LivingEntity.class), area,
                actor -> actor != except && !actor.isSpectator());
    }

    private static AABB clearanceBody(BlockPos target) {
        return new AABB(target).expandTowards(0D, 0.15D, 0D);
    }

    private void moveCrewOffTile(ServerLevel level, Project project, List<Villager> workers, List<Villager> used,
                                 BlockPos position, long now, boolean clearing) {
        AABB tile = clearing ? clearanceBody(position) : new AABB(position);
        for (Villager worker : workers) {
            if (!tile.intersects(worker.getBoundingBox()) || used.contains(worker)
                    || project.access.controlling(worker) || project.cleanup.controls(worker)) continue;
            if (project.clearStrokes.remove(worker.getUUID()) != null) ProfessionActions.stop(worker);
            BuilderFocus.clear(worker);
            walk(level, project, worker, List.of(new WorkAim(position, clearing, -1)), now);
        }
    }

    private List<Villager> builders(Session session, ServerLevel level, Project project, long now) {
        if (now >= project.nextBuilders) {
            project.nextBuilders = now + 40 + Math.floorMod(project.id.hashCode(), 7);
            if (project.builders.removeIf(id -> {
                Entity entity = level.getEntity(id);
                // Loaded entities can disappear for any length of time. The saved roster
                // and realm membership govern job ownership while their chunk is absent.
                boolean eligible = entity == null ? rosterMember(session, project, id)
                        : entity instanceof Villager actor && qualified(session, project, actor);
                if (eligible && assign(project, id)) return false;
                release(project, id, level);
                return true;
            })) dirty = true;
            if (project.builders.size() < PROJECT_BUILDERS
                    && realmBuilders.getOrDefault(project.realm, Set.of()).size() < MAX_BUILDERS) {
                var candidates = session.settlements.loadedBuilders(project.realm).stream()
                        .filter(actor -> qualified(session, project, actor) && canMobilizeBuilder(session, level, actor)
                                && !builderAssignments.containsKey(actor.getUUID())
                                && !evacuatingBuilders.containsKey(actor.getUUID())
                                && !recoveringWorkers.containsKey(actor.getUUID()))
                        .sorted(Comparator.comparingDouble((Villager actor) -> project.site.pos().distToCenterSqr(actor.position()))
                                .thenComparing(Villager::getUUID))
                        .limit(PROJECT_BUILDERS - project.builders.size()).toList();
                for (var actor : candidates) {
                    if (project.builders.size() >= PROJECT_BUILDERS) break;
                    if (!assign(project, actor.getUUID())) break;
                    project.builders.add(actor.getUUID());
                    dirty = true;
                }
            }
        }
        var active = new ArrayList<Villager>();
        for (UUID id : project.builders) {
            if (project.descending.containsKey(id)) continue;
            if (project.id.equals(builderAssignments.get(id)) && level.getEntity(id) instanceof Villager actor
                    && qualified(session, project, actor) && canMobilizeBuilder(session, level, actor)) {
                active.add(actor);
            } else {
                stopWork(project, id, level);
            }
        }
        return active;
    }

    private boolean assign(Project project, UUID id) {
        UUID existing = builderAssignments.get(id);
        if (existing != null) {
            if (!project.id.equals(existing)) return false;
            scaffoldProjects.add(project);
            return true;
        }
        if (evacuatingBuilders.containsKey(id) || recoveringWorkers.getOrDefault(id, project) != project) return false;
        Set<UUID> owned = realmBuilders.computeIfAbsent(project.realm, ignored -> new HashSet<>());
        if (owned.size() >= MAX_BUILDERS) return false;
        owned.add(id);
        builderAssignments.put(id, project.id);
        scaffoldProjects.add(project);
        return true;
    }

    private static boolean qualified(Session session, Project project, Villager actor) {
        return actor.isAlive() && !actor.isBaby() && !actor.isNoAi()
                && session.territories.realmOf(actor).filter(project.realm::equals).isPresent()
                && session.roster.find(actor.getUUID()).map(profile -> profile.role() == Role.BUILDER).orElse(false);
    }

    private static boolean rosterMember(Session session, Project project, UUID id) {
        return session.territories.realmOf(id).filter(project.realm::equals).isPresent()
                && session.roster.find(id).map(profile -> profile.role() == Role.BUILDER).orElse(false);
    }

    static boolean canMobilizeBuilder(Session session, ServerLevel level, Villager actor) {
        var brain = actor.getBrain();
        var order = Wanderers.orders(actor);
        return actor.level() == level && level.isPositionEntityTicking(actor.blockPosition())
                && !actor.isSleeping() && !actor.isPassenger() && !actor.isTrading()
                && (order == null || order.base().isEmpty())
                && !brain.isActive(Activity.RAID) && !brain.isActive(Activity.PRE_RAID)
                && session.settlements.permitsCivilianWork(actor);
    }

    boolean hasBuilderReservation(UUID id) {
        return builderAssignments.containsKey(id);
    }

    private void dispatchToSite(Session session, ServerLevel level, Project project, Model model, List<Villager> crew) {
        BlockPos work = project.cuts.isEmpty()
                ? project.site.pos().offset(model.plan().steps().getFirst().cells().getFirst().offset())
                : project.cuts.getFirst().position();
        boolean clearing = !project.cuts.isEmpty();
        var alreadyThere = crew.stream().filter(worker -> clearing ? canClearAt(worker, work) : inWorkRange(worker, work)).toList();
        if (alreadyThere.size() < crew.size()) {
            travel(project, level, crew, alreadyThere, List.of(new WorkAim(work, clearing, 0)), session.time());
        }
    }

    private static Villager clearingWorker(Project project, List<Villager> workers, List<Villager> used,
                                            BlockPos target, int seed, long now) {
        var available = new ArrayList<Villager>(workers.size());
        for (Villager worker : workers) {
            if (used.contains(worker) || project.placeStrokes.containsKey(worker.getUUID())
                    || !workerAvailableFor(project, worker, target)) continue;
            var stroke = project.clearStrokes.get(worker.getUUID());
            if (stroke != null && now - stroke.impactAt() <= CLEAR_RECOVERY_TICKS) {
                if (stroke.target().equals(target)) return canClearAt(worker, target) ? worker : null;
                if (canClearAt(worker, stroke.target())) continue;
            }
            available.add(worker);
        }
        return workerFor(available, List.of(), target, seed, true);
    }

    private static Villager workerFor(List<Villager> workers, List<Villager> used, BlockPos target, int seed) {
        return workerFor(workers, used, target, seed, false);
    }

    private static Villager workerFor(List<Villager> workers, List<Villager> used, BlockPos target, int seed,
                                      boolean clearing) {
        Villager best = null;
        boolean inReach = false;
        double nearest = Double.POSITIVE_INFINITY;
        for (int offset = 0; offset < workers.size(); offset++) {
            Villager candidate = workers.get((offset + seed) % workers.size());
            if (used.contains(candidate)) continue;
            double distance = target.distToCenterSqr(candidate.getX(), candidate.getY(), candidate.getZ());
            boolean ready = clearing ? canClearAt(candidate, target) : inWorkRange(candidate, target);
            if (ready && !inReach || ready == inReach && distance < nearest) {
                best = candidate;
                nearest = distance;
                inReach = ready;
            }
        }
        return best;
    }

    private static BlockPos workTarget(ServerLevel level, Project project, Step step) {
        for (Cell cell : step.cells()) {
            BlockPos position = project.site.pos().offset(cell.offset());
            if (!matchesProject(project, level.getBlockState(position), cell.state())) return position;
        }
        return project.site.pos().offset(step.cells().getFirst().offset());
    }

    private static boolean reachableForStep(ServerLevel level, Project project, Villager actor, Step step) {
        // A completed outer layer can screen the next authored block's center. Keep the physical
        // stance and impact checks for every changed cell, including the two halves of a door or bed.
        for (Cell cell : step.cells()) {
            BlockPos target = project.site.pos().offset(cell.offset());
            if (!matchesProject(project, level.getBlockState(target), cell.state()) && !inWorkRange(actor, target)) return false;
        }
        return true;
    }

    public static boolean canWorkAt(Villager actor, BlockPos target) {
        return inWorkRange(actor, target) && actor.level().hasChunkAt(target)
                && visible(actor.level(), actor, actor.getEyePosition(), target);
    }

    private static boolean canClearAt(Villager actor, BlockPos target) {
        return canWorkAt(actor, target) && !clearanceBody(target).intersects(actor.getBoundingBox());
    }

    static boolean inWorkRange(Villager actor, BlockPos target) {
        return (actor.onGround() || BuilderScaffoldAccess.onPlatform(actor) || BuilderMotion.aquaticWorking(actor))
                && target.distToCenterSqr(actor.getEyePosition()) <= WORK_REACH_SQUARED
                && !actor.getBoundingBox().intersects(new AABB(target));
    }

    private static boolean visible(net.minecraft.world.level.Level level, Villager actor, Vec3 eye, BlockPos target) {
        var hit = level.clip(new ClipContext(eye, Vec3.atCenterOf(target), ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, actor));
        return hit.getType() == HitResult.Type.MISS || target.equals(hit.getBlockPos());
    }

    private boolean accessDelayed(Project project, long now) {
        return project.accessSince >= 0 && now - project.accessSince >= 25;
    }

    private static void suggestApproach(List<WorkAim> approaches, BlockPos work, boolean clearing, int index) {
        var aim = new WorkAim(work, clearing, index);
        if (approaches.size() < WORK_TARGET_ALTERNATIVES && !approaches.contains(aim)) approaches.add(aim);
    }

    private int travel(Project project, ServerLevel level, List<Villager> workers, List<Villager> used,
                       List<WorkAim> approaches, long now) {
        if (project.access.activeWorker() != null) {
            working(project, WorkStage.TRAVELLING);
            return 0;
        }
        project.accessTarget = approaches.getFirst().position();
        if (project.lastPhysicalWork < 0) project.lastPhysicalWork = now;
        boolean localStall = now - project.lastPhysicalWork >= LOCAL_WORK_STALL_TICKS;
        if (localStall) {
            BlockPos work = approaches.getFirst().position();
            for (Villager worker : workers) {
                UUID id = worker.getUUID();
                if (used.contains(worker) || !usesScaffold(level, worker)
                        || project.descending.containsKey(id)) continue;
                int rise = work.getY() - worker.blockPosition().getY();
                boolean lateral = rise <= 1 && now >= project.nextLateralEgress
                        && now - project.lastPhysicalWork >= LOCAL_WORK_STALL_TICKS + ACCESS_STALL_TICKS
                        && !project.access.controlling(worker) && lateralDistanceSquared(worker, work) > 16D;
                if (rise > -2 && !lateral) continue;
                // A completed scaffold can also strand a worker beside the next room, not just above it.
                if (lateral) project.nextLateralEgress = now + ACCESS_STALL_TICKS;
                beginDescent(project, worker, now);
            }
        }
        boolean moving = moveIdleWorkers(project, level, workers, used, approaches, now);
        if (project.accessSince < 0 || moving) project.accessSince = now;
        boolean ordinaryAccessDelayed = !moving && accessDelayed(project, now);
        if ((ordinaryAccessDelayed || localStall) && now >= project.nextScaffoldSurvey) {
            Model model = verifiedModel(project);
            if (model != null) {
                boolean wet = approaches.stream().anyMatch(aim -> isSubmerged(level, aim.position().above(2)));
                boolean started = wet && attemptWater(level, project, model, workers, used, approaches, now);
                if (!started && !attemptGap(level, project, model, workers, used, approaches, now)
                        && (wet || !attemptWater(level, project, model, workers, used, approaches, now))) {
                    if (!ordinaryAccessDelayed || !recoverBelowSite(level, project, model, workers, used, now)) {
                        attemptScaffold(level, project, model, workers, used, approaches, now, ordinaryAccessDelayed, localStall);
                    }
                }
            }
        }
        if (now - project.accessSince >= ACCESS_STALL_TICKS) {
            return waitFor(project, Status.BLOCKED, "builder_access");
        }
        working(project, WorkStage.TRAVELLING);
        return 0;
    }

    private static boolean isSubmerged(ServerLevel level, BlockPos position) {
        return level.hasChunkAt(position) && level.getFluidState(position).is(FluidTags.WATER);
    }

    private boolean attemptWater(ServerLevel level, Project project, Model model, List<Villager> workers, List<Villager> used,
                                 List<WorkAim> approaches, long now) {
        for (Villager worker : workers) {
            if (used.contains(worker) || recovering(worker) || project.gap.controls(worker) || project.cleanup.controls(worker)
                    || project.descending.containsKey(worker.getUUID()) || project.clearStrokes.containsKey(worker.getUUID())
                    || project.placeStrokes.containsKey(worker.getUUID())) continue;
            for (WorkAim aim : approaches) {
                if (!worker.isInWater() && !isSubmerged(level, aim.position()) && !isSubmerged(level, aim.position().below())) continue;
                List<BlockPos> positions = List.of(aim.position());
                if (!aim.clearing() && aim.index() >= 0 && aim.index() < model.plan().steps().size()) {
                    positions = model.plan().steps().get(aim.index()).cells().stream()
                            .filter(cell -> {
                                BlockPos pos = project.site.pos().offset(cell.offset());
                                return level.hasChunkAt(pos) && !matchesProject(project, level.getBlockState(pos), cell.state());
                            }).map(cell -> project.site.pos().offset(cell.offset())).toList();
                    if (positions.isEmpty()) continue;
                }
                if (!project.water.request(level, worker, aim.position(), aim.clearing(), positions, now)) continue;
                project.waterWork = aim;
                project.accessTarget = aim.position();
                project.accessSince = now;
                project.nextScaffoldSurvey = now + SCAFFOLD_SURVEY_TICKS;
                stopTravel(worker, walks.remove(worker.getUUID()));
                return true;
            }
        }
        return false;
    }

    private boolean recoverBelowSite(ServerLevel level, Project project, Model model, List<Villager> workers,
                                     List<Villager> used, long now) {
        int deepestFloor = project.site.pos().getY() + model.blueprint().bounds().minY();
        for (Villager worker : workers) {
            if (used.contains(worker) || !worker.onGround() || project.cleanup.controls(worker)
                    || project.descending.containsKey(worker.getUUID()) || worker.getY() > deepestFloor - 5
                    || lateralDistanceSquared(worker, project.site.pos()) > 24D * 24D
                    || walkingToPendingWork(project, model, level, worker, now)) continue;
            // Also recover workers saved on the floor of a pit with the previous mod version,
            // when no last safe footing was recorded. Normal basement levels are not a pit.
            var rimHeight = Math.min(deepestFloor + 2, project.accessTarget.getY());
            if (beginRescue(project, worker, worker.blockPosition().atY(rimHeight))) return true;
        }
        return false;
    }

    private boolean attemptGap(ServerLevel level, Project project, Model model, List<Villager> workers,
                               List<Villager> used, List<WorkAim> approaches, long now) {
        var session = KingdomsMod.active(level.getServer());
        if (session == null) return false;
        for (Villager worker : workers) {
            if (used.contains(worker) || recovering(worker) || project.cleanup.controls(worker)
                    || project.descending.containsKey(worker.getUUID()) || project.clearStrokes.containsKey(worker.getUUID())
                    || project.placeStrokes.containsKey(worker.getUUID()) || project.water.controls(worker)
                    || walkingToPendingWork(project, model, level, worker, now)) continue;
            BlockPos selected = project.gap.start(level, worker, approaches.stream().map(WorkAim::position).toList(),
                    project.scaffolds, sharedScaffolds(level, project, true),
                    pos -> supportPosition(session, level, project, model, pos), now);
            if (selected == null) continue;
            project.accessTarget = selected;
            project.accessSince = now;
            project.nextScaffoldSurvey = now + SCAFFOLD_SURVEY_TICKS;
            stopTravel(worker, walks.remove(worker.getUUID()));
            return true;
        }
        return false;
    }

    private void attemptScaffold(ServerLevel level, Project project, Model model, List<Villager> workers,
                                 List<Villager> used, List<WorkAim> approaches, long now, boolean routeFailed, boolean localStall) {
        var crew = workers.stream().filter(worker -> !used.contains(worker) && !project.cleanup.controls(worker)
                && !project.descending.containsKey(worker.getUUID()) && !project.clearStrokes.containsKey(worker.getUUID())
                && !project.placeStrokes.containsKey(worker.getUUID()) && !project.water.controls(worker)
                && !walkingToPendingWork(project, model, level, worker, now)).toList();
        if (crew.isEmpty()) return;
        var possible = approaches.stream().filter(aim -> !accessDelayed(project, aim.position(), now))
                .filter(aim -> routeFailed || crew.stream().anyMatch(worker -> nearbyScaffoldWork(project, worker, aim.position())))
                .toList();
        if (possible.isEmpty()) return;
        int previous = -1;
        for (int i = 0; i < possible.size(); i++) {
            if (possible.get(i).position().equals(project.lastScaffoldTarget)) previous = i;
        }
        WorkAim aim = possible.get((previous + 1) % possible.size());
        BlockPos work = aim.position();
        project.lastScaffoldTarget = work;
        project.nextScaffoldSurvey = now + SCAFFOLD_SURVEY_TICKS;
        var available = crew.stream().filter(worker -> routeFailed || nearbyScaffoldWork(project, worker, work)).toList();
        boolean elevated = localStall && work.getY() >= project.site.pos().getY() + 4;
        Set<BlockPos> shared = sharedScaffolds(level, project, false);
        Set<BlockPos> reservedColumns = peerReservedColumns(level, project);
        if (!project.access.tryReach(level, available, work, project.scaffolds, shared, pos -> !reservedColumns.contains(pos.atY(0)),
                position -> temporaryPosition(level, project, model, position), now, elevated, aim.clearing(), () -> dirty = true)) {
            deferAccess(project, work, now);
            for (Villager worker : available) {
                if (BuilderScaffoldAccess.suspendedOnScaffold(worker, project.scaffolds)) beginDescent(project, worker, now);
            }
            return;
        }
        project.scaffoldWork = aim;
        project.accessTarget = work;
        project.accessSince = now;
        project.nextUpdate = project.access.nextImpact(now, project.nextUpdate);
        for (Villager worker : available) {
            if (project.access.controlling(worker)) stopTravel(worker, walks.remove(worker.getUUID()));
        }
        scaffoldProjects.add(project);
    }

    private void advanceScaffold(ServerLevel level, Project project, Model model, List<Villager> workers, long now) {
        WorkAim aim = project.scaffoldWork;
        if (aim == null) return;
        if (!pendingWork(project, model, level, aim)) {
            project.access.releaseTarget();
            project.scaffoldWork = null;
            return;
        }
        if (project.access.activeWorker() != null && project.access.tryReach(level, workers, aim.position(), project.scaffolds,
                sharedScaffolds(level, project, false), position -> true,
                position -> temporaryPosition(level, project, model, position), now, true, aim.clearing(), () -> dirty = true)) {
            project.accessTarget = aim.position();
            project.nextUpdate = project.access.nextImpact(now, project.nextUpdate);
            return;
        }
        project.scaffoldWork = null;
        deferAccess(project, aim.position(), now);
        for (Villager worker : workers) {
            if (usesScaffold(level, worker)) beginDescent(project, worker, now);
        }
    }

    private void beginDescent(Project project, Villager worker, long now) {
        project.descending.putIfAbsent(worker.getUUID(), now);
        project.access.releaseForDescent(worker);
        stopTravel(worker, walks.remove(worker.getUUID()));
        var level = (ServerLevel) worker.level();
        var available = com.google.common.collect.Sets.union(project.scaffolds, sharedScaffolds(level, project, false));
        BuilderScaffoldAccess.waitOnScaffold(worker, available);
    }

    private static boolean accessDelayed(Project project, BlockPos position, long now) {
        Long retry = project.delayedAccess.get(position);
        if (retry == null || now < retry) return retry != null;
        project.delayedAccess.remove(position);
        return false;
    }

    private static void deferAccess(Project project, BlockPos position, long now) {
        project.delayedAccess.put(position, now + ACCESS_RETRY_TICKS + Math.floorMod(position.hashCode(), 23));
        if (project.delayedAccess.size() > MAX_BUSY_TILES) project.delayedAccess.pollFirstEntry();
    }

    private static boolean nearbyScaffoldWork(Project project, Villager worker, BlockPos work) {
        int rise = work.getY() - worker.blockPosition().getY();
        boolean elevatedSide = work.getY() >= project.site.pos().getY() + 4 && rise >= -2;
        return (rise > 0 || elevatedSide) && lateralDistanceSquared(worker, work) <= LOCAL_WORK_DISTANCE_SQUARED;
    }

    private static double lateralDistanceSquared(Villager worker, BlockPos work) {
        double x = worker.getX() - work.getX() - 0.5D;
        double z = worker.getZ() - work.getZ() - 0.5D;
        return x * x + z * z;
    }

    private static boolean usesScaffold(ServerLevel level, Villager worker) {
        BlockPos feet = worker.blockPosition();
        return BuilderScaffolding.isScaffold(level.getBlockState(feet))
                || BuilderScaffolding.isScaffold(level.getBlockState(feet.below()));
    }

    private Set<BlockPos> sharedScaffolds(ServerLevel level, Project project, boolean freeOnly) {
        if (scaffoldProjects.size() <= 1) return Set.of();
        Set<BlockPos> shared = new HashSet<>();
        Set<BlockPos> reserved = freeOnly ? peerReservedColumns(level, project) : Set.of();
        for (Project other : scaffoldProjects) {
            if (other == project || !other.site.dimension().equals(project.site.dimension())) continue;
            for (BlockPos pos : other.scaffolds) {
                if (!freeOnly || !reserved.contains(pos.atY(0))) shared.add(pos);
            }
        }
        return shared;
    }

    private Set<BlockPos> peerReservedColumns(ServerLevel level, Project project) {
        if (scaffoldProjects.size() <= 1) return Set.of();
        Set<BlockPos> reserved = new HashSet<>();
        for (Project other : scaffoldProjects) {
            if (other == project || !other.site.dimension().equals(project.site.dimension())) continue;
            for (BlockPos pos : other.access.protectedPositions(level.getGameTime())) reserved.add(pos.atY(0));
            for (BlockPos pos : other.gap.protectedPositions()) reserved.add(pos.atY(0));
            for (BlockPos pos : other.rescue.protectedPositions()) reserved.add(pos.atY(0));
        }
        return reserved;
    }

    private boolean temporaryPosition(ServerLevel level, Project project, Model model, BlockPos position) {
        BlockPos offset = position.subtract(project.site.pos());
        var bounds = model.blueprint().bounds();
        int margin = 3;
        if (offset.getX() < bounds.minX() - margin || offset.getX() > bounds.maxX() + margin
                || offset.getZ() < bounds.minZ() - margin || offset.getZ() > bounds.maxZ() + margin
                || offset.getY() > bounds.maxY() + margin) return false;
        return freeTemporaryPosition(level, project, model, position);
    }

    private boolean freeTemporaryPosition(ServerLevel level, Project project, Model model, BlockPos position) {
        if (model.blocks().containsKey(position.subtract(project.site.pos()))
                || !level.getWorldBorder().isWithinBounds(position)) return false;
        for (Project other : scaffoldProjects) {
            if (other == project || !other.site.dimension().equals(project.site.dimension())) continue;
            if (other.scaffolds.contains(position) || other.rescueBlocks.contains(position)
                    || other.access.protectedPositions(level.getGameTime()).contains(position)
                    || other.gap.protectedPositions().contains(position) || other.rescue.protectedPositions().contains(position)) return false;
            Model neighbor = models.get(other.style);
            if (other.running() && neighbor != null && neighbor.blocks().containsKey(position.subtract(other.site.pos()))) return false;
        }
        return true;
    }

    private boolean supportPosition(Session session, ServerLevel level, Project project, Model model, BlockPos position) {
        var bounds = model.blueprint().bounds();
        var local = position.subtract(project.site.pos());
        return local.getX() >= bounds.minX() - TEMPORARY_APPROACH_MARGIN
                && local.getX() <= bounds.maxX() + TEMPORARY_APPROACH_MARGIN
                && local.getZ() >= bounds.minZ() - TEMPORARY_APPROACH_MARGIN
                && local.getZ() <= bounds.maxZ() + TEMPORARY_APPROACH_MARGIN
                && local.getY() <= bounds.maxY() + 3
                && BlueprintSite.placementIssue(session, level, position) == null
                && freeTemporaryPosition(level, project, model, position);
    }

    private boolean rescuePosition(Session session, ServerLevel level, Project project, Model model, BlockPos position) {
        BlockPos exit = project.rescueExit;
        return Math.abs(exit.getX() - position.getX()) <= 9 && Math.abs(exit.getZ() - position.getZ()) <= 9
                && BlueprintSite.placementIssue(session, level, position) == null
                && freeTemporaryPosition(level, project, model, position);
    }

    private boolean moveIdleWorkers(Project project, ServerLevel level, List<Villager> workers, List<Villager> used,
                                    List<WorkAim> approaches, long now) {
        boolean moving = false;
        for (Villager worker : workers) {
            if (used.contains(worker) || project.placeStrokes.containsKey(worker.getUUID())
                    || project.access.controlling(worker) || project.cleanup.controls(worker)
                    || project.descending.containsKey(worker.getUUID()) || project.water.controls(worker)) continue;
            if (project.clearStrokes.remove(worker.getUUID()) != null) ProfessionActions.stop(worker);
            BuilderFocus.clear(worker);
            moving |= walk(level, project, worker, approaches, now);
        }
        return moving;
    }

    private boolean walk(ServerLevel level, Project project, Villager actor, List<WorkAim> approaches, long now) {
        UUID id = actor.getUUID();
        Walk previous = walks.get(id);
        var brain = actor.getBrain();
        var navigation = actor.getNavigation();
        Vec3 position = actor.position();
        var currentPath = navigation.getPath();
        int node = currentPath == null ? -1 : currentPath.getNextNodeIndex();
        boolean moved = previous != null && previous.stand() != null
                && position.distanceToSqr(previous.checkedPosition()) >= 0.36
                && (node > previous.node() || previous.stand().distToCenterSqr(position) + .15D
                < previous.stand().distToCenterSqr(previous.checkedPosition()));
        if (moved) {
            previous = new Walk(previous.work(), previous.stand(), previous.order(), previous.retryAt(),
                    previous.expiresAt(), position, now, node, previous.attempts());
            walks.put(id, previous);
        }
        if (healthyWalk(actor, previous, now)
                && (approaches.contains(previous.work()) || pendingWork(project, model(project.style), level, previous.work()))) {
            return moved;
        }
        if (previous != null && now < previous.retryAt()) return moved;
        var available = approaches.stream().filter(aim -> !accessDelayed(project, aim.position(), now)).toList();
        if (available.isEmpty()) return moved;
        int priorTarget = previous == null ? -1 : available.indexOf(previous.work());
        WorkAim work = available.get((priorTarget + 1) % available.size());
        int attempts = previous == null ? 0 : previous.attempts() + 1;
        Approach approach = findApproach(level, actor, work, previous == null ? null : previous.stand(), attempts / available.size());
        int stagger = Math.floorMod(id.hashCode(), 7);
        if (approach == null) {
            stopTravel(actor, previous);
            walks.put(id, new Walk(work, null, null, now + 30 + stagger, now, position, now, -1, attempts));
            return moved;
        }
        if (usesScaffold(level, actor) && !canWalkOffScaffold(actor, approach.path())) {
            beginDescent(project, actor, now);
            return moved;
        }
        var order = new WalkTarget(approach.stand(), 0.75F, 0);
        project.access.allowOrdinaryWalk(actor);
        long expiresAt = now + Math.clamp(approach.path().getNodeCount() * 8, 120, 420);
        walks.put(id, new Walk(work, approach.stand(), order, now + 24 + stagger,
                expiresAt, position, now, approach.path().getNextNodeIndex(), attempts));
        navigation.moveTo(approach.path(), 0.75D);
        brain.setMemory(MemoryModuleType.WALK_TARGET, order);
        return moved;
    }

    private boolean walkingToPendingWork(Project project, Model model, ServerLevel level, Villager worker, long now) {
        Walk walk = walks.get(worker.getUUID());
        return healthyWalk(worker, walk, now) && pendingWork(project, model, level, walk.work());
    }

    private static boolean healthyWalk(Villager worker, Walk walk, long now) {
        return walk != null && walk.stand() != null && now < walk.expiresAt() && now - walk.movedAt() < 45
                && worker.getNavigation().isInProgress() && !worker.getNavigation().isStuck()
                && worker.getBrain().getMemory(MemoryModuleType.WALK_TARGET).orElse(null) == walk.order();
    }

    private static boolean pendingWork(Project project, Model model, ServerLevel level, WorkAim work) {
        if (model == null || !level.hasChunkAt(work.position())) return false;
        BlockState current = level.getBlockState(work.position());
        BlockState expected = model.blocks().get(work.position().subtract(project.site.pos()));
        return work.clearing() ? BlueprintSite.obstructs(current, expected)
                : expected != null && !matchesProject(project, current, expected);
    }

    private static Approach findApproach(ServerLevel level, Villager actor, WorkAim aim, BlockPos previous, int attempt) {
        BlockPos work = aim.position();
        var stands = new ArrayList<BlockPos>();
        var candidate = new BlockPos.MutableBlockPos();
        int eyeBase = work.getY() - (int) Math.floor(actor.getEyeHeight());
        for (int y = eyeBase - WORK_REACH; y <= eyeBase + WORK_REACH; y++) {
            for (int x = -WORK_REACH; x <= WORK_REACH; x++) {
                for (int z = -WORK_REACH; z <= WORK_REACH; z++) {
                    candidate.set(work.getX() + x, y, work.getZ() + z);
                    if (!candidate.equals(actor.blockPosition()) && workingStance(level, actor, candidate, aim)) {
                        stands.add(candidate.immutable());
                    }
                }
            }
        }
        if (stands.isEmpty()) return null;
        // Bodies move. Prefer free final steps among the best geometric options, but do not
        // treat a dense passing crowd as permanent terrain and invalidate the whole path search.
        stands.sort(Comparator.<BlockPos>comparingInt(pos -> pos.equals(previous) ? 1 : 0)
                .thenComparingDouble(pos -> pos.distToCenterSqr(actor.position())));
        int batches = (stands.size() + ROUTE_ALTERNATIVES - 1) / ROUTE_ALTERNATIVES;
        int start = Math.floorMod(attempt, batches) * ROUTE_ALTERNATIVES;
        var sorted = stands.subList(start, Math.min(start + ROUTE_ALTERNATIVES, stands.size()));
        var free = sorted.stream().filter(pos -> !occupied(level, standingBody(level, actor, pos), actor)).toList();
        var options = free.isEmpty() ? sorted : free;
        var path = actor.getNavigation().createPath(options.stream(), 0);
        if (!safeWalkingPath(actor, path)) {
            if (path == null) return null;
            BlockPos rejected = path.getTarget();
            path = actor.getNavigation().createPath(options.stream().filter(pos -> !pos.equals(rejected)
                    && pos.getY() >= actor.getBlockY() - 1), 0);
            if (!safeWalkingPath(actor, path)) return null;
        }
        if (path.canReach()) return new Approach(path.getTarget(), path);
        if (path.getNodeCount() < 3) return null;
        BlockPos end = path.getEndNode().asBlockPos();
        if (work.distToCenterSqr(Vec3.atBottomCenterOf(end)) + 1D >= work.distToCenterSqr(actor.position())) return null;
        // The native search reached this prefix. Retarget the same validated nodes to its real end.
        var prefix = new ArrayList<net.minecraft.world.level.pathfinder.Node>(path.getNodeCount());
        for (int i = 0; i < path.getNodeCount(); i++) prefix.add(path.getNode(i));
        var approachPath = new net.minecraft.world.level.pathfinder.Path(prefix, end, true);
        approachPath.setNextNodeIndex(path.getNextNodeIndex());
        return new Approach(end, approachPath);
    }

    static boolean safeWalkingPath(Villager worker, net.minecraft.world.level.pathfinder.Path path) {
        if (path == null || path.isDone()) return false;
        BlockPos previous = worker.blockPosition();
        for (int i = path.getNextNodeIndex(); i < path.getNodeCount(); i++) {
            BlockPos next = path.getNodePos(i);
            if (previous.getY() - next.getY() > 1 && !wideLanding(worker, previous, next)) return false;
            previous = next;
        }
        return true;
    }

    private static boolean wideLanding(Villager worker, BlockPos previous, BlockPos next) {
        int drop = previous.getY() - next.getY();
        int x = Integer.signum(next.getX() - previous.getX());
        int z = Integer.signum(next.getZ() - previous.getZ());
        if (drop > 3 || x == 0 && z == 0 || !permanentFloor(worker, next)
                || !permanentFloor(worker, next.offset(x, 0, z))) return false;
        // Diagonal momentum can carry the worker beyond either side of the intended landing.
        return x == 0 || z == 0 || permanentFloor(worker, next.offset(x, 0, 0))
                && permanentFloor(worker, next.offset(0, 0, z));
    }

    private static boolean canWalkOffScaffold(Villager worker, net.minecraft.world.level.pathfinder.Path path) {
        BlockPos here = worker.blockPosition();
        for (int i = path.getNextNodeIndex(); i < path.getNodeCount(); i++) {
            BlockPos next = path.getNodePos(i);
            if (!next.equals(here)) return safeScaffoldStep(worker, next);
        }
        return false;
    }

    static boolean safeScaffoldStep(Villager worker, BlockPos next) {
        BlockPos here = worker.blockPosition();
        int rise = next.getY() - here.getY();
        int across = Math.abs(next.getX() - here.getX()) + Math.abs(next.getZ() - here.getZ());
        return worker.onGround() && rise >= 0 && rise <= 1 && across == 1 && permanentFloor(worker, next);
    }

    private static boolean permanentFloor(Villager worker, BlockPos stand) {
        var level = worker.level();
        BlockPos floor = stand.below();
        if (!level.hasChunkAt(floor)) return false;
        BlockState state = level.getBlockState(floor);
        return !BuilderScaffolding.isScaffold(state) && !BuilderRescue.isTemporary(state)
                && state.isFaceSturdy(level, floor, Direction.UP);
    }

    private static boolean workingStance(ServerLevel level, Villager actor, BlockPos stand, WorkAim aim) {
        BlockPos work = aim.position();
        if (!level.isInsideBuildHeight(stand) || !level.isInsideBuildHeight(stand.above()) || !level.hasChunkAt(stand)
                || !level.getFluidState(stand).isEmpty()) return false;
        double floor = WalkNodeEvaluator.getFloorLevel(level, stand);
        if (floor <= stand.getY() - 1D) return false;
        var point = new Vec3(stand.getX() + 0.5D, floor, stand.getZ() + 0.5D);
        var eye = point.add(0D, actor.getEyeHeight(), 0D);
        if (work.distToCenterSqr(eye) > WORK_REACH_SQUARED) return false;
        AABB body = actor.getBoundingBox().move(point.subtract(actor.position()));
        AABB target = aim.clearing() ? clearanceBody(work) : new AABB(work);
        return !target.intersects(body) && level.noBlockCollision(actor, body) && level.noBorderCollision(actor, body)
                && (!aim.clearing() || visible(level, actor, eye, work));
    }

    private static AABB standingBody(ServerLevel level, Villager actor, BlockPos stand) {
        var point = new Vec3(stand.getX() + 0.5D, WalkNodeEvaluator.getFloorLevel(level, stand), stand.getZ() + 0.5D);
        return actor.getBoundingBox().move(point.subtract(actor.position()));
    }

    private void focusOn(Project project, Villager worker, BlockPos position) {
        project.accessTarget = position;
        if (worker.getUUID().equals(project.access.activeWorker())) project.scaffoldWork = null;
        stopTravel(worker, walks.remove(worker.getUUID()));
        if (!project.water.controls(worker)) {
            var level = (ServerLevel) worker.level();
            project.access.standAndWork(worker, project.scaffolds, usesScaffold(level, worker)
                    ? sharedScaffolds(level, project, false) : Set.of());
        }
        BuilderFocus.lookAt(worker, position);
    }

    private static void stopTravel(Villager actor, Walk walk) {
        if (walk == null || walk.order() == null) return;
        var brain = actor.getBrain();
        if (brain.getMemory(MemoryModuleType.WALK_TARGET).orElse(null) == walk.order()) {
            brain.eraseMemory(MemoryModuleType.WALK_TARGET);
            actor.getNavigation().stop();
        }
    }

    private void release(Project project, ServerLevel level) {
        for (UUID id : project.builders) release(project, id, level);
    }

    private void release(Project project, UUID id, ServerLevel level) {
        if (!project.id.equals(builderAssignments.get(id))) return;
        stopWork(project, id, level);
        project.access.forget(id);
        project.water.forget(id);
        project.waterWork = null;
        project.descending.remove(id);
        project.lastFooting = null;
        builderAssignments.remove(id);
        var owned = realmBuilders.get(project.realm);
        if (owned != null && owned.remove(id) && owned.isEmpty()) realmBuilders.remove(project.realm);
    }

    private void stopWork(Project project, UUID id, ServerLevel level) {
        if (!project.id.equals(builderAssignments.get(id))) return;
        project.clearStrokes.remove(id);
        project.placeStrokes.remove(id);
        Walk walk = walks.remove(id);
        if (level == null || !(level.getEntity(id) instanceof Villager actor)) {
            project.access.forget(id);
            project.water.forget(id);
            return;
        }
        if (id.equals(project.access.activeWorker())) project.scaffoldWork = null;
        if (project.gap.controls(actor)) project.gap.stop();
        if (project.water.controls(actor)) {
            project.waterWork = null;
            project.water.stop(actor);
        }
        project.access.releaseForDescent(actor);
        BuilderFocus.clear(actor);
        ProfessionActions.stop(actor);
        stopTravel(actor, walk);
    }

    private static Phase phase(Project project, Plan plan) {
        int step = next(project, 0);
        return step < 0 || step >= plan.steps().size() ? null : plan.steps().get(step).phase();
    }

    private static int next(Project project, int from) {
        return project.repairing ? project.repairs.nextSetBit(from) : project.completed.nextClearBit(from);
    }

    private boolean deposit(Project project, ServerPlayer actor, Plan plan) {
        var outstanding = new HashMap<>(payment(project, remaining(project, plan)).outstanding());
        var inventory = actor.getInventory();
        boolean moved = false;
        for (int slot = 0; slot < inventory.getContainerSize() && !outstanding.isEmpty(); slot++) {
            var stack = inventory.getItem(slot);
            if (!RealmWarehouse.isBlueprintMaterial(stack)) continue;
            Item item = stack.getItem();
            Item group = BuildMaterials.group(item);
            int missing = outstanding.getOrDefault(group, 0);
            if (missing <= 0) continue;
            int amount = Math.min(missing, stack.getCount());
            inventory.removeItem(slot, amount);
            project.stock.merge(item, amount, Integer::sum);
            subtract(outstanding, group, amount);
            moved = true;
        }
        if (moved) {
            project.stockVariants = null;
            inventory.setChanged();
            project.nextUpdate = 0;
            dirty = true;
        }
        return moved;
    }

    private boolean refund(Project project, ServerPlayer actor) {
        var inventory = actor.getInventory();
        boolean moved = false;
        for (var entry : new ArrayList<>(project.stock.entrySet())) {
            var item = entry.getKey();
            int amount = entry.getValue();
            var material = new ItemStack(item);
            for (int slot = 0; slot < Inventory.INVENTORY_SIZE && amount > 0; slot++) {
                var stack = inventory.getItem(slot);
                if (!stack.isEmpty() && !ItemStack.isSameItemSameComponents(stack, material)) continue;
                int inserted = Math.min(amount, material.getMaxStackSize() - stack.getCount());
                if (inserted <= 0) continue;
                if (stack.isEmpty()) inventory.setItem(slot, material.copyWithCount(inserted));
                else stack.grow(inserted);
                amount -= inserted;
            }
            int inserted = entry.getValue() - amount;
            if (inserted > 0) {
                subtract(project.stock, item, inserted);
                moved = true;
            }
        }
        if (moved) inventory.setChanged();
        dirty |= moved;
        return moved;
    }

    private boolean refundToWarehouse(Session session, Project project) {
        if (project.stock.isEmpty() || !session.warehouse.deposit(project.realm, project.stock.entrySet().stream()
                .map(entry -> new ItemStack(entry.getKey(), entry.getValue())).toList())) return false;
        project.stock.clear();
        dirty = true;
        return true;
    }

    private static boolean funded(Session session, Project project, Map<Item, Integer> costs) {
        var missing = payment(project, costs).outstanding();
        if (project.prepaid && !project.repairing && !missing.isEmpty()) return false;
        int meals = project.foodCredit == 0 ? 1 : 0;
        return session.warehouse.canWorkBlueprint(project.realm, missing, meals);
    }

    private static boolean paid(Session session, Project project, Map<Item, Integer> costs, BooleanSupplier action) {
        return paid(session, project, costs, List.of(), action);
    }

    private static boolean paid(Session session, Project project, Map<Item, Integer> costs,
                                List<ItemStack> outputs, BooleanSupplier action) {
        var payment = payment(project, costs);
        var missing = payment.outstanding();
        if (project.prepaid && !project.repairing && !missing.isEmpty()) return false;
        int meals = project.foodCredit == 0 ? 1 : 0;
        boolean applied = missing.isEmpty() && meals == 0 && outputs.isEmpty() ? action.getAsBoolean()
                : session.warehouse.workBlueprint(project.realm, missing, meals, outputs, action);
        if (!applied) return false;
        payment.fromEscrow().forEach((item, quantity) -> subtract(project.stock, item, quantity));
        project.foodCredit = (project.foodCredit == 0 ? WORK_UNITS_PER_MEAL : project.foodCredit) - 1;
        return true;
    }

    private record Payment(Map<Item, Integer> fromEscrow, Map<Item, Integer> outstanding) {
        private static final Payment EMPTY = new Payment(Map.of(), Map.of());
    }

    private static Payment payment(Project project, Map<Item, Integer> costs) {
        if (costs.isEmpty()) return Payment.EMPTY;
        if (project.stock.isEmpty()) return new Payment(Map.of(), BuildMaterials.totals(costs));
        var allocated = new HashMap<Item, Integer>();
        var missing = new HashMap<Item, Integer>();
        // Allocate matching materials first, then spend other variants in the same group.
        for (var cost : costs.entrySet()) {
            Item item = cost.getKey();
            int matching = Math.min(cost.getValue(), project.stock.getOrDefault(item, 0));
            if (matching > 0) allocated.put(item, matching);
            int remaining = cost.getValue() - matching;
            if (remaining > 0) missing.merge(BuildMaterials.group(item), remaining, Integer::sum);
        }
        var groups = missing.entrySet().iterator();
        while (groups.hasNext()) {
            var entry = groups.next();
            int remaining = entry.getValue();
            for (Item item : project.variants(entry.getKey())) {
                int available = project.stock.getOrDefault(item, 0) - allocated.getOrDefault(item, 0);
                int used = Math.min(available, remaining);
                if (used == 0) continue;
                allocated.merge(item, used, Integer::sum);
                remaining -= used;
                if (remaining == 0) break;
            }
            if (remaining == 0) groups.remove();
            else entry.setValue(remaining);
        }
        return new Payment(allocated, missing);
    }

    private static Map<Item, Integer> remaining(Project project, Plan plan) {
        var result = new HashMap<Item, Integer>();
        if (plan == null || project.status == Status.COMPLETE || project.status == Status.CANCELLED) return result;
        if (!project.repairing) {
            result.putAll(plan.required());
            for (int step = project.completed.nextSetBit(0); step >= 0; step = project.completed.nextSetBit(step + 1)) {
                plan.steps().get(step).costs().forEach((item, amount) -> subtract(result, item, amount));
            }
        } else {
            for (int step = project.repairs.nextSetBit(0); step >= 0; step = project.repairs.nextSetBit(step + 1)) {
                plan.steps().get(step).costs().forEach((item, amount) -> result.merge(item, amount, Integer::sum));
            }
        }
        return result;
    }

    private static void subtract(Map<Item, Integer> items, Item item, int amount) {
        items.computeIfPresent(item, (key, before) -> before == amount ? null : before - amount);
    }

    private int waitFor(Project project, Status status, String issue) {
        String reason = key(issue);
        if (project.status != status || !Objects.equals(project.reason, reason)) {
            project.status = status;
            project.reason = reason;
            dirty = true;
        }
        return 0;
    }

    private void working(Project project, WorkStage stage) {
        Status status = project.repairing ? Status.REPAIRING : Status.ACTIVE;
        project.stage = stage;
        if (stage != WorkStage.TRAVELLING) project.accessSince = -1;
        if (project.status != status || project.reason != null) {
            project.status = status;
            project.reason = null;
            dirty = true;
        }
    }

    private Project authorized(Session session, ServerPlayer actor, UUID realm, UUID id) {
        Project project = projects.get(id);
        if (project == null || !project.realm.equals(realm) || actor.isSpectator() || !actor.isAlive()
                || !actor.level().dimension().equals(project.site.dimension())
                || !realmMember(session, actor, realm)
                || !session.territories.mayRealm(actor.getUUID(), realm, Permission.BUILD)) {
            throw rejected("realm");
        }
        return project;
    }

    private static boolean realmMember(Session session, ServerPlayer actor, UUID realm) {
        return realm != null && session.kingdoms.hasRealm(realm)
                && session.territories.realmOf(actor.getUUID()).filter(realm::equals).isPresent();
    }

    private static Style style(String id, String province, Rotation rotation) {
        String qualified = id.contains(":") ? id : "kingdomsofmc:" + id;
        Identifier identifier = Identifier.tryParse(qualified);
        if (identifier == null || province.isBlank() || province.length() > 32 || rotation == null) {
            throw rejected("invalid_blueprint");
        }
        return new Style(identifier, province, rotation);
    }

    private Model model(Style style) {
        Model cached = models.get(style);
        if (cached != null) return cached;
        Blueprint blueprint = BlueprintCatalog.get(style.id(), style.province());
        if (blueprint == null) return null;
        blueprint = blueprint.rotated(style.rotation());
        var stations = new HashMap<Block, List<BlockPos>>();
        var blocks = new HashMap<BlockPos, BlockState>();
        for (var block : blueprint.blocks()) {
            stations.computeIfAbsent(block.state().getBlock(), ignored -> new ArrayList<>()).add(block.position());
            blocks.put(block.position(), block.state());
        }
        var clearanceCells = new HashSet<>(blueprint.clearance());
        clearanceCells.removeAll(blocks.keySet());
        var clearance = clearanceCells.stream().sorted().toList();
        Plan plan = BlueprintPlan.compute(blueprint);
        var stepsByPosition = new HashMap<BlockPos, Integer>();
        for (int index = 0; index < plan.steps().size(); index++) {
            for (Cell cell : plan.steps().get(index).cells()) stepsByPosition.put(cell.offset(), index);
        }
        Model result = new Model(blueprint, plan, Map.copyOf(stepsByPosition), stations, integrity(blueprint, style.rotation()),
                Map.copyOf(blocks), clearance, Set.copyOf(clearanceCells), UndergroundSurvey.applies(blueprint));
        if (models.size() >= 24) models.pollFirstEntry();
        models.put(style, result);
        return result;
    }

    private static List<Blueprint.Block> integrity(Blueprint blueprint, Rotation rotation) {
        if (blueprint.id().getPath().equals(KingdomMine.ID)) {
            return blueprint.blocks().stream().filter(block -> {
                var local = block.position().rotate(inverse(rotation));
                int z = local.getZ();
                if (local.getX() != 0) return false;
                if (z == 0) return local.getY() == 0;
                if (z >= -KingdomMine.DEPTH) return local.getY() == z && z % 2 == 0;
                return z == KingdomMine.WORKSTATION.getZ() && local.getY() == -KingdomMine.DEPTH;
            }).toList();
        }
        var shell = blueprint.blocks().stream().filter(block -> block.position().getY() >= 0
                        && (block.state().is(net.minecraft.tags.BlockTags.PLANKS)
                        || block.state().is(net.minecraft.tags.BlockTags.STONE_BRICKS)
                        || block.state().getBlock() instanceof StairBlock))
                .sorted(Comparator.comparingInt((Blueprint.Block block) -> block.position().getY())
                        .thenComparing(Blueprint.Block::position)).toList();
        if (shell.size() <= 8) return shell;
        var sample = new ArrayList<Blueprint.Block>(8);
        for (int i = 0; i < 8; i++) sample.add(shell.get((shell.size() - 1) * i / 7));
        return List.copyOf(sample);
    }

    private Model verifiedModel(Project project) {
        Model model = model(project.style);
        return model != null && model.plan().fingerprint().equals(project.fingerprint)
                && project.completed.length() <= model.plan().steps().size() && project.repairs.length() <= model.plan().steps().size()
                && project.inspection <= model.plan().steps().size() ? model : null;
    }

    private String siteCollision(ServerLevel level, Blueprint blueprint, BlockPos origin) {
        var proposed = BlueprintSite.envelope(blueprint, origin);
        for (Project project : projects.values()) {
            if (project.status == Status.CANCELLED || !project.site.dimension().equals(level.dimension())) continue;
            Model model = model(project.style);
            if (model != null && proposed.intersects(BlueprintSite.envelope(model.blueprint(), project.site.pos()))) return "overlap";
        }
        return null;
    }

    private static String key(String issue) {
        return "kingdomsofmc.blueprint.issue." + Objects.requireNonNullElse(issue, "placement");
    }

    private static IllegalStateException rejected(String issue) {
        return new IllegalStateException(key(issue));
    }

    public boolean dirty() { return dirty; }
    public void markClean() { dirty = false; }
    public void markDirty() { dirty = true; }

    public BlueprintConstruction snapshot() {
        var snapshot = new BlueprintConstruction();
        for (Project project : projects.values()) {
            var copy = new Project(project.id, project.realm, project.manager, project.site, project.style,
                    project.fingerprint, project.cuts);
            copy.stock.putAll(project.stock);
            copy.prepaid = project.prepaid;
            copy.completed.or(project.completed);
            copy.repairs.or(project.repairs);
            copy.builders.addAll(project.builders);
            copy.evacuating.addAll(project.evacuating);
            copy.scaffolds.addAll(project.scaffolds);
            copy.rescueBlocks.addAll(project.rescueBlocks);
            copy.rescueWorker = project.rescueWorker;
            copy.rescueExit = project.rescueExit;
            copy.lastFooting = project.lastFooting;
            copy.buried = project.buried;
            copy.accessTarget = project.accessTarget;
            copy.clearingScaffolds = project.clearingScaffolds;
            copy.status = project.status;
            copy.reason = project.reason;
            copy.grading = project.grading;
            copy.foodCredit = project.foodCredit;
            copy.priority = project.priority;
            copy.repairing = project.repairing;
            copy.inspection = project.inspection;
            copy.repairTotal = project.repairTotal;
            snapshot.projects.put(copy.id, copy);
            snapshot.schedule.add(copy);
            if (copy.status == Status.COMPLETE) snapshot.addCompleted(copy);
        }
        return snapshot;
    }

    public static BlueprintConstruction load(Path path) throws IOException {
        try (var in = new DataInputStream(new BufferedInputStream(Files.newInputStream(path)))) {
            return load(in);
        } catch (NoSuchFileException absent) {
            return new BlueprintConstruction();
        }
    }

    static BlueprintConstruction load(ByteBuffer saved) throws IOException {
        byte[] bytes = new byte[saved.remaining()];
        saved.duplicate().get(bytes);
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            return load(in);
        }
    }

    private static BlueprintConstruction load(DataInputStream in) throws IOException {
        var result = new BlueprintConstruction();
        try {
            int format = in.readInt();
            if (format < 1 || format > FORMAT) throw new IOException("Unsupported construction data version");
            int total = bounded(in.readInt(), 0, MAX_SAVED_PROJECTS);
            for (int i = 0; i < total; i++) {
                Project project = readProject(in, format);
                if (result.projects.putIfAbsent(project.id, project) != null) throw new IOException("Duplicate project");
                if (!project.scaffolds.isEmpty() || !project.rescueBlocks.isEmpty() || project.rescueWorker != null) {
                    result.scaffoldProjects.add(project);
                }
                if (project.rescueWorker != null && result.recoveringWorkers.putIfAbsent(project.rescueWorker, project) != null) {
                    throw new IOException("Duplicate worker rescue");
                }
                if (project.running()) {
                    result.schedule.add(project);
                    if (project.status != Status.WAITING_MATERIALS) {
                        // Restore exclusive crew reservations before the first tick can accept another job.
                        project.builders.removeIf(builder -> !result.assign(project, builder));
                    }
                }
                if (project.status == Status.COMPLETE) result.addCompleted(project);
            }
            if (in.read() != -1) throw new IOException("Trailing project data");
            // Older saves could retain stale crew lists on a material-waiting project after freeing its workers.
            // Restore these lists only after active projects have claimed their crews.
            for (Project project : result.schedule) {
                if (project.status == Status.WAITING_MATERIALS) {
                    project.builders.removeIf(builder -> !result.assign(project, builder));
                }
            }
            for (Project project : result.scaffoldProjects) {
                project.evacuating.removeIf(id -> result.builderAssignments.containsKey(id)
                        || result.evacuatingBuilders.putIfAbsent(id, project.id) != null);
            }
            result.dirty = format < FORMAT;
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid construction data", invalid);
        }
        return result;
    }

    ByteBuffer encode() throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) {
            write(out);
        }
        return ByteBuffer.wrap(bytes.toByteArray());
    }

    public void save(Path path) throws IOException {
        Path file = path.toAbsolutePath();
        Files.createDirectories(file.getParent());
        Path temporary = Files.createTempFile(file.getParent(), "construction-", ".tmp");
        try {
            try (var out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(temporary)))) {
                write(out);
            }
            try {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
            markClean();
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private void write(DataOutputStream out) throws IOException {
        out.writeInt(FORMAT);
        out.writeInt(projects.size());
        for (Project project : projects.values()) writeProject(out, project);
    }

    private static void writeProject(DataOutputStream out, Project project) throws IOException {
        writeUuid(out, project.id);
        writeUuid(out, project.realm);
        writeUuid(out, project.manager);
        out.writeUTF(project.site.dimension().identifier().toString());
        out.writeLong(project.site.pos().asLong());
        out.writeUTF(project.style.id().toString());
        out.writeUTF(project.style.province());
        out.writeUTF(project.style.rotation().name());
        out.writeUTF(project.fingerprint);
        out.writeUTF(project.status.name());
        out.writeUTF(Objects.requireNonNullElse(project.reason, ""));
        out.writeInt(PROJECT_BUILDERS);
        out.writeInt(project.priority);
        out.writeInt(project.grading);
        out.writeBoolean(project.repairing);
        out.writeInt(project.inspection);
        out.writeInt(project.repairTotal);
        writeBits(out, project.completed);
        writeBits(out, project.repairs);
        out.writeInt(project.cuts.size());
        for (var cut : project.cuts) {
            out.writeLong(cut.position().asLong());
            writeBlock(out, cut.previous());
        }
        out.writeInt(project.builders.size());
        for (UUID builder : project.builders) writeUuid(out, builder);
        out.writeInt(project.stock.size());
        for (var entry : project.stock.entrySet()) {
            out.writeUTF(BuiltInRegistries.ITEM.getKey(entry.getKey()).toString());
            out.writeInt(entry.getValue());
        }
        out.writeInt(project.foodCredit);
        out.writeBoolean(project.prepaid);
        out.writeInt(project.scaffolds.size());
        for (BlockPos position : project.scaffolds) out.writeLong(position.asLong());
        out.writeBoolean(project.clearingScaffolds);
        out.writeBoolean(project.accessTarget != null);
        if (project.accessTarget != null) out.writeLong(project.accessTarget.asLong());
        out.writeInt(project.evacuating.size());
        for (UUID worker : project.evacuating) writeUuid(out, worker);
        out.writeInt(project.rescueBlocks.size());
        for (BlockPos position : project.rescueBlocks) out.writeLong(position.asLong());
        out.writeBoolean(project.rescueWorker != null);
        if (project.rescueWorker != null) {
            writeUuid(out, project.rescueWorker);
            out.writeLong(project.rescueExit.asLong());
        }
        out.writeBoolean(project.lastFooting != null);
        if (project.lastFooting != null) out.writeLong(project.lastFooting.asLong());
        out.writeBoolean(project.buried);
    }

    private static Project readProject(DataInputStream in, int format) throws IOException {
        UUID id = readUuid(in);
        UUID realm = readUuid(in);
        UUID manager = readUuid(in);
        var dimension = ResourceKey.create(Registries.DIMENSION, Identifier.parse(in.readUTF()));
        var origin = BlockPos.of(in.readLong());
        var style = style(in.readUTF(), in.readUTF(), Rotation.valueOf(in.readUTF()));
        String fingerprint = in.readUTF();
        Status status = Status.valueOf(in.readUTF());
        String reason = in.readUTF();
        int builderLimit = bounded(in.readInt(), 1,
                format >= 5 ? PROJECT_BUILDERS : format == 1 ? MAX_LEGACY_BUILDERS : MAX_BUILDERS);
        int priority = bounded(in.readInt(), 0, MAX_PRIORITY);
        int grading = bounded(in.readInt(), 0, MAX_CHECKPOINT);
        boolean repairing = in.readBoolean();
        int inspection = bounded(in.readInt(), -1, MAX_CHECKPOINT);
        int repairTotal = bounded(in.readInt(), 0, MAX_CHECKPOINT);
        BitSet complete = readBits(in);
        BitSet repairs = readBits(in);
        int cutCount = bounded(in.readInt(), 0, MAX_CHECKPOINT);
        var cuts = new ArrayList<BlueprintSite.Cut>(cutCount);
        for (int index = 0; index < cutCount; index++) {
            var pos = BlockPos.of(in.readLong());
            var state = readBlock(in);
            cuts.add(new BlueprintSite.Cut(pos, state));
        }
        if (grading > cutCount) throw new IOException("Invalid terrain checkpoint");
        var project = new Project(id, realm, manager, GlobalPos.of(dimension, origin), style, fingerprint, List.copyOf(cuts));
        project.status = status;
        project.reason = switch (reason) {
            case "", "kingdomsofmc.blueprint.issue.foundation", "kingdomsofmc.blueprint.issue.needs_grading",
                    "kingdomsofmc.blueprint.issue.territory", "kingdomsofmc.blueprint.issue.veto",
                    "kingdomsofmc.blueprint.issue.mob_griefing" -> null;
            default -> reason;
        };
        project.priority = priority;
        project.grading = grading;
        project.repairing = repairing;
        project.inspection = inspection;
        project.repairTotal = repairTotal;
        project.completed.or(complete);
        project.repairs.or(repairs);
        int builderCount = bounded(in.readInt(), 0, builderLimit);
        for (int index = 0; index < builderCount; index++) {
            var builder = readUuid(in);
            if (project.builders.contains(builder)) throw new IOException("Duplicate builder");
            if (index < PROJECT_BUILDERS) project.builders.add(builder);
            else if (!project.evacuating.add(builder)) throw new IOException("Duplicate builder");
        }
        int items = bounded(in.readInt(), 0, MAX_STOCK_ENTRIES);
        for (int index = 0; index < items; index++) {
            var item = BuiltInRegistries.ITEM.getValue(Identifier.parse(in.readUTF()));
            int amount = bounded(in.readInt(), 1, MAX_STOCK_PER_ITEM);
            if (item == null || item == Items.AIR || project.stock.putIfAbsent(item, amount) != null) {
                throw new IOException("Invalid project item");
            }
        }
        if (format >= 2) project.foodCredit = bounded(in.readInt(), 0, WORK_UNITS_PER_MEAL - 1);
        if (format >= 3) project.prepaid = in.readBoolean();
        if (format >= 4) {
            int blocks = bounded(in.readInt(), 0, BuilderScaffoldAccess.MAX_BLOCKS);
            for (int index = 0; index < blocks; index++) {
                if (!project.scaffolds.add(BlockPos.of(in.readLong()))) throw new IOException("Duplicate scaffold coordinate");
            }
            project.clearingScaffolds = in.readBoolean();
            if (in.readBoolean()) project.accessTarget = BlockPos.of(in.readLong());
        }
        if (format >= 5) {
            int retiring = bounded(in.readInt(), 0, MAX_LEGACY_BUILDERS);
            for (int i = 0; i < retiring; i++) {
                UUID worker = readUuid(in);
                if (project.builders.contains(worker) || !project.evacuating.add(worker)) throw new IOException("Duplicate builder");
            }
        }
        if (format >= 6) {
            int blocks = bounded(in.readInt(), 0, BuilderRescue.MAX_BLOCKS);
            for (int i = 0; i < blocks; i++) {
                if (!project.rescueBlocks.add(BlockPos.of(in.readLong()))) throw new IOException("Duplicate rescue coordinate");
            }
            if (in.readBoolean()) {
                project.rescueWorker = readUuid(in);
                project.rescueExit = BlockPos.of(in.readLong());
            }
            if (in.readBoolean()) project.lastFooting = BlockPos.of(in.readLong());
        }
        if (format >= 7) project.buried = in.readBoolean();
        if (project.scaffolds.isEmpty()) project.evacuating.clear();
        return project;
    }

    private static void writeBits(DataOutputStream out, BitSet bits) throws IOException {
        long[] words = bits.toLongArray();
        out.writeInt(words.length);
        for (long word : words) out.writeLong(word);
    }

    private static BitSet readBits(DataInputStream in) throws IOException {
        int count = bounded(in.readInt(), 0, (MAX_CHECKPOINT + 63) / 64);
        long[] words = new long[count];
        for (int index = 0; index < count; index++) words[index] = in.readLong();
        return BitSet.valueOf(words);
    }

    private static void writeBlock(DataOutputStream out, BlockState state) throws IOException {
        out.writeUTF(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
        out.writeByte(state.getProperties().size());
        for (Property<?> property : state.getProperties()) {
            out.writeUTF(property.getName());
            out.writeUTF(stateName(state, property));
        }
    }

    private static BlockState readBlock(DataInputStream in) throws IOException {
        var block = BuiltInRegistries.BLOCK.getValue(Identifier.parse(in.readUTF()));
        if (block == null || block == Blocks.AIR) throw new IOException("Unknown terrain block");
        BlockState state = block.defaultBlockState();
        int properties = bounded(in.readUnsignedByte(), 0, state.getProperties().size());
        for (int index = 0; index < properties; index++) {
            var prop = block.getStateDefinition().getProperty(in.readUTF());
            if (prop == null) throw new IOException("Unknown terrain property");
            state = readProperty(state, prop, in.readUTF());
        }
        return state;
    }

    private static <T extends Comparable<T>> String stateName(BlockState state, Property<T> property) {
        return property.getName(state.getValue(property));
    }

    private static <T extends Comparable<T>> BlockState readProperty(BlockState state, Property<T> property, String value)
            throws IOException {
        return state.setValue(property, property.getValue(value).orElseThrow(() -> new IOException("Invalid terrain property")));
    }

    private static int bounded(int value, int min, int max) throws IOException {
        if (value < min || value > max) throw new IOException("Invalid construction checkpoint");
        return value;
    }

    private static UUID readUuid(DataInputStream in) throws IOException {
        return new UUID(in.readLong(), in.readLong());
    }

    private static void writeUuid(DataOutputStream out, UUID value) throws IOException {
        out.writeLong(value.getMostSignificantBits());
        out.writeLong(value.getLeastSignificantBits());
    }
}
