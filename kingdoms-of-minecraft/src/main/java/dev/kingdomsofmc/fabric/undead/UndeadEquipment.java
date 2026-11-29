package dev.kingdomsofmc.fabric.undead;

import dev.kingdomsofmc.fabric.undead.mixin.MobGoalsAccess;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.DropChances;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.SpearUseGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Giant;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;
import net.minecraft.world.entity.monster.zombie.Drowned;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.monster.zombie.ZombifiedPiglin;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Equipment and combat roles shared by the vanilla zombie and skeleton families. */
public final class UndeadEquipment {
    private static final int RECHECK_INTERVAL = 40;
    private static final int MAX_UPDATES_PER_TICK = 48;
    private static final String ISSUED = "kingdomsofmc.undead_equipment_v2";
    private static final String CAPTAIN = "kingdomsofmc.castle_captain";
    private static final String ARCHER = "kingdomsofmc.castle_archer";
    private static final Identifier HEALTH_MODIFIER = Identifier.fromNamespaceAndPath("kingdomsofmc", "undead_rank_health");
    private static final Identifier SPEED_MODIFIER = Identifier.fromNamespaceAndPath("kingdomsofmc", "undead_rank_speed");
    private static final List<EquipmentSlot> COMBAT_SLOTS = List.of(
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.MAINHAND);

    private static final Map<MinecraftServer, EquipmentState> ACTIVE_SERVERS = new IdentityHashMap<>();
    private static volatile Options options = Options.defaults();

    public record Options(boolean zombies, boolean skeletons, boolean allowNetherite, boolean balanceLoot,
                          double weaponDropChance, double armorDropChance, double diamondDropMultiplier,
                          double netheriteDropMultiplier, double enchantedDropMultiplier, double lootingBonusPerLevel) {
        public Options {
            validateProbability(weaponDropChance);
            validateProbability(armorDropChance);
            validateProbability(diamondDropMultiplier);
            validateProbability(netheriteDropMultiplier);
            validateProbability(enchantedDropMultiplier);
            validateProbability(lootingBonusPerLevel);
        }

        public static Options defaults() {
            return new Options(true, true, true, true, 0.01, 0.005, 1.0, 0.2, 0.5, 0.0005);
        }

        private static void validateProbability(double value) {
            if (!Double.isFinite(value) || value < 0.0 || value > 1.0) {
                throw new IllegalArgumentException("Equipment loot probabilities and multipliers must be between 0 and 1.");
            }
        }
    }

    private enum Rank {
        RECRUIT(0.0, 0.0), SOLDIER(0.0, 0.0), ELITE(2.0, 0.02), KNIGHT(4.0, 0.02),
        CAPTAIN(6.0, 0.035), COMMANDER(8.0, 0.04), GENERAL(10.0, 0.045), KING(14.0, 0.05);

        private final double extraHealth;
        private final double extraSpeed;

        Rank(double extraHealth, double extraSpeed) {
            this.extraHealth = extraHealth;
            this.extraSpeed = extraSpeed;
        }
    }

    private enum Loadout {
        SWORD(Items.DIAMOND_SWORD, Items.NETHERITE_SWORD),
        AXE(Items.DIAMOND_AXE, Items.NETHERITE_AXE),
        SPEAR(Items.DIAMOND_SPEAR, Items.NETHERITE_SPEAR),
        MACE(Items.MACE, Items.MACE),
        TRIDENT(Items.TRIDENT, Items.TRIDENT),
        BOW(Items.BOW, Items.BOW),
        CROSSBOW(Items.CROSSBOW, Items.CROSSBOW);

        private final Item diamond;
        private final Item netherite;

        Loadout(Item diamond, Item netherite) {
            this.diamond = diamond;
            this.netherite = netherite;
        }

        Item item(boolean isNetherite) {
            return isNetherite ? netherite : diamond;
        }

        static boolean allows(ItemStack stack, boolean allowNetherite) {
            for (Loadout type : values()) {
                if (stack.is(type.diamond) || (allowNetherite && stack.is(type.netherite))) {
                    return true;
                }
            }
            return false;
        }
    }

    private UndeadEquipment() {}

    public static void configure(Options configuration) {
        options = java.util.Objects.requireNonNull(configuration);
    }

    public static boolean appliesTo(Entity entity) {
        return options.zombies() && (entity instanceof Zombie || entity instanceof Giant)
                || options.skeletons() && entity instanceof AbstractSkeleton;
    }

    public static boolean canMelee(Mob mob, Entity target) {
        return !appliesTo(mob) || !appliesTo(target) && isLegal(EquipmentSlot.MAINHAND, mob.getMainHandItem());
    }

