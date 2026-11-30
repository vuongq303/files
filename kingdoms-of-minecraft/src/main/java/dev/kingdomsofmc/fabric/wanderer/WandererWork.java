package dev.kingdomsofmc.fabric.wanderer;

import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.core.Kingdoms.Resource;
import dev.kingdomsofmc.fabric.SettlementBlockEvents;
import dev.kingdomsofmc.fabric.wanderer.Wanderers.WorkAssignment;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.rabbit.Rabbit;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/** Work touches only the selected workplace and holds no chunk tickets. */
final class WandererWork {
    private static final Map<Item, Resource> WAREHOUSE_ITEMS = Map.ofEntries(
            Map.entry(Items.WHEAT, Resource.FOOD), Map.entry(Items.BREAD, Resource.FOOD),
            Map.entry(Items.IRON_INGOT, Resource.IRON), Map.entry(Items.GOLD_INGOT, Resource.GOLD),
            Map.entry(Items.COBBLESTONE, Resource.STONE), Map.entry(Items.STONE, Resource.STONE),
            Map.entry(Items.EMERALD, Resource.TREASURY));
    private static final List<Item> COOKED_FOOD = List.of(Items.COOKED_BEEF, Items.COOKED_CHICKEN,
            Items.COOKED_COD, Items.COOKED_MUTTON, Items.COOKED_PORKCHOP, Items.COOKED_RABBIT,
            Items.COOKED_SALMON, Items.BAKED_POTATO);
    private static final int FURNACE_RESULT_SLOT = 2;

    private WandererWork() {}

