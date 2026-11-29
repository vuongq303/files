package dev.kingdomsofmc.fabric.undead;

import dev.kingdomsofmc.fabric.castle.Castles;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntitySpawnRequest;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.storage.TagValueInput;

import java.util.Optional;
import java.util.Set;

/** The zombie family uses the world's solar cycle independently of its military equipment. */
public final class ZombieCycle {
    private static final Set<EntityType<?>> TYPES = Set.of(EntityTypes.ZOMBIE, EntityTypes.HUSK,
            EntityTypes.DROWNED, EntityTypes.ZOMBIE_VILLAGER, EntityTypes.ZOMBIFIED_PIGLIN, EntityTypes.GIANT,
            EntityTypes.ZOMBIE_HORSE, EntityTypes.ZOMBIE_NAUTILUS, EntityTypes.CAMEL_HUSK);
    private static final AttachmentType<CompoundTag> DEFERRED_GUARD = AttachmentRegistry.createPersistent(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "deferred_castle_zombie"), CompoundTag.CODEC);

    private ZombieCycle() {}

    public static boolean denySpawn(EntityType<?> type, Level level, EntitySpawnReason reason) {
        return level instanceof ServerLevel && TYPES.contains(type)
                && reason != EntitySpawnReason.LOAD && reason != EntitySpawnReason.DIMENSION_TRAVEL && !isNight(level);
    }

    public static boolean isNight(Level level) {
        long tick = Math.floorMod(level.dimensionType().defaultClock().isPresent() && level.dimensionType().hasSkyLight()
                ? level.getDefaultClockTime() : level.getOverworldClockTime(), 24_000L);
        return tick >= 13_000L && tick < 23_000L;
    }

    public static void killInSunlight(LivingEntity entity) {
        if (!(entity.level() instanceof ServerLevel level) || !TYPES.contains(entity.getType()) || !entity.isAlive()
                || !level.dimensionType().hasSkyLight() || !level.isBrightOutside() || isNight(level)) return;

        BlockPos eyes = BlockPos.containing(entity.getEyePosition());
        if (!level.canSeeSky(eyes) || level.getBrightness(LightLayer.SKY, eyes) < 15 || level.isRainingAt(eyes)
                || !level.getFluidState(eyes).isEmpty()) return;

        entity.igniteForTicks(20);
        entity.kill(level);
    }

    public static Optional<Entity> deferCastleGuard(ServerLevel level, CompoundTag source, ProblemReporter reporter) {
        if (!castleZombie(source)) return Optional.empty();

        var markerData = source.copy();
        markerData.putString("id", "minecraft:marker");
        return loadStructureEntity(level, markerData, reporter).map(marker -> {
            ((AttachmentTarget) marker).setAttached(DEFERRED_GUARD, source.copy());
            return marker;
        });
    }

    private static boolean castleZombie(CompoundTag source) {
        Identifier id = Identifier.tryParse(source.getStringOr("id", ""));
        if (id == null || !BuiltInRegistries.ENTITY_TYPE.get(id).map(holder -> TYPES.contains(holder.value())).orElse(false)) {
            return false;
        }
        var tags = source.getListOrEmpty("Tags");
        for (int index = 0; index < tags.size(); index++) {
            if (Castles.GUARD_TAG.equals(tags.getStringOr(index, ""))) return true;
        }
        return false;
    }

    public static boolean pendingCastleGuard(Marker marker) {
        return ((AttachmentTarget) marker).hasAttached(DEFERRED_GUARD);
    }

    public static void fillCastleGuard(Marker marker) {
        var data = ((AttachmentTarget) marker).getAttached(DEFERRED_GUARD);
        if (data == null || !(marker.level() instanceof ServerLevel level) || !isNight(level)
                || level.getDifficulty() == Difficulty.PEACEFUL) return;

        var entity = loadStructureEntity(level, data, ProblemReporter.DISCARDING).orElse(null);
        if (!(entity instanceof Mob guard)) return;
        guard.snapTo(marker.getX(), marker.getY(), marker.getZ(), marker.getYRot(), marker.getXRot());
        guard.finalizeSpawn(level, level.getCurrentDifficultyAt(marker.blockPosition()), EntitySpawnReason.STRUCTURE, null);
        if (level.addFreshEntity(guard)) marker.discard();
    }

    private static Optional<Entity> loadStructureEntity(ServerLevel level, CompoundTag data, ProblemReporter reporter) {
        return EntityType.create(TagValueInput.create(reporter, level.registryAccess(), data), level,
                new EntitySpawnRequest(EntitySpawnReason.STRUCTURE, false));
    }
}
