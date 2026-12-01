package dev.kingdomsofmc.fabric.wanderer;

import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.core.Kingdoms.Resource;
import dev.kingdomsofmc.fabric.RealmWarehouse;
import dev.kingdomsofmc.fabric.SettlementBlockEvents;
import dev.kingdomsofmc.fabric.villager.ProfessionActions;
import dev.kingdomsofmc.fabric.villager.ProfessionActions.Action;
import dev.kingdomsofmc.fabric.wanderer.Wanderers.WorkAssignment;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.rabbit.Rabbit;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.ChunkPos;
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
    private static final int AIM_TICKS = 20;
    private static final AttachmentType<Hunt> HUNT = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "hunting_target"));
    private static final AttachmentType<UUID> PAID_HUNT = AttachmentRegistry.createPersistent(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "paid_hunt_prey"), UUIDUtil.CODEC);
    private static final Map<Block, Block> SAPLINGS = Map.of(
            Blocks.OAK_LOG, Blocks.OAK_SAPLING, Blocks.SPRUCE_LOG, Blocks.SPRUCE_SAPLING,
            Blocks.BIRCH_LOG, Blocks.BIRCH_SAPLING, Blocks.JUNGLE_LOG, Blocks.JUNGLE_SAPLING,
            Blocks.ACACIA_LOG, Blocks.ACACIA_SAPLING, Blocks.DARK_OAK_LOG, Blocks.DARK_OAK_SAPLING,
            Blocks.CHERRY_LOG, Blocks.CHERRY_SAPLING, Blocks.PALE_OAK_LOG, Blocks.PALE_OAK_SAPLING,
            Blocks.MANGROVE_LOG, Blocks.MANGROVE_PROPAGULE);

    private record Hunt(UUID target, long fireAt) {}

    private WandererWork() {}

    static void register() {
        // Initialize the paid projectile's persistent attachment before worlds and entities are decoded.
    }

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
                boolean harvested = state.is(Blocks.WHEAT) && wheat.isMaxAge(state)
                        && level.getBlockState(station.below()).is(Blocks.FARMLAND)
                        && harvest(level, station, worker, owner, kingdoms, Resource.FOOD, wheat.defaultBlockState());
                if (harvested) ProfessionActions.harvestAndSow(worker);
                yield harvested;
            }
            case MINER -> {
                var state = level.getBlockState(station);
                Resource resource = state.is(Blocks.IRON_ORE) || state.is(Blocks.DEEPSLATE_IRON_ORE) ? Resource.IRON : Resource.STONE;
                yield suitable(level, assignment) && harvest(level, station, worker, owner, kingdoms,
                        resource, Blocks.AIR.defaultBlockState());
            }
            case LUMBERJACK -> suitable(level, assignment) && chop(level, station, worker, owner, kingdoms, inRealm);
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
        if (worked) {
            switch (assignment.job()) {
                case MINER -> ProfessionActions.play(worker, Action.MINE, 20);
                case SMITH -> ProfessionActions.play(worker, Action.SMITH, 24);
                case FARMER, LUMBERJACK, HUNTER -> { }
                default -> ProfessionActions.play(worker, Action.WORK, 16);
            }
            worker.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT);
        }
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
        if (worked) {
            if (assignment.job() != Wanderers.PastJob.HUNTER) ProfessionActions.play(worker, Action.WORK, 16);
            worker.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT);
        }
        return worked;
    }

    private static boolean chop(ServerLevel level, BlockPos pos, Villager worker, UUID owner,
                                Kingdoms kingdoms, Predicate<BlockPos> inRealm) {
        if (!inRealm.test(pos) || !level.getGameRules().get(GameRules.MOB_GRIEFING)) return false;
        Block species = SAPLINGS.get(level.getBlockState(pos).getBlock());
        if (species != null && !level.getBlockState(pos.above()).is(BlockTags.LOGS)
                && species.defaultBlockState().canSurvive(level, pos)
                && replant(level, pos, worker, owner, kingdoms, inRealm, species)) {
            ProfessionActions.playPair(worker, Action.CHOP, 16, Action.PLANT_TREE, 14);
            return true;
        }
        if (!harvest(level, pos, worker, owner, kingdoms, Resource.WOOD, Blocks.AIR.defaultBlockState())) return false;
        ProfessionActions.play(worker, Action.CHOP, 20);
        return true;
    }

    private static boolean replant(ServerLevel level, BlockPos pos, Villager worker, UUID owner, Kingdoms kingdoms,
                                   Predicate<BlockPos> inRealm, Block species) {
        Item sapling = species.asItem();
        Container source = worker.getInventory();
        int slot = find(source, stack -> stack.is(sapling));
        if (slot < 0) {
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockPos supply = pos.relative(side);
                var chunk = ChunkPos.containing(supply);
                if (level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) == null || !inRealm.test(supply)
                        || !(level.getBlockEntity(supply) instanceof BarrelBlockEntity barrel)
                        || barrel.getLootTable() != null) continue;
                slot = find(barrel, stack -> stack.is(sapling));
                if (slot >= 0) {
                    source = barrel;
                    break;
                }
            }
        }
        if (slot < 0) return false;
        var seed = source.removeItem(slot, 1);
        if (seed.is(sapling) && harvest(level, pos, worker, owner, kingdoms, Resource.WOOD, species.defaultBlockState())) return true;
        if (!seed.isEmpty()) {
            var remaining = source.getItem(slot);
            if (remaining.isEmpty()) source.setItem(slot, seed);
            else if (ItemStack.isSameItemSameComponents(remaining, seed) && remaining.getCount() < remaining.getMaxStackSize()) {
                remaining.grow(1);
                source.setChanged();
            } else worker.spawnAtLocation(level, seed);
        }
        return false;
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
        return hunt(level, pos, hunter, inRealm, null, null);
    }

    static boolean huntFromStock(ServerLevel level, BlockPos pos, Villager hunter, Predicate<BlockPos> inRealm,
                                 UUID owner, RealmWarehouse stock) {
        return hunt(level, pos, hunter, inRealm, owner, stock);
    }

    private static boolean hunt(ServerLevel level, BlockPos pos, Villager hunter, Predicate<BlockPos> inRealm,
                                UUID owner, RealmWarehouse stock) {
        var attachments = (AttachmentTarget) hunter;
        var pending = attachments.getAttached(HUNT);
        long now = level.getGameTime();
        if (pending != null) {
            if (now < pending.fireAt()) return false;
            attachments.removeAttached(HUNT);
            if (now - pending.fireAt() > 48 || !(level.getEntity(pending.target()) instanceof Rabbit rabbit)
                    || !huntable(rabbit, inRealm) || !safeShot(level, hunter, rabbit)) {
                ProfessionActions.stop(hunter);
                return false;
            }
            if (stock == null) return shoot(level, hunter, rabbit, false);
            return stock.work(owner, Map.of(Items.ARROW, 1), 0, stack -> stack.is(Items.BOW),
                    1, hunter.getRandom(), List.of(), () -> shoot(level, hunter, rabbit, true));
        }
        if (stock != null && (stock.count(owner, Items.ARROW) < 1 || stock.count(owner, Items.BOW) < 1)) return false;
        var rabbits = level.getEntitiesOfClass(Rabbit.class, new AABB(pos).inflate(4), rabbit -> huntable(rabbit, inRealm));
        if (rabbits.size() < 3) return false;
        var target = rabbits.stream().filter(rabbit -> safeShot(level, hunter, rabbit))
                .min(java.util.Comparator.comparingDouble(hunter::distanceToSqr)).orElse(null);
        if (target == null) return false;
        hunter.getLookControl().setLookAt(target);
        attachments.setAttached(HUNT, new Hunt(target.getUUID(), now + AIM_TICKS));
        ProfessionActions.play(hunter, Action.AIM_BOW, 52);
        return false;
    }

    static boolean isHunting(Villager worker) {
        return ((AttachmentTarget) worker).hasAttached(HUNT);
    }

    static void stopHunting(Villager worker) {
        if (((AttachmentTarget) worker).removeAttached(HUNT) != null) ProfessionActions.stop(worker);
    }

    private static boolean huntable(Rabbit rabbit, Predicate<BlockPos> inRealm) {
        return rabbit.isAlive() && !rabbit.isBaby() && !rabbit.hasCustomName() && !rabbit.isPersistenceRequired()
                && inRealm.test(rabbit.blockPosition());
    }

    private static boolean safeShot(ServerLevel level, Villager hunter, Rabbit rabbit) {
        if (rabbit.distanceToSqr(hunter) > 7 * 7 || !hunter.hasLineOfSight(rabbit)) return false;
        var eye = hunter.getEyePosition();
        var aim = rabbit.position().add(0, rabbit.getBbHeight() * 0.6, 0);
        return level.getEntitiesOfClass(LivingEntity.class, new AABB(eye, aim).inflate(0.25),
                entity -> entity != hunter && entity != rabbit && entity.isAlive() && !entity.isSpectator()
                        && entity.getBoundingBox().inflate(0.1).clip(eye, aim).isPresent()).isEmpty();
    }

    static boolean paidShotFor(Arrow arrow, UUID victim) {
        return victim.equals(((AttachmentTarget) arrow).getAttached(PAID_HUNT));
    }

    private static boolean shoot(ServerLevel level, Villager hunter, Rabbit rabbit, boolean paid) {
        var arrow = new Arrow(level, hunter, new ItemStack(Items.ARROW), new ItemStack(Items.BOW));
        if (paid) ((AttachmentTarget) arrow).setAttached(PAID_HUNT, rabbit.getUUID());
        var aim = rabbit.position().add(0, rabbit.getBbHeight() * 0.6, 0).subtract(arrow.position());
        double distance = aim.horizontalDistance();
        arrow.pickup = AbstractArrow.Pickup.DISALLOWED;
        arrow.setBaseDamage(2);
        arrow.shoot(aim.x, aim.y + distance * 0.035, aim.z, 1.6F, 0);
        if (!level.addFreshEntity(arrow)) return false;
        hunter.getLookControl().setLookAt(rabbit);
        ProfessionActions.play(hunter, Action.FIRE_BOW, 16);
        return true;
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
