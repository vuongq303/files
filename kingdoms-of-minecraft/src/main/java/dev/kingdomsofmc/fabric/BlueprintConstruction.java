package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.medieval.world.Blueprint;
import dev.kingdomsofmc.fabric.medieval.world.BlueprintCatalog;
import dev.kingdomsofmc.fabric.medieval.world.BlueprintPlan;
import dev.kingdomsofmc.fabric.medieval.world.BlueprintPlan.Cell;
import dev.kingdomsofmc.fabric.medieval.world.BlueprintPlan.Phase;
import dev.kingdomsofmc.fabric.medieval.world.BlueprintPlan.Plan;
import dev.kingdomsofmc.fabric.medieval.world.BlueprintPlan.Step;
import dev.kingdomsofmc.fabric.medieval.world.KingdomMine;
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import dev.kingdomsofmc.fabric.villager.ProfessionActions;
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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.ShelfBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;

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
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** Server-thread project ledger and physical work for player-selected structure blueprints. */
public final class BlueprintConstruction {
    public enum Status { ACTIVE, PAUSED, WAITING_MATERIALS, WAITING_BUILDERS, BLOCKED, REPAIRING, COMPLETE, CANCELLED }
    public enum Action { PAUSE, RESUME, CANCEL, REPAIR, DEPOSIT, REFUND }

    public record Quote(Blueprint blueprint, Plan plan, boolean valid, String reasonKey, int grading,
                        Map<Item, Integer> required) {}

    public record View(UUID id, Identifier blueprint, String province, GlobalPos site, Rotation rotation,
                       int completed, int total, Status status, String reasonKey, Map<Item, Integer> missing,
                       List<UUID> builders, int builderLimit, int priority, Map<Item, Integer> stock, Phase phase) {
        public BlockPos origin() { return site.pos(); }
    }

    public record Worksite(UUID project, GlobalPos entrance, GlobalPos station) {}

    private record Model(Blueprint blueprint, Plan plan, Map<Block, List<BlockPos>> stations,
                         List<Blueprint.Block> integrity, Map<BlockPos, BlockState> blocks, List<BlockPos> clearance,
                         Set<BlockPos> clearanceCells) {}
    private record Style(Identifier id, String province, Rotation rotation) {}
    private record Candidate(int index, Villager actor) {}
    private record Change(Cell cell, BlockPos position, BlockState previous) {}
    private record ClearingStroke(BlockPos target, long impactAt) {}

    private static final int FORMAT = 3;
    private static final int MAX_SAVED_PROJECTS = 1_000_000;
    private static final int MAX_REALM_ACTIVE = 8;
    private static final int MAX_BUILDERS = 2;
    private static final int WORK_UNITS_PER_MEAL = 24;
    private static final int MAX_PRIORITY = 4;
    private static final Set<String> BARRACKS_DESIGNS = Set.of("barracks", "barracks_wide");
    private static final int MAX_CHECKPOINT = 450_000;
    private static final int MAX_STOCK_ENTRIES = 2_048;
    private static final int MAX_STOCK_PER_ITEM = 450_000;
    private static final int SCAN_WINDOW = 32;
    private static final int ACCESS_WINDOW = 96;
    private static final int BLOCKS_PER_TICK = 12;
    private static final int PROJECTS_PER_TICK = 4;
    private static final int PROBE_STEPS_PER_TICK = 96;
    private static final int CLEAR_WINDUP_TICKS = 7;
    private static final int CLEAR_RECOVERY_TICKS = 24;
    private static final int WORK_ACCESS_RETRY_LIMIT = 8;
    private static final int[] WORK_OFFSETS = {0, -2, 2, -4, 4};
    private static final int[] RETRY_OFFSETS = {0, -1, 1, -2, 2, -3, 3, -4, 4};
    private static final int ROUTE_ALTERNATIVES = 6;
    private static final double WORK_REACH_SQUARED = 7D * 7D;
    private static final double OVERHEAD_HORIZONTAL_REACH_SQUARED = 6.5D * 6.5D;
    private static final double OVERHEAD_HEIGHT = 24D;
    private static final Set<String> CONNECTION_PROPERTIES = Set.of("north", "east", "south", "west", "up", "down",
            "shape", "powered", "open", "occupied", "lit", "slot_0_occupied", "slot_1_occupied", "slot_2_occupied",
            "slot_3_occupied", "slot_4_occupied", "slot_5_occupied", "distance", "bottom", "age", "moisture", "snowy");

