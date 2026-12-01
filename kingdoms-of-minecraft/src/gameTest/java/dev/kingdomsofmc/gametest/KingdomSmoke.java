package dev.kingdomsofmc.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.netty.channel.embedded.EmbeddedChannel;
import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.fabric.castle.Castles;
import dev.kingdomsofmc.fabric.items.MaximumEnchantments;
import dev.kingdomsofmc.simulation.NpcRoster;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.entity.DropChances;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BuiltinStructureSets;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.TerrainAdjustment;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class KingdomSmoke {
    private static final String LEGACY_UNDEAD_KIT = "kingdomsofmc.undead_equipment_v2";
    private static final Set<Item> WEAPONS = Set.of(
            Items.DIAMOND_SWORD, Items.NETHERITE_SWORD, Items.DIAMOND_AXE, Items.NETHERITE_AXE,
            Items.DIAMOND_SPEAR, Items.NETHERITE_SPEAR, Items.BOW, Items.CROSSBOW, Items.TRIDENT, Items.MACE);

    @GameTest
    public void testCommands(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        var dispatcher = server.getCommands().getDispatcher();
        var root = dispatcher.getRoot().getChild("kingdom");
        helper.assertTrue(root != null && root.getChild("debug") != null, "Administrative diagnostics are registered");
        for (String name : List.of("info", "create", "claim", "recruit", "disband", "medieval", "build", "farm",
                "profession", "hire", "equip", "order", "diplomacy", "war", "peace", "alliance")) {
            helper.assertTrue(root.getChild(name) == null, "Gameplay action must not expose a command: " + name);
        }
        var admin = root.getChild("admin");
        helper.assertTrue(admin != null && admin.getChild("spawn_guard") == null,
                "The administration tree also cannot bypass physical military recruitment");
        helper.succeed();
    }

    @GameTest
    public void upgradeGuards(GameTestHelper helper) {
        var player = helper.makeMockServerPlayerInLevel();
        var source = player.createCommandSourceStack().withSuppressedOutput();
        var dispatcher = helper.getLevel().getServer().getCommands().getDispatcher();
        var admin = dispatcher.getRoot().getChild("kingdom").getChild("admin");
        helper.assertTrue(!admin.canUse(source.withPermission(Permissions.COMMANDS_GAMEMASTER::equals)),
                "Gamemasters cannot modify a settlement through an admin command");
        var privileged = source.withPermission(PermissionSet.ALL_PERMISSIONS);
        helper.assertTrue(admin.canUse(privileged), "Administrators can use the migration commands");
        try {
            helper.assertValueEqual(dispatcher.execute("kingdom admin confirm", privileged), 0,
                    "An administrator cannot build without a successful preview");
        } catch (CommandSyntaxException failure) {
            throw helper.assertionException("Admin command syntax: %s", failure.toString());
        }
        helper.succeed();
    }

    @GameTest
    public void playerSizedVillagerAndLegacyName(GameTestHelper helper) {
        var villager = EntityTypes.VILLAGER.create(helper.getLevel(), EntitySpawnReason.COMMAND);
        if (villager == null) {
            throw helper.assertionException("Villager creation failed");
        }
        villager.setCustomName(Component.literal(NpcRoster.legacyGeneratedName(villager.getUUID())));
        villager.setCustomNameVisible(true);
        villager.snapTo(at(helper, 0, 0));
        helper.assertTrue(helper.getLevel().addFreshEntity(villager), "Villager joined the server world");
        helper.assertTrue(!villager.hasCustomName() && !villager.isCustomNameVisible(),
                "The previous generated name is removed at load");
        helper.assertTrue(Math.abs(villager.getBbHeight() - 1.85F) < 0.001F,
                "Adult server collision height is 1.85 blocks");
        float adultEyes = villager.getEyeHeight();
        helper.assertTrue(Math.abs(adultEyes - 1.62F) < 0.001F, "Adult eyes are at player height");
        villager.setBaby(true);
        helper.assertTrue(villager.getBbHeight() < 1.1F && villager.getEyeHeight() < adultEyes,
                "A baby has its own smaller hitbox and eye height");
        villager.setBaby(false);
        helper.assertTrue(Math.abs(villager.getBbHeight() - 1.85F) < 0.001F,
                "Maturation restores the adult height");
        villager.discard();
        helper.succeed();
    }

    @GameTest
    public void vanillaVillageAndKingdomRegistriesAreIndependent(GameTestHelper helper) {
        var access = helper.getLevel().registryAccess();
        var structures = access.lookupOrThrow(Registries.STRUCTURE);
        var villageNames = List.of("plains", "desert", "savanna", "snowy", "taiga");
        for (String name : villageNames) {
            var key = ResourceKey.create(Registries.STRUCTURE, Identifier.withDefaultNamespace("village_" + name));
            var holder = structures.getOrThrow(key);
            helper.assertTrue(holder.value().type() == StructureType.JIGSAW
                            && holder.value().terrainAdaptation() == TerrainAdjustment.BEARD_THIN
                            && holder.is(StructureTags.VILLAGE),
                    "The Vanilla village keeps its native generator, terrain and tag: " + name);
        }
        var sets = access.lookupOrThrow(Registries.STRUCTURE_SET);
        var villages = sets.getValueOrThrow(BuiltinStructureSets.VILLAGES);
        helper.assertTrue(villages.placement().getClass() == RandomSpreadStructurePlacement.class
                        && villages.structures().size() == villageNames.size(),
                "The Vanilla village set keeps its own five native entries and RandomSpread placement");
        var placement = (RandomSpreadStructurePlacement) villages.placement();
        helper.assertTrue(placement.spacing() == 34 && placement.separation() == 8,
                "The Vanilla village spacing and separation stay unchanged");
        var original = new RandomSpreadStructurePlacement(34, 8, RandomSpreadType.LINEAR, 10387312);
        for (int x : new int[] {-209, 0, 145}) {
            helper.assertValueEqual(placement.getPotentialStructureChunk(42L, x, -35),
                    original.getPotentialStructureChunk(42L, x, -35), "The Vanilla village seed lattice stays unchanged");
        }
        var kingdomSetKey = ResourceKey.create(Registries.STRUCTURE_SET, Identifier.fromNamespaceAndPath("kingdomsofmc", "kingdoms"));
        var kingdoms = sets.getValueOrThrow(kingdomSetKey);
        var cityPlacement = BuiltInRegistries.STRUCTURE_PLACEMENT.getKey(kingdoms.placement().codec());
        helper.assertValueEqual(cityPlacement, Identifier.fromNamespaceAndPath("kingdomsofmc", "medieval_city"),
                "Kingdoms use a separately registered placement");
        helper.assertValueEqual(kingdoms.structures().size(), 7, "The kingdom set covers all seven authored provinces");
        for (var entry : kingdoms.structures()) {
            var holder = entry.structure();
            var type = BuiltInRegistries.STRUCTURE_TYPE.getKey(holder.value().type());
            helper.assertTrue(!holder.is(StructureTags.VILLAGE) && type != null && type.getNamespace().equals("kingdomsofmc"),
                    "Every kingdom structure is separate from the Vanilla village tag and generator");
        }
        helper.succeed();
    }

    @GameTest(environment = "kingdoms_game_test:overworld_night")
    public void undeadKeepsNativeEquipmentAndAttributes(GameTestHelper helper) {
        for (EntityType<? extends Mob> type : List.of(
                EntityTypes.ZOMBIE, EntityTypes.HUSK, EntityTypes.DROWNED, EntityTypes.ZOMBIE_VILLAGER,
                EntityTypes.ZOMBIFIED_PIGLIN, EntityTypes.GIANT,
                EntityTypes.SKELETON, EntityTypes.STRAY, EntityTypes.BOGGED, EntityTypes.PARCHED,
                EntityTypes.WITHER_SKELETON)) {
            var mob = type.create(helper.getLevel(), EntitySpawnReason.COMMAND);
            checkEquipment(helper, mob);
        }
        for (var type : List.of(EntityTypes.ZOMBIE, EntityTypes.ZOMBIE_VILLAGER)) {
            var baby = type.create(helper.getLevel(), EntitySpawnReason.COMMAND);
            if (baby == null) {
                throw helper.assertionException("Could not create baby undead");
            }
            baby.setBaby(true);
            checkEquipment(helper, baby);
        }
        helper.succeed();
    }

    private static void checkEquipment(GameTestHelper helper, Mob mob) {
        if (mob == null) {
            throw helper.assertionException("Could not create the requested undead");
        }
        mob.snapTo(at(helper, 1, 1));
        var level = helper.getLevel();
        mob.finalizeSpawn(level, level.getCurrentDifficultyAt(mob.blockPosition()), EntitySpawnReason.COMMAND, null);
        var gear = new EnumMap<EquipmentSlot, ItemStack>(EquipmentSlot.class);
        for (var slot : EquipmentSlot.values()) gear.put(slot, mob.getItemBySlot(slot).copy());
        var drops = mob.getDropChances();
        var health = mob.getMaxHealth();
        var speed = mob.getAttributeValue(Attributes.MOVEMENT_SPEED);
        boolean pickup = mob.canPickUpLoot();
        helper.assertTrue(level.addFreshEntity(mob), "Undead must join the test world");
        for (var slot : EquipmentSlot.values()) {
            helper.assertTrue(ItemStack.isSameItemSameComponents(mob.getItemBySlot(slot), gear.get(slot)),
                    mob.getType() + " preserves vanilla gear at " + slot);
        }
        helper.assertTrue(mob.getDropChances().equals(drops) && mob.canPickUpLoot() == pickup
                && mob.getMaxHealth() == health && mob.getAttributeValue(Attributes.MOVEMENT_SPEED) == speed,
                "Undead retains the native pickup flag, drop chances, health and movement speed");
        helper.assertFalse(mob.entityTags().contains(LEGACY_UNDEAD_KIT), "Fresh spawns never receive the old kit tag");
        mob.discard();
    }

    @GameTest(environment = "kingdoms_game_test:overworld_night")
    public void migratesKnownUndeadKitAndPreservesPlayerGear(GameTestHelper helper) {
        var level = helper.getLevel();
        var zombie = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.LOAD);
        var skeleton = EntityTypes.SKELETON.create(level, EntitySpawnReason.LOAD);
        var drowned = EntityTypes.DROWNED.create(level, EntitySpawnReason.LOAD);
        if (zombie == null || skeleton == null || drowned == null) throw helper.assertionException("Could not restore test undead");
        var playerHelmet = new ItemStack(Items.DIAMOND_HELMET);
        playerHelmet.set(DataComponents.CUSTOM_NAME, Component.literal("Family helm"));
        var oldHealth = Identifier.fromNamespaceAndPath("kingdomsofmc", "undead_rank_health");
        var oldSpeed = Identifier.fromNamespaceAndPath("kingdomsofmc", "undead_rank_speed");
        var otherSpeed = Identifier.fromNamespaceAndPath("kingdoms_game_test", "saved_speed");
        var health = zombie.getAttribute(Attributes.MAX_HEALTH);
        var speed = zombie.getAttribute(Attributes.MOVEMENT_SPEED);
        health.setBaseValue(28);
        health.addPermanentModifier(new AttributeModifier(oldHealth, 6, AttributeModifier.Operation.ADD_VALUE));
        speed.addPermanentModifier(new AttributeModifier(oldSpeed, 0.02, AttributeModifier.Operation.ADD_VALUE));
        speed.addPermanentModifier(new AttributeModifier(otherSpeed, 0.01, AttributeModifier.Operation.ADD_VALUE));
        zombie.setHealth(31);

        var enchantments = new MaximumEnchantments();
        for (Mob mob : List.of(zombie, skeleton, drowned)) {
            // A zero least-significant half picks the legacy sword or bow loadout respectively.
            mob.setUUID(new UUID(mob.getUUID().getMostSignificantBits(), 0));
            mob.addTag(LEGACY_UNDEAD_KIT);
            putLegacy(level, enchantments, mob, EquipmentSlot.HEAD, Items.DIAMOND_HELMET);
            putLegacy(level, enchantments, mob, EquipmentSlot.CHEST, Items.DIAMOND_CHESTPLATE);
            putLegacy(level, enchantments, mob, EquipmentSlot.LEGS, Items.DIAMOND_LEGGINGS);
            putLegacy(level, enchantments, mob, EquipmentSlot.FEET, Items.DIAMOND_BOOTS);
            Item weapon = mob == zombie ? Items.DIAMOND_SWORD : mob == skeleton ? Items.BOW : Items.TRIDENT;
            putLegacy(level, enchantments, mob, EquipmentSlot.MAINHAND, weapon);
            if (mob == zombie) {
                mob.setItemSlot(EquipmentSlot.HEAD, playerHelmet);
                mob.setDropChance(EquipmentSlot.HEAD, 2F);
                mob.setCanPickUpLoot(true);
            }
            mob.snapTo(at(helper, 1, 1));
            helper.assertTrue(level.addFreshEntity(mob), "Legacy mob is loaded into the server level");
            helper.assertTrue(mob.getItemBySlot(EquipmentSlot.CHEST).isEmpty()
                            && mob.getDropChances().byEquipment(EquipmentSlot.CHEST) == DropChances.DEFAULT_EQUIPMENT_DROP_CHANCE,
                    "Exact legacy chestplate is consumed and its native drop policy restored");
            helper.assertFalse(mob.entityTags().contains(LEGACY_UNDEAD_KIT), "Legacy migration is completed once");
        }
        helper.assertTrue(zombie.getMainHandItem().isEmpty() && zombie.canPickUpLoot()
                        && ItemStack.isSameItemSameComponents(zombie.getItemBySlot(EquipmentSlot.HEAD), playerHelmet)
                        && zombie.getDropChances().byEquipment(EquipmentSlot.HEAD) == 2F,
                "The zombie's mod sword is removed and player gear with native pickup/drop state survives");
        helper.assertTrue(zombie.getMaxHealth() == 28 && zombie.getHealth() == 28
                && !health.hasModifier(oldHealth) && !speed.hasModifier(oldSpeed) && speed.hasModifier(otherSpeed),
                "Only old mod rank bonuses are removed and current health is clamped to its own base");
        helper.assertTrue(skeleton.getMainHandItem().is(Items.BOW) && !skeleton.getMainHandItem().isEnchanted(),
                "The old legendary bow is replaced by a standard skeleton bow");
        helper.assertTrue(drowned.getMainHandItem().is(Items.TRIDENT), "An ambiguous trident is preserved");
        zombie.discard();
        skeleton.discard();
        drowned.discard();
        helper.succeed();
    }

    private static void putLegacy(ServerLevel level, MaximumEnchantments enchantments, Mob mob,
                                  EquipmentSlot slot, Item item) {
        var stack = new ItemStack(item);
        enchantments.apply(level, stack);
        mob.setItemSlot(slot, stack);
        mob.setDropChance(slot, 0F);
    }

    @GameTest
    public void weaponDurability(GameTestHelper helper) {
        for (var item : WEAPONS) {
            ItemStack stack = new ItemStack(item);
            stack.setDamageValue(10);
            for (int hits = 0; hits < 20; hits++) {
                stack.hurtAndBreak(1, helper.getLevel(), null, ignored -> {
                    throw helper.assertionException("Weapon broke from use");
                });
            }
            helper.assertTrue(stack.getDamageValue() == 0, "Weapon must stay at full durability");
        }
        helper.succeed();
    }

    @GameTest
    public void removeMendingWithoutDiscardingOtherEnchantments(GameTestHelper helper) {
        var registry = helper.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        var mending = registry.getOrThrow(Enchantments.MENDING);
        var sharpness = registry.getOrThrow(Enchantments.SHARPNESS);
        var enchantments = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
        enchantments.set(mending, 1);
        enchantments.set(sharpness, 5);

        ItemStack book = new ItemStack(Items.ENCHANTED_BOOK);
        book.set(DataComponents.STORED_ENCHANTMENTS, enchantments.toImmutable());
        var clean = book.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY);
        helper.assertTrue(clean.getLevel(mending) == 0, "Mending must be removed from stored enchantments");
        helper.assertTrue(clean.getLevel(sharpness) == 5, "Other stored enchantments must remain");
        helper.succeed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", environment = "kingdoms_game_test:overworld_night", maxTicks = 1_200)
    public void castleGarrisonAndCapture(GameTestHelper helper) {
        var level = helper.getLevel();
        var player = createSurvivalPlayer(level);
        var origin = helper.absolutePos(new BlockPos(1, 1, 1));
        var courtyard = origin.offset(7, 1, 6);
        var waiting = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(16, 1, 16)));
        player.snapTo(waiting);
        player.setNoGravity(true);
        List<ChunkPos> testChunks = ChunkPos.rangeClosed(
                ChunkPos.containing(courtyard.offset(-24, 0, -24)),
                ChunkPos.containing(courtyard.offset(24, 0, 24))).toList();
        List<ChunkPos> addedTickets = new ArrayList<>();
        helper.runBeforeTestEnd(() -> {
            for (ChunkPos chunk : addedTickets) level.setChunkForced(chunk.x(), chunk.z(), false);
            level.getServer().getPlayerList().remove(player);
        });
        for (ChunkPos chunk : testChunks) {
            if (level.setChunkForced(chunk.x(), chunk.z(), true)) addedTickets.add(chunk);
        }
        // The native GameTest tick loop can outrun asynchronous world generation for the garrison perimeter.
        for (ChunkPos chunk : testChunks) level.getChunk(chunk.x(), chunk.z());

        helper.startSequence().thenWaitUntil(() ->
                helper.assertTrue(testChunks.stream().allMatch(chunk -> level.areEntitiesLoaded(chunk.pack())
                        && level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) != null),
                        "Castle test area and its entities must load")
        ).thenExecute(() -> {
            for (int x = 1; x <= 15; x++) {
                for (int z = 1; z <= 15; z++) helper.setBlock(x, 0, z, Blocks.STONE);
            }
            helper.setBlock(1, 1, 1, Blocks.OBSIDIAN);
            castleRejects(helper, "must be empty", () -> Castles.place(level, origin));
            helper.assertBlockPresent(Blocks.OBSIDIAN, 1, 1, 1);
            helper.setBlock(1, 1, 1, Blocks.AIR);

            helper.assertValueEqual(Castles.place(level, origin), courtyard, "Control point location");
            helper.assertBlockPresent(Blocks.GOLD_BLOCK, 8, 1, 7);
            helper.assertTrue(Castles.isFortChunk(level, courtyard), "Ordinary claims must detect the castle");
            var guards = level.getEntitiesOfClass(LivingEntity.class, new AABB(courtyard).inflate(12),
                    entity -> entity.entityTags().contains(Castles.GUARD_TAG));
            helper.assertValueEqual(guards.stream().filter(entity -> entity.getType() == EntityTypes.ZOMBIE).count(),
                    3L, "Three zombie guards");
            helper.assertValueEqual(guards.stream().filter(entity -> entity.getType() == EntityTypes.SKELETON).count(),
                    2L, "Two skeleton guards");
            for (var guard : guards) {
                helper.assertFalse(guard.entityTags().contains(LEGACY_UNDEAD_KIT), "Castle defenders use native equipment");
                if (guard.getType() == EntityTypes.SKELETON) {
                    helper.assertTrue(guard.getMainHandItem().is(Items.BOW), "Skeleton castle guard uses a vanilla bow");
                }
            }

            Kingdoms kingdoms = new Kingdoms();
            kingdoms.create(player.getUUID(), "CastleTest");
            Castles castles = new Castles();
            var chunk = ChunkPos.containing(courtyard);
            var land = new Kingdoms.Land(level.dimension().identifier().toString(), chunk.x(), chunk.z());
            player.snapTo(Vec3.atBottomCenterOf(courtyard));
            castleRejects(helper, "undead garrison", () -> castles.startCapture(player, kingdoms, 20));
            guards.forEach(LivingEntity::discard);

            castles.startCapture(player, kingdoms, 20);
            player.snapTo(waiting);
            castles.tick(level.getServer(), kingdoms, 40, true);
            player.snapTo(Vec3.atBottomCenterOf(courtyard));
            castles.tick(level.getServer(), kingdoms, 620, true);
            helper.assertTrue(kingdoms.territory(land).isEmpty(), "Leaving interrupts a castle capture");

            castles.startCapture(player, kingdoms, 1_000);
            for (long tick = 1_020; tick < 1_600; tick += 20) {
                castles.tick(level.getServer(), kingdoms, tick, true);
            }
            helper.assertTrue(kingdoms.territory(land).isEmpty(), "Castle hold must last 600 ticks");
            castles.tick(level.getServer(), kingdoms, 1_600, true);
            helper.assertValueEqual(kingdoms.territory(land).orElseThrow().owner(), player.getUUID(),
                    "A completed siege claims the control chunk");
        }).thenSucceed();
    }

    private static ServerPlayer createSurvivalPlayer(ServerLevel level) {
        var profile = new GameProfile(UUID.randomUUID(), "CastleTest");
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        return player;
    }

    private static void castleRejects(GameTestHelper helper, String reason, Runnable action) {
        try {
            action.run();
        } catch (IllegalStateException expected) {
            helper.assertTrue(expected.getMessage().contains(reason), "Expected a rejection about " + reason
                    + " but received " + expected.getMessage());
            return;
        }
        throw helper.assertionException("Castle action should fail: %s", reason);
    }

    private static Vec3 at(GameTestHelper helper, int x, int z) {
        return Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(x, 1, z)));
    }
}
