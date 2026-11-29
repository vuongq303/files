package dev.kingdomsofmc.fabric.territory.protection;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

final class BorderPath {
    private static final int MAX_STEPS = 128;

    private BorderPath() {
    }

    @FunctionalInterface
    interface Passage {
        boolean allowed(BlockPos previous, BlockPos next);
    }

    // Visit every cell that the movement segment actually enters, including single-block claims.
    static boolean permits(Vec3 from, Vec3 to, Passage passage) {
        int x = Mth.floor(from.x);
        int y = Mth.floor(from.y);
        int z = Mth.floor(from.z);
        int endX = Mth.floor(to.x);
        int endY = Mth.floor(to.y);
        int endZ = Mth.floor(to.z);
        if (x == endX && y == endY && z == endZ) {
            return true;
        }
        double dx = to.x - from.x;
        double dy = to.y - from.y;
        double dz = to.z - from.z;
        int sx = Double.compare(dx, 0);
        int sy = Double.compare(dy, 0);
        int sz = Double.compare(dz, 0);
        double nextX = x == endX ? Double.POSITIVE_INFINITY : firstFace(from.x, x, dx);
        double nextY = y == endY ? Double.POSITIVE_INFINITY : firstFace(from.y, y, dy);
        double nextZ = z == endZ ? Double.POSITIVE_INFINITY : firstFace(from.z, z, dz);
        double strideX = Math.abs(1 / dx);
        double strideY = Math.abs(1 / dy);
        double strideZ = Math.abs(1 / dz);
        BlockPos.MutableBlockPos previous = new BlockPos.MutableBlockPos(x, y, z);
        BlockPos.MutableBlockPos next = new BlockPos.MutableBlockPos();
        for (int steps = 0; steps < MAX_STEPS; steps++) {
            double face = Math.min(nextX, Math.min(nextY, nextZ));
            if (nextX == face) {
                x += sx;
                nextX = x == endX ? Double.POSITIVE_INFINITY : nextX + strideX;
            }
            if (nextY == face) {
                y += sy;
                nextY = y == endY ? Double.POSITIVE_INFINITY : nextY + strideY;
            }
            if (nextZ == face) {
                z += sz;
                nextZ = z == endZ ? Double.POSITIVE_INFINITY : nextZ + strideZ;
            }
            next.set(x, y, z);
            if (!passage.allowed(previous, next)) {
                return false;
            }
            if (x == endX && y == endY && z == endZ) {
                return true;
            }
            previous.set(x, y, z);
        }
        return false;
    }

    private static double firstFace(double position, int block, double delta) {
        if (delta > 0) {
            return (block + 1 - position) / delta;
        }
        if (delta < 0) {
            return (block - position) / delta;
        }
        return Double.POSITIVE_INFINITY;
    }
}
