package dev.kingdomsofmc.fabric.territory;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;

import java.util.Objects;

/** Closed block bounds in one dimension. Absent vertical bounds cover the entire column. */
public record TerritoryBounds(Identifier dimension, int minX, int minZ, int maxX, int maxZ,
                              Integer minY, Integer maxY) {
    public TerritoryBounds {
        Objects.requireNonNull(dimension, "dimension");
        if (minX > maxX || minZ > maxZ) throw new IllegalArgumentException("Invalid territory corners.");
        if ((minY == null) != (maxY == null) || minY != null && minY > maxY) {
            throw new IllegalArgumentException("Invalid territory height bounds.");
        }
    }

    public static TerritoryBounds between(Identifier dimension, BlockPos first, BlockPos second, boolean limitHeight) {
        return new TerritoryBounds(dimension, Math.min(first.getX(), second.getX()), Math.min(first.getZ(), second.getZ()),
                Math.max(first.getX(), second.getX()), Math.max(first.getZ(), second.getZ()),
                limitHeight ? Math.min(first.getY(), second.getY()) : null,
                limitHeight ? Math.max(first.getY(), second.getY()) : null);
    }

    public long width() {
        return 1L + maxX - minX;
    }

    public long depth() {
        return 1L + maxZ - minZ;
    }

    public long area() {
        return Math.multiplyExact(width(), depth());
    }

    public boolean contains(BlockPos position) {
        return contains(position.getX(), position.getY(), position.getZ());
    }

    public boolean contains(int x, int y, int z) {
        return x >= minX && x <= maxX && z >= minZ && z <= maxZ
                && (minY == null || y >= minY && y <= maxY);
    }

    public boolean overlaps(TerritoryBounds other) {
        return dimension.equals(other.dimension)
                && minX <= other.maxX && maxX >= other.minX && minZ <= other.maxZ && maxZ >= other.minZ
                && (minY == null || other.minY == null || minY <= other.maxY && maxY >= other.minY);
    }

    public boolean encloses(TerritoryBounds other) {
        return dimension.equals(other.dimension)
                && minX <= other.minX && maxX >= other.maxX && minZ <= other.minZ && maxZ >= other.maxZ
                && (minY == null || other.minY != null && minY <= other.minY && maxY >= other.maxY);
    }
}
