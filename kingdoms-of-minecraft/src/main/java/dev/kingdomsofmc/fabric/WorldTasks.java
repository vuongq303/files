package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.building.Blueprint;
import dev.kingdomsofmc.building.Blueprint.Material;
import dev.kingdomsofmc.building.Blueprint.Placement;
import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.core.Kingdoms.Land;
import dev.kingdomsofmc.core.Kingdoms.Realm;
import dev.kingdomsofmc.core.Kingdoms.Resource;
import dev.kingdomsofmc.simulation.NpcRoster;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import dev.kingdomsofmc.fabric.wanderer.Wanderers;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.gamerules.GameRules;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/** Server-thread work for explicitly designated projects and wheat fields. */
public final class WorldTasks {
    private static final int STORE_VERSION = 1;
    private static final int MAX_SITES = 128;
    private static final int MAX_OWNERS_PER_UPDATE = 16;
    private static final int FIELD_RADIUS = 4;
    private static final double OWNER_RANGE_SQUARED = 32 * 32;
    private static final double FARM_REACH_SQUARED = 2.5 * 2.5;
    private static final double BUILD_REACH_SQUARED = 7 * 7;
    private static final double WALK_SPEED = 0.65;

    private final Map<UUID, Site> fields = new HashMap<>();
    private final Map<UUID, Project> projects = new HashMap<>();
    private int ownerCursor;
    private boolean dirty;

    public String markField(ServerPlayer player, Kingdoms kingdoms) {
        ServerLevel level = levelOf(player);
        UUID owner = player.getUUID();
        Realm realm = requireRealm(kingdoms, owner);
        Site site = new Site(dimension(level), player.blockPosition());
        requireAccessible(player, level, site.origin());
        if (!owns(level, realm, site, site.origin())) {
            throw new IllegalStateException("Mark the field inside your claimed chunk.");
        }
        if (findWheat(player, level, site, false) == null) {
            throw new IllegalStateException("Stand at crop height near planted wheat on farmland.");
        }
        if (fields.size() >= MAX_SITES && !fields.containsKey(owner)) {
            throw new IllegalStateException("The server field limit has been reached.");
        }
        fields.put(owner, site);
        dirty = true;
        return site.origin().toShortString();
    }

    public boolean clearField(ServerPlayer player) {
        boolean removed = fields.remove(player.getUUID()) != null;
        dirty |= removed;
        return removed;
    }

    public String startBuild(ServerPlayer player, Kingdoms kingdoms, String blueprint) {
        ServerLevel level = levelOf(player);
        UUID owner = player.getUUID();
        Realm realm = requireRealm(kingdoms, owner);
        Blueprint model = Blueprint.named(blueprint);
        Project previous = projects.get(owner);
        if (previous != null && !previous.finished()) {
            throw new IllegalStateException("Finish or cancel the current project before starting another.");
        }
        if (projects.size() >= MAX_SITES && previous == null) {
            throw new IllegalStateException("The server building project limit has been reached.");
        }
        BlockPos origin = player.blockPosition();
        Site site = new Site(dimension(level), origin);
        validateSite(player, level, realm, site, model.height());
        if (!canAfford(realm, Resource.WOOD, model.wood()) || !canAfford(realm, Resource.STONE, model.stone())) {
            throw new IllegalStateException("This project requires " + model.wood() + " wood and " + model.stone() + " stone in your stock.");
        }
        Project project = new Project(site, model, 0);
        projects.put(owner, project);
        dirty = true;
        return describe(project);
    }

    public boolean activeProjectAt(UUID realmOwner, GlobalPos site) {
        var project = projects.get(realmOwner);
        return project != null && !project.finished() && project.site().origin().equals(site.pos())
                && project.site().dimension().equals(site.dimension().identifier().toString());
    }

    public String buildStatus(ServerPlayer player) {
        Project project = projects.get(player.getUUID());
        return project == null ? "" : describe(project);
    }

    public boolean cancelBuild(ServerPlayer player) {
        boolean removed = projects.remove(player.getUUID()) != null;
        dirty |= removed;
        return removed;
    }

    public void remove(UUID owner) {
        dirty |= fields.remove(owner) != null;
        dirty |= projects.remove(owner) != null;
    }

