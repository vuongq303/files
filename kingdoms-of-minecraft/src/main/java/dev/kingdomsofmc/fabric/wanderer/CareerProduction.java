package dev.kingdomsofmc.fabric.wanderer;

import dev.kingdomsofmc.fabric.BlueprintConstruction.Worksite;
import dev.kingdomsofmc.fabric.KingdomsMod;
import dev.kingdomsofmc.fabric.RealmProgression;
import dev.kingdomsofmc.fabric.RealmProgression.MineResource;
import dev.kingdomsofmc.fabric.RealmWarehouse;
import dev.kingdomsofmc.fabric.SettlementBlockEvents;
import dev.kingdomsofmc.fabric.villager.ProfessionActions;
import dev.kingdomsofmc.fabric.villager.ProfessionActions.Action;
import dev.kingdomsofmc.fabric.wanderer.Wanderers.Career;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.sheep.Sheep;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/** Workers use the real stock transaction before changing the world or preparing cargo. */
final class CareerProduction {
    private static final Predicate<ItemStack> ANY_PICKAXE = stack -> stack.is(ItemTags.PICKAXES);
    private static final Predicate<ItemStack> ANY_HOE = stack -> stack.is(ItemTags.HOES);
    private static final Predicate<ItemStack> ANY_AXE = stack -> stack.is(ItemTags.AXES);
    private static final Map<Block, Item> SEEDS = Map.of(Blocks.WHEAT, Items.WHEAT_SEEDS,
            Blocks.CARROTS, Items.CARROT, Blocks.POTATOES, Items.POTATO, Blocks.BEETROOTS, Items.BEETROOT_SEEDS);
    private static final Map<Block, Item> CROPS = Map.of(Blocks.WHEAT, Items.WHEAT, Blocks.CARROTS, Items.CARROT,
            Blocks.POTATOES, Items.POTATO, Blocks.BEETROOTS, Items.BEETROOT);
    private static final Map<Block, Block> SAPLINGS = Map.of(
            Blocks.OAK_LOG, Blocks.OAK_SAPLING, Blocks.SPRUCE_LOG, Blocks.SPRUCE_SAPLING,
            Blocks.BIRCH_LOG, Blocks.BIRCH_SAPLING, Blocks.ACACIA_LOG, Blocks.ACACIA_SAPLING,
            Blocks.CHERRY_LOG, Blocks.CHERRY_SAPLING, Blocks.JUNGLE_LOG, Blocks.JUNGLE_SAPLING);
    private static final List<Item> FEED = List.of(Items.WHEAT, Items.WHEAT_SEEDS, Items.CARROT,
            Items.POTATO, Items.BEETROOT, Items.BEETROOT_SEEDS, Items.PUMPKIN_SEEDS, Items.MELON_SEEDS);
    private static final Map<Career, Recipe> RECIPES = Map.ofEntries(
            Map.entry(Career.SMITH, new Recipe(Map.of(Items.RAW_IRON, 4, Items.COAL, 1), Items.IRON_INGOT, 4, Action.SMITH)),
            Map.entry(Career.ARMORER, new Recipe(Map.of(Items.IRON_INGOT, 5), Items.IRON_HELMET, 1, Action.SMITH)),
            Map.entry(Career.WEAPONSMITH, new Recipe(Map.of(Items.IRON_INGOT, 2, Items.STICK, 1), Items.IRON_SWORD, 1, Action.SMITH)),
            Map.entry(Career.TOOLSMITH, new Recipe(Map.of(Items.IRON_INGOT, 3, Items.STICK, 2), Items.IRON_PICKAXE, 1, Action.SMITH)),
            Map.entry(Career.COOK, new Recipe(Map.of(Items.WHEAT, 3), Items.BREAD, 1, Action.WORK)),
            Map.entry(Career.BUTCHER, new Recipe(Map.of(Items.BEEF, 4, Items.COAL, 1), Items.COOKED_BEEF, 4, Action.WORK)),
            Map.entry(Career.CARPENTER, new Recipe(Map.of(Items.OAK_LOG, 1), Items.OAK_PLANKS, 4, Action.WORK)),
            Map.entry(Career.LEATHERWORKER, new Recipe(Map.of(Items.LEATHER, 4), Items.LEATHER_BOOTS, 1, Action.WORK)),
            Map.entry(Career.MASON, new Recipe(Map.of(Items.STONE, 4), Items.STONE_BRICKS, 4, Action.WORK)),
            Map.entry(Career.CARTOGRAPHER, new Recipe(Map.of(Items.PAPER, 8, Items.COMPASS, 1), Items.MAP, 1, Action.WORK)),
            Map.entry(Career.LIBRARIAN, new Recipe(Map.of(Items.PAPER, 3, Items.LEATHER, 1), Items.BOOK, 1, Action.WORK)),
            Map.entry(Career.FLETCHER, new Recipe(Map.of(Items.FLINT, 1, Items.STICK, 1, Items.FEATHER, 1), Items.ARROW, 4, Action.WORK)),
            Map.entry(Career.CLERIC, new Recipe(Map.of(Items.SUGAR, 1, Items.BROWN_MUSHROOM, 1, Items.SPIDER_EYE, 1),
                    Items.FERMENTED_SPIDER_EYE, 1, Action.WORK)),
            Map.entry(Career.TRADER, new Recipe(Map.of(Items.WHEAT, 20), Items.EMERALD, 1, Action.WORK)));

