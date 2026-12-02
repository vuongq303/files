package dev.kingdomsofmc.fabric;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.util.RandomSource;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.ItemStackWithSlot;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Shared physical stacks, owned by the server and persisted with their Minecraft components. */
public final class RealmWarehouse extends SavedData {
    static final int SLOTS_PER_PAGE = 45;
    static final int PAGE_COUNT = 8;
    private static final int CAPACITY = SLOTS_PER_PAGE * PAGE_COUNT;

    // Older warehouses used Minecraft's unsigned slot byte, stored as a signed NBT byte.
    private static final Codec<Integer> SLOT_INDEX = Codec.INT.xmap(
            saved -> saved >= Byte.MIN_VALUE && saved < 0 ? saved & 0xFF : saved, slot -> slot);
    private static final Codec<ItemStackWithSlot> STORED_SLOT = RecordCodecBuilder.create(instance -> instance.group(
            ExtraCodecs.optionalAlwaysPresentFieldOf(SLOT_INDEX, "Slot", 0).forGetter(ItemStackWithSlot::slot),
            ItemStack.MAP_CODEC.forGetter(ItemStackWithSlot::stack)
    ).apply(instance, ItemStackWithSlot::new));

    private record StoredRealm(UUID owner, List<ItemStackWithSlot> slots) {
        static final Codec<StoredRealm> CODEC = RecordCodecBuilder.<StoredRealm>create(instance -> instance.group(
                UUIDUtil.CODEC.fieldOf("realm").forGetter(StoredRealm::owner),
                STORED_SLOT.listOf(0, CAPACITY).fieldOf("slots").forGetter(StoredRealm::slots)
        ).apply(instance, StoredRealm::new)).validate(saved -> {
            var occupied = new HashSet<Integer>();
            for (var slot : saved.slots()) {
                if (!slot.isValidInContainer(CAPACITY) || !occupied.add(slot.slot())
                        || slot.stack().getCount() > slot.stack().getMaxStackSize()) {
                    return DataResult.error(() -> "Invalid warehouse slot");
                }
            }
            return DataResult.success(saved);
        });
    }

