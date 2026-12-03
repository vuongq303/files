package dev.kingdomsofmc.fabric.medieval.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** A work platform whose placement and removal are managed by the construction project. */
public final class BuilderScaffolding extends Block {
    private static final VoxelShape PLATFORM = Block.column(16, 14, 16);
    private static final VoxelShape OUTLINE = Shapes.or(PLATFORM, Block.box(0, 0, 0, 2, 16, 2),
            Block.box(14, 0, 0, 16, 16, 2), Block.box(0, 0, 14, 2, 16, 16),
            Block.box(14, 0, 14, 16, 16, 16));
    private static Block block;

    private BuilderScaffolding(Properties properties) {
        super(properties);
    }

    public static void register() {
        var key = ResourceKey.create(Registries.BLOCK,
                Identifier.fromNamespaceAndPath("kingdomsofmc", "builder_scaffolding"));
        block = Registry.register(BuiltInRegistries.BLOCK, key, new BuilderScaffolding(BlockBehaviour.Properties.of()
                .setId(key).strength(0.4F).sound(SoundType.SCAFFOLDING).noOcclusion().dynamicShape().noLootTable()
                .pushReaction(PushReaction.IMMOVEABLE)));
    }

    public static BlockState state() {
        return block.defaultBlockState();
    }

    public static boolean isScaffold(BlockState state) {
        return state.getBlock() == block;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return OUTLINE;
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return context.isAbove(Shapes.block(), pos, true) && !context.isDescending() ? PLATFORM : Shapes.empty();
    }

    @Override
    protected VoxelShape getBlockSupportShape(BlockState state, BlockGetter level, BlockPos pos) {
        // Walking uses the platform collision, but permanent blocks must not attach to it.
        return Shapes.empty();
    }

    @Override
    public boolean dropFromExplosion(Explosion explosion) {
        return false;
    }
}
