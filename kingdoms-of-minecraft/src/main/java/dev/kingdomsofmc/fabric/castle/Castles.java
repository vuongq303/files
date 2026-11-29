package dev.kingdomsofmc.fabric.castle;

import com.mojang.serialization.MapCodec;
import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.core.Kingdoms.Land;
import dev.kingdomsofmc.fabric.undead.ZombieCycle;
import net.fabricmc.fabric.api.resource.conditions.v1.ResourceCondition;
import net.fabricmc.fabric.api.resource.conditions.v1.ResourceConditionType;
import net.fabricmc.fabric.api.resource.conditions.v1.ResourceConditions;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.MoveTowardsRestrictionGoal;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** Native-template undead strongholds and server-authoritative control points. */
public final class Castles {
    public static final String GUARD_TAG = "kingdomsofmc.castle_guard";
    public static final String CONTROL_TAG = "kingdomsofmc.castle_control";
    public static final Identifier TEMPLATE = Identifier.fromNamespaceAndPath("kingdomsofmc", "undead_castle");
    private static final int DEFENDER_RANGE = 24;
    private static final int MAX_SAMPLE_GAP = 40;
    private static final double CONTROL_RANGE_SQUARED = 3 * 3;
    private static final int MAX_TEMPLATE_HEIGHT = 16;