    private record Recipe(Map<Item, Integer> inputs, Item output, int count, Action animation) {}

    private CareerProduction() {}

    static int interval(Career career) {
        return switch (career) {
            case MINER -> 180;
            case HUNTER -> 35;
            case FISHERMAN -> 100;
            default -> 140;
        };
    }

    /** Null means an unavailable cycle. A nonempty list is physically carried back to the warehouse. */
    static List<ItemStack> work(ServerLevel level, Villager worker, UUID owner, Career career, Worksite site,
                                Predicate<BlockPos> owns) {
        var stock = KingdomsMod.warehouse(level.getServer());
        if (stock == null) return null;
        BlockPos station = site.station().pos();
        if (career == Career.MINER) return mine(level, worker, owner, stock, site);
        return workAt(level, worker, owner, career, station, owns, stock);
    }

    static List<ItemStack> workAt(ServerLevel level, Villager worker, UUID owner, Career career, BlockPos station,
                                  Predicate<BlockPos> owns, RealmWarehouse stock) {
        Recipe recipe = RECIPES.get(career);
        if (recipe != null) {
            return transact(worker, owner, stock, recipe.inputs(), 0, null, 0,
                    List.of(new ItemStack(recipe.output(), recipe.count())), recipe.animation(), () -> true);
        }
        return switch (career) {
            case FARMER -> farm(level, worker, owner, stock, station, owns);
            case LUMBERJACK -> cutTree(level, worker, owner, stock, station, owns);
            case RANCHER -> ranch(level, worker, owner, stock, station, owns);
            case HEALER -> heal(level, worker, owner, stock, station);
            case FISHERMAN -> fish(level, worker, owner, stock, station, owns);
            case SHEPHERD -> shear(level, worker, owner, stock, station, owns);
            case HUNTER -> WandererWork.huntFromStock(level, station, worker, owns, owner, stock) ? List.of() : null;
            case PORTER, STOREKEEPER -> fromBarrel(level, worker, owner, stock, station);
            default -> null;
        };
    }

    private static List<ItemStack> mine(ServerLevel level, Villager worker, UUID owner, RealmWarehouse stock, Worksite site) {
        var progression = KingdomsMod.progression(level.getServer());
        var projects = KingdomsMod.blueprints(level.getServer());
        if (progression == null || projects == null) return null;
        ItemStack pick = stock.peekTool(owner, ANY_PICKAXE);
        if (pick.isEmpty()) return null;
        int rank = progression.level(owner);
        var ores = RealmProgression.unlocked(rank);
        if (ores.isEmpty()) return null;
        var ore = ores.get(worker.getRandom().nextInt(ores.size()));
        if (worker.getRandom().nextDouble() >= RealmProgression.productionChance(ore)) ore = MineResource.STONE;
        int amount = RealmProgression.productionAmount(ore, rank);
        if (amount <= 0) return null;
        int tier = pick.is(Items.DIAMOND_PICKAXE) || pick.is(Items.NETHERITE_PICKAXE) ? 2
                : pick.is(Items.IRON_PICKAXE) || pick.is(Items.COPPER_PICKAXE) || pick.is(Items.GOLDEN_PICKAXE) ? 1 : 0;
        var orePoints = projects.mineOrePositions(site);
        BlockPos look = orePoints.isEmpty() ? site.station().pos().north() : orePoints.get(0);
        return transact(worker, owner, stock, Map.of(), 1, stack -> ItemStack.isSameItemSameComponents(stack, pick),
                1, stacks(ore.output(), amount + Math.min(tier, amount)), Action.MINE, () -> {
                    lookAt(worker, look);
                    return true;
                });
    }

