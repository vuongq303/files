package dev.kingdomsofmc.fabric.recruitment;

import com.google.gson.JsonObject;
import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.core.Kingdoms.Realm;
import dev.kingdomsofmc.core.Kingdoms.Resource;
import dev.kingdomsofmc.fabric.WorldTasks;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.TerritoryService;
import dev.kingdomsofmc.fabric.territory.gate.GateService;
import dev.kingdomsofmc.fabric.wanderer.Wanderers;
import dev.kingdomsofmc.fabric.wanderer.Wanderers.PastJob;
import dev.kingdomsofmc.simulation.NpcRoster;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/** Delivers an existing adult to an owned workplace or receiving point, on the server thread. */
public final class RecruitmentService {
    private static final int MAX_BATCH = 6;
    private static final int RECEIVER_REACH = 12;
    private static final int CANDIDATE_RANGE = 24;

    private final MinecraftServer server;
    private final Kingdoms kingdoms;
    private final NpcRoster roster;
    private final Wanderers wanderers;
    private final TerritoryService territories;
    private final GateService gates;
    private final WorldTasks work;
    private final Supplier<Options> options;

    public RecruitmentService(MinecraftServer server, Kingdoms kingdoms, NpcRoster roster, Wanderers wanderers,
                              TerritoryService territories, GateService gates, WorldTasks work, Supplier<Options> options) {
        this.server = Objects.requireNonNull(server);
        this.kingdoms = Objects.requireNonNull(kingdoms);
        this.roster = Objects.requireNonNull(roster);
        this.wanderers = Objects.requireNonNull(wanderers);
        this.territories = Objects.requireNonNull(territories);
        this.gates = Objects.requireNonNull(gates);
        this.work = Objects.requireNonNull(work);
        this.options = Objects.requireNonNull(options);
    }

    public enum Kind {
        CIVILIAN(5, Role.CIVILIAN, Items.BREAD), WANDERER(5, Role.CIVILIAN, Items.LEAD),
        FARMER(8, Role.FARMER, Items.IRON_HOE, PastJob.FARMER), SMITH(16, Role.SMITH, Items.BLAST_FURNACE, PastJob.SMITH),
        MINER(12, Role.MINER, Items.IRON_PICKAXE, PastJob.MINER), BUILDER(12, Role.BUILDER, Items.BRICKS, PastJob.BUILDER),
        LUMBERJACK(10, Role.LUMBERJACK, Items.IRON_AXE, PastJob.LUMBERJACK),
        CARPENTER(12, Role.CIVILIAN, Items.OAK_PLANKS, PastJob.CARPENTER),
        HUNTER(12, Role.CIVILIAN, Items.CAMPFIRE, PastJob.HUNTER),
        RANCHER(12, Role.CIVILIAN, Items.WHEAT, PastJob.RANCHER), TRADER(16, Role.CIVILIAN, Items.BELL, PastJob.TRADER),
        COOK(12, Role.CIVILIAN, Items.SMOKER, PastJob.COOK), PORTER(10, Role.CIVILIAN, Items.BARREL, PastJob.PORTER),
        STOREKEEPER(12, Role.CIVILIAN, Items.CHEST, PastJob.STOREKEEPER), HEALER(16, Role.CIVILIAN, Items.GOLDEN_APPLE, PastJob.HEALER),
        INFANTRY(24, Role.INFANTRY, Items.DIAMOND_SWORD, 3, 2, 1), GUARD(24, Role.GUARD, Items.SHIELD, 3, 2, 1),
        ARCHER(28, Role.ARCHER, Items.BOW, 4, 2, 1), CROSSBOWMAN(32, Role.CROSSBOWMAN, Items.CROSSBOW, 4, 3, 2),
        SHIELD_GUARD(32, Role.SHIELD_GUARD, Items.SHIELD, 4, 3, 2),
        CAVALRY(48, Role.CAVALRY, Items.SADDLE, 6, 4, 3), ELITE(64, Role.ELITE, Items.DIAMOND_CHESTPLATE, 8, 6, 4);