    private final Map<UUID, Project> projects = new LinkedHashMap<>();
    private final Map<UUID, Set<Project>> completed = new HashMap<>();
    private final List<Project> schedule = new ArrayList<>();
    private final List<Project> mines = new ArrayList<>();
    private final Map<UUID, UUID> builderAssignments = new HashMap<>();
    private final Map<UUID, Set<UUID>> realmBuilders = new HashMap<>();
    private final Map<UUID, Walk> walks = new HashMap<>();
    private final LinkedHashMap<Style, Model> models = new LinkedHashMap<>(32, 0.75F, true);
    private boolean dirty;
    private int cursor;
    private int mineCursor;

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
        final List<UUID> builders = new ArrayList<>();
        final Map<Item, Integer> stock = new HashMap<>();
        Map<Item, List<Item>> stockVariants;
        final Map<UUID, ClearingStroke> clearStrokes = new HashMap<>();
        int grading;
        int foodCredit;
        int builderLimit = 2;
        int priority = 2;
        int inspection = -1;
        int repairTotal;
        int accessCursor;
        int stalledUpdates;
        int clearanceCursor;
        boolean prepaid;
        boolean repairing;
        Status status = Status.ACTIVE;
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
            this.cuts = cuts;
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

    private record Walk(BlockPos target, WalkTarget order, double startDistance, long retryAt) {}

    public Quote quote(Session session, ServerPlayer actor, UUID realm, String blueprint, String province,
                       BlockPos origin, Rotation rotation, boolean grade) {
        Style style = style(blueprint, province, rotation);
        Model model = model(style);
        if (model == null) return new Quote(null, null, false, key("invalid_blueprint"), 0, Map.of());
        if (!realmMember(session, actor, realm)) return quote(model, "realm", 0);
        String issue = siteCollision(actor.level(), model.blueprint(), origin);
        if (issue != null) return quote(model, issue, 0);
        var survey = BlueprintSite.inspect(session, actor, model.blueprint(), origin, rotation,
                model.blocks(), model.clearanceCells());
        return quote(model, survey.issue(), survey.cuts().size());
    }

    private static Quote quote(Model model, String issue, int grading) {
        return new Quote(model.blueprint(), model.plan(), issue == null, issue == null ? null : key(issue),
                grading, model.plan().required());
    }

    public UUID start(Session session, ServerPlayer actor, UUID realm, String blueprint, String province,
                      BlockPos origin, Rotation rotation, boolean grade) {
        Style style = style(blueprint, province, rotation);
        Model model = model(style);
        if (model == null) throw rejected("invalid_blueprint");
        if (!realmMember(session, actor, realm)) throw rejected("realm");
        String overlap = siteCollision(actor.level(), model.blueprint(), origin);
        if (overlap != null) throw rejected(overlap);
        if (activeCount(realm) >= MAX_REALM_ACTIVE) throw rejected("limit");
        var survey = BlueprintSite.inspect(session, actor, model.blueprint(), origin, rotation,
                model.blocks(), model.clearanceCells());
        if (survey.issue() != null) throw rejected(survey.issue());
        var project = new Project(UUID.randomUUID(), realm, actor.getUUID(), GlobalPos.of(actor.level().dimension(), origin.immutable()),
                style, model.plan().fingerprint(), survey.cuts());
        var reserve = session.warehouse.reserveBlueprint(realm, model.plan().required());
        if (reserve == null) throw rejected("payment");
        project.prepaid = true;
        project.stock.putAll(reserve);
        projects.put(project.id, project);
        schedule.add(project);
        dirty = true;
        return project.id;
    }

    public List<View> projects(UUID realm) {
        return projects.values().stream().filter(project -> project.realm.equals(realm)).map(this::view).toList();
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
        Model model = verifiedModel(project);
        Plan plan = model == null ? null : model.plan();
        Phase phase = null;
        int total = 0;
        if (plan != null) {
            total = plan.steps().size() + project.cuts.size();
            phase = project.grading < project.cuts.size() && !project.repairing ? Phase.GRADING : phase(project, plan);
        }
        Map<Item, Integer> missing = payment(project, remaining(project, plan)).outstanding();
        int completed = project.grading + project.completed.cardinality();
        if (project.repairing) {
            total = project.repairTotal;
            completed = Math.max(0, total - project.repairs.cardinality());
        }
        return new View(project.id, project.style.id(), project.style.province(), project.site, project.style.rotation(),
                completed, total, project.status, project.reason, Map.copyOf(missing),
                List.copyOf(project.builders), project.builderLimit, project.priority, Map.copyOf(project.stock), phase);
    }