    public static void onLoad(Entity entity, ServerLevel level) {
        if (!(entity instanceof Mob mob) || !appliesTo(mob) || !mob.isAlive()) {
            return;
        }
        EquipmentState state = ACTIVE_SERVERS.computeIfAbsent(level.getServer(), ignored -> new EquipmentState());
        if (state.nextReview.putIfAbsent(mob, state.clock + RECHECK_INTERVAL) == null) {
            configureGoals(mob);
            applyRank(mob, rank(mob));
            restore(mob, level, state);
        }
    }

    public static void onUnload(Entity entity, ServerLevel level) {
        EquipmentState state = ACTIVE_SERVERS.get(level.getServer());
        if (state != null) {
            state.nextReview.remove(entity);
        }
    }

    public static void clear(MinecraftServer server) {
        ACTIVE_SERVERS.remove(server);
    }

    /** Queues lost or invalid combat gear ahead of routine reviews, outside the equipment-change call stack. */
    public static void onEquipmentChange(LivingEntity entity, EquipmentSlot slot, ItemStack previous, ItemStack current) {
        if (!(entity instanceof Mob mob) || !appliesTo(mob) || !mob.isAlive()
                || !(mob.level() instanceof ServerLevel level) || !COMBAT_SLOTS.contains(slot)
                || isLegal(slot, current)) {
            return;
        }
        EquipmentState state = ACTIVE_SERVERS.get(level.getServer());
        if (state != null && state.nextReview.containsKey(mob)) {
            state.nextReview.putFirst(mob, state.clock);
        }
    }

    public static void tick(MinecraftServer server) {
        EquipmentState state = ACTIVE_SERVERS.get(server);
        if (state == null) {
            return;
        }
        state.clock++;
        for (int i = 0; i < MAX_UPDATES_PER_TICK; i++) {
            var next = state.nextReview.firstEntry();
            if (next == null || next.getValue() > state.clock) {
                break;
            }
            Mob mob = next.getKey();
            state.nextReview.pollFirstEntry();
            if (mob.isAlive() && !mob.isRemoved() && appliesTo(mob) && mob.level() instanceof ServerLevel level) {
                restore(mob, level, state);
                state.nextReview.put(mob, state.clock + RECHECK_INTERVAL);
            }
        }
    }

    private static void restore(Mob mob, ServerLevel level, EquipmentState state) {
        boolean firstIssue = mob.addTag(ISSUED);
        mob.setCanPickUpLoot(false);
        Rank rank = rank(mob);
        for (EquipmentSlot slot : COMBAT_SLOTS) {
            ItemStack current = mob.getItemBySlot(slot);
            boolean netherite = options.allowNetherite() && netheriteFor(mob, slot, rank);
            ItemStack replacement = current;
            boolean standardSkeletonBow = firstIssue && slot == EquipmentSlot.MAINHAND && mob instanceof AbstractSkeleton
                    && current.is(Items.BOW) && !current.has(DataComponents.CUSTOM_NAME);
            if (!isLegal(slot, current) || standardSkeletonBow) {
                replacement = new ItemStack(slot == EquipmentSlot.MAINHAND ? loadout(mob).item(netherite) : armor(slot, netherite));
            }
            var required = state.enchantments(level, replacement);
            if (!EnchantmentHelper.getEnchantmentsForCrafting(replacement).equals(required)) {
                EnchantmentHelper.setEnchantments(replacement, required);
            }
            if (replacement != current) {
                mob.setItemSlot(slot, replacement);
            }
            float drop = options.balanceLoot() ? 0.0F : DropChances.DEFAULT_EQUIPMENT_DROP_CHANCE;
            if (drop != mob.getDropChances().byEquipment(slot)) {
                mob.setDropChance(slot, drop);
            }
        }
        equipShield(mob, level, state, rank);
    }

    private static boolean isLegal(EquipmentSlot slot, ItemStack stack) {
        if (slot == EquipmentSlot.MAINHAND) {
            return Loadout.allows(stack, options.allowNetherite());
        }
        return stack.is(armor(slot, false)) || options.allowNetherite() && stack.is(armor(slot, true));
    }

    private static void equipShield(Mob mob, ServerLevel level, EquipmentState state, Rank rank) {
        ItemStack held = mob.getMainHandItem();
        boolean shieldRole = rank.ordinal() >= Rank.KNIGHT.ordinal() || Math.floorMod(mob.getUUID().hashCode(), 7) == 0;
        if (shieldRole && !held.is(Items.BOW) && !held.is(Items.CROSSBOW) && !held.is(Items.TRIDENT)) {
            if (mob.getOffhandItem().isEmpty()) {
                mob.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
            }
            if (mob.getOffhandItem().is(Items.SHIELD)) {
                ItemStack shield = mob.getOffhandItem();
                var required = state.enchantments(level, shield);
                if (!EnchantmentHelper.getEnchantmentsForCrafting(shield).equals(required)) {
                    EnchantmentHelper.setEnchantments(shield, required);
                }
                mob.setDropChance(EquipmentSlot.OFFHAND, 0.0F);
            }
        }
    }