    boolean hasAssignment(Villager worker, Kingdoms kingdoms, NpcRoster roster) {
        if (!(worker.level() instanceof ServerLevel level)) return false;
        UUID owner = kingdoms.citizenOwner(worker.getUUID()).orElse(null);
        if (owner == null) return false;
        Role role = roster.find(worker.getUUID()).map(NpcRoster.Profile::role).orElse(null);
        Project project = projects.get(owner);
        Site site = role == Role.FARMER ? fields.get(owner)
                : role == Role.BUILDER && project != null && !project.finished() ? project.site() : null;
        return site != null && site.dimension().equals(dimension(level))
                && distanceSquared(worker, site.origin()) < OWNER_RANGE_SQUARED;
    }

    public void tick(MinecraftServer server, Kingdoms kingdoms, NpcRoster roster,
                     Predicate<Villager> mayWork, long now) {
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        if (players.isEmpty()) {
            ownerCursor = 0;
            return;
        }
        int offset = Math.floorMod(ownerCursor, players.size());
        for (int i = 0; i < Math.min(MAX_OWNERS_PER_UPDATE, players.size()); i++) {
            ServerPlayer player = players.get((offset + i) % players.size());
            UUID owner = player.getUUID();
            Site field = fields.get(owner);
            Project project = projects.get(owner);
            if (player.isSpectator() || (field == null && (project == null || project.finished()))) {
                continue;
            }
            Realm realm = kingdoms.realm(owner).orElse(null);
            if (realm == null) {
                remove(owner);
                continue;
            }
            ServerLevel level = levelOf(player);
            if (field != null && active(player, level, realm, field)) {
                farm(player, level, kingdoms, realm, field, roster, mayWork);
            }
            if (project != null && !project.finished() && active(player, level, realm, project.site())) {
                build(player, level, kingdoms, realm, project, roster, mayWork);
            }
        }
        ownerCursor = (offset + MAX_OWNERS_PER_UPDATE) % players.size();
    }