    public boolean action(Session session, ServerPlayer actor, UUID realm, UUID id, Action action) {
        Project project = authorized(session, actor, realm, id);
        switch (action) {
            case PAUSE -> {
                if (!project.running()) return false;
                project.status = Status.PAUSED;
                project.reason = null;
                release(project, session.server.getLevel(project.site.dimension()));
            }
            case RESUME -> {
                if (project.status != Status.PAUSED && project.status != Status.BLOCKED) return false;
                project.manager = actor.getUUID();
                project.status = project.repairing ? Status.REPAIRING : Status.ACTIVE;
                project.reason = null;
                project.nextUpdate = 0;
                project.nextBuilders = 0;
                if (!schedule.contains(project)) schedule.add(project);
            }
            case CANCEL -> {
                if (project.status == Status.CANCELLED || project.status == Status.COMPLETE) return false;
                project.status = project.repairing ? Status.COMPLETE : Status.CANCELLED;
                project.repairing = false;
                project.inspection = -1;
                project.repairTotal = 0;
                project.repairs.clear();
                project.reason = null;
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
                project.reason = null;
                project.nextUpdate = 0;
                project.nextBuilders = 0;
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

    public boolean changeBuilders(Session session, ServerPlayer actor, UUID realm, UUID projectId, int delta) {
        Project project = authorized(session, actor, realm, projectId);
        if (project.status == Status.CANCELLED) return false;
        int limit = Math.clamp((long) project.builderLimit + delta, 1, MAX_BUILDERS);
        if (limit == project.builderLimit) return false;
        project.builderLimit = limit;
        var level = session.server.getLevel(project.site.dimension());
        while (project.builders.size() > limit) {
            release(project, project.builders.removeLast(), level);
        }
        project.nextBuilders = 0;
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
        Project project = projects.get(builderAssignments.get(villager.getUUID()));
        return project != null && project.running() && project.status != Status.WAITING_MATERIALS
                && (project.status != Status.BLOCKED || key("builder_access").equals(project.reason))
                && project.site.dimension().equals(villager.level().dimension());
    }

    private int activeCount(UUID realm) {
        int count = 0;
        for (Project project : projects.values()) {
            if (project.realm.equals(realm) && project.status != Status.COMPLETE && project.status != Status.CANCELLED) count++;
        }
        return count;
    }

    public void tick(Session session, long now) {
        if (now % 20 == 0) updateMineDisplays(session);
        if (!session.server.getPlayerList().getPlayers().isEmpty() && !schedule.isEmpty()) {
            int processed = 0;
            int placed = 0;
            int scanned = 0;
            int scheduled = schedule.size();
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
                placed += update(session, project, now, BLOCKS_PER_TICK - placed);
            }
        }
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

    private int update(Session session, Project project, long now, int budget) {
        ServerLevel level = session.server.getLevel(project.site.dimension());
        if (level == null || !level.hasChunkAt(project.site.pos())) return waitFor(project, Status.BLOCKED, "unloaded");
        Model model = verifiedModel(project);
        if (model == null) return waitFor(project, Status.BLOCKED, "changed_blueprint");
        var plan = model.plan();
        if (project.inspection >= 0) return inspectRepairs(session, level, project, plan);
        if (project.grading >= project.cuts.size() && phase(project, plan) == null) {
            if (!project.repairing && project.clearanceCursor < model.clearance().size()) {
                return finishClearance(session, level, project, model, now);
            }
            project.repairing = false;
            project.status = Status.COMPLETE;
            project.reason = null;
            release(project, level);
            addCompleted(project);
            if (project.prepaid) refundToWarehouse(session, project);
            dirty = true;
            return 0;
        }
        if (!funded(session, project, Map.of())) {
            release(project, level);
            return waitFor(project, Status.WAITING_MATERIALS, "food");
        }
        if (project.status == Status.WAITING_MATERIALS && key("materials").equals(project.reason)
                && !canResumeConstruction(session, project, plan)) return 0;
        var workers = builders(session, level, project, now);
        if (workers.isEmpty()) return waitFor(project, Status.WAITING_BUILDERS, "workers");
        if (project.grading < project.cuts.size() && !project.repairing) {
            return grade(session, level, project, model, workers, now, budget);
        }
        return construct(session, level, project, plan, workers, now, budget);
    }

    private static boolean canResumeConstruction(Session session, Project project, Plan plan) {
        int first = next(project, 0);
        if (first < 0 || first >= plan.steps().size()) return false;
        Phase phase = plan.steps().get(first).phase();
        int stop = Math.min(first + SCAN_WINDOW, plan.steps().size());
        for (int index = first; index >= 0 && index < stop; index = next(project, index + 1)) {
            var step = plan.steps().get(index);
            if (step.phase() != phase) break;
            if (funded(session, project, step.costs())) return true;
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
        int placed = 0;
        var used = new ArrayList<Villager>();
        while (project.grading < project.cuts.size() && placed < budget && used.size() < workers.size()) {
            var cut = project.cuts.get(project.grading);
            BlockPos position = cut.position();
            BlockPos local = position.subtract(project.site.pos());
            BlockState expected = model.blocks().get(local);
            if (expected == null && !model.clearanceCells().contains(local)) {
                return waitFor(project, Status.BLOCKED, "changed_blueprint") + placed;
            }
            String issue = BlueprintSite.placementIssue(session, level, position);
            if (issue != null) return waitFor(project, Status.BLOCKED, issue) + placed;
            var current = level.getBlockState(position);
            if (BlueprintSite.obstructs(current, expected)) {
                boolean overhead = !mine(project);
                Villager worker = workerFor(workers, used, position, project.grading, overhead);
                used.add(worker);
                if (!reachable(worker, position, overhead) || occupied(level, position)) {
                    walk(level, worker, position, now, overhead, mine(project));
                    if (placed == 0 && project.grading > 0) {
                        placed += prepareAccess(session, level, project, model.plan(), workers,
                                next(project, 0), budget);
                    }
                    break;
                }
                if (!funded(session, project, Map.of())) {
                    release(project, level);
                    return waitFor(project, Status.WAITING_MATERIALS, "food") + placed;
                }
                String blocked = clear(session, level, project, worker, position, current, now);
                if (blocked != null) return clearanceBlocked(project, blocked) + placed;
            }
            project.grading++;
            placed++;
            dirty = true;
        }
        working(project);
        return placed;
    }

    private int finishClearance(Session session, ServerLevel level, Project project, Model model, long now) {
        int end = Math.min(project.clearanceCursor + PROBE_STEPS_PER_TICK, model.clearance().size());
        while (project.clearanceCursor < end) {
            BlockPos position = project.site.pos().offset(model.clearance().get(project.clearanceCursor));
            String issue = BlueprintSite.placementIssue(session, level, position);
            if (issue != null) return waitFor(project, Status.BLOCKED, issue);
            BlockState current = level.getBlockState(position);
            if (current.isAir()) {
                project.clearanceCursor++;
                continue;
            }
            if (!funded(session, project, Map.of())) {
                release(project, level);
                return waitFor(project, Status.WAITING_MATERIALS, "food");
            }
            var workers = builders(session, level, project, now);
            if (workers.isEmpty()) return waitFor(project, Status.WAITING_BUILDERS, "workers");
            boolean overhead = !mine(project);
            Villager worker = workerFor(workers, List.of(), position, project.clearanceCursor, overhead);
            if (!reachable(worker, position, overhead) || occupied(level, position)) {
                walk(level, worker, position, now, overhead, mine(project));
                return waitFor(project, Status.BLOCKED, "builder_access");
            }
            String blocked = clear(session, level, project, worker, position, current, now);
            if (blocked != null) return clearanceBlocked(project, blocked);
            project.clearanceCursor++;
            working(project);
            return 1;
        }
        return 0;
    }

    private int clearanceBlocked(Project project, String issue) {
        if (issue.isEmpty()) {
            working(project);
            return 0;
        }
        return waitFor(project, Status.BLOCKED, issue);
    }

    private int construct(Session session, ServerLevel level, Project project, Plan plan, List<Villager> workers, long now, int budget) {
        int first = next(project, 0);
        Phase phase = plan.steps().get(first).phase();
        int end = Math.min(first + SCAN_WINDOW, plan.steps().size());
        int placed = 0;
        String issue = null;
        boolean funded = false;
        boolean outOfReach = false;
        var used = new ArrayList<Villager>();
        for (int index = first; index >= 0 && index < end && used.size() < workers.size(); index = next(project, index + 1)) {
            Step unit = plan.steps().get(index);
            if (unit.phase() != phase) break;
            if (!funded(session, project, unit.costs())) continue;
            funded = true;
            BlockPos at = project.site.pos().offset(unit.cells().getFirst().offset());
            if (unit.cells().size() > budget - placed) break;
            String blocked = eligible(session, level, project, unit);
            if (blocked != null) {
                issue = blocked;
                continue;
            }
            var worker = workerFor(workers, used, at, index, true);
            used.add(worker);
            var candidate = new Candidate(index, worker);
            if (unit.cells().stream().anyMatch(cell -> !reachable(worker, project.site.pos().offset(cell.offset()), true))) {
                outOfReach = true;
                walk(level, worker, at, now, true, mine(project));
                continue;
            }
            boolean obstructed = false;
            for (var cell : unit.cells()) {
                BlockPos position = project.site.pos().offset(cell.offset());
                BlockState current = level.getBlockState(position);
                if (matchesProject(project, current, cell.state()) || !BlueprintSite.obstructs(current, cell.state())) continue;
                obstructed = true;
                if (occupied(level, position)) {
                    issue = "entity";
                } else {
                    String obstructionIssue = clear(session, level, project, worker, position, current, now);
                    if (obstructionIssue == null) placed++;
                    else if (!obstructionIssue.isEmpty()) issue = obstructionIssue;
                }
                break;
            }
            if (obstructed) continue;
            if (apply(session, level, project, unit, candidate)) {
                placed += unit.cells().size();
                if (placed >= budget) break;
            } else {
                issue = "placement";
            }
        }
        if (placed == 0 && outOfReach) project.stalledUpdates = Math.min(project.stalledUpdates + 1, WORK_ACCESS_RETRY_LIMIT);
        if (placed == 0 && outOfReach && !project.repairing && project.stalledUpdates >= 3) {
            placed = prepareAccess(session, level, project, plan, workers, first, budget);
        }
        if (placed > 0 || !outOfReach) project.stalledUpdates = 0;
        if (placed == 0 && outOfReach && issue == null && project.stalledUpdates >= WORK_ACCESS_RETRY_LIMIT) {
            waitFor(project, Status.BLOCKED, "builder_access");
        } else if (placed > 0 || funded && issue == null) working(project);
        else if (funded) waitFor(project, Status.BLOCKED, issue);
        else {
            release(project, level);
            waitFor(project, Status.WAITING_MATERIALS, funded(session, project, Map.of()) ? "materials" : "food");
        }
        return placed;
    }

    private int prepareAccess(Session session, ServerLevel level, Project project, Plan plan,
                              List<Villager> workers, int first, int budget) {
        int start = Math.max(first, project.accessCursor);
        int end = Math.min(plan.steps().size(), start + ACCESS_WINDOW);
        project.accessCursor = end == plan.steps().size() ? first : end;
        for (int index = project.completed.nextClearBit(start); index < end; index = project.completed.nextClearBit(index + 1)) {
            Step step = plan.steps().get(index);
            var cell = step.cells().getFirst();
            if (step.cells().size() > budget || !funded(session, project, step.costs())
                    || !(cell.state().getBlock() instanceof StairBlock || cell.state().is(Blocks.SCAFFOLDING)
                    || step.phase() == Phase.FLOORS)) continue;
            BlockPos position = project.site.pos().offset(cell.offset());
            var worker = workerFor(workers, List.of(), position, index, true);
            if (step.cells().stream().anyMatch(block -> !reachable(worker, project.site.pos().offset(block.offset()), true))
                    || eligible(session, level, project, step) != null) continue;
            // A floor or stair needed to reach the current level uses its normal paid blueprint unit.
            if (apply(session, level, project, step, new Candidate(index, worker))) return step.cells().size();
        }
        return 0;
    }

    private static String eligible(Session session, ServerLevel level, Project project, Step unit) {
        for (var cell : unit.cells()) {
            BlockPos pos = project.site.pos().offset(cell.offset());
            String issue = BlueprintSite.placementIssue(session, level, pos);
            if (issue != null) return issue;
        }
        return null;
    }

    private String clear(Session session, ServerLevel level, Project project, Villager worker, BlockPos position,
                         BlockState current, long now) {
        if (current.getDestroySpeed(level, position) < 0) return "unbreakable";
        UUID uuid = worker.getUUID();
        ClearingStroke stroke = project.clearStrokes.get(uuid);
        if (stroke == null || now - stroke.impactAt() > CLEAR_RECOVERY_TICKS
                || stroke.target() != null && !stroke.target().equals(position)) {
            project.clearStrokes.put(uuid, new ClearingStroke(position, now + CLEAR_WINDUP_TICKS));
            project.nextUpdate = Math.min(project.nextUpdate, now + CLEAR_WINDUP_TICKS);
            lookAtWork(worker, position);
            ProfessionActions.playBuildStroke(worker, ProfessionActions.Action.BUILD_CLEAR, CLEAR_WINDUP_TICKS);
            return "";
        }
        if (now < stroke.impactAt()) return "";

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
                () -> level.setBlock(position, Blocks.AIR.defaultBlockState(), flags))) {
            project.nextUpdate = Math.max(project.nextUpdate, now + 40);
            return "warehouse_full";
        }
        project.clearStrokes.put(uuid, new ClearingStroke(null, now));
        lookAtWork(worker, position);
        ProfessionActions.playBuildImpact(worker, ProfessionActions.Action.BUILD_CLEAR);
        current.getBlock().spawnDestroyParticles(level, position, current);
        level.gameEvent(GameEvent.BLOCK_DESTROY, position, GameEvent.Context.of(worker, current));
        return null;
    }

    private boolean apply(Session session, ServerLevel level, Project project, Step unit, Candidate candidate) {
        var changed = new ArrayList<Change>();
        for (var cell : unit.cells()) {
            var pos = project.site.pos().offset(cell.offset());
            var previous = level.getBlockState(pos);
            if (matchesProject(project, previous, cell.state())) continue;
            if (!replaceable(previous, cell.state()) || occupied(level, pos)) {
                return false;
            }
            changed.add(new Change(cell, pos, previous));
        }

        if (!changed.isEmpty() && !paid(session, project, unit.costs(), () -> stage(level, project, changed))) return false;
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
        project.completed.set(candidate.index());
        project.repairs.clear(candidate.index());
        if (!changed.isEmpty()) {
            lookAtWork(candidate.actor(), changed.getFirst().position());
            ProfessionActions.playBuildImpact(candidate.actor(), ProfessionActions.Action.BUILD);
        }
        dirty = true;
        return true;
    }

    private static boolean stage(ServerLevel level, Project project, List<Change> changed) {
        int applied = 0;
        for (var change : changed) {
            if (!level.setBlock(change.position(), change.cell().state(), Block.UPDATE_KNOWN_SHAPE)) {
                undo(level, changed, applied);
                return false;
            }
            applied++;
        }
        for (var change : changed) {
            var cell = change.cell();
            var pos = change.position();
            if ((!cell.state().canSurvive(level, pos) && !authoredFarmerLantern(level, project, cell, pos))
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
        // A paid neighboring source can flow into a later paid source cell while work is in progress.
        return current.isAir() || expected.getBlock() instanceof LiquidBlock && current.is(expected.getBlock())
                && expected.getFluidState().isSource() && !current.getFluidState().isSource();
    }

    private static boolean matchesProject(Project project, BlockState current, BlockState expected) {
        return (mine(project) && expected.is(KingdomMine.CASE.getBlock()) && KingdomMine.isSample(current))
                || matches(current, expected);
    }

    static boolean matches(BlockState current, BlockState expected) {
        if (current == expected) return true;
        if (!current.is(expected.getBlock())) return false;
        for (var prop : expected.getProperties()) {
            if (!CONNECTION_PROPERTIES.contains(prop.getName()) && !Objects.equals(current.getValue(prop), expected.getValue(prop))) {
                return false;
            }
        }
        return true;
    }

    private static boolean occupied(ServerLevel level, BlockPos pos) {
        return !level.getEntitiesOfClass(LivingEntity.class, new AABB(pos), actor -> !actor.isSpectator()).isEmpty();
    }

    private List<Villager> builders(Session session, ServerLevel level, Project project, long now) {
        if (now >= project.nextBuilders) {
            project.nextBuilders = now + 40 + Math.floorMod(project.id.hashCode(), 7);
            if (project.builders.removeIf(id -> {
                if (level.getEntity(id) instanceof Villager actor && qualified(session, project, actor)) {
                    if (assign(project, id)) return false;
                }
                release(project, id, level);
                return true;
            })) dirty = true;
            if (project.builders.size() < project.builderLimit
                    && realmBuilders.getOrDefault(project.realm, Set.of()).size() < MAX_BUILDERS) {
                var candidates = session.settlements.loadedBuilders(project.realm).stream()
                        .filter(actor -> actor.level() == level && level.isPositionEntityTicking(actor.blockPosition())
                                && qualified(session, project, actor) && !builderAssignments.containsKey(actor.getUUID()))
                        .sorted(Comparator.comparingDouble((Villager actor) -> project.site.pos().distToCenterSqr(actor.position()))
                                .thenComparing(Villager::getUUID))
                        .limit(project.builderLimit - project.builders.size()).toList();
                for (var actor : candidates) {
                    if (project.builders.size() >= project.builderLimit) break;
                    if (!assign(project, actor.getUUID())) break;
                    project.builders.add(actor.getUUID());
                    dirty = true;
                }
            }
        }
        var active = new ArrayList<Villager>();
        for (UUID id : project.builders) {
            if (project.id.equals(builderAssignments.get(id)) && level.getEntity(id) instanceof Villager actor
                    && qualified(session, project, actor) && level.isPositionEntityTicking(actor.blockPosition())
                    && !actor.isSleeping() && !actor.isPassenger() && !actor.isTrading()
                    && !actor.getBrain().isActive(Activity.HIDE) && !actor.getBrain().isActive(Activity.RAID)
                    && !actor.getBrain().isActive(Activity.PRE_RAID) && session.settlements.permitsCivilianWork(actor)) {
                active.add(actor);
            }
        }
        return active;
    }

    private boolean assign(Project project, UUID id) {
        UUID existing = builderAssignments.get(id);
        if (existing != null) return project.id.equals(existing);
        Set<UUID> owned = realmBuilders.computeIfAbsent(project.realm, ignored -> new HashSet<>());
        if (owned.size() >= MAX_BUILDERS) return false;
        owned.add(id);
        builderAssignments.put(id, project.id);
        return true;
    }

    private static boolean qualified(Session session, Project project, Villager actor) {
        return actor.isAlive() && !actor.isBaby() && !actor.isNoAi()
                && session.territories.realmOf(actor).filter(project.realm::equals).isPresent()
                && session.roster.find(actor.getUUID()).map(profile -> profile.role() == Role.BUILDER).orElse(false);
    }

    private static Villager workerFor(List<Villager> workers, List<Villager> used, BlockPos target, int seed, boolean overhead) {
        Villager best = null;
        boolean inReach = false;
        double nearest = Double.POSITIVE_INFINITY;
        var cell = new AABB(target);
        for (int offset = 0; offset < workers.size(); offset++) {
            Villager candidate = workers.get((offset + seed) % workers.size());
            if (used.contains(candidate)) continue;
            if (cell.intersects(candidate.getBoundingBox())) return candidate;
            double distance = target.distToCenterSqr(candidate.getX(), candidate.getY(), candidate.getZ());
            boolean ready = reachable(candidate, target, overhead);
            if (ready && !inReach || ready == inReach && distance < nearest) {
                best = candidate;
                nearest = distance;
                inReach = ready;
            }
        }
        return best;
    }

    private static boolean reachable(Villager actor, BlockPos target, boolean overhead) {
        return reachFrom(target, actor.getX(), actor.getY(), actor.getZ(), actor.getEyeHeight(), overhead)
                && !actor.getBoundingBox().intersects(new AABB(target));
    }

    private static boolean reachFrom(BlockPos target, double x, double y, double z, double eyeHeight, boolean overhead) {
        double dx = target.getX() + 0.5D - x;
        double dy = target.getY() + 0.5D - y;
        double dz = target.getZ() + 0.5D - z;
        double horizontal = dx * dx + dz * dz;
        double aboveEye = dy - eyeHeight;
        return horizontal + dy * dy <= WORK_REACH_SQUARED
                || overhead && aboveEye > 0 && aboveEye <= OVERHEAD_HEIGHT && horizontal <= OVERHEAD_HORIZONTAL_REACH_SQUARED;
    }

    private void walk(ServerLevel level, Villager actor, BlockPos work, long now, boolean overhead, boolean mine) {
        Walk previous = walks.get(actor.getUUID());
        var brain = actor.getBrain();
        var navigation = actor.getNavigation();
        boolean sameApproach = previous != null && previous.target() != null && reachFrom(work, previous.target().getX() + 0.5D,
                previous.target().getY(), previous.target().getZ() + 0.5D, actor.getEyeHeight(), overhead);
        if (sameApproach && navigation.isInProgress() && !navigation.isStuck()
                && brain.getMemory(MemoryModuleType.WALK_TARGET).orElse(null) == previous.order()) return;
        if (previous != null && now < previous.retryAt()) return;
        boolean retryRoute = sameApproach && !navigation.isInProgress()
                && (navigation.isStuck() || brain.hasMemoryValue(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE));
        var alternatives = retryRoute ? new ArrayList<BlockPos>() : null;
        int[] offsets = retryRoute ? RETRY_OFFSETS : WORK_OFFSETS;
        BlockPos best = null;
        double nearest = Double.POSITIVE_INFINITY;
        BlockPos.MutableBlockPos candidate = new BlockPos.MutableBlockPos();
        int workY = work.getY();
        int actorY = actor.blockPosition().getY();
        int fromY = overhead ? Math.min(workY - 6, actorY - 2) : workY - 6;
        int nearTop = workY + (mine ? 5 : 1);
        int toY = overhead ? Math.max(nearTop, actorY + 2) : nearTop;
        for (int y = fromY; y <= toY; y++) {
            if ((y < workY - 6 || y > nearTop) && Math.abs(y - actorY) > 2) continue;
            for (int x : offsets) {
                for (int z : offsets) {
                    if (x == 0 && z == 0) continue;
                    candidate.set(work.getX() + x, y, work.getZ() + z);
                    if (!reachFrom(work, candidate.getX() + 0.5D, y, candidate.getZ() + 0.5D, actor.getEyeHeight(), overhead)
                            || !level.hasChunkAt(candidate)
                            || !level.isInsideBuildHeight(candidate) || !level.isInsideBuildHeight(candidate.above())) continue;
                    double cost = candidate.distToCenterSqr(actor.getX(), actor.getY(), actor.getZ());
                    if (sameApproach && !retryRoute && candidate.equals(previous.target())
                            && cost > 2.25D && cost >= previous.startDistance() - 1.0D) continue;
                    if (retryRoute && candidate.equals(previous.target())) continue;
                    var support = level.getBlockState(candidate.below());
                    if ((!retryRoute && cost >= nearest) || !level.getBlockState(candidate).isAir() || !level.getBlockState(candidate.above()).isAir()
                            || !(support.isFaceSturdy(level, candidate.below(), Direction.UP)
                            || support.getBlock() instanceof StairBlock)) continue;
                    if (retryRoute) alternatives.add(candidate.immutable());
                    if (cost < nearest) {
                        best = candidate.immutable();
                        nearest = cost;
                    }
                }
            }
        }
        if (retryRoute && !alternatives.isEmpty()) {
            // Probe several nearby standing positions in one retry. The ordinary Brain walk
            // still owns movement once a usable approach has been chosen.
            var path = navigation.createPath(alternatives.stream()
                    .sorted(Comparator.comparingDouble(pos -> pos.distToCenterSqr(actor.position())))
                    .limit(ROUTE_ALTERNATIVES), 0);
            if (path != null && (path.canReach() || path.getNodeCount() >= 3)) {
                best = path.getTarget();
                nearest = best.distToCenterSqr(actor.position());
            } else best = null;
        }
        if (best == null) {
            walks.put(actor.getUUID(), new Walk(null, null, 0, now + 30));
            return;
        }
        var order = new WalkTarget(best, 0.75F, 0);
        walks.put(actor.getUUID(), new Walk(best, order, nearest, now + 24));
        brain.setMemory(MemoryModuleType.WALK_TARGET, order);
    }

    private static void lookAtWork(Villager worker, BlockPos position) {
        worker.getLookControl().setLookAt(position.getX() + 0.5, position.getY() + 0.5,
                position.getZ() + 0.5, 30, 30);
    }

    private void release(Project project, ServerLevel level) {
        for (UUID id : project.builders) release(project, id, level);
    }

    private void release(Project project, UUID id, ServerLevel level) {
        if (!builderAssignments.remove(id, project.id)) return;
        project.clearStrokes.remove(id);
        var owned = realmBuilders.get(project.realm);
        if (owned != null && owned.remove(id) && owned.isEmpty()) realmBuilders.remove(project.realm);
        Walk walk = walks.remove(id);
        if (walk == null || level == null || !(level.getEntity(id) instanceof Villager actor)) return;
        var brain = actor.getBrain();
        if (brain.getMemory(MemoryModuleType.WALK_TARGET).orElse(null) == walk.order()) {
            brain.eraseMemory(MemoryModuleType.WALK_TARGET);
        }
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

    private void working(Project project) {
        Status status = project.repairing ? Status.REPAIRING : Status.ACTIVE;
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
        Model result = new Model(blueprint, BlueprintPlan.compute(blueprint), stations, integrity(blueprint, style.rotation()),
                Map.copyOf(blocks), clearance, Set.copyOf(clearanceCells));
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
            copy.status = project.status;
            copy.reason = project.reason;
            copy.grading = project.grading;
            copy.foodCredit = project.foodCredit;
            copy.builderLimit = project.builderLimit;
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
                if (project.running()) result.schedule.add(project);
                if (project.status == Status.COMPLETE) result.addCompleted(project);
            }
            if (in.read() != -1) throw new IOException("Trailing project data");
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
        out.writeInt(project.builderLimit);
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
        int builderLimit = bounded(in.readInt(), 1, format == 1 ? 8 : MAX_BUILDERS);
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
        project.builderLimit = Math.min(MAX_BUILDERS, builderLimit);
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
            if (index < project.builderLimit) project.builders.add(builder);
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