        private final int defaultPrice;
        private final Role role;
        private final Item icon;
        private final PastJob job;
        private final int food;
        private final int iron;
        private final int trainingMultiplier;

        Kind(int defaultPrice, Role role, Item icon) {
            this(defaultPrice, role, icon, (PastJob) null);
        }

        Kind(int defaultPrice, Role role, Item icon, PastJob job) {
            this(defaultPrice, role, icon, job, 0, 0, 0);
        }

        Kind(int defaultPrice, Role role, Item icon, int food, int iron, int trainingMultiplier) {
            this(defaultPrice, role, icon, null, food, iron, trainingMultiplier);
        }

        Kind(int defaultPrice, Role role, Item icon, PastJob job, int food, int iron, int trainingMultiplier) {
            this.defaultPrice = defaultPrice;
            this.role = role;
            this.icon = icon;
            this.job = job;
            this.food = food;
            this.iron = iron;
            this.trainingMultiplier = trainingMultiplier;
        }

        public String key() { return name().toLowerCase(Locale.ROOT); }
        public String icon() { return BuiltInRegistries.ITEM.getKey(icon).toString(); }
        Item iconItem() { return icon; }
        public boolean military() { return role.military(); }
        public int food() { return food; }
        public int iron() { return iron; }
        public int hp() { return 20; }
        public String requirement() {
            if (military()) return "Select an owned barracks bell with two beds and an armory barrel nearby.";
            if (this == BUILDER) return "Select the origin of your active blueprint project.";
            if (this == PORTER) return "Select an owned source barrel with a second owned barrel within six blocks.";
            return job == null ? "Select a registered gate or an owned residential bed." : job.stationRequirement();
        }
        public String equipment() {
            return switch (this) {
                case INFANTRY -> "Full enchanted Diamond or better, sword";
                case GUARD, SHIELD_GUARD -> "Full enchanted Diamond or better, sword and shield";
                case ARCHER -> "Full enchanted Diamond or better, bow";
                case CROSSBOWMAN -> "Full enchanted Diamond or better, crossbow";
                case CAVALRY -> "Full enchanted Diamond or better, spear and mount";
                case ELITE -> "Full elite enchanted Diamond or better, axe and shield";
                default -> "Civilian equipment only";
            };
        }
    }

    public record Options(boolean enabled, boolean military, boolean work, int populationCap, int batchLimit,
                          int trainingTicks, Map<Kind, Integer> prices) {
        public Options {
            if (populationCap < 1 || populationCap > Kingdoms.MAX_CITIZENS || batchLimit < 1 || batchLimit > MAX_BATCH
                    || trainingTicks < 20 || trainingTicks > 72_000) throw new IllegalArgumentException("Invalid recruitment limits.");
            prices = Map.copyOf(prices);
            for (int price : prices.values()) {
                if (price < 1 || price > 384) throw new IllegalArgumentException("Recruitment prices must be between 1 and 384 Emeralds.");
            }
        }

        public static Options defaults() { return new Options(true, true, true, Kingdoms.MAX_CITIZENS, 5, 600, Map.of()); }

        public static Options fromJson(JsonObject section, boolean enabled, boolean military, boolean work, int trainingTicks) {
            var prices = new EnumMap<Kind, Integer>(Kind.class);
            if (section.has("prices")) {
                var configured = section.getAsJsonObject("prices");
                for (Kind kind : Kind.values()) {
                    if (configured.has(kind.key())) prices.put(kind, configured.get(kind.key()).getAsInt());
                }
            }
            return new Options(enabled, military, work,
                    section.has("populationCap") ? section.get("populationCap").getAsInt() : Kingdoms.MAX_CITIZENS,
                    section.has("batchLimit") ? section.get("batchLimit").getAsInt() : 5,
                    trainingTicks, prices);
        }

        public static JsonObject defaultsJson() {
            var result = new JsonObject();
            result.addProperty("populationCap", Kingdoms.MAX_CITIZENS);
            result.addProperty("batchLimit", 5);
            var prices = new JsonObject();
            for (Kind kind : Kind.values()) prices.addProperty(kind.key(), kind.defaultPrice);
            result.add("prices", prices);
            return result;
        }

        public int price(Kind kind) { return prices.getOrDefault(kind, kind.defaultPrice); }
        public int training(Kind kind) { return Math.min(72_000, trainingTicks * kind.trainingMultiplier); }
    }