    private static final ResourceConditionType<GenerationCondition> CONDITION = ResourceConditionType.create(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "castle_generation_enabled"),
            MapCodec.unit(GenerationCondition.INSTANCE));
    private static BooleanSupplier naturalGeneration = () -> true;

    private final Map<UUID, Assault> assaults = new HashMap<>();

    private record Assault(Land land, UUID marker, BlockPos point, long began, long lastSample) { }

    private enum GenerationCondition implements ResourceCondition {
        INSTANCE;

        @Override
        public ResourceConditionType<?> getType() {
            return CONDITION;
        }

        @Override
        public boolean test(RegistryOps.RegistryInfoLookup registries) {
            return naturalGeneration.getAsBoolean();
        }
    }

    public static void registerWorldgen(BooleanSupplier enabled) {
        naturalGeneration = Objects.requireNonNull(enabled);
        ResourceConditions.register(CONDITION);
    }

    public static void guardLoaded(Entity entity) {
        if (!(entity instanceof PathfinderMob guard) || !guard.entityTags().contains(GUARD_TAG)) {
            return;
        }
        if (!guard.hasHome()) {
            guard.setHomeTo(guard.blockPosition(), 8);
        }
        var goals = guard.getGoalSelector();
        if (goals.getAvailableGoals().stream().map(WrappedGoal::getGoal)
                .noneMatch(MoveTowardsRestrictionGoal.class::isInstance)) {
            goals.addGoal(4, new MoveTowardsRestrictionGoal(guard, 1.0));
        }
    }

    /** Regular claiming must leave this chunk to the capture mechanic. */
    public static boolean isFortChunk(ServerLevel level, BlockPos position) {
        return markerInChunk(level, position) != null;
    }

    /** Place a pristine template, using an operator-selected, loaded and entirely vacant volume. */
    public static BlockPos place(ServerLevel level, BlockPos origin) {
        if (level.getDifficulty() == Difficulty.PEACEFUL) {
            throw new IllegalStateException("A garrison requires Easy, Normal or Hard difficulty.");
        }
        StructureTemplate template = level.getStructureTemplateManager().get(TEMPLATE)
                .orElseThrow(() -> new IllegalStateException("The undead castle template is missing."));
        var size = template.getSize();
        if (size.getX() != 15 || size.getZ() != 15 || size.getY() < 2 || size.getY() > MAX_TEMPLATE_HEIGHT) {
            throw new IllegalStateException("The undead castle template dimensions are invalid.");
        }
        BlockPos last = origin.offset(size.getX() - 1, size.getY() - 1, size.getZ() - 1);
        AABB volume = AABB.encapsulatingFullBlocks(origin, last);
        if (!level.isInsideBuildHeight(origin.below()) || !level.isInsideBuildHeight(last)
                || !isAreaLoaded(level, origin, last) || !level.getWorldBorder().isWithinBounds(volume)) {
            throw new IllegalStateException("Select a castle site within loaded terrain and the world border.");
        }
        for (BlockPos pos : BlockPos.betweenClosed(origin, last)) {
            if (!level.getBlockState(pos).isAir()) {
                throw new IllegalStateException("The entire 15-by-15 castle volume must be empty.");
            }
        }
        BlockPos groundOrigin = origin.below();
        BlockPos groundLast = origin.offset(size.getX() - 1, -1, size.getZ() - 1);
        for (BlockPos pos : BlockPos.betweenClosed(groundOrigin, groundLast)) {
            var floor = level.getBlockState(pos);
            if (!floor.isCollisionShapeFullBlock(level, pos) || !floor.getFluidState().isEmpty()) {
                throw new IllegalStateException("The castle site needs a flat, solid 15-by-15 foundation.");
            }
        }
        if (!level.getEntities((Entity) null, volume).isEmpty()) {
            throw new IllegalStateException("Move entities out of the castle footprint before placing it.");
        }
        var settings = new StructurePlaceSettings().setIgnoreEntities(false).setFinalizeEntities(true);
        if (!template.placeInWorld(level, origin, origin, settings, level.getRandom(), Block.UPDATE_ALL)) {
            throw new IllegalStateException("The undead castle template could not be placed.");
        }
        return origin.offset(7, 1, 6);
    }

    public BlockPos startCapture(ServerPlayer player, Kingdoms kingdoms, long now) {
        if (player.isCreative() || player.isSpectator() || !player.isAlive()) {
            throw new IllegalStateException("Enter Survival or Adventure mode to capture the castle.");
        }
        ServerLevel level = player.level();
        Marker marker = markerInChunk(level, player.blockPosition());
        if (marker == null || !inControlRange(player, marker.blockPosition())) {
            throw new IllegalStateException("Stand on the gold control point in the undead castle courtyard.");
        }
        var realm = kingdoms.realm(player.getUUID())
                .orElseThrow(() -> new IllegalStateException("Create a kingdom before capturing castles."));
        if (realm.claims().size() >= Kingdoms.MAX_CLAIMS) {
            throw new IllegalStateException("Your kingdom has reached its territory limit.");
        }
        Land land = land(level, marker.blockPosition());
        if (kingdoms.territory(land).isPresent()) {
            throw new IllegalStateException("This castle is already claimed. Use the normal invasion command during war.");
        }
        String blocked = captureBlocker(level, marker.blockPosition());
        if (blocked != null) {
            throw new IllegalStateException(blocked);
        }

        // Repeat commands cannot erase progress once an assault is already underway.
        Assault attempt = assaults.get(player.getUUID());
        if (attempt == null || !attempt.marker().equals(marker.getUUID())) {
            assaults.put(player.getUUID(), new Assault(land, marker.getUUID(), marker.blockPosition(), now, now));
        }
        return marker.blockPosition();
    }

    /** Sample once per second. An interrupted, contested or unloaded hold must restart. */
    public void tick(MinecraftServer server, Kingdoms kingdoms, long now, boolean captureEnabled) {
        if (!captureEnabled) {
            assaults.clear();
            return;
        }
        Iterator<Map.Entry<UUID, Assault>> itr = assaults.entrySet().iterator();
        while (itr.hasNext()) {
            var entry = itr.next();
            Assault attempt = entry.getValue();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            String blocked = interrupted(player, kingdoms, attempt, now);
            if (blocked != null) {
                if (player != null) player.sendSystemMessage(Component.literal(blocked), true);
                itr.remove();
                continue;
            }
            if (now - attempt.began() < Kingdoms.CAPTURE_TICKS) {
                entry.setValue(new Assault(attempt.land(), attempt.marker(), attempt.point(), attempt.began(), now));
                continue;
            }
            itr.remove();
            try {
                kingdoms.claim(entry.getKey(), attempt.land());
                player.sendSystemMessage(Component.literal("Undead castle control chunk claimed."));
            } catch (Kingdoms.Failure failed) {
                player.sendSystemMessage(Component.literal("The castle could not be claimed: " + failed.getMessage()));
            }
        }
    }

    private static String interrupted(ServerPlayer player, Kingdoms kingdoms, Assault attempt, long now) {
        if (player == null || !player.isAlive() || player.isCreative() || player.isSpectator()
                || now < attempt.lastSample() || now - attempt.lastSample() > MAX_SAMPLE_GAP
                || !land(player.level(), attempt.point()).equals(attempt.land())
                || !inControlRange(player, attempt.point())) {
            return "Castle capture interrupted. Hold the courtyard control point for 30 seconds.";
        }
        if (kingdoms.realm(player.getUUID()).isEmpty()) {
            return "Castle capture interrupted. Your kingdom no longer exists.";
        }
        if (kingdoms.territory(attempt.land()).isPresent()) {
            return "Castle capture interrupted. A kingdom has already claimed this land.";
        }
        ServerLevel level = player.level();
        if (!(level.getEntity(attempt.marker()) instanceof Marker marker)
                || !marker.entityTags().contains(CONTROL_TAG) || !marker.blockPosition().equals(attempt.point())) {
            return "Castle capture interrupted. The control point is unavailable.";
        }
        if (!level.getEntitiesOfClass(ServerPlayer.class, new AABB(attempt.point()).inflate(3),
                other -> other != player && other.isAlive() && !other.isCreative() && !other.isSpectator()
                        && inControlRange(other, attempt.point()) && kingdoms.realm(other.getUUID()).isPresent()).isEmpty()) {
            return "Castle capture interrupted. A rival kingdom contests the control point.";
        }
        return captureBlocker(level, attempt.point());
    }

    private static String captureBlocker(ServerLevel level, BlockPos point) {
        if (level.getDifficulty() == Difficulty.PEACEFUL) {
            return "Castle capture requires Easy, Normal or Hard difficulty.";
        }
        if (!level.getBlockState(point.below()).is(Blocks.GOLD_BLOCK)) {
            return "Restore the gold control point before capturing this castle.";
        }
        if (!isAreaLoaded(level, point.offset(-DEFENDER_RANGE, 0, -DEFENDER_RANGE),
                point.offset(DEFENDER_RANGE, 0, DEFENDER_RANGE))) {
            return "The entire garrison area must be loaded to capture this castle.";
        }
        var garrison = new AABB(point).inflate(DEFENDER_RANGE);
        boolean defended = !level.getEntitiesOfClass(LivingEntity.class, garrison,
                mob -> mob.isAlive() && mob.entityTags().contains(GUARD_TAG)).isEmpty()
                || !level.getEntitiesOfClass(Marker.class, garrison, ZombieCycle::pendingCastleGuard).isEmpty();
        return defended ? "Defeat or drive back the undead garrison before capturing the castle." : null;
    }

    private static boolean isAreaLoaded(ServerLevel level, BlockPos from, BlockPos to) {
        for (int x = from.getX() >> 4; x <= to.getX() >> 4; x++) {
            for (int z = from.getZ() >> 4; z <= to.getZ() >> 4; z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null
                        || !level.areEntitiesLoaded(ChunkPos.pack(x, z))) return false;
            }
        }
        return true;
    }

    private static Marker markerInChunk(ServerLevel level, BlockPos position) {
        int x = (position.getX() >> 4) << 4;
        int z = (position.getZ() >> 4) << 4;
        AABB column = new AABB(x, level.getMinY(), z, x + 16, level.getMaxY() + 1, z + 16);
        return level.getEntitiesOfClass(Marker.class, column, marker ->
                        marker.entityTags().contains(CONTROL_TAG)
                                && (marker.blockPosition().getX() >> 4) == (position.getX() >> 4)
                                && (marker.blockPosition().getZ() >> 4) == (position.getZ() >> 4))
                .stream().findFirst().orElse(null);
    }

    private static boolean inControlRange(ServerPlayer player, BlockPos point) {
        return player.position().distanceToSqr(Vec3.atBottomCenterOf(point)) <= CONTROL_RANGE_SQUARED;
    }

    private static Land land(ServerLevel level, BlockPos position) {
        return new Land(level.dimension().identifier().toString(), position.getX() >> 4, position.getZ() >> 4);
    }
}