    private static void farm(ServerPlayer player, ServerLevel level, Kingdoms kingdoms, Realm realm, Site site,
                             NpcRoster roster, Predicate<Villager> mayWork) {
        Villager worker = findWorker(level, realm, roster, Role.FARMER, site.origin(), mayWork);
        if (worker == null) {
            return;
        }
        BlockPos target = findWheat(player, level, site, true);
        if (target == null || !owns(level, realm, site, target)) {
            return;
        }
        if (distanceSquared(worker, target) > FARM_REACH_SQUARED) {
            walkToward(worker, target);
            return;
        }
        if (!permitsWork(level, target, worker, Blocks.WHEAT.defaultBlockState())) {
            return;
        }
        try {
            kingdoms.add(realm.owner(), Resource.FOOD, 1);
        } catch (IllegalArgumentException | IllegalStateException unavailable) {
            return;
        }
        if (!level.setBlockAndUpdate(target, Blocks.WHEAT.defaultBlockState())) {
            kingdoms.spend(realm.owner(), Resource.FOOD, 1);
            return;
        }
        worker.getNavigation().stop();
        equipWorkTool(worker, Items.WOODEN_HOE);
        worker.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT);
    }

    private void build(ServerPlayer player, ServerLevel level, Kingdoms kingdoms, Realm realm, Project project,
                       NpcRoster roster, Predicate<Villager> mayWork) {
        Placement next = project.blueprint().placements().get(project.progress());
        Site site = project.site();
        BlockPos target = site.origin().offset(next.x(), next.y(), next.z());
        if (!accessible(player, level, target) || !owns(level, realm, site, target)) {
            return;
        }
        BlockState expected = blockFor(next.material());
        Resource cost = next.material().resource();
        BlockState current = level.getBlockState(target);
        if (current.is(expected.getBlock())) {
            // A committed Minecraft chunk may reach disk before the task snapshot.
            advanceProject(realm.owner(), project);
            return;
        }
        if (!current.isAir()) {
            return;
        }
        Villager worker = findWorker(level, realm, roster, Role.BUILDER, site.origin(), mayWork);
        if (worker == null) {
            return;
        }
        AABB targetArea = new AABB(target);
        if (distanceSquared(worker, target) > BUILD_REACH_SQUARED || worker.getBoundingBox().intersects(targetArea)) {
            walkToBuildEdge(player, level, worker, site.origin(), target);
            return;
        }
        if (!level.getEntitiesOfClass(LivingEntity.class, targetArea, living -> !living.isSpectator()).isEmpty()
            || !permitsWork(level, target, worker, expected) || !expected.canSurvive(level, target)) {
            return;
        }
        try {
            kingdoms.spend(realm.owner(), cost, 1);
        } catch (IllegalArgumentException | IllegalStateException unavailable) {
            return;
        }
        if (!level.setBlockAndUpdate(target, expected)) {
            kingdoms.add(realm.owner(), cost, 1);
            return;
        }
        worker.getNavigation().stop();
        equipWorkTool(worker, Items.WOODEN_AXE);
        worker.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT);
        advanceProject(realm.owner(), project);
    }

    private static boolean permitsWork(ServerLevel level, BlockPos target, Villager worker, BlockState replacement) {
        return level.getGameRules().get(GameRules.MOB_GRIEFING)
                && SettlementBlockEvents.BEFORE_CHANGE.invoker().allow(level, target, worker, replacement);
    }

    private static void equipWorkTool(Villager worker, Item tool) {
        ItemStack held = worker.getMainHandItem();
        if (held.isEmpty() || (hasIssuedWorkTool(worker) && !held.is(tool))) {
            worker.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(tool));
            worker.setDropChance(EquipmentSlot.MAINHAND, 0.0F);
            worker.addTag("kingdomsofmc.work_tool");
        }
    }

    static boolean hasIssuedWorkTool(Villager worker) {
        ItemStack held = worker.getMainHandItem();
        return worker.entityTags().contains("kingdomsofmc.work_tool")
                && (held.is(Items.WOODEN_HOE) || held.is(Items.WOODEN_AXE));
    }

    private void advanceProject(UUID owner, Project project) {
        projects.put(owner, new Project(project.site(), project.blueprint(), project.progress() + 1));
        dirty = true;
    }

    private static Villager findWorker(ServerLevel level, Realm realm, NpcRoster roster, Role role, BlockPos site,
                                       Predicate<Villager> mayWork) {
        Villager nearest = null;
        double bestDistance = OWNER_RANGE_SQUARED;
        var nearby = new AABB(site).inflate(Math.sqrt(OWNER_RANGE_SQUARED));
        for (Villager villager : level.getEntitiesOfClass(Villager.class, nearby, worker -> worker.isAlive()
                && !worker.isBaby() && !worker.isSleeping() && realm.citizens().contains(worker.getUUID())
                && roster.find(worker.getUUID()).map(NpcRoster.Profile::role).orElse(null) == role
                && Wanderers.profession(worker) == null && Wanderers.orders(worker) == null && mayWork.test(worker))) {
            double distance = distanceSquared(villager, site);
            if (distance >= bestDistance) continue;
            nearest = villager;
            bestDistance = distance;
        }
        return nearest;
    }

    private static BlockPos findWheat(ServerPlayer player, ServerLevel level, Site site, boolean mature) {
        CropBlock wheat = (CropBlock) Blocks.WHEAT;
        BlockPos origin = site.origin();
        BlockPos nearest = null;
        int bestDistance = Integer.MAX_VALUE;
        for (int x = -FIELD_RADIUS; x <= FIELD_RADIUS; x++) {
            for (int z = -FIELD_RADIUS; z <= FIELD_RADIUS; z++) {
                int distance = x * x + z * z;
                if (distance >= bestDistance) {
                    continue;
                }
                BlockPos candidate = origin.offset(x, 0, z);
                if (!sameChunk(origin, candidate) || !accessible(player, level, candidate)) {
                    continue;
                }
                BlockState crop = level.getBlockState(candidate);
                if (crop.is(Blocks.WHEAT) && (!mature || wheat.isMaxAge(crop))
                    && level.getBlockState(candidate.below()).is(Blocks.FARMLAND)) {
                    nearest = candidate;
                    bestDistance = distance;
                }
            }
        }
        return nearest;
    }

    private static void walkToward(Villager villager, BlockPos block) {
        var navigation = villager.getNavigation();
        if (navigation.isInProgress() && block.equals(navigation.getTargetPos())) return;
        navigation.moveTo(block.getX() + 0.5, block.getY(), block.getZ() + 0.5, WALK_SPEED);
    }

    private static void walkToBuildEdge(ServerPlayer player, ServerLevel level, Villager worker, BlockPos origin, BlockPos target) {
        int x = target.getX();
        int y = origin.getY();
        int z = target.getZ();
        List<BlockPos> candidates = List.of(
            new BlockPos(origin.getX() - 1, y, z), new BlockPos(origin.getX() + Blueprint.WIDTH, y, z),
            new BlockPos(x, y, origin.getZ() - 1), new BlockPos(x, y, origin.getZ() + Blueprint.WIDTH)
        );
        BlockPos nearest = null;
        double nearestDistance = Double.MAX_VALUE;
        for (BlockPos candidate : candidates) {
            double distance = distanceSquared(worker, candidate);
            if (distance < nearestDistance
                && target.distToCenterSqr(candidate.getX() + 0.5, candidate.getY(), candidate.getZ() + 0.5) <= BUILD_REACH_SQUARED
                && accessible(player, level, candidate)
                && level.getBlockState(candidate).isAir()
                && level.getBlockState(candidate.above()).isAir()
                && level.getBlockState(candidate.below()).isFaceSturdy(level, candidate.below(), Direction.UP)) {
                nearest = candidate;
                nearestDistance = distance;
            }
        }
        if (nearest != null) {
            walkToward(worker, nearest);
        }
    }

    private static double distanceSquared(LivingEntity entity, BlockPos pos) {
        return pos.distToCenterSqr(entity.getX(), entity.getY(), entity.getZ());
    }

    private static boolean active(ServerPlayer player, ServerLevel level, Realm realm, Site site) {
        return dimension(level).equals(site.dimension())
            && distanceSquared(player, site.origin()) <= OWNER_RANGE_SQUARED
            && accessible(player, level, site.origin())
            && owns(level, realm, site, site.origin());
    }

    private static void validateSite(ServerPlayer player, ServerLevel level, Realm realm, Site site, int height) {
        BlockPos origin = site.origin();
        for (int x = 0; x < Blueprint.WIDTH; x++) {
            for (int z = 0; z < Blueprint.WIDTH; z++) {
                BlockPos bottom = origin.offset(x, 0, z);
                if (!owns(level, realm, site, bottom) || !owns(level, realm, site, bottom.above(height - 1))) {
                    throw new IllegalStateException("The entire 5×5 project must fit inside your territory.");
                }
                requireAccessible(player, level, bottom.below());
                if (!level.getBlockState(bottom.below()).isFaceSturdy(level, bottom.below(), Direction.UP)) {
                    throw new IllegalStateException("The 5×5 plot needs a flat, solid foundation one block below your feet.");
                }
                for (int y = 0; y < height; y++) {
                    BlockPos target = bottom.above(y);
                    requireAccessible(player, level, target);
                    if (!level.getBlockState(target).isAir()) {
                        throw new IllegalStateException("Clear the plot and the air above it before starting construction.");
                    }
                }
            }
        }
    }

    private static void requireAccessible(ServerPlayer player, ServerLevel level, BlockPos pos) {
        if (!accessible(player, level, pos)) {
            throw new IllegalStateException("The worksite must be loaded and allow block changes.");
        }
    }

    private static boolean accessible(ServerPlayer player, ServerLevel level, BlockPos pos) {
        return level.isInsideBuildHeight(pos.getY()) && level.hasChunkAt(pos)
            && level.getWorldBorder().isWithinBounds(pos) && player.mayInteract(level, pos);
    }

    private static Realm requireRealm(Kingdoms kingdoms, UUID owner) {
        return kingdoms.realm(owner).orElseThrow(() -> new IllegalStateException("Found a kingdom first."));
    }

    private static boolean owns(ServerLevel level, Realm realm, Site site, BlockPos pos) {
        var territories = KingdomsMod.territories(level.getServer());
        if (territories != null && territories.at(level, pos).filter(area -> !area.legacy()
                && area.realmId().equals(realm.owner())).isPresent()) return true;
        return sameChunk(site.origin(), pos) && realm.claims().contains(new Land(site.dimension(), pos.getX() >> 4, pos.getZ() >> 4));
    }

    private static boolean sameChunk(BlockPos first, BlockPos second) {
        return (first.getX() >> 4) == (second.getX() >> 4) && (first.getZ() >> 4) == (second.getZ() >> 4);
    }

    private static boolean canAfford(Realm realm, Resource resource, int amount) {
        return realm.resources().getOrDefault(resource, 0) >= amount;
    }

    private static ServerLevel levelOf(ServerPlayer player) {
        return (ServerLevel) player.level();
    }

    private static String dimension(ServerLevel level) {
        return level.dimension().identifier().toString();
    }

    private static String describe(Project project) {
        return project.blueprint().id() + " @ " + project.site().origin().toShortString() + " ["
            + project.progress() + "/" + project.blueprint().placements().size() + "]";
    }

    public boolean dirty() {
        return dirty;
    }

    public WorldTasks snapshot() {
        WorldTasks result = new WorldTasks();
        result.fields.putAll(fields);
        result.projects.putAll(projects);
        result.dirty = dirty;
        return result;
    }

    public void markClean() {
        dirty = false;
    }

    public void markDirty() {
        dirty = true;
    }

    public static WorldTasks load(Path path) throws IOException {
        WorldTasks tasks = new WorldTasks();
        try (DataInputStream input = new DataInputStream(new BufferedInputStream(Files.newInputStream(path)))) {
            if (input.readInt() != STORE_VERSION) {
                throw new IOException("Unsupported worksite data version.");
            }
            int count = readCount(input);
            for (int i = 0; i < count; i++) {
                UUID owner = readOwner(input);
                if (tasks.fields.putIfAbsent(owner, readSite(input)) != null) {
                    throw new IOException("Duplicate field owner.");
                }
            }
            count = readCount(input);
            for (int i = 0; i < count; i++) {
                UUID owner = readOwner(input);
                Site site = readSite(input);
                Blueprint blueprint = Blueprint.named(input.readUTF());
                int progress = input.readInt();
                if (progress < 0 || progress > blueprint.placements().size()) {
                    throw new IOException("Invalid building progress.");
                }
                if (tasks.projects.putIfAbsent(owner, new Project(site, blueprint, progress)) != null) {
                    throw new IOException("Duplicate building owner.");
                }
            }
            if (input.read() != -1) {
                throw new IOException("Trailing worksite data.");
            }
        } catch (NoSuchFileException absent) {
            return new WorldTasks();
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid worksite data.", invalid);
        }
        return tasks;
    }

    public void save(Path path) throws IOException {
        Path file = path.toAbsolutePath();
        Files.createDirectories(file.getParent());
        Path temporary = Files.createTempFile(file.getParent(), "world-tasks-", ".tmp");
        try {
            try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(temporary)))) {
                out.writeInt(STORE_VERSION);
                out.writeInt(fields.size());
                for (var field : fields.entrySet()) {
                    writeOwner(out, field.getKey());
                    writeSite(out, field.getValue());
                }
                out.writeInt(projects.size());
                for (var entry : projects.entrySet()) {
                    Project project = entry.getValue();
                    writeOwner(out, entry.getKey());
                    writeSite(out, project.site());
                    out.writeUTF(project.blueprint().id());
                    out.writeInt(project.progress());
                }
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

    private static int readCount(DataInputStream input) throws IOException {
        int count = input.readInt();
        if (count < 0 || count > MAX_SITES) {
            throw new IOException("Invalid worksite count.");
        }
        return count;
    }

    private static UUID readOwner(DataInputStream input) throws IOException {
        return new UUID(input.readLong(), input.readLong());
    }

    private static void writeOwner(DataOutputStream out, UUID owner) throws IOException {
        out.writeLong(owner.getMostSignificantBits());
        out.writeLong(owner.getLeastSignificantBits());
    }

    private static Site readSite(DataInputStream input) throws IOException {
        String dimension = input.readUTF();
        new Land(dimension, 0, 0);
        return new Site(dimension, BlockPos.of(input.readLong()));
    }

    private static void writeSite(DataOutputStream out, Site site) throws IOException {
        out.writeUTF(site.dimension());
        out.writeLong(site.origin().asLong());
    }

    private record Site(String dimension, BlockPos origin) {}

    private record Project(Site site, Blueprint blueprint, int progress) {
        boolean finished() {
            return progress == blueprint.placements().size();
        }
    }

    private static BlockState blockFor(Material material) {
        return switch (material) {
            case COBBLESTONE -> Blocks.COBBLESTONE.defaultBlockState();
            case OAK_PLANKS -> Blocks.OAK_PLANKS.defaultBlockState();
            case LADDER -> Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.SOUTH);
            case OAK_FENCE -> Blocks.OAK_FENCE.defaultBlockState();
        };
    }
}