    public record Quote(Kind kind, int quantity, int available, int room, int unitPrice, int totalPrice,
                        int emeralds, int trainingTicks, String issue) {
        public boolean ready() { return issue.isEmpty(); }
        public boolean affordable() { return emeralds >= totalPrice; }
    }

    private record Site(GlobalPos station, GlobalPos arrival, GlobalPos destination) {}
    private record Order(Quote quote, UUID owner, Site site, List<Villager> candidates) {}
    private record TrainingOrder(Quote quote, UUID owner, Site site) {}

    public Quote quote(ServerPlayer player, Kind kind, BlockPos position, int quantity, UUID preferred) {
        return evaluate(player, kind, position, quantity, preferred).quote();
    }

    public int price(Kind kind) { return options.get().price(kind); }

    public int trainingTicks(Kind kind) { return options.get().training(kind); }

    public void openPayment(ServerPlayer player, Kind kind, BlockPos site, int quantity, UUID preferred) {
        Quote quote = quote(player, kind, site, quantity, preferred);
        requireReady(quote);
        if (quote.totalPrice() > RecruitmentMenu.MAX_PAYMENT) throw new IllegalStateException(key("escrow_limit"));
        var location = GlobalPos.of(player.level().dimension(), site.immutable());
        player.openMenu(new SimpleMenuProvider((id, inventory, actor) ->
                new RecruitmentMenu(id, inventory, this, location, quote, preferred),
                Component.translatableWithFallback("kingdomsofmc.recruitment.payment_title", "Recruitment · %s Emeralds", quote.totalPrice())));
    }

    /** Called only after the player confirms using their actual carried inventory. */
    public List<UUID> recruitFromInventory(ServerPlayer player, Kind kind, BlockPos site, int quantity, UUID preferred) {
        if (site == null) throw new IllegalStateException(key("requirement." + kind.key()));
        return settle(player, GlobalPos.of(player.level().dimension(), site), kind, quantity, preferred, 0, player.getInventory());
    }

    public int trainingTicks(Kind kind, Villager villager) {
        return Wanderers.trainingTicks(villager, trainingTicks(kind));
    }

    public Quote quoteExistingTraining(ServerPlayer player, Villager villager, Kind kind, BlockPos point) {
        return evaluateTraining(player, villager, kind, point).quote();
    }

    /** Retraining a current civilian uses the same barracks, stock and Emerald costs. */
    public void trainExisting(ServerPlayer player, Villager villager, Kind kind, BlockPos point) {
        if (!server.isSameThread()) throw new IllegalStateException(key("site_changed"));
        var order = evaluateTraining(player, villager, kind, point);
        requireReady(order.quote());
        var payment = player.getInventory();
        int price = order.quote().totalPrice();
        if (emeralds(payment) < price) throw new IllegalStateException(key("insufficient_emerald"));
        var costs = Map.of(Resource.FOOD, kind.food, Resource.IRON, kind.iron);
        kingdoms.spend(order.owner(), costs);
        try {
            roster.train(villager.getUUID(), kind.role, server.overworld().getGameTime(), order.quote().trainingTicks());
        } catch (IllegalArgumentException | IllegalStateException failure) {
            costs.forEach((resource, amount) -> kingdoms.add(order.owner(), resource, amount));
            throw failure;
        }
        takeEmeralds(payment, price);
        wanderers.receiveRecruit(villager, order.site().arrival(), null, order.site().station(), null);
    }