    private static Rank rank(Mob mob) {
        if (mob.entityTags().contains(CAPTAIN)) {
            return Rank.CAPTAIN;
        }
        int roll = Math.floorMod(mob.getUUID().hashCode(), 1000);
        if (roll < 300) return Rank.RECRUIT;
        if (roll < 650) return Rank.SOLDIER;
        if (roll < 845) return Rank.ELITE;
        if (roll < 950) return Rank.KNIGHT;
        if (roll < 981) return Rank.CAPTAIN;
        if (roll < 993) return Rank.COMMANDER;
        if (roll < 999) return Rank.GENERAL;
        return Rank.KING;
    }

    private static void applyRank(Mob mob, Rank rank) {
        var health = mob.getAttribute(Attributes.MAX_HEALTH);
        boolean wasAtFullHealth = mob.getHealth() >= mob.getMaxHealth();
        if (health != null && rank.extraHealth > 0.0) {
            boolean newlyRanked = !health.hasModifier(HEALTH_MODIFIER);
            health.addOrUpdateTransientModifier(new AttributeModifier(HEALTH_MODIFIER, rank.extraHealth, AttributeModifier.Operation.ADD_VALUE));
            if (newlyRanked && wasAtFullHealth && !mob.entityTags().contains(ISSUED)) {
                mob.setHealth(mob.getMaxHealth());
            }
        }
        var speed = mob.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null && rank.extraSpeed > 0.0) {
            speed.addOrUpdateTransientModifier(new AttributeModifier(SPEED_MODIFIER, rank.extraSpeed, AttributeModifier.Operation.ADD_VALUE));
        }
    }

    private static boolean netheriteFor(Mob mob, EquipmentSlot slot, Rank rank) {
        int odds = 6 + rank.ordinal() * 8;
        int hash = mob.getUUID().hashCode() ^ Integer.rotateLeft(0x9E3779B9, slot.ordinal() + 1);
        return Math.floorMod(hash, 100) < odds;
    }

    private static Loadout loadout(Mob mob) {
        if (mob instanceof Drowned) return Loadout.TRIDENT;
        if (mob instanceof ZombifiedPiglin || mob instanceof Giant) return Loadout.SWORD;
        int roll = Math.floorMod(Long.hashCode(mob.getUUID().getLeastSignificantBits()), 20);
        if (mob.entityTags().contains(ARCHER)) {
            return roll < 11 ? Loadout.BOW : Loadout.CROSSBOW;
        }
        if (mob instanceof WitherSkeleton || mob.entityTags().contains(CAPTAIN)) {
            if (roll < 10) return Loadout.SWORD;
            if (roll < 14) return Loadout.AXE;
            if (roll < 17) return Loadout.SPEAR;
            return Loadout.MACE;
        }
        if (mob instanceof AbstractSkeleton) {
            if (roll < 10) return Loadout.BOW;
            if (roll < 13) return Loadout.CROSSBOW;
            if (roll < 16) return Loadout.SWORD;
            if (roll < 18) return Loadout.AXE;
            return Loadout.SPEAR;
        }
        if (roll < 7) return Loadout.SWORD;
        if (roll < 11) return Loadout.AXE;
        if (roll < 14) return Loadout.SPEAR;
        if (roll < 16) return Loadout.MACE;
        if (roll == 16) return Loadout.TRIDENT;
        if (roll < 19) return Loadout.BOW;
        return Loadout.CROSSBOW;
    }

    private static Item armor(EquipmentSlot slot, boolean netherite) {
        return switch (slot) {
            case HEAD -> netherite ? Items.NETHERITE_HELMET : Items.DIAMOND_HELMET;
            case CHEST -> netherite ? Items.NETHERITE_CHESTPLATE : Items.DIAMOND_CHESTPLATE;
            case LEGS -> netherite ? Items.NETHERITE_LEGGINGS : Items.DIAMOND_LEGGINGS;
            case FEET -> netherite ? Items.NETHERITE_BOOTS : Items.DIAMOND_BOOTS;
            default -> throw new IllegalArgumentException("Not a humanoid armor slot: " + slot);
        };
    }

    private static void configureGoals(Mob mob) {
        MobGoalsAccess access = (MobGoalsAccess) mob;
        var goals = access.kingdoms$goals();
        if (goals.getAvailableGoals().stream().noneMatch(goal -> goal.getGoal() instanceof UndeadRangedGoal)) {
            goals.addGoal(1, new UndeadRangedGoal(mob));
            goals.addGoal(2, new UndeadShieldGoal(mob));
            if (mob instanceof AbstractSkeleton skeleton) {
                goals.addGoal(2, new SpearUseGoal<>(skeleton, 1.0, 1.0, 10.0F, 2.0F));
            }
            if (mob instanceof Giant giant) {
                goals.addGoal(3, new MeleeAttackGoal(giant, 1.0, true));
                access.kingdoms$targets().addGoal(2, new NearestAttackableTargetGoal<>(giant, Player.class, true));
            }
        }
    }

    public static void beforeEquipmentDrops(Mob mob, ServerLevel level, DamageSource source, boolean creditedToPlayer) {
        if (!appliesTo(mob) || !options.balanceLoot()) {
            return;
        }
        Registry<Enchantment> enchantments = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        int looting = source.getEntity() instanceof LivingEntity killer
                ? enchantments.get(Enchantments.LOOTING)
                        .map(enchantment -> EnchantmentHelper.getItemEnchantmentLevel(enchantment, killer.getMainHandItem()))
                        .orElse(0)
                : 0;
        for (EquipmentSlot slot : COMBAT_SLOTS) {
            mob.setDropChance(slot, 0.0F);
            ItemStack stack = mob.getItemBySlot(slot);
            if (creditedToPlayer && !stack.isEmpty() && mob.getRandom().nextDouble() < dropChance(slot, stack, looting)) {
                ItemStack dropped = stack.copyWithCount(1);
                dropped.remove(DataComponents.CHARGED_PROJECTILES);
                if (mob.spawnAtLocation(level, dropped) != null) {
                    mob.setItemSlot(slot, ItemStack.EMPTY);
                }
            }
        }
    }

    private static double dropChance(EquipmentSlot slot, ItemStack stack, int looting) {
        boolean netherite = slot == EquipmentSlot.MAINHAND
                ? stack.is(Items.NETHERITE_SWORD) || stack.is(Items.NETHERITE_AXE) || stack.is(Items.NETHERITE_SPEAR)
                : stack.is(armor(slot, true));
        boolean diamond = slot == EquipmentSlot.MAINHAND
                ? stack.is(Items.DIAMOND_SWORD) || stack.is(Items.DIAMOND_AXE) || stack.is(Items.DIAMOND_SPEAR)
                : stack.is(armor(slot, false));
        double chance = slot == EquipmentSlot.MAINHAND ? options.weaponDropChance() : options.armorDropChance();
        if (chance == 0.0) {
            return 0.0;
        }
        chance += Math.max(0, looting) * options.lootingBonusPerLevel();
        if (netherite) chance *= options.netheriteDropMultiplier();
        if (diamond) chance *= options.diamondDropMultiplier();
        if (stack.isEnchanted()) chance *= options.enchantedDropMultiplier();
        return Math.min(chance, 1.0);
    }

    private static ItemEnchantments fullEnchantments(HolderLookup.RegistryLookup<Enchantment> registry, ItemStack stack) {
        var compatible = registry.listElements()
                .filter(holder -> !holder.is(Enchantments.MENDING) && !holder.is(Enchantments.BINDING_CURSE)
                        && !holder.is(Enchantments.VANISHING_CURSE) && !holder.is(EnchantmentTags.CURSE)
                        && holder.value().isSupportedItem(stack))
                .sorted(Comparator.comparingInt((Holder.Reference<Enchantment> holder) -> preference(holder))
                        .thenComparing(holder -> holder.key().identifier()))
                .toList();
        List<Holder<Enchantment>> selected = new ArrayList<>();
        var result = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        for (var contender : compatible) {
            if (selected.stream().allMatch(previous -> Enchantment.areCompatible(previous, contender))) {
                result.set(contender, contender.value().getMaxLevel());
                selected.add(contender);
            }
        }
        return result.toImmutable();
    }

    private static int preference(Holder<Enchantment> enchantment) {
        if (enchantment.is(Enchantments.PROTECTION) || enchantment.is(Enchantments.SHARPNESS)
                || enchantment.is(Enchantments.INFINITY) || enchantment.is(Enchantments.PIERCING)
                || enchantment.is(Enchantments.DEPTH_STRIDER) || enchantment.is(Enchantments.LOYALTY)
                || enchantment.is(Enchantments.DENSITY)) {
            return 0;
        }
        return 1;
    }

    private static final class EquipmentState {
        private final LinkedHashMap<Mob, Long> nextReview = new LinkedHashMap<>();
        private final Map<Item, ItemEnchantments> templates = new HashMap<>();
        private Registry<Enchantment> registry;
        private long clock;

        private ItemEnchantments enchantments(ServerLevel level, ItemStack stack) {
            var activeRegistry = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
            if (registry != activeRegistry) {
                templates.clear();
                registry = activeRegistry;
            }
            return templates.computeIfAbsent(stack.getItem(), ignored -> fullEnchantments(activeRegistry, stack));
        }
    }
}
