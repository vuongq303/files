package dev.kingdomsofmc.fabric.recruitment;

import com.google.gson.JsonObject;
import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.core.Kingdoms.Realm;
import dev.kingdomsofmc.fabric.badge.BadgePresentation;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.fabric.territory.Permission;
import dev.kingdomsofmc.fabric.territory.TerritoryService;
import dev.kingdomsofmc.fabric.wanderer.Wanderers;
import dev.kingdomsofmc.fabric.wanderer.Wanderers.PastJob;
import dev.kingdomsofmc.simulation.NpcRoster;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/** Server-thread Emerald recruitment and training. */
public final class RecruitmentService {
    public static final int DIRECT_VILLAGER_PRICE = 10;
    private static final int MAX_BATCH = 6;
    private static final int SPAWN_RANGE = 8;
    private static final int CANDIDATE_RANGE = 12;
    private static final int DIRECT_INTERACTION_RANGE = 5;
    private static final int HOSTILE_CLEARANCE = 5;

    private final MinecraftServer server;
    private final Kingdoms kingdoms;
    private final NpcRoster roster;
    private final Wanderers wanderers;
    private final TerritoryService territories;
    private final Supplier<Options> options;

    public RecruitmentService(MinecraftServer server, Kingdoms kingdoms, NpcRoster roster, Wanderers wanderers,
                              TerritoryService territories, Supplier<Options> options) {
        this.server = Objects.requireNonNull(server);
        this.kingdoms = Objects.requireNonNull(kingdoms);
        this.roster = Objects.requireNonNull(roster);
        this.wanderers = Objects.requireNonNull(wanderers);
        this.territories = Objects.requireNonNull(territories);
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
        INFANTRY(24, Role.INFANTRY, Items.DIAMOND_SWORD, 1), GUARD(24, Role.GUARD, Items.SHIELD, 1),
        ARCHER(28, Role.ARCHER, Items.BOW, 1), CROSSBOWMAN(32, Role.CROSSBOWMAN, Items.CROSSBOW, 2),
        SHIELD_GUARD(32, Role.SHIELD_GUARD, Items.SHIELD, 2),
        CAVALRY(48, Role.CAVALRY, Items.SADDLE, 3), ELITE(64, Role.ELITE, Items.DIAMOND_CHESTPLATE, 4);

        private final int defaultPrice;
        private final Role role;
        private final Item icon;
        private final PastJob job;
        private final int trainingMultiplier;

        Kind(int defaultPrice, Role role, Item icon) {
            this(defaultPrice, role, icon, null, 0);
        }

        Kind(int defaultPrice, Role role, Item icon, PastJob job) {
            this(defaultPrice, role, icon, job, 0);
        }

        Kind(int defaultPrice, Role role, Item icon, int trainingMultiplier) {
            this(defaultPrice, role, icon, null, trainingMultiplier);
        }

        Kind(int defaultPrice, Role role, Item icon, PastJob job, int trainingMultiplier) {
            this.defaultPrice = defaultPrice;
            this.role = role;
            this.icon = icon;
            this.job = job;
            this.trainingMultiplier = trainingMultiplier;
        }

        public String key() { return name().toLowerCase(Locale.ROOT); }
        public String icon() { return BuiltInRegistries.ITEM.getKey(icon).toString(); }
        Item iconItem() { return icon; }
        public boolean military() { return role.military(); }
        public int hp() { return 20; }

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

    private record Order(Quote quote, UUID owner, List<BlockPos> arrivals, Villager candidate) {}

    public Quote quote(ServerPlayer player, Kind kind, int quantity, UUID preferred) {
        return evaluate(player, kind, quantity, preferred).quote();
    }

    public int price(Kind kind) { return options.get().price(kind); }

    public int trainingTicks(Kind kind) { return options.get().training(kind); }

    public void openPayment(ServerPlayer player, Kind kind, int quantity, UUID preferred) {
        Order order = evaluate(player, kind, quantity, preferred);
        Quote quote = order.quote();
        requireReady(quote);
        if (quote.totalPrice() > RecruitmentMenu.MAX_PAYMENT) throw new IllegalStateException(key("escrow_limit"));
        var dimension = player.level().dimension();
        player.openMenu(new SimpleMenuProvider((id, inventory, actor) ->
                new RecruitmentMenu(id, inventory, this, order.owner(), dimension, quote, preferred),
                Component.translatableWithFallback("kingdomsofmc.recruitment.payment_title", "Recruitment · %s Emeralds", quote.totalPrice())));
    }

    /** Called only after the player confirms using their actual carried inventory. */
    public List<UUID> recruitFromInventory(ServerPlayer player, Kind kind, int quantity, UUID preferred) {
        return settle(player, null, player.level().dimension(), kind, quantity, preferred, 0, player.getInventory());
    }

    public boolean isIndependentVillager(Villager villager) {
        if (villager == null || !villager.isAlive() || Wanderers.isWanderer(villager)) return false;
        UUID id = villager.getUUID();
        return kingdoms.citizenOwner(id).isEmpty() && territories.member(id).isEmpty() && territories.combatRealm(villager) == null
                && roster.find(id).map(profile -> !profile.role().military() && profile.training() == null).orElse(true);
    }

    public String directRecruitIssue(ServerPlayer player, Villager villager) {
        return directRecruitIssue(player, villager, authorized(player, Permission.RECRUIT));
    }

    /** Recruit the inspected villager in place, using the fixed price from the actor's inventory. */
    public void recruitExistingCivilian(ServerPlayer player, Villager villager) {
        if (!server.isSameThread()) throw new IllegalStateException(key("site_changed"));
        UUID owner = authorized(player, Permission.RECRUIT);
        String issue = directRecruitIssue(player, villager, owner);
        if (!issue.isEmpty()) throw new IllegalStateException(issue);

        UUID id = villager.getUUID();
        Container payment = player.getInventory();
        kingdoms.recruit(owner, id);
        try {
            roster.recruitCivilian(id, -(long) villager.getAge(), () -> {
                BadgePresentation.refresh(villager, territories);
                if (emeralds(payment) < DIRECT_VILLAGER_PRICE) throw new IllegalStateException(key("insufficient_emerald"));
            });
        } catch (RuntimeException failure) {
            kingdoms.release(owner, id);
            BadgePresentation.refresh(villager, territories);
            throw failure;
        }
        takeEmeralds(payment, DIRECT_VILLAGER_PRICE);
        wanderers.receiveDirectCivilian(villager);
    }

    private String directRecruitIssue(ServerPlayer player, Villager villager, UUID owner) {
        var settings = options.get();
        if (!settings.enabled()) return key("disabled");
        Realm realm = owner == null ? null : kingdoms.realm(owner).orElse(null);
        if (realm == null) return key("unauthorized");
        if (!isIndependentVillager(villager) || villager.level() != player.level()
                || player.level().getEntity(villager.getUUID()) != villager
                || player.distanceToSqr(villager) > DIRECT_INTERACTION_RANGE * DIRECT_INTERACTION_RANGE
                || !player.hasLineOfSight(villager)) return key("candidate_missing");
        if (realm.citizens().size() >= settings.populationCap()
                || (roster.remainingCapacity() == 0 && roster.find(villager.getUUID()).isEmpty())) return key("population_limit");
        return emeralds(player.getInventory()) < DIRECT_VILLAGER_PRICE ? key("insufficient_emerald") : "";
    }

    public int trainingTicks(Kind kind, Villager villager) {
        return Wanderers.trainingTicks(villager, trainingTicks(kind));
    }

    public Quote quoteExistingTraining(ServerPlayer player, Villager villager, Kind kind) {
        var settings = options.get();
        var owner = authorized(player, Permission.TRAIN);
        int price = settings.price(kind);
        int training = villager == null ? settings.training(kind) : Wanderers.trainingTicks(villager, settings.training(kind));
        String issue = "";
        if (!settings.enabled()) issue = key("disabled");
        else if (!settings.military() || !kind.military() || owner == null) issue = key("training_authority");
        else if (!availableCitizen(player, owner, villager)) issue = key("training_candidate");
        return new Quote(kind, 1, issue.isEmpty() ? 1 : 0, 0, price, price, emeralds(player.getInventory()), training, issue);
    }

    /** Existing civilians can still be trained through the separate career action. */
    public void trainExisting(ServerPlayer player, Villager villager, Kind kind) {
        if (!server.isSameThread()) throw new IllegalStateException(key("site_changed"));
        var quote = quoteExistingTraining(player, villager, kind);
        requireReady(quote);
        var payment = player.getInventory();
        if (!quote.affordable()) throw new IllegalStateException(key("insufficient_emerald"));
        roster.train(villager.getUUID(), kind.role, server.overworld().getGameTime(), quote.trainingTicks());
        VillageDefense.registerUnissuedService(villager);
        takeEmeralds(payment, quote.totalPrice());
        VillageDefense.clearSelfEquipped(villager);
    }

    private boolean availableCitizen(ServerPlayer player, UUID owner, Villager villager) {
        if (!availableAdult(player, villager)) return false;
        UUID id = villager.getUUID();
        var profile = roster.find(id).orElse(null);
        return kingdoms.citizenOwner(id).filter(owner::equals).isPresent()
                && territories.realmOf(villager).filter(owner::equals).isPresent()
                && profile != null && profile.training() == null && !profile.role().military();
    }

    List<UUID> settle(ServerPlayer player, UUID expectedOwner, ResourceKey<Level> dimension, Kind kind, int quantity,
                      UUID preferred, int expectedPrice, Container payment) {
        if (!server.isSameThread() || !player.level().dimension().equals(dimension)) {
            throw new IllegalStateException(key("site_changed"));
        }
        var order = evaluate(player, kind, quantity, preferred);
        var quote = order.quote();
        requireReady(quote);
        if (expectedOwner != null && !expectedOwner.equals(order.owner())) throw new IllegalStateException(key("unauthorized"));
        if (expectedPrice != 0 && expectedPrice != quote.totalPrice()) throw new IllegalStateException(key("price_changed"));
        if (emeralds(payment) < quote.totalPrice()) throw new IllegalStateException(key("insufficient_emerald"));

        var level = player.level();
        var spawned = new ArrayList<Villager>(quantity);
        var claimed = new ArrayList<UUID>(quantity);
        try {
            List<Villager> recruits;
            if (order.candidate() == null) {
                for (BlockPos arrival : order.arrivals()) {
                    var villager = createAdult(level, arrival);
                    if (villager == null || !level.noCollision(villager) || !level.addFreshEntity(villager)) {
                        throw new IllegalStateException(key("site_unsafe"));
                    }
                    spawned.add(villager);
                }
                if (spawned.stream().anyMatch(villager -> !villager.isAlive() || level.getEntity(villager.getUUID()) != villager)) {
                    throw new IllegalStateException(key("site_unsafe"));
                }
                recruits = spawned;
            } else {
                if (!availableCandidate(player, order.candidate(), kind)) throw new IllegalStateException(key("candidate_missing"));
                recruits = List.of(order.candidate());
            }
            if (!order.owner().equals(authorized(player, Permission.RECRUIT))) throw new IllegalStateException(key("unauthorized"));
            if (emeralds(payment) < quote.totalPrice()) throw new IllegalStateException(key("insufficient_emerald"));
            for (Villager recruit : recruits) {
                kingdoms.recruit(order.owner(), recruit.getUUID());
                claimed.add(recruit.getUUID());
            }
            roster.recruitBatch(claimed, kind.role, 0, () -> {
                for (Villager recruit : recruits) {
                    wanderers.receiveHire(recruit, kind.job, kind == Kind.WANDERER && preferred == null);
                    BadgePresentation.refresh(recruit, territories);
                    if (kind.military()) VillageDefense.registerUnissuedService(recruit);
                }
                if (emeralds(payment) < quote.totalPrice()) throw new IllegalStateException(key("insufficient_emerald"));
                if (order.candidate() != null) {
                    var arrival = order.arrivals().getFirst();
                    order.candidate().teleportTo(arrival.getX() + 0.5, arrival.getY(), arrival.getZ() + 0.5);
                }
            });
        } catch (RuntimeException failure) {
            for (UUID id : claimed) kingdoms.release(order.owner(), id);
            spawned.forEach(Villager::discard);
            if (order.candidate() != null && !claimed.isEmpty()) BadgePresentation.refresh(order.candidate(), territories);
            throw failure;
        }

        takeEmeralds(payment, quote.totalPrice());
        return List.copyOf(claimed);
    }

    boolean canUsePayment(ServerPlayer player, UUID owner, ResourceKey<Level> dimension) {
        return player.level().dimension().equals(dimension) && owner.equals(authorized(player, Permission.RECRUIT));
    }

    private Order evaluate(ServerPlayer player, Kind kind, int quantity, UUID preferred) {
        Objects.requireNonNull(kind);
        var settings = options.get();
        int unitPrice = settings.price(kind);
        int total = unitPrice * Math.clamp(quantity, 0, MAX_BATCH);
        UUID owner = authorized(player, Permission.RECRUIT);
        Realm realm = owner == null ? null : kingdoms.realm(owner).orElse(null);
        int room = realm == null ? 0 : Math.max(0, settings.populationCap() - realm.citizens().size());
        String issue = "";
        List<BlockPos> arrivals = List.of();
        Villager candidate = null;
        int available = 0;
        if (!settings.enabled()) issue = key("disabled");
        else if (realm == null) issue = key("unauthorized");
        else if (kind.military() && !settings.military()) issue = key("military_disabled");
        else if (quantity < 1 || quantity > settings.batchLimit() || preferred != null && quantity != 1) issue = key("batch_limit");
        else if (room < quantity) issue = key("population_limit");
        else {
            if (preferred != null) {
                candidate = player.level().getEntity(preferred) instanceof Villager villager ? villager : null;
                if (!availableCandidate(player, candidate, kind)) issue = key("candidate_missing");
            }
            int profileRoom = roster.remainingCapacity();
            if (candidate != null && roster.find(candidate.getUUID()).isPresent()) profileRoom++;
            if (issue.isEmpty() && profileRoom < quantity) issue = key("population_limit");
            if (issue.isEmpty()) {
                int maximum = Math.min(Math.min(profileRoom, room), preferred == null ? settings.batchLimit() : 1);
                arrivals = findSafeArrivals(player, owner, candidate, maximum);
                available = arrivals.size();
                if (available < quantity) issue = key("site_unsafe");
            }
        }
        return new Order(new Quote(kind, quantity, available, room, unitPrice, total, emeralds(player.getInventory()),
                0, issue), owner, arrivals.subList(0, Math.min(Math.max(quantity, 0), arrivals.size())), candidate);
    }

    private UUID authorized(ServerPlayer player, Permission permission) {
        if (player.isSpectator() || !player.isAlive() || player.level().getServer() != server) return null;
        return territories.realmOf(player.getUUID())
                .filter(realm -> kingdoms.hasRealm(realm) && territories.mayRealm(player.getUUID(), realm, permission))
                .orElse(null);
    }

    private static boolean availableAdult(ServerPlayer player, Villager villager) {
        return villager != null && villager.level() == player.level()
                && player.level().getEntity(villager.getUUID()) == villager
                && villager.isAlive() && !villager.isBaby() && !villager.isSleeping() && !villager.isTrading()
                && !villager.isPassenger() && !villager.isVehicle()
                && villager.getHealth() >= villager.getMaxHealth() * 0.35F
                && player.distanceToSqr(villager) <= CANDIDATE_RANGE * CANDIDATE_RANGE;
    }

    private boolean availableCandidate(ServerPlayer player, Villager villager, Kind kind) {
        if (!availableAdult(player, villager) || kind == Kind.WANDERER && !Wanderers.isWanderer(villager)) return false;
        UUID id = villager.getUUID();
        return kingdoms.citizenOwner(id).isEmpty() && territories.realmOf(villager).isEmpty() && territories.member(id).isEmpty()
                && roster.find(id).map(profile -> !profile.role().military() && profile.training() == null
                        && (profile.stage() == NpcRoster.Stage.ADULT || profile.stage() == NpcRoster.Stage.ELDER)).orElse(true);
    }

    private List<BlockPos> findSafeArrivals(ServerPlayer player, UUID owner, Villager candidate, int maximum) {
        var level = player.level();
        var center = player.blockPosition();
        var result = new ArrayList<BlockPos>(maximum);
        var threats = level.getEntitiesOfClass(Mob.class, new AABB(center).inflate(SPAWN_RANGE + HOSTILE_CLEARANCE),
                actor -> actor.isAlive() && actor instanceof Enemy);
        for (BlockPos pos : BlockPos.withinManhattan(center, SPAWN_RANGE)) {
            if (result.size() == maximum) break;
            if (Math.abs(pos.getY() - center.getY()) > 3 || center.distSqr(pos) > SPAWN_RANGE * SPAWN_RANGE || !loaded(level, pos)
                    || !level.isInsideBuildHeight(pos.below()) || !level.isInsideBuildHeight(pos.above())
                    || !level.getWorldBorder().isWithinBounds(pos)
                    || territories.at(level, pos).filter(claim -> !claim.realmId().equals(owner)).isPresent()
                    || !player.mayInteract(level, pos)) continue;
            var floor = level.getBlockState(pos.below());
            if (!floor.getFluidState().isEmpty() || !floor.isFaceSturdy(level, pos.below(), Direction.UP)
                    || floor.is(Blocks.MAGMA_BLOCK) || floor.is(Blocks.CACTUS) || CampfireBlock.isLitCampfire(floor)) continue;
            if (!level.getBlockState(pos).isAir() || !level.getBlockState(pos.above()).isAir()) continue;
            var body = new AABB(pos.getX() + 0.19, pos.getY(), pos.getZ() + 0.19,
                    pos.getX() + 0.81, pos.getY() + 1.95, pos.getZ() + 0.81);
            if (!level.noCollision(candidate, body) || !level.getEntitiesOfClass(LivingEntity.class, body,
                    actor -> actor != candidate && !actor.isSpectator()).isEmpty()) continue;
            Vec3 stand = Vec3.atBottomCenterOf(pos);
            if (threats.stream().anyMatch(threat -> threat.distanceToSqr(stand) < HOSTILE_CLEARANCE * HOSTILE_CLEARANCE)) continue;
            result.add(pos.immutable());
        }
        return result;
    }

    private static Villager createAdult(ServerLevel level, BlockPos arrival) {
        var villager = EntityTypes.VILLAGER.create(level, EntitySpawnReason.COMMAND);
        if (villager == null) return null;
        villager.snapTo(Vec3.atBottomCenterOf(arrival));
        villager.finalizeSpawn(level, level.getCurrentDifficultyAt(arrival), EntitySpawnReason.COMMAND, null);
        villager.setBaby(false);
        villager.setVillagerData(villager.getVillagerData().withType(level.registryAccess(), VillagerType.byBiome(level.getBiome(arrival))));
        villager.setPersistenceRequired();
        return villager;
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