    private static List<ItemStack> farm(ServerLevel level, Villager worker, UUID owner, RealmWarehouse stock,
                                        BlockPos station, Predicate<BlockPos> owns) {
        if (!level.getGameRules().get(GameRules.MOB_GRIEFING)) return null;
        for (BlockPos column : BlockPos.spiralAround(station, 5, Direction.EAST, Direction.SOUTH)) {
            for (int dy = -1; dy <= 1; dy++) {
                BlockPos pos = column.above(dy).immutable();
                if (!loaded(level, pos) || !owns.test(pos) || !level.getBlockState(pos.below()).is(Blocks.FARMLAND)) continue;
                var state = level.getBlockState(pos);
                if (state.getBlock() instanceof CropBlock crop && CROPS.containsKey(crop) && crop.isMaxAge(state)) {
                    var next = crop.defaultBlockState();
                    var result = transact(worker, owner, stock, Map.of(SEEDS.get(crop), 1), 0, ANY_HOE, 1,
                            List.of(new ItemStack(CROPS.get(crop), 2)), Action.HARVEST,
                            () -> change(level, worker, pos, next));
                    if (result != null) {
                        ProfessionActions.harvestAndSow(worker);
                        return result;
                    }
                } else if (state.isAir()) {
                    for (var seed : SEEDS.entrySet()) {
                        var planted = transact(worker, owner, stock, Map.of(seed.getValue(), 1), 0, ANY_HOE, 1,
                                List.of(), Action.SOW, () -> change(level, worker, pos, seed.getKey().defaultBlockState()));
                        if (planted != null) return planted;
                    }
                }
            }
        }
        return null;
    }

    private static List<ItemStack> cutTree(ServerLevel level, Villager worker, UUID owner, RealmWarehouse stock,
                                           BlockPos station, Predicate<BlockPos> owns) {
        if (!level.getGameRules().get(GameRules.MOB_GRIEFING)) return null;
        for (BlockPos root : BlockPos.spiralAround(station, 6, Direction.EAST, Direction.SOUTH)) {
            if (!loaded(level, root) || !owns.test(root) || !level.getBlockState(root.below()).is(BlockTags.DIRT)) continue;
            var wood = level.getBlockState(root).getBlock();
            var seedling = SAPLINGS.get(wood);
            if (seedling == null || !seedling.defaultBlockState().canSurvive(level, root)) continue;
            int height = 1;
            while (height <= 12 && level.getBlockState(root.above(height)).is(wood)) height++;
            if (height < 3 || height > 12 || !level.getBlockState(root.above(height)).is(BlockTags.LEAVES)) continue;
            int length = height;
            var base = root.immutable();
            return transact(worker, owner, stock, Map.of(seedling.asItem(), 1), 0, ANY_AXE, length,
                    List.of(new ItemStack(wood.asItem(), length)), Action.CHOP, () -> {
                        var air = Blocks.AIR.defaultBlockState();
                        for (int offset = 0; offset < length; offset++) {
                            BlockPos target = base.above(offset);
                            var next = offset == 0 ? seedling.defaultBlockState() : air;
                            if (!owns.test(target) || !SettlementBlockEvents.BEFORE_CHANGE.invoker().allow(level, target, worker, next)) return false;
                        }
                        lookAt(worker, base);
                        for (int offset = length - 1; offset > 0; offset--) level.setBlockAndUpdate(base.above(offset), air);
                        level.setBlockAndUpdate(base, seedling.defaultBlockState());
                        ProfessionActions.playPair(worker, Action.CHOP, 16, Action.PLANT_TREE, 14);
                        return true;
                    });
        }
        return null;
    }

    private static List<ItemStack> ranch(ServerLevel level, Villager worker, UUID owner, RealmWarehouse stock,
                                         BlockPos station, Predicate<BlockPos> owns) {
        var animals = level.getEntitiesOfClass(Animal.class, new AABB(station).inflate(5),
                animal -> animal.isAlive() && animal.canFallInLove() && owns.test(animal.blockPosition()));
        for (Item input : FEED) {
            if (stock.count(owner, input) < 2) continue;
            var food = new ItemStack(input);
            var eligible = animals.stream().filter(animal -> animal.isFood(food)).limit(16).toList();
            for (int i = 0; i < eligible.size(); i++) {
                var a = eligible.get(i);
                for (int j = i + 1; j < eligible.size(); j++) {
                    var b = eligible.get(j);
                    if (a.getType() != b.getType()) continue;
                    return transact(worker, owner, stock, Map.of(input, 2), 0, null, 0, List.of(), Action.WORK, () -> {
                        a.setInLove(null);
                        b.setInLove(null);
                        lookAt(worker, a.blockPosition());
                        return true;
                    });
                }
            }
        }
        return null;
    }

    private static List<ItemStack> heal(ServerLevel level, Villager worker, UUID owner, RealmWarehouse stock, BlockPos station) {
        var territories = KingdomsMod.territories(level.getServer());
        if (territories == null) return null;
        var nearby = level.getEntitiesOfClass(Villager.class, new AABB(station).inflate(4),
                patient -> patient.isAlive() && patient.getHealth() < patient.getMaxHealth() - 2
                        && worker.hasLineOfSight(patient) && territories.realmOf(patient).filter(owner::equals).isPresent());
        if (nearby.isEmpty()) return null;
        return transact(worker, owner, stock, Map.of(Items.GOLDEN_APPLE, 1), 0, null, 0, List.of(), Action.WORK, () -> {
            nearby.getFirst().heal(6);
            lookAt(worker, nearby.getFirst().blockPosition());
            return true;
        });
    }