    private TrainingOrder evaluateTraining(ServerPlayer player, Villager villager, Kind kind, BlockPos point) {
        var settings = options.get();
        var level = player.level();
        UUID owner = authorized(player, Permission.TRAIN);
        Realm realm = owner == null ? null : kingdoms.realm(owner).orElse(null);
        int price = settings.price(kind);
        int funds = emeralds(player.getInventory());
        int duration = villager == null ? settings.training(kind) : Wanderers.trainingTicks(villager, settings.training(kind));
        String issue;
        Site site = null;
        if (!settings.enabled()) issue = key("disabled");
        else if (!settings.military() || !kind.military() || realm == null) {
            issue = key("training_authority");
        } else if (point == null || !accessible(player, point) || !territories.owns(level, point, owner)) {
            issue = key("requirement." + kind.key());
        } else {
            site = receivingSite(player, owner, kind, point);
            if (site == null) issue = key("requirement." + kind.key());
            else if (hostileNear(level, site.arrival().pos(), 5)) issue = key("site_unsafe");
            else if (!availableCitizen(level, owner, villager, site.arrival().pos())) {
                issue = key("training_candidate");
            } else if (realm.balance(Resource.FOOD) < kind.food || realm.balance(Resource.IRON) < kind.iron) {
                issue = key("training_stock");
            } else issue = "";
        }
        return new TrainingOrder(new Quote(kind, 1, issue.isEmpty() ? 1 : 0, 0, price, price, funds, duration, issue), owner, site);
    }

    private boolean availableCitizen(ServerLevel level, UUID owner, Villager villager, BlockPos receiving) {
        if (villager == null) return false;
        UUID id = villager.getUUID();
        var profile = roster.find(id).orElse(null);
        return level.getEntity(id) == villager && villager.level() == level && villager.isAlive() && !villager.isBaby()
                && !villager.isSleeping() && !villager.isTrading() && !villager.isPassenger()
                && villager.getHealth() >= villager.getMaxHealth() * 0.35F
                && kingdoms.citizenOwner(id).filter(owner::equals).isPresent()
                && territories.realmOf(villager).filter(owner::equals).isPresent()
                && profile != null && profile.training() == null && !profile.role().military()
                && villager.distanceToSqr(Vec3.atCenterOf(receiving)) <= CANDIDATE_RANGE * CANDIDATE_RANGE;
    }

    List<UUID> settle(ServerPlayer player, GlobalPos site, Kind kind, int quantity, UUID preferred, int expectedPrice, Container payment) {
        if (!server.isSameThread() || !site.dimension().equals(player.level().dimension())) throw new IllegalStateException(key("site_changed"));
        var order = evaluate(player, kind, site.pos(), quantity, preferred);
        var quote = order.quote();
        requireReady(quote);
        if (expectedPrice != 0 && expectedPrice != quote.totalPrice()) throw new IllegalStateException(key("price_changed"));
        if (emeralds(payment) < quote.totalPrice()) throw new IllegalStateException(key("insufficient_emerald"));

        List<UUID> ids = order.candidates().stream().map(Villager::getUUID).toList();
        var claimed = new ArrayList<UUID>(ids.size());
        Map<Resource, Integer> costs = kind.military() ? Map.of(Resource.FOOD, kind.food * quantity, Resource.IRON, kind.iron * quantity) : Map.of();
        if (!costs.isEmpty()) kingdoms.spend(order.owner(), costs);
        try {
            for (UUID id : ids) {
                kingdoms.recruit(order.owner(), id);
                claimed.add(id);
            }
            roster.advance(server.overworld().getGameTime());
            roster.recruitBatch(ids, kind.role, quote.trainingTicks());
        } catch (IllegalArgumentException | IllegalStateException failure) {
            for (UUID id : claimed) kingdoms.release(order.owner(), id);
            costs.forEach((resource, amount) -> kingdoms.add(order.owner(), resource, amount));
            throw failure;
        }
        takeEmeralds(payment, quote.totalPrice());
        for (Villager villager : order.candidates()) {
            PastJob active = kind.job == PastJob.BUILDER ? null : kind.job;
            wanderers.receiveRecruit(villager, order.site().arrival(), active, order.site().station(), order.site().destination());
        }
        return ids;
    }

