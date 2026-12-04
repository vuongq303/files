package dev.kingdomsofmc.fabric.medieval.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.function.BiConsumer;

/** A work platform whose placement and removal are managed by the construction project. */
public final class BuilderScaffolding extends Block {
    private static final VoxelShape PLATFORM = Block.column(16, 14, 16);
    private static final VoxelShape OUTLINE = Shapes.or(PLATFORM, Block.box(0, 0, 0, 2, 16, 2),
            Block.box(14, 0, 0, 16, 16, 2), Block.box(0, 0, 14, 2, 16, 16),
            Block.box(14, 0, 14, 16, 16, 16));
    private static Block block;

    private BuilderScaffolding(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, false));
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

    public static BlockState placementState(BlockState replaced) {
        if (replaced.isAir()) return state();
        if (replaced.is(Blocks.WATER) && replaced.getFluidState().isSource()) {
            return state().setValue(BlockStateProperties.WATERLOGGED, true);
        }
        return null;
    }

    public static boolean isScaffold(BlockState state) {
        return state.getBlock() == block;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockStateProperties.WATERLOGGED);
    }

    @Override
    protected FluidState getFluidState(BlockState state) {
        return state.getValue(BlockStateProperties.WATERLOGGED) ? Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override
    protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos,
                                     Direction direction, BlockPos neighbor, BlockState neighborState, RandomSource random) {
        if (state.getValue(BlockStateProperties.WATERLOGGED)) ticks.scheduleTick(pos, Fluids.WATER, Fluids.WATER.getTickDelay(level));
        return super.updateShape(state, level, ticks, pos, direction, neighbor, neighborState, random);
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

    @Override
    protected void onExplosionHit(BlockState state, ServerLevel level, BlockPos pos, Explosion explosion,
                                  BiConsumer<ItemStack, BlockPos> dropped) {
        if (!state.getValue(BlockStateProperties.WATERLOGGED)) {
            super.onExplosionHit(state, level, pos, explosion, dropped);
        } else if (explosion.getBlockInteraction() != Explosion.BlockInteraction.TRIGGER_BLOCK) {
            level.setBlockAndUpdate(pos, state.getFluidState().createLegacyBlock());
        }
    }
}
