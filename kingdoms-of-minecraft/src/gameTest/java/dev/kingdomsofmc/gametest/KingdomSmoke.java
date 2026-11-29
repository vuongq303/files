package dev.kingdomsofmc.gametest;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.netty.channel.embedded.EmbeddedChannel;
import dev.kingdomsofmc.core.Kingdoms;
import dev.kingdomsofmc.fabric.castle.Castles;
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
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class KingdomSmoke {
    private static final Map<EquipmentSlot, Set<Item>> REQUIRED_ARMOR = Map.of(
            EquipmentSlot.HEAD, Set.of(Items.DIAMOND_HELMET, Items.NETHERITE_HELMET),
            EquipmentSlot.CHEST, Set.of(Items.DIAMOND_CHESTPLATE, Items.NETHERITE_CHESTPLATE),
            EquipmentSlot.LEGS, Set.of(Items.DIAMOND_LEGGINGS, Items.NETHERITE_LEGGINGS),
            EquipmentSlot.FEET, Set.of(Items.DIAMOND_BOOTS, Items.NETHERITE_BOOTS));
    private static final Set<Item> WEAPONS = Set.of(
            Items.DIAMOND_SWORD, Items.NETHERITE_SWORD, Items.DIAMOND_AXE, Items.NETHERITE_AXE,
            Items.DIAMOND_SPEAR, Items.NETHERITE_SPEAR, Items.BOW, Items.CROSSBOW, Items.TRIDENT, Items.MACE);

    @GameTest
    public void testCommands(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        var dispatcher = server.getCommands().getDispatcher();
        helper.assertTrue(dispatcher.getRoot().getChild("kingdom") != null, "Kingdom command is registered");
        var player = helper.makeMockServerPlayerInLevel();
        player.snapTo(at(helper, 1, 1));
        var source = player.createCommandSourceStack().withSuppressedOutput();
        String name = "Smoke" + player.getUUID().toString().substring(0, 8);

        try {
            helper.assertValueEqual(dispatcher.execute("kingdom info", source), 0, "A fresh player has no kingdom");
            helper.assertValueEqual(dispatcher.execute("kingdom create " + name, source), 1, "A player can create a kingdom");
            helper.assertValueEqual(dispatcher.execute("kingdom info", source), 1, "Kingdom info is available");
            helper.assertValueEqual(dispatcher.execute("kingdom claim", source), 1, "An owner can claim their current chunk");
            helper.assertValueEqual(dispatcher.execute("kingdom create Duplicate", source), 0, "An owner can only have one kingdom");
            helper.assertValueEqual(dispatcher.execute("kingdom disband confirm", source), 1, "An owner can disband their kingdom");
            helper.assertValueEqual(dispatcher.execute("kingdom info", source), 0, "The kingdom was removed");
        } catch (CommandSyntaxException failure) {
            throw helper.assertionException("Kingdom command syntax: %s", failure.toString());
        }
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
    public void medievalVillageRegistry(GameTestHelper helper) {
        var structures = helper.getLevel().registryAccess().lookupOrThrow(Registries.STRUCTURE);
        for (String path : List.of("minecraft:village_plains", "minecraft:village_desert", "minecraft:village_taiga",
                "minecraft:village_snowy", "minecraft:village_savanna", "kingdomsofmc:medieval_swamp", "kingdomsofmc:medieval_jungle")) {
            var key = ResourceKey.create(Registries.STRUCTURE, Identifier.parse(path));
            var structure = structures.getOrThrow(key).value();
            var type = BuiltInRegistries.STRUCTURE_TYPE.getKey(structure.type());
            helper.assertTrue(type != null && type.getNamespace().equals("kingdomsofmc"),
                    "The village slot uses the medieval structure type: " + path);
        }
        helper.succeed();
    }

    @GameTest
    public void undeadEquipment(GameTestHelper helper) {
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
        helper.assertTrue(helper.getLevel().addFreshEntity(mob), "Undead must join the test world");
        for (var slot : List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET)) {
            var stack = mob.getItemBySlot(slot);
            helper.assertTrue(REQUIRED_ARMOR.get(slot).contains(stack.getItem()), mob.getName().getString() + " has " + slot + " armor");
            checkEnchantments(helper, stack);
        }
        var weapon = mob.getMainHandItem();
        helper.assertTrue(WEAPONS.contains(weapon.getItem()), "Undead holds an allowed weapon");
        checkEnchantments(helper, weapon);
        mob.discard();
    }

    private static void checkEnchantments(GameTestHelper helper, ItemStack stack) {
        var enchantments = EnchantmentHelper.getEnchantmentsForCrafting(stack);
        helper.assertTrue(!enchantments.isEmpty(), "Issued equipment must be enchanted");
        for (var entry : enchantments.entrySet()) {
            helper.assertTrue(!entry.getKey().is(net.minecraft.world.item.enchantment.Enchantments.MENDING),
                    "Issued equipment cannot have Mending");
            helper.assertTrue(entry.getIntValue() == entry.getKey().value().getMaxLevel(),
                    "Enchantments must be at maximum level");
        }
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

    @GameTest(structure = "kingdoms_game_test:castle_arena", maxTicks = 200)
    public void castleGarrisonAndCapture(GameTestHelper helper) {
        var level = helper.getLevel();
        var player = createSurvivalPlayer(level);
        var origin = helper.absolutePos(new BlockPos(1, 1, 1));
        var courtyard = origin.offset(7, 1, 6);
        var waiting = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(16, 1, 16)));
        player.snapTo(waiting);
        List<ChunkPos> testChunks = ChunkPos.rangeClosed(
                ChunkPos.containing(courtyard.offset(-24, 0, -24)),
                ChunkPos.containing(courtyard.offset(24, 0, 24))).toList();
        List<ChunkPos> addedTickets = new ArrayList<>();
        for (ChunkPos chunk : testChunks) {
            if (level.setChunkForced(chunk.x(), chunk.z(), true)) addedTickets.add(chunk);
        }

        helper.startSequence().thenWaitUntil(() ->
                helper.assertTrue(testChunks.stream().allMatch(chunk -> level.areEntitiesLoaded(chunk.pack())
                        && level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) != null),
                        "Castle test area and its entities must load")
        ).thenExecute(() -> {
            try {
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
                    for (var expected : REQUIRED_ARMOR.entrySet()) {
                        var armor = guard.getItemBySlot(expected.getKey());
                        helper.assertTrue(expected.getValue().contains(armor.getItem()), "Castle guard has high-tier armor");
                        checkEnchantments(helper, armor);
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
            } finally {
                for (ChunkPos chunk : addedTickets) level.setChunkForced(chunk.x(), chunk.z(), false);
                level.getServer().getPlayerList().remove(player);
            }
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