    boolean canUsePayment(ServerPlayer player, GlobalPos location) {
        UUID owner = authorized(player, Permission.RECRUIT);
        return owner != null && player.level().dimension().equals(location.dimension())
                && accessible(player, location.pos()) && territories.owns(player.level(), location.pos(), owner);
    }

    private Order evaluate(ServerPlayer player, Kind kind, BlockPos position, int quantity, UUID preferred) {
        Objects.requireNonNull(kind);
        var settings = options.get();
        int unitPrice = settings.price(kind);
        int total = unitPrice * Math.max(0, Math.min(MAX_BATCH, quantity));
        int funds = emeralds(player.getInventory());
        int training = settings.training(kind);
        UUID owner = authorized(player, Permission.RECRUIT);
        Realm realm = owner == null ? null : kingdoms.realm(owner).orElse(null);
        int room = realm == null ? 0 : Math.max(0, settings.populationCap() - realm.citizens().size());
        String issue;
        Site site = null;
        List<Villager> candidates = List.of();
        int available = 0;
        if (!settings.enabled()) issue = key("disabled");
        else if (realm == null) issue = key("unauthorized");
        else if (kind.military() && (!settings.military() || !territories.mayRealm(player.getUUID(), owner, Permission.TRAIN))) {
            issue = key("training_authority");
        } else if (kind.job != null && !settings.work()) issue = key("work_disabled");
        else if (quantity < 1 || quantity > settings.batchLimit()) issue = key("batch_limit");
        else if (position == null || !accessible(player, position) || !territories.owns(player.level(), position, owner)) {
            issue = key("requirement." + kind.key());
        } else {
            site = receivingSite(player, owner, kind, position);
            if (site == null) issue = key("requirement." + kind.key());
            else if (hostileNear(player.level(), site.arrival().pos(), 5)) issue = key("site_unsafe");
            else {
                candidates = candidates(player.level(), site, kind, preferred);
                if (preferred != null && (candidates.isEmpty() || !candidates.getFirst().getUUID().equals(preferred))) {
                    issue = key("candidate_missing");
                } else {
                    int stock = kind.military() ? Math.min(realm.balance(Resource.FOOD) / kind.food, realm.balance(Resource.IRON) / kind.iron) : settings.batchLimit();
                    available = Math.min(Math.min(room, stock), Math.min(settings.batchLimit(), candidates.size()));
                    if (room < quantity) issue = key("population_limit");
                    else if (stock < quantity) issue = key("training_stock");
                    else if (candidates.size() < quantity) issue = key("not_enough_people");
                    else issue = "";
                }
            }
        }
        return new Order(new Quote(kind, quantity, available, room, unitPrice, total, funds, training, issue), owner, site,
                candidates.subList(0, Math.min(Math.max(quantity, 0), candidates.size())));
    }

    private UUID authorized(ServerPlayer player, Permission permission) {
        if (player.isSpectator() || !player.isAlive() || player.level().getServer() != server) return null;
        return territories.realmOf(player.getUUID())
                .filter(realm -> territories.mayRealm(player.getUUID(), realm, permission)).orElse(null);
    }