    static boolean suitable(ServerLevel level, WorkAssignment assignment) {
        BlockPos station = assignment.station().pos();
        var state = level.getBlockState(station);
        return switch (assignment.job()) {
            case FARMER -> state.is(Blocks.WHEAT) && level.getBlockState(station.below()).is(Blocks.FARMLAND);
            case MINER -> state.is(Blocks.STONE) || state.is(Blocks.DEEPSLATE)
                    || state.is(Blocks.IRON_ORE) || state.is(Blocks.DEEPSLATE_IRON_ORE);
            case LUMBERJACK -> state.is(BlockTags.LOGS);
            case SMITH -> state.is(Blocks.BLAST_FURNACE) || state.is(Blocks.FURNACE);
            case COOK -> state.is(Blocks.SMOKER) || state.is(Blocks.FURNACE);
            case CARPENTER, PORTER, STOREKEEPER, RANCHER, HEALER -> state.is(Blocks.BARREL);
            case HUNTER -> state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE);
            case TRADER -> state.is(Blocks.BELL);
            case BUILDER -> false;
        };
    }

    static boolean perform(ServerLevel level, Villager worker, WorkAssignment assignment, UUID owner,
                           Kingdoms kingdoms, Predicate<BlockPos> inRealm) {
        BlockPos station = assignment.station().pos();
        boolean worked = switch (assignment.job()) {
            case FARMER -> {
                var state = level.getBlockState(station);
                var wheat = (CropBlock) Blocks.WHEAT;
                yield state.is(Blocks.WHEAT) && wheat.isMaxAge(state)
                        && level.getBlockState(station.below()).is(Blocks.FARMLAND)
                        && harvest(level, station, worker, owner, kingdoms, Resource.FOOD, wheat.defaultBlockState());
            }
            case MINER -> {
                var state = level.getBlockState(station);
                Resource resource = state.is(Blocks.IRON_ORE) || state.is(Blocks.DEEPSLATE_IRON_ORE) ? Resource.IRON : Resource.STONE;
                yield suitable(level, assignment) && harvest(level, station, worker, owner, kingdoms,
                        resource, Blocks.AIR.defaultBlockState());
            }
            case LUMBERJACK -> suitable(level, assignment) && harvest(level, station, worker, owner, kingdoms,
                    Resource.WOOD, Blocks.AIR.defaultBlockState());
            case SMITH -> furnace(level, station, owner, kingdoms, Resource.IRON, stack -> stack.is(Items.IRON_INGOT));
            case COOK -> furnace(level, station, owner, kingdoms, Resource.FOOD, stack -> COOKED_FOOD.contains(stack.getItem()));
            case CARPENTER -> level.getBlockEntity(station) instanceof BarrelBlockEntity barrel && carpentry(barrel);
            case PORTER, BUILDER -> false;
            case STOREKEEPER -> level.getBlockEntity(station) instanceof BarrelBlockEntity barrel && store(barrel, owner, kingdoms);
            case RANCHER -> level.getBlockEntity(station) instanceof BarrelBlockEntity barrel && ranch(level, station, barrel, inRealm);
            case HEALER -> level.getBlockEntity(station) instanceof BarrelBlockEntity barrel && heal(level, station, worker, barrel, owner, kingdoms);
            case HUNTER -> suitable(level, assignment) && hunt(level, station, worker, inRealm);
            case TRADER -> level.getBlockState(station).is(Blocks.BELL) && exchange(owner, kingdoms);
        };
        if (worked) worker.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT);
        return worked;
    }

    static boolean performSettlement(ServerLevel level, Villager worker, WorkAssignment assignment, BlockPos supplies,
                                     UUID owner, Kingdoms kingdoms, Predicate<BlockPos> inRealm) {
        if (suitable(level, assignment)) return perform(level, worker, assignment, owner, kingdoms, inRealm);
        BlockPos station = assignment.station().pos();
        BlockState workplace = level.getBlockState(station);
        boolean worked = switch (assignment.job()) {
            case HUNTER -> workplace.is(Blocks.FLETCHING_TABLE) && hunt(level, station, worker, inRealm);
            case RANCHER -> workplace.is(Blocks.LOOM) && supplies != null
                    && level.getBlockEntity(supplies) instanceof ChestBlockEntity chest
                    && chest.getLootTable() == null
                    && ranch(level, station, chest, inRealm);
            case HEALER -> workplace.is(Blocks.BREWING_STAND) && supplies != null
                    && level.getBlockEntity(supplies) instanceof ChestBlockEntity chest
                    && chest.getLootTable() == null
                    && heal(level, station, worker, chest, owner, kingdoms);
            default -> false;
        };
        if (worked) worker.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT);
        return worked;
    }

    private static boolean harvest(ServerLevel level, BlockPos pos, Villager worker, UUID owner, Kingdoms kingdoms,
                                   Resource resource, BlockState replacement) {
        if (!level.getGameRules().get(GameRules.MOB_GRIEFING)
                || !SettlementBlockEvents.BEFORE_CHANGE.invoker().allow(level, pos, worker, replacement)
                || !addStock(owner, kingdoms, resource, 1)) return false;
        if (level.setBlockAndUpdate(pos, replacement)) return true;
        kingdoms.spend(owner, resource, 1);
        return false;
    }

    private static boolean furnace(ServerLevel level, BlockPos pos, UUID owner, Kingdoms kingdoms,
                                   Resource resource, Predicate<ItemStack> accepts) {
        if (!(level.getBlockEntity(pos) instanceof AbstractFurnaceBlockEntity furnace)) return false;
        var result = furnace.getItem(FURNACE_RESULT_SLOT);
        int amount = Math.min(result.getCount(), 4);
        if (amount == 0 || !accepts.test(result) || !addStock(owner, kingdoms, resource, amount)) return false;
        furnace.removeItem(FURNACE_RESULT_SLOT, amount);
        furnace.setChanged();
        return true;
    }

    private static boolean carpentry(BarrelBlockEntity barrel) {
        int logs = find(barrel, stack -> stack.is(Items.OAK_LOG));
        int product = find(barrel, ItemStack::isEmpty);
        if (logs < 0 || product < 0) return false;
        barrel.removeItem(logs, 1);
        barrel.setItem(product, new ItemStack(Items.OAK_PLANKS, 4));
        return true;
    }

    static ItemStack pickup(ServerLevel level, BlockPos source) {
        if (!(level.getBlockEntity(source) instanceof BarrelBlockEntity barrel)) return ItemStack.EMPTY;
        int slot = find(barrel, stack -> !stack.isEmpty());
        return slot < 0 ? ItemStack.EMPTY : barrel.removeItem(slot, 8);
    }

    static boolean deliver(ServerLevel level, BlockPos destination, ItemStack cargo) {
        if (!(level.getBlockEntity(destination) instanceof BarrelBlockEntity barrel)) return false;
        int slot = find(barrel, ItemStack::isEmpty);
        if (slot < 0) return false;
        barrel.setItem(slot, cargo);
        return true;
    }

    private static boolean store(BarrelBlockEntity barrel, UUID owner, Kingdoms kingdoms) {
        for (int slot = 0; slot < barrel.getContainerSize(); slot++) {
            ItemStack stack = barrel.getItem(slot);
            Resource resource = stack.is(ItemTags.LOGS) ? Resource.WOOD : WAREHOUSE_ITEMS.get(stack.getItem());
            if (resource == null) continue;
            int amount = Math.min(stack.getCount(), 8);
            if (addStock(owner, kingdoms, resource, amount)) {
                barrel.removeItem(slot, amount);
                return true;
            }
        }
        return false;
    }

    private static boolean ranch(ServerLevel level, BlockPos pos, Container stock, Predicate<BlockPos> inRealm) {
        var eligibleAnimals = level.getEntitiesOfClass(Animal.class, new AABB(pos).inflate(5), animal -> animal.isAlive()
                && animal.getAge() == 0 && animal.canFallInLove() && inRealm.test(animal.blockPosition()));
        if (eligibleAnimals.size() < 2) return false;
        int limit = Math.min(eligibleAnimals.size(), 24);
        for (int slot = 0; slot < stock.getContainerSize(); slot++) {
            var food = stock.getItem(slot);
            if (food.getCount() < 2) continue;
            var single = new HashMap<EntityType<?>, Animal>();
            for (int i = 0; i < limit; i++) {
                var animal = eligibleAnimals.get(i);
                if (!animal.isFood(food)) continue;
                var mate = single.putIfAbsent(animal.getType(), animal);
                if (mate == null) continue;
                stock.removeItem(slot, 2);
                animal.setInLove(null);
                mate.setInLove(null);
                return true;
            }
        }
        return false;
    }

    private static boolean heal(ServerLevel level, BlockPos pos, Villager healer, Container stock,
                                UUID owner, Kingdoms kingdoms) {
        int medicine = find(stock, stack -> stack.is(Items.GOLDEN_APPLE));
        if (medicine < 0) return false;
        var nearby = level.getEntitiesOfClass(Villager.class, new AABB(pos).inflate(3), patient -> patient.isAlive()
                && patient.getHealth() < patient.getMaxHealth() - 2 && healer.hasLineOfSight(patient)
                && kingdoms.citizenOwner(patient.getUUID()).filter(owner::equals).isPresent());
        if (nearby.isEmpty()) return false;
        stock.removeItem(medicine, 1);
        nearby.getFirst().heal(6);
        return true;
    }

    private static boolean hunt(ServerLevel level, BlockPos pos, Villager hunter, Predicate<BlockPos> inRealm) {
        var rabbits = level.getEntitiesOfClass(Rabbit.class, new AABB(pos).inflate(4), rabbit -> rabbit.isAlive()
                && !rabbit.isBaby() && !rabbit.hasCustomName() && !rabbit.isPersistenceRequired()
                && inRealm.test(rabbit.blockPosition()));
        if (rabbits.size() < 3) return false;
        return rabbits.stream().filter(rabbit -> rabbit.distanceToSqr(hunter) <= 9 && hunter.hasLineOfSight(rabbit)).findFirst()
                .map(rabbit -> rabbit.hurtServer(level, level.damageSources().mobAttack(hunter), 3)).orElse(false);
    }

    private static boolean exchange(UUID owner, Kingdoms kingdoms) {
        var realm = kingdoms.realm(owner).orElse(null);
        if (realm == null || realm.balance(Resource.FOOD) < 30 || !addStock(owner, kingdoms, Resource.TREASURY, 2)) return false;
        kingdoms.spend(owner, Resource.FOOD, 4);
        return true;
    }

    private static boolean addStock(UUID owner, Kingdoms kingdoms, Resource resource, int amount) {
        try {
            kingdoms.add(owner, resource, amount);
            return true;
        } catch (Kingdoms.Failure unavailable) {
            return false;
        }
    }

    private static int find(Container stock, Predicate<ItemStack> condition) {
        for (int slot = 0; slot < stock.getContainerSize(); slot++) {
            if (condition.test(stock.getItem(slot))) return slot;
        }
        return -1;
    }
}
