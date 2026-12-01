package dev.kingdomsofmc.fabric.medieval.world;

import dev.kingdomsofmc.fabric.medieval.world.MedievalCityPiece.BuildColumns;
import dev.kingdomsofmc.fabric.medieval.world.MedievalCityPiece.Palette;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.PushReaction;

import java.util.ArrayList;
import java.util.List;

/** Fixed blueprint geometry and the non-harvestable sample blocks behind its workstation. */
public final class KingdomMine {
    public static final String ID = "extraction_mine";
    public static final int DEPTH = 20;
    public static final BlockPos ENTRANCE = BlockPos.ZERO.above();
    public static final BlockPos WORKSTATION = new BlockPos(0, 1 - DEPTH, -24);
    public static final BlockState CASE = Blocks.CHISELED_STONE_BRICKS.defaultBlockState();
    private static final List<Block> VARIANTS = List.of(Blocks.STONE, Blocks.COAL_ORE, Blocks.COPPER_ORE,
            Blocks.IRON_ORE, Blocks.GOLD_ORE, Blocks.REDSTONE_ORE, Blocks.LAPIS_ORE, Blocks.EMERALD_ORE,
            Blocks.DIAMOND_ORE, Blocks.ANCIENT_DEBRIS);
    private static final List<BlockPos> SAMPLES = samples();
    private static final IntegerProperty MINERAL = IntegerProperty.create("mineral", 0, VARIANTS.size() - 1);
    private static Block display;

    private KingdomMine() { }

    public static void register() {
        Identifier id = Identifier.fromNamespaceAndPath("kingdomsofmc", "mine_sample");
        var key = ResourceKey.create(Registries.BLOCK, id);
        display = Registry.register(BuiltInRegistries.BLOCK, key, new Sample(BlockBehaviour.Properties.of()
                .setId(key).strength(-1, 3_600_000).noLootTable().pushReaction(PushReaction.IMMOVEABLE)));
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) -> !isSample(state));
    }

    public static boolean isSample(BlockState state) {
        return state.getBlock() == display;
    }

    public static BlockState display(Block mineral) {
        int index = VARIANTS.indexOf(mineral);
        return index < 0 ? CASE : display.defaultBlockState().setValue(MINERAL, index);
    }

    public static List<BlockPos> sampleOffsets() {
        return SAMPLES;
    }

    public static BlockPos rotate(BlockPos offset, Rotation rotation) {
        return offset.rotate(rotation);
    }

    public static int depthAlong(BlockPos relative, Rotation rotation) {
        Direction inward = rotation.rotate(Direction.NORTH);
        return relative.getX() * inward.getStepX() + relative.getZ() * inward.getStepZ();
    }

    private static List<BlockPos> samples() {
        var slots = new ArrayList<BlockPos>();
        for (int row = 0; row < 2; row++) {
            for (int x = -2; x <= 2; x++) slots.add(new BlockPos(x, -DEPTH + 2 + row, -27));
        }
        return List.copyOf(slots);
    }

    static BlockPos generate(BuildColumns columns, Palette material) {
        BlockState oak = Blocks.STRIPPED_OAK_LOG.defaultBlockState();
        BlockState light = Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true);
        BlockState stair = Blocks.STONE_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH);
        for (int step = 0; step <= DEPTH; step++) {
            int floor = -step;
            boolean arch = step % 4 == 0;
            for (int x = -2; x <= 2; x++) {
                columns.x = x;
                columns.z = -step;
                if (Math.abs(x) <= 1) {
                    columns.put(floor, step == 0 ? material.road() : stair);
                    columns.fill(floor + 1, floor + 3, Blocks.AIR.defaultBlockState());
                } else if (arch) {
                    columns.fill(floor, floor + 3, oak);
                }
                if (arch) {
                    columns.put(floor + 4, material.wood());
                    if (x == 0) columns.put(floor + 3, light);
                }
            }
        }
        for (int z = -27; z <= -21; z++) {
            for (int x = -3; x <= 3; x++) {
                columns.x = x;
                columns.z = z;
                columns.put(-DEPTH, material.brick());
                if (Math.abs(x) == 3 || z == -27) {
                    columns.fill(1 - DEPTH, 4 - DEPTH, material.brick());
                } else {
                    columns.fill(1 - DEPTH, 4 - DEPTH, Blocks.AIR.defaultBlockState());
                }
                if (z == -23 || z == -26) {
                    columns.put(5 - DEPTH, material.wood());
                    if (x == -2 || x == 2) columns.put(4 - DEPTH, light);
                }
            }
        }
        for (var sample : SAMPLES) {
            columns.x = sample.getX();
            columns.z = sample.getZ();
            columns.put(sample.getY(), CASE);
        }
        return BlockPos.ZERO;
    }

    private static final class Sample extends Block {
        private Sample(Properties properties) {
            super(properties);
            registerDefaultState(stateDefinition.any().setValue(MINERAL, 0));
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(MINERAL);
        }
    }
}