    private static List<ItemStack> fish(ServerLevel level, Villager worker, UUID owner, RealmWarehouse stock,
                                        BlockPos station, Predicate<BlockPos> owns) {
        for (BlockPos near : BlockPos.spiralAround(station.below(), 6, Direction.EAST, Direction.SOUTH)) {
            if (!loaded(level, near) || !owns.test(near) || !level.getBlockState(near).is(Blocks.WATER)
                    || !level.getBlockState(near.above()).isAir()) continue;
            BlockPos water = near.immutable();
            return transact(worker, owner, stock, Map.of(), 1, s -> s.is(Items.FISHING_ROD), 1,
                    List.of(new ItemStack(worker.getRandom().nextBoolean() ? Items.COD : Items.SALMON)),
                    Action.CAST_ROD, () -> {
                        lookAt(worker, water);
                        return true;
                    });
        }
        return null;
    }

    private static List<ItemStack> shear(ServerLevel level, Villager worker, UUID owner, RealmWarehouse stock,
                                         BlockPos station, Predicate<BlockPos> owns) {
        var sheep = level.getEntitiesOfClass(Sheep.class, new AABB(station).inflate(5),
                animal -> animal.isAlive() && !animal.isSheared() && !animal.isBaby() && owns.test(animal.blockPosition()));
        if (sheep.isEmpty()) return null;
        var target = sheep.getFirst();
        var wool = new ItemStack(Blocks.WOOL.pick(target.getColor()).asItem());
        return transact(worker, owner, stock, Map.of(), 0, tool -> tool.is(Items.SHEARS), 1, List.of(wool), Action.WORK, () -> {
            target.setSheared(true);
            lookAt(worker, target.blockPosition());
            return true;
        });
    }

    private static List<ItemStack> fromBarrel(ServerLevel level, Villager worker, UUID owner, RealmWarehouse stock,
                                              BlockPos station) {
        if (!(level.getBlockEntity(station) instanceof BarrelBlockEntity barrel) || barrel.getLootTable() != null) return null;
        for (int i = 0; i < barrel.getContainerSize(); i++) {
            var item = barrel.getItem(i);
            if (item.isEmpty()) continue;
            var planned = item.copyWithCount(Math.min(8, item.getCount()));
            if (!stock.canInsert(owner, List.of(planned))) return null;
            var result = barrel.removeItem(i, planned.getCount());
            if (result.isEmpty()) return null;
            animate(worker, Action.WORK);
            return List.of(result);
        }
        return null;
    }

    private static List<ItemStack> transact(Villager worker, UUID owner, RealmWarehouse stock, Map<Item, Integer> input,
                                            int food, Predicate<ItemStack> tool, int wear, List<ItemStack> output,
                                            Action pose, BooleanSupplier worldChange) {
        if (!stock.canInsert(owner, output) || !stock.work(owner, input, food, tool, wear, worker.getRandom(),
                List.of(), worldChange)) return null;
        animate(worker, pose);
        return output;
    }

    private static void animate(Villager worker, Action pose) {
        if (pose == Action.CAST_ROD) ProfessionActions.playPair(worker, pose, 42, Action.REEL_ROD, 18);
        else ProfessionActions.play(worker, pose, pose == Action.MINE ? 40 : 20);
        worker.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT);
    }

    private static List<ItemStack> stacks(Item item, int amount) {
        var result = new ArrayList<ItemStack>();
        var seed = new ItemStack(item);
        for (int left = amount; left > 0; left -= seed.getMaxStackSize()) {
            result.add(seed.copyWithCount(Math.min(left, seed.getMaxStackSize())));
        }
        return List.copyOf(result);
    }

    private static boolean change(ServerLevel level, Villager worker, BlockPos pos,
                                  net.minecraft.world.level.block.state.BlockState next) {
        if (!SettlementBlockEvents.BEFORE_CHANGE.invoker().allow(level, pos, worker, next)) return false;
        lookAt(worker, pos);
        return level.setBlockAndUpdate(pos, next);
    }

    private static boolean loaded(ServerLevel level, BlockPos pos) {
        var chunk = ChunkPos.containing(pos);
        return level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) != null;
    }

    private static void lookAt(Villager worker, BlockPos pos) {
        var point = Vec3.atCenterOf(pos);
        worker.getLookControl().setLookAt(point.x, point.y, point.z);
    }
}
