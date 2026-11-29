package dev.kingdomsofmc.fabric.territory.defense;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

import java.util.HashSet;
import java.util.Set;

/** A measured wall line, with height above its lower endpoint at every point along the line. */
record WallSpan(BlockPos first, BlockPos second, int height) {
    static final int MAX_SPAN = 1_024;
    static final int DEFAULT_HEIGHT = 5;
    static final Codec<WallSpan> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            BlockPos.CODEC.fieldOf("first").forGetter(WallSpan::first),
            BlockPos.CODEC.fieldOf("second").forGetter(WallSpan::second),
            Codec.intRange(1, 32).fieldOf("height").forGetter(WallSpan::height)
    ).apply(instance, WallSpan::new));

    WallSpan {
        first = first.immutable();
        second = second.immutable();
        long dx = Math.abs((long) second.getX() - first.getX());
        long dz = Math.abs((long) second.getZ() - first.getZ());
        long dy = Math.abs((long) second.getY() - first.getY());
        if (dx == 0 && dz == 0 || Math.max(dx, dz) > MAX_SPAN || dy > 128 || height < 1 || height > 32) {
            throw new IllegalArgumentException("kingdomsofmc.defense.invalid_span");
        }
    }

    int length() {
        return Math.max(Math.abs(second.getX() - first.getX()), Math.abs(second.getZ() - first.getZ()));
    }

    BlockPos column(int step) {
        double fraction = (double) step / length();
        return new BlockPos(
                (int) Math.round(Mth.lerp(fraction, first.getX(), second.getX())),
                (int) Math.round(Mth.lerp(fraction, first.getY(), second.getY())),
                (int) Math.round(Mth.lerp(fraction, first.getZ(), second.getZ())));
    }

    Set<Long> chunks() {
        Set<Long> result = new HashSet<>();
        for (int step = 0; step <= length(); step++) {
            BlockPos point = column(step);
            result.add(ChunkPos.pack(point.getX() >> 4, point.getZ() >> 4));
        }
        return result;
    }

    BlockPos nearestColumn(Vec3 subject) {
        double t = horizontalProjection(subject);
        return column((int) Math.round(t * length()));
    }

    double distanceSquared(Vec3 subject) {
        var start = Vec3.atBottomCenterOf(first);
        var end = Vec3.atBottomCenterOf(second);
        var top = new Vec3(0, height, 0);
        double t = horizontalProjection(subject);
        double low = Mth.lerp(t, start.y, end.y);
        if (subject.y >= low && subject.y <= low + height) {
            Vec3 foot = start.lerp(end, t);
            double horizontal = Math.hypot(foot.x - subject.x, foot.z - subject.z);
            return Mth.square(Math.max(0, horizontal - 0.5));
        }
        // The closest point outside the vertical span is on one of its four edges.
        return Math.min(Math.min(edgeDistanceSquared(subject, start, end), edgeDistanceSquared(subject, start.add(top), end.add(top))),
                Math.min(edgeDistanceSquared(subject, start, start.add(top)), edgeDistanceSquared(subject, end, end.add(top))));
    }

    private double horizontalProjection(Vec3 subject) {
        double dx = second.getX() - first.getX();
        double dz = second.getZ() - first.getZ();
        return Mth.clamp(((subject.x - first.getX() - 0.5) * dx + (subject.z - first.getZ() - 0.5) * dz)
                / (dx * dx + dz * dz), 0, 1);
    }

    private static double edgeDistanceSquared(Vec3 point, Vec3 first, Vec3 second) {
        var direction = second.subtract(first);
        double t = Mth.clamp(point.subtract(first).dot(direction) / direction.lengthSqr(), 0, 1);
        var difference = point.subtract(first.lerp(second, t));
        double horizontal = Math.max(0, difference.horizontalDistance() - 0.5);
        return horizontal * horizontal + difference.y * difference.y;
    }
}