    private record StoredData(List<StoredRealm> stocks, Optional<ByteBuffer> construction) {
        static final Codec<StoredData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                StoredRealm.CODEC.listOf().fieldOf("stocks").forGetter(StoredData::stocks),
                Codec.BYTE_BUFFER.optionalFieldOf("construction").forGetter(StoredData::construction)
        ).apply(instance, StoredData::new));
    }

    public static final SavedDataType<RealmWarehouse> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath("kingdomsofmc", "warehouse"), RealmWarehouse::new,
            StoredData.CODEC.xmap(RealmWarehouse::new, RealmWarehouse::snapshot),
            DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final Map<UUID, SimpleContainer> stocks = new HashMap<>();
    private final Map<UUID, Long> stockRevisions = new HashMap<>();
    private final Map<UUID, BlueprintStock> materialViews = new HashMap<>();
    private final Map<UUID, Boolean> builderMeals = new HashMap<>();
    private long stockRevision;
    private ByteBuffer savedConstruction;
    private BlueprintConstruction construction;

    private record BlueprintStock(Map<Item, Integer> actual, Map<Item, Integer> grouped) {
        private static final BlueprintStock EMPTY = new BlueprintStock(Map.of(), Map.of());
    }

    RealmWarehouse() {}

    private RealmWarehouse(StoredData saved) {
        savedConstruction = saved.construction().orElse(null);
        for (var realm : saved.stocks()) {
            var stock = stock(realm.owner());
            for (var entry : realm.slots()) stock.getItems().set(entry.slot(), entry.stack());
        }
    }

    BlueprintConstruction loadConstruction(Path legacy) throws IOException {
        construction = savedConstruction == null ? BlueprintConstruction.load(legacy)
                : BlueprintConstruction.load(savedConstruction);
        if (savedConstruction == null) setDirty();
        return construction;
    }

    void constructionChanged() {
        if (construction != null && construction.dirty()) setDirty();
    }

    private SimpleContainer stock(UUID owner) {
        return stocks.computeIfAbsent(owner, id -> new SimpleContainer(CAPACITY) {
            @Override
            public void setChanged() {
                stockRevisions.put(id, ++stockRevision);
                materialViews.remove(id);
                builderMeals.remove(id);
                RealmWarehouse.this.setDirty();
            }
        });
    }

    private StoredData snapshot() {
        if (construction != null && (savedConstruction == null || construction.dirty())) {
            try {
                savedConstruction = construction.encode();
                construction.markClean();
            } catch (IOException error) {
                throw new java.io.UncheckedIOException("Could not encode construction with its paid stock", error);
            }
        }
        var saved = stocks.entrySet().stream().filter(entry -> !entry.getValue().isEmpty())
                .sorted(Map.Entry.comparingByKey()).map(entry -> {
                    var slots = new ArrayList<ItemStackWithSlot>();
                    for (int i = 0; i < CAPACITY; i++) {
                        ItemStack stack = entry.getValue().getItem(i);
                        if (!stack.isEmpty()) slots.add(new ItemStackWithSlot(i, stack.copy()));
                    }
                    return new StoredRealm(entry.getKey(), slots);
                }).toList();
        return new StoredData(saved, Optional.ofNullable(savedConstruction).map(ByteBuffer::duplicate));
    }

    public void open(ServerPlayer player, UUID owner, Predicate<ServerPlayer> authorized) {
        openPage(player, owner, authorized, 0);
    }

    void openPage(ServerPlayer player, UUID owner, Predicate<ServerPlayer> authorized, int page) {
        if (!player.isAlive() || player.isSpectator() || !authorized.test(player) || page < 0 || page >= PAGE_COUNT) return;
        Component title = Component.translatable("blueprint.kingdomsofmc.warehouse").append(" · ")
                .append(Component.translatable("book.pageIndicator", page + 1, PAGE_COUNT));
        player.openMenu(new SimpleMenuProvider((id, inventory, ignored) ->
                new WarehouseMenu(id, inventory, this, stock(owner), owner, authorized, page), title));
    }

    public boolean isEmpty(UUID owner) {
        SimpleContainer stock = stocks.get(owner);
        return stock == null || stock.isEmpty();
    }

    void discardEmpty(UUID owner) {
        if (isEmpty(owner)) {
            stocks.remove(owner);
            stockRevisions.remove(owner);
            materialViews.remove(owner);
            builderMeals.remove(owner);
        }
    }

    long stockRevision(UUID owner) {
        return stockRevisions.getOrDefault(owner, 0L);
    }

    void invalidateBlueprintGroups() {
        materialViews.clear();
        long revision = ++stockRevision;
        for (UUID owner : stocks.keySet()) stockRevisions.put(owner, revision);
        if (construction != null) construction.invalidateBlueprintGroups();
    }

    Map<Item, Integer> blueprintStock(UUID owner) {
        return materialView(owner).actual();
    }

    Map<Item, Integer> groupedBlueprintStock(UUID owner) {
        return materialView(owner).grouped();
    }

    private BlueprintStock materialView(UUID owner) {
        SimpleContainer stock = stocks.get(owner);
        if (stock == null) return BlueprintStock.EMPTY;
        return materialViews.computeIfAbsent(owner, id -> {
            var counts = new HashMap<Item, Integer>();
            for (ItemStack stack : stock.getItems()) {
                if (isBlueprintMaterial(stack)) counts.merge(stack.getItem(), stack.getCount(), Integer::sum);
            }
            return new BlueprintStock(Map.copyOf(counts), BuildMaterials.totals(counts));
        });
    }

    boolean payBlueprint(UUID owner, Map<Item, Integer> cost) {
        return reserveBlueprint(owner, cost) != null;
    }

    /** The reserve is the actual paid variants so cancellation can return precisely those items. */
    Map<Item, Integer> reserveBlueprint(UUID owner, Map<Item, Integer> cost) {
        return reserveBlueprint(owner, cost, paid -> { });
    }

    /** Initialize the job on the server thread before applying the staged stock changes. */
    Map<Item, Integer> reserveBlueprint(UUID owner, Map<Item, Integer> cost,
                                       Consumer<Map<Item, Integer>> initialize) {
        var plan = new Transaction(stocks.get(owner));
        var paid = plan.takeBlueprint(cost);
        if (paid == null) return null;
        initialize.accept(paid);
        plan.commit(owner);
        return paid;
    }

    static boolean isBlueprintMaterial(ItemStack stack) {
        return !stack.isEmpty() && stack.getComponentsPatch().isEmpty();
    }

    boolean canWorkBlueprint(UUID owner, Map<Item, Integer> cost, int meals) {
        if (cost.isEmpty()) {
            return meals == 0 || stocks.containsKey(owner) && builderMeals.computeIfAbsent(owner,
                    id -> canConsume(id, Map.of(), RealmWarehouse::workerFood, 1));
        }
        var available = groupedBlueprintStock(owner);
        for (var entry : cost.entrySet()) {
            if (available.getOrDefault(entry.getKey(), 0) < entry.getValue()) return false;
        }
        // Only the combined food/material case needs to simulate remainder insertion and avoid spending an item twice.
        return meals == 0 || blueprintWork(owner, cost, meals) != null;
    }

    boolean workBlueprint(UUID owner, Map<Item, Integer> cost, int meals, List<ItemStack> outputs,
                          BooleanSupplier action) {
        var plan = blueprintWork(owner, cost, meals);
        if (plan == null || !plan.insert(outputs) || !action.getAsBoolean()) return false;
        plan.commit(owner);
        return true;
    }

    private Transaction blueprintWork(UUID owner, Map<Item, Integer> cost, int meals) {
        var plan = new Transaction(stocks.get(owner));
        if (plan.takeBlueprint(cost) == null) return null;
        return meals == 0 || plan.take(RealmWarehouse::workerFood, meals, true) ? plan : null;
    }

    public int count(UUID owner, Item item) {
        return count(owner, stack -> stack.is(item));
    }

    public int count(UUID owner, Predicate<ItemStack> predicate) {
        SimpleContainer stock = stocks.get(owner);
        if (stock == null) return 0;
        int total = 0;
        for (ItemStack stack : stock.getItems()) {
            if (!stack.isEmpty() && predicate.test(stack)) total += stack.getCount();
        }
        return total;
    }

    public ItemStack peekTool(UUID owner, Predicate<ItemStack> predicate) {
        SimpleContainer stock = stocks.get(owner);
        if (stock != null) {
            for (ItemStack stack : stock.getItems()) {
                if (!stack.isEmpty() && predicate.test(stack)) return stack.copy();
            }
        }
        return ItemStack.EMPTY;
    }

    public boolean canInsert(UUID owner, List<ItemStack> stacks) {
        return new Transaction(stocks.get(owner)).insert(stacks);
    }

    public boolean deposit(UUID owner, ItemStack stack) {
        return deposit(owner, List.of(stack));
    }

    public boolean deposit(UUID owner, List<ItemStack> stacks) {
        return work(owner, Map.of(), 0, null, 0, null, stacks, () -> true);
    }

    public boolean consume(UUID owner, Map<Item, Integer> inputs) {
        return consume(owner, inputs, RealmWarehouse::workerFood, 0);
    }

    public boolean consume(UUID owner, Map<Item, Integer> inputs, Predicate<ItemStack> food, int foodCount) {
        var plan = payments(owner, inputs, food, foodCount);
        if (plan == null) return false;
        plan.commit(owner);
        return true;
    }

    public boolean canConsume(UUID owner, Map<Item, Integer> inputs, Predicate<ItemStack> food, int foodCount) {
        return payments(owner, inputs, food, foodCount) != null;
    }

    /**
     * Reserve in a private plan, perform the checked work, then move stacks once. The work runs on the server
     * thread and must not mutate this warehouse itself. A cancelled operation leaves the physical input intact.
     */
    public boolean work(UUID owner, Map<Item, Integer> inputs, int foodCount, Predicate<ItemStack> tool, int wear,
                        RandomSource random, List<ItemStack> outputs, BooleanSupplier action) {
        if (wear < 0 || wear > 0 && tool == null) throw new IllegalArgumentException("Invalid warehouse tool wear");
        var plan = payments(owner, inputs, RealmWarehouse::workerFood, foodCount);
        if (plan == null || tool != null && !plan.useTool(tool, wear, random) || !plan.insert(outputs)
                || !action.getAsBoolean()) return false;
        plan.commit(owner);
        return true;
    }

    public static boolean workerFood(ItemStack stack) {
        var food = stack.get(DataComponents.FOOD);
        return food != null && food.nutrition() > 0;
    }

    public boolean canAbsorb(UUID winner, UUID loser) {
        return winner.equals(loser) || isEmpty(loser) || canInsert(winner, stocks.get(loser).getItems());
    }

    /** Called during a validated conquest while both kingdoms are still on the same server thread. */
    public boolean absorb(UUID winner, UUID loser) {
        if (winner.equals(loser)) return true;
        if (isEmpty(loser)) {
            discardEmpty(loser);
            return true;
        }
        if (!deposit(winner, stocks.get(loser).getItems())) return false;
        // Empty the live container before removing it so any open view stops exposing transferred items.
        stocks.remove(loser).clearContent();
        stockRevisions.remove(loser);
        materialViews.remove(loser);
        builderMeals.remove(loser);
        setDirty();
        return true;
    }

    private Transaction payments(UUID owner, Map<Item, Integer> inputs, Predicate<ItemStack> food, int foodCount) {
        var plan = new Transaction(stocks.get(owner));
        for (var input : inputs.entrySet()) {
            if (input.getValue() <= 0) throw new IllegalArgumentException("Warehouse inputs must be positive");
            if (!plan.take(stack -> stack.is(input.getKey()), input.getValue(), false)) return null;
        }
        if (foodCount < 0) throw new IllegalArgumentException("Warehouse food must be non-negative");
        return foodCount == 0 || plan.take(food, foodCount, true) ? plan : null;
    }

    private final class Transaction {
        private final SimpleContainer before;
        private final ItemStack[] changed = new ItemStack[CAPACITY];
        private boolean dirty;

        Transaction(SimpleContainer before) {
            this.before = before;
        }

        private ItemStack at(int slot) {
            ItemStack stack = changed[slot];
            if (stack != null) return stack;
            return before == null ? ItemStack.EMPTY : before.getItem(slot);
        }

        private void set(int slot, ItemStack stack) {
            changed[slot] = stack;
            dirty = true;
        }

        Map<Item, Integer> takeBlueprint(Map<Item, Integer> cost) {
            if (cost.isEmpty()) return Map.of();
            var outstanding = new HashMap<>(BuildMaterials.totals(cost));
            var actual = new HashMap<Item, Integer>();
            for (int slot = 0; slot < CAPACITY && !outstanding.isEmpty(); slot++) {
                ItemStack stack = at(slot);
                if (!isBlueprintMaterial(stack)) continue;
                Item group = BuildMaterials.group(stack.getItem());
                int needed = outstanding.getOrDefault(group, 0);
                if (needed <= 0) continue;
                int taken = Math.min(needed, stack.getCount());
                set(slot, stack.copyWithCount(stack.getCount() - taken));
                actual.merge(stack.getItem(), taken, Integer::sum);
                if (taken == needed) outstanding.remove(group);
                else outstanding.put(group, needed - taken);
            }
            return outstanding.isEmpty() ? actual : null;
        }

        boolean take(Predicate<ItemStack> predicate, int remaining, boolean food) {
            var remainders = new ArrayList<ItemStack>();
            for (int i = 0; i < CAPACITY && remaining > 0; i++) {
                ItemStack current = at(i);
                if (current.isEmpty() || !predicate.test(current)) continue;
                int taken = Math.min(remaining, current.getCount());
                set(i, current.copyWithCount(current.getCount() - taken));
                if (food) {
                    var remainder = current.get(DataComponents.USE_REMAINDER);
                    if (remainder != null) {
                        for (int copy = 0; copy < taken; copy++) remainders.add(remainder.convertInto().create());
                    }
                }
                remaining -= taken;
            }
            return remaining == 0 && insert(remainders);
        }

        boolean useTool(Predicate<ItemStack> predicate, int wear, RandomSource random) {
            for (int i = 0; i < CAPACITY; i++) {
                ItemStack current = at(i);
                if (current.isEmpty() || !predicate.test(current)) continue;
                if (wear == 0 || !current.isDamageableItem()) return true;
                int durability = 0;
                int unbreaking = 0;
                var enchants = current.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY);
                for (var enchantment : enchants.keySet()) {
                    if (enchantment.is(Enchantments.UNBREAKING)) unbreaking = enchants.getLevel(enchantment);
                }
                for (int attempt = 0; attempt < wear; attempt++) {
                    if (unbreaking == 0 || Objects.requireNonNull(random).nextInt(unbreaking + 1) == 0) durability++;
                }
                if (durability > 0) {
                    var tool = current.copy();
                    tool.setDamageValue(tool.getDamageValue() + durability);
                    if (tool.getDamageValue() >= tool.getMaxDamage()) {
                        tool.shrink(1);
                        tool.setDamageValue(0);
                    }
                    set(i, tool.isEmpty() ? ItemStack.EMPTY : tool);
                }
                return true;
            }
            return false;
        }

        boolean insert(List<ItemStack> stacks) {
            for (ItemStack offered : stacks) {
                if (offered.isEmpty()) continue;
                int remaining = offered.getCount();
                for (int i = 0; i < CAPACITY && remaining > 0; i++) {
                    ItemStack existing = at(i);
                    if (existing.isEmpty() || !ItemStack.isSameItemSameComponents(existing, offered)) continue;
                    int amount = Math.min(remaining, offered.getMaxStackSize() - existing.getCount());
                    if (amount > 0) {
                        set(i, existing.copyWithCount(existing.getCount() + amount));
                        remaining -= amount;
                    }
                }
                for (int i = 0; i < CAPACITY && remaining > 0; i++) {
                    if (!at(i).isEmpty()) continue;
                    int amount = Math.min(remaining, offered.getMaxStackSize());
                    set(i, offered.copyWithCount(amount));
                    remaining -= amount;
                }
                if (remaining > 0) return false;
            }
            return true;
        }

        void commit(UUID owner) {
            if (!dirty) return;
            SimpleContainer container = stock(owner);
            for (int i = 0; i < CAPACITY; i++) {
                if (changed[i] != null) container.getItems().set(i, changed[i]);
            }
            container.setChanged();
        }
    }
}
