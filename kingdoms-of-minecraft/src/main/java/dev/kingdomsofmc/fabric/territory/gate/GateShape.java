package dev.kingdomsofmc.fabric.territory.gate;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.phys.AABB;

/** The physical opening and the vertical limits of the approach to it. */
public record GateShape(BlockPos base, boolean alongX, int width, int height) {
    static final int MAX_APPROACH = 32;
    static final Codec<GateShape> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            BlockPos.CODEC.fieldOf("base").forGetter(GateShape::base),
            Codec.BOOL.fieldOf("along_x").forGetter(GateShape::alongX),
            Codec.intRange(3, 11).fieldOf("width").forGetter(GateShape::width),
            Codec.intRange(3, 16).fieldOf("height").forGetter(GateShape::height)
    ).apply(instance, GateShape::new));

    public GateShape {
        base = base.immutable();
        if (width < 3 || width > 11 || height < 3 || height > 16) {
            throw new IllegalArgumentException("The physical gate is outside supported dimensions.");
        }
    }

    public static GateShape between(BlockPos first, BlockPos second) {
        int dx = Math.abs(first.getX() - second.getX());
        int dz = Math.abs(first.getZ() - second.getZ());
        int dy = Math.abs(first.getY() - second.getY());
        if ((dx == 0) == (dz == 0)) {
            throw new IllegalArgumentException("Select both ends of one straight row of fence gates.");
        }
        if (dy > 5) throw new IllegalArgumentException("Select a registered height of three to six blocks.");
        var base = new BlockPos(Math.min(first.getX(), second.getX()), Math.min(first.getY(), second.getY()),
                Math.min(first.getZ(), second.getZ()));
        return new GateShape(base, dx > 0, Math.max(dx, dz) + 1, dy == 0 ? 3 : dy + 1);
    }

    public BlockPos center() {
        return at(width / 2);
    }

    public BlockPos end() {
        return at(width - 1).above(height - 1);
    }

    BlockPos at(int index) {
        return base.relative(alongX ? Direction.EAST : Direction.SOUTH, index);
    }

    Direction.Axis normal() {
        return alongX ? Direction.Axis.Z : Direction.Axis.X;
    }

    public boolean containsBlock(BlockPos position) {
        return position.getY() == base.getY() && floorContains(position) && normalOffset(position) == 0;
    }

    AABB opening() {
        return AABB.encapsulatingFullBlocks(base, end());
    }

    boolean onApproach(BlockPos pos, Direction outward, int distance) {
        int offset = signedOffset(pos, outward);
        return floorContains(pos) && pos.getY() >= base.getY() && pos.getY() < base.getY() + height
                && offset >= 1 && offset <= distance;
    }

    int signedOffset(BlockPos pos, Direction outward) {
        return normalOffset(pos) * outward.getAxisDirection().getStep();
    }

    private int normalOffset(BlockPos pos) {
        return alongX ? pos.getZ() - base.getZ() : pos.getX() - base.getX();
    }

    private boolean floorContains(BlockPos pos) {
        int transverse = alongX ? pos.getX() - base.getX() : pos.getZ() - base.getZ();
        return transverse >= 0 && transverse < width;
    }

    boolean loaded(ServerLevel level) {
        // The straight aperture is at most eleven blocks wide, so its ends cover every touched chunk.
        BlockPos last = at(width - 1);
        return loaded(level, base) && ((base.getX() >> 4) == (last.getX() >> 4)
                && (base.getZ() >> 4) == (last.getZ() >> 4) || loaded(level, last));
    }

    boolean touches(ChunkPos chunk) {
        BlockPos last = at(width - 1);
        return chunk.x() >= (base.getX() >> 4) && chunk.x() <= (last.getX() >> 4)
                && chunk.z() >= (base.getZ() >> 4) && chunk.z() <= (last.getZ() >> 4);
    }

    boolean intact(ServerLevel level) {
        if (!loaded(level) || !level.isInsideBuildHeight(base.below()) || !level.isInsideBuildHeight(end())) {
            return false;
        }
        for (int index = 0; index < width; index++) {
            BlockPos gate = at(index);
            var state = level.getBlockState(gate);
            if (!(state.getBlock() instanceof FenceGateBlock)
                    || state.getValue(HorizontalDirectionalBlock.FACING).getAxis() != normal()
                    || !level.getBlockState(gate.below()).isFaceSturdy(level, gate.below(), Direction.UP)
                    || !state.getFluidState().isEmpty()) return false;
            for (int y = 1; y < height; y++) {
                BlockPos pos = gate.above(y);
                var overhead = level.getBlockState(pos);
                if (!overhead.getCollisionShape(level, pos).isEmpty() || !overhead.getFluidState().isEmpty()) {
                    return false;
                }
            }
        }
        return true;
    }

    boolean setOpen(ServerLevel level, boolean open) {
        if (!intact(level)) return false;
        boolean changed = false;
        for (int index = 0; index < width; index++) {
            if (level.getBlockState(at(index)).getValue(FenceGateBlock.OPEN) != open) {
                changed = true;
                break;
            }
        }
        if (!changed) return true;
        var sill = AABB.encapsulatingFullBlocks(base, at(width - 1)).expandTowards(0.0, 0.5, 0.0);
        if (!open && !level.getEntities((Entity) null, sill.inflate(0.05),
                entity -> entity.isAlive() && !entity.noPhysics).isEmpty()) return false;
        return GatePanel.toggleFence(level, this, open);
    }

    boolean open(ServerLevel level) {
        for (int index = 0; index < width; index++) {
            if (!level.getBlockState(at(index)).getValue(FenceGateBlock.OPEN)) return false;
        }
        return true;
    }

    static boolean loaded(ServerLevel level, BlockPos pos) {
        return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null;
    }
}