    private Site receivingSite(ServerPlayer player, UUID owner, Kind kind, BlockPos point) {
        var level = player.level();
        var station = GlobalPos.of(level.dimension(), point.immutable());
        if (kind.military()) {
            if (!barracks(level, owner, point)) return null;
        } else if (kind == Kind.BUILDER) {
            if (!work.activeProjectAt(owner, station)) return null;
        } else if (kind.job != null) {
            if (!Wanderers.isWorkplace(level, kind.job, station)) return null;
        } else {
            boolean gate = gates.gates(player).stream().anyMatch(candidate -> candidate.realmId().equals(owner)
                    && candidate.shape().containsBlock(point)
                    && (candidate.state() == GateService.State.OPEN || candidate.state() == GateService.State.CLOSED));
            if (!gate && !completeBed(level, owner, point)) return null;
        }
        BlockPos arrival = findStand(level, owner, point);
        if (arrival == null) return null;
        GlobalPos destination = null;
        if (kind == Kind.PORTER) {
            BlockPos barrel = nearbyBarrel(level, owner, point, 6);
            if (barrel == null) return null;
            destination = GlobalPos.of(level.dimension(), barrel);
        }
        return new Site(station, GlobalPos.of(level.dimension(), arrival), destination);
    }

    private boolean barracks(ServerLevel level, UUID owner, BlockPos point) {
        if (!level.getBlockState(point).is(Blocks.BELL) || nearbyBarrel(level, owner, point, 5) == null) return false;
        int beds = 0;
        for (BlockPos pos : BlockPos.betweenClosed(point.offset(-5, -1, -5), point.offset(5, 1, 5))) {
            if (!loaded(level, pos) || !territories.owns(level, pos, owner)) continue;
            var state = level.getBlockState(pos);
            if (state.getBlock() instanceof BedBlock && state.getValue(BedBlock.PART) == BedPart.HEAD
                    && completeBed(level, owner, pos) && ++beds >= 2) return true;
        }
        return false;
    }

    private boolean completeBed(ServerLevel level, UUID owner, BlockPos pos) {
        var first = level.getBlockState(pos);
        if (!(first.getBlock() instanceof BedBlock)) return false;
        var part = first.getValue(BedBlock.PART);
        var facing = first.getValue(HorizontalDirectionalBlock.FACING);
        var otherPos = pos.relative(part == BedPart.HEAD ? facing.getOpposite() : facing);
        if (!loaded(level, otherPos) || !territories.owns(level, otherPos, owner)) return false;
        var other = level.getBlockState(otherPos);
        return other.is(first.getBlock()) && other.getValue(BedBlock.PART) != part
                && other.getValue(HorizontalDirectionalBlock.FACING) == facing;
    }

    private BlockPos nearbyBarrel(ServerLevel level, UUID owner, BlockPos point, int radius) {
        for (BlockPos pos : BlockPos.withinManhattan(point, radius)) {
            if (!pos.equals(point) && Math.abs(pos.getY() - point.getY()) <= 1 && loaded(level, pos) && territories.owns(level, pos, owner)
                    && level.getBlockState(pos).is(Blocks.BARREL)) return pos.immutable();
        }
        return null;
    }

