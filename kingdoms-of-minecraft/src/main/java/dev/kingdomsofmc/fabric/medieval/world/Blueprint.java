package dev.kingdomsofmc.fabric.medieval.world;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.util.List;
import java.util.stream.Stream;

/** Immutable block plan. The origin is the center of the frontage, at floor height. */
public record Blueprint(Identifier id, List<Block> blocks, BoundingBox bounds, List<BlockPos> clearance,
                        int beds, int workstations) {
    public Blueprint {
        blocks = List.copyOf(blocks);
        clearance = clearance.stream().map(BlockPos::immutable).toList();
        bounds = copy(bounds);
    }

    public record Block(BlockPos position, BlockState state, List<Item> shelfItems) {
        public Block {
            position = position.immutable();
            shelfItems = List.copyOf(shelfItems);
        }
    }

    @Override
    public BoundingBox bounds() { return copy(bounds); }

    public Blueprint rotated(Rotation rotation) {
        if (rotation == Rotation.NONE) return this;
        var placed = blocks.stream().map(block -> new Block(rotate(block.position(), rotation),
                block.state().rotate(rotation), block.shelfItems())).toList();
        var air = clearance.stream().map(position -> rotate(position, rotation)).toList();
        return new Blueprint(id, placed, bounds(placed, air), air, beds, workstations);
    }

    static BoundingBox bounds(List<Block> blocks, List<BlockPos> air) {
        var positions = Stream.concat(blocks.stream().map(Block::position), air.stream());
        return BoundingBox.encapsulatingPositions(positions::iterator).orElseThrow();
    }

    private static BlockPos rotate(BlockPos position, Rotation rotation) {
        return StructureTemplate.transform(position, Mirror.NONE, rotation, BlockPos.ZERO);
    }

    private static BoundingBox copy(BoundingBox box) {
        return new BoundingBox(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ());
    }
}