    private BlockPos findStand(ServerLevel level, UUID owner, BlockPos point) {
        for (BlockPos pos : BlockPos.withinManhattan(point, 3)) {
            if (Math.abs(pos.getY() - point.getY()) > 1 || !loaded(level, pos) || !level.isInsideBuildHeight(pos.above()) || !territories.owns(level, pos, owner)) continue;
            var feet = level.getBlockState(pos);
            var head = level.getBlockState(pos.above());
            if (feet.isAir() && head.isAir() && level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)) {
                return pos.immutable();
            }
        }
        return null;
    }

    private List<Villager> candidates(ServerLevel level, Site site, Kind kind, UUID preferred) {
        var point = site.arrival().pos();
        var nearby = level.getEntitiesOfClass(Villager.class, new AABB(point).inflate(CANDIDATE_RANGE, 5, CANDIDATE_RANGE),
                villager -> villager.isAlive() && !villager.isBaby() && !villager.isSleeping() && !villager.isTrading()
                        && !villager.isPassenger() && villager.getHealth() >= villager.getMaxHealth() * 0.35F
                        && (kind != Kind.WANDERER || Wanderers.isWanderer(villager))
                        && kingdoms.citizenOwner(villager.getUUID()).isEmpty()
                        && territories.realmOf(villager).isEmpty() && territories.member(villager.getUUID()).isEmpty()
                        && roster.find(villager.getUUID()).map(profile -> !profile.role().military() && profile.training() == null
                        && (profile.stage() == NpcRoster.Stage.ADULT || profile.stage() == NpcRoster.Stage.ELDER)).orElse(true)
                        && villager.distanceToSqr(Vec3.atCenterOf(point)) <= CANDIDATE_RANGE * CANDIDATE_RANGE);
        var sorted = nearby.stream().sorted(Comparator
                .comparing((Villager villager) -> !villager.getUUID().equals(preferred))
                .thenComparing(villager -> !Wanderers.isWanderer(villager))
                .thenComparingDouble(villager -> villager.distanceToSqr(Vec3.atCenterOf(point)))
                .thenComparing(Villager::getUUID)).toList();
        var eligible = new ArrayList<Villager>(MAX_BATCH);
        int capacity = roster.remainingCapacity();
        for (Villager villager : sorted) {
            if (eligible.size() == MAX_BATCH) break;
            boolean newProfile = roster.find(villager.getUUID()).isEmpty();
            if (newProfile && capacity <= 0 || hostileNear(level, villager.blockPosition(), 5)) continue;
            eligible.add(villager);
            if (newProfile) capacity--;
        }
        return eligible;
    }

    private static boolean hostileNear(ServerLevel level, BlockPos pos, int radius) {
        return !level.getEntitiesOfClass(Mob.class, new AABB(pos).inflate(radius), actor -> actor.isAlive() && actor instanceof Enemy).isEmpty();
    }

    private static boolean accessible(ServerPlayer player, BlockPos point) {
        ServerLevel level = player.level();
        return player.distanceToSqr(Vec3.atCenterOf(point)) <= RECEIVER_REACH * RECEIVER_REACH
                && loaded(level, point) && level.isInsideBuildHeight(point) && level.getWorldBorder().isWithinBounds(point);
    }

    private static boolean loaded(ServerLevel level, BlockPos point) {
        return level.getChunkSource().getChunkNow(point.getX() >> 4, point.getZ() >> 4) != null;
    }

    static int emeralds(Container payment) {
        int count = 0;
        for (int slot = 0; slot < payment.getContainerSize(); slot++) {
            var stack = payment.getItem(slot);
            if (stack.is(Items.EMERALD)) count += stack.getCount();
        }
        return count;
    }

    private static void takeEmeralds(Container payment, int amount) {
        int remaining = amount;
        for (int slot = 0; slot < payment.getContainerSize() && remaining > 0; slot++) {
            var stack = payment.getItem(slot);
            if (stack.is(Items.EMERALD)) remaining -= payment.removeItem(slot, remaining).getCount();
        }
        payment.setChanged();
    }

    private static String key(String suffix) {
        return "kingdomsofmc.recruitment." + suffix;
    }

    private static void requireReady(Quote quote) {
        if (!quote.ready()) throw new IllegalStateException(quote.issue());
    }

    public static VillageDefense.Role combatRole(Role role) {
        return switch (role) {
            case GUARD -> VillageDefense.Role.GATE_GUARD;
            case INFANTRY -> VillageDefense.Role.INFANTRY;
            case ARCHER -> VillageDefense.Role.ARCHER;
            case CROSSBOWMAN -> VillageDefense.Role.CROSSBOWMAN;
            case SHIELD_GUARD -> VillageDefense.Role.SHIELD_GUARD;
            case CAVALRY -> VillageDefense.Role.CAVALRY;
            case ELITE -> VillageDefense.Role.CAPTAIN;
            default -> null;
        };
    }
}
