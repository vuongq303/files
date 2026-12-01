package dev.kingdomsofmc.fabric;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class IronChainSmoke {
    private static final String ARENA = "kingdoms_game_test:castle_arena";

    @GameTest
    public void ropeRecipeAndOldStackMigration(GameTestHelper test) {
        var level = test.getLevel();
        var recipe = (CraftingRecipe) level.getServer().getRecipeManager()
                .byKey(ResourceKey.create(Registries.RECIPE, IronChains.ID)).orElseThrow().value();
        var materials = List.of(new ItemStack(Items.IRON_CHAIN), new ItemStack(Items.IRON_CHAIN), new ItemStack(Items.IRON_CHAIN));
        var vertical = CraftingInput.of(1, 3, materials);
        test.assertTrue(recipe.matches(vertical, level) && !recipe.matches(CraftingInput.of(3, 1, materials), level),
                "Exactly three Vanilla Iron Chains in a column craft a Chain Rope");
        var crafted = recipe.assemble(vertical);
        test.assertTrue(crafted.is(IronChains.ITEM) && crafted.getCount() == 1 && crafted.getMaxStackSize() == 64,
                "The recipe creates one separate item stackable to 64");

        var registryOps = level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        var original = new ItemStack(IronChains.ITEM, 37);
        original.set(DataComponents.CUSTOM_NAME, Component.literal("Old inventory stack"));
        var old = (CompoundTag) ItemStack.CODEC.encodeStart(registryOps, original).getOrThrow();
        old.putString("id", "kingdomsofmc:iron_chain");
        var current = ItemStack.CODEC.parse(registryOps, old).getOrThrow();
        test.assertTrue(ItemStack.matches(original, current), "Old persisted stacks migrate with their count and components");
        var written = (CompoundTag) ItemStack.CODEC.encodeStart(registryOps, current).getOrThrow();
        test.assertValueEqual(written.getStringOr("id", ""), IronChains.ID.toString(), "Migrated items save under the new registry ID");
        test.succeed();
    }

    @GameTest(structure = ARENA)
    public void tenChainsHaveIndependentOwnersAndRefunds(GameTestHelper test) {
        var owner = connected(test, profile(), 4, 4);
        var stranger = connected(test, profile(), 4, 3);
        var chain = new ItemStack(IronChains.ITEM, 10);
        chain.set(DataComponents.CUSTOM_NAME, Component.literal("Ten individually paid chains"));
        var one = chain.copyWithCount(1);
        owner.getInventory().setItem(0, chain);
        var villagers = new ArrayList<Villager>();

        use(owner, InteractionHand.MAIN_HAND, stranger, false);
        test.assertValueEqual(chain.getCount(), 10, "A Chain Rope cannot be placed on a player");
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        var realm = UUID.randomUUID();
        session.kingdoms.create(realm, "Chain" + realm.toString().substring(0, 8));
        test.runBeforeTestEnd(() -> session.kingdoms.disband(realm));
        var resident = villager(test, 5, 4);
        session.kingdoms.recruit(realm, resident.getUUID());
        use(owner, InteractionHand.MAIN_HAND, resident, false);
        test.assertTrue(!IronChains.isLinked(resident) && chain.getCount() == 10,
                "A foreign kingdom's resident is protected even outside the kingdom's claim");

        for (int count = 0; count < 10; count++) {
            var villager = villager(test, 5, 4);
            villagers.add(villager);
            use(owner, InteractionHand.MAIN_HAND, villager, false);
            test.assertTrue(IronChains.isLinked(villager) && IronChains.holderEntityId(villager) == owner.getId(),
                    "Every paid chain has its own attached target and visible endpoint");
            test.assertValueEqual(countChains(owner), 9 - count, "Only one survival chain is consumed for this target");
        }
        stranger.getInventory().setItem(0, new ItemStack(IronChains.ITEM));
        use(stranger, InteractionHand.MAIN_HAND, villagers.getFirst(), true);
        stranger.getInventory().setSelectedSlot(1);
        use(stranger, InteractionHand.MAIN_HAND, villagers.getFirst(), false);
        test.assertTrue(IronChains.isLinked(villagers.getFirst()) && countChains(stranger) == 1,
                "Another player cannot release or take over a link");

        var released = villagers.getFirst();
        owner.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(CommandStick.ITEM));
        use(owner, InteractionHand.MAIN_HAND, released, true);
        use(owner, InteractionHand.OFF_HAND, released, false);
        test.assertTrue(IronChains.isLinked(released) && countChains(owner) == 0,
                "The Command Stick and its empty off-hand fallback do not release the villager");
        owner.getInventory().setSelectedSlot(1);
        use(owner, InteractionHand.MAIN_HAND, released, false);
        owner.getInventory().setSelectedSlot(2);
        use(owner, InteractionHand.MAIN_HAND, released, false);
        test.assertTrue(!IronChains.isLinked(released) && IronChains.holderEntityId(released) < 0
                        && countChains(owner) == 1 && ItemStack.matches(owner.getInventory().getItem(1), one),
                "Only the owner gets the exact retained item once after a normal empty-hand interaction");
        test.assertTrue(villagers.subList(1, 10).stream().allMatch(IronChains::isLinked),
                "Releasing one target does not release the other nine");

        var captive = villagers.get(1);
        captive.setHealth(0);
        captive.die(captive.damageSources().genericKill());
        int dropped = level.getEntitiesOfClass(ItemEntity.class, captive.getBoundingBox().inflate(3),
                entity -> entity.getItem().is(IronChains.ITEM)).stream()
                .mapToInt(entity -> entity.getItem().getCount()).sum();
        int expected = level.getGameRules().get(GameRules.MOB_DROPS) ? 1 : 0;
        test.assertTrue(dropped == expected && !IronChains.isLinked(captive) && countChains(owner) == 1,
                "Captive death clears the link and drops at most its one escrowed chain");
        test.succeed();
    }

    @GameTest(structure = ARENA)
    public void emptySelectedSlotRecoversRopeFromAnOtherwiseFullInventory(GameTestHelper test) {
        var owner = connected(test, profile(), 4, 4);
        var target = villager(test, 5, 4);
        var inventory = owner.getInventory();
        var paid = new ItemStack(IronChains.ITEM);
        paid.set(DataComponents.CUSTOM_NAME, Component.literal("Refund into last slot"));
        inventory.setItem(0, paid.copy());
        for (int slot = 1; slot < Inventory.INVENTORY_SIZE; slot++) {
            inventory.setItem(slot, new ItemStack(Items.COBBLESTONE, 64));
        }
        owner.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.SHIELD));

        use(owner, InteractionHand.MAIN_HAND, target, false);
        test.assertTrue(IronChains.isLinked(target) && inventory.getFreeSlot() == 0,
                "Binding frees only the held hotbar slot in an otherwise full inventory");
        use(owner, InteractionHand.MAIN_HAND, target, false);
        test.assertTrue(!IronChains.isLinked(target) && inventory.getFreeSlot() == -1
                        && countChains(owner) == 1 && ItemStack.matches(owner.getMainHandItem(), paid)
                        && owner.getOffhandItem().is(Items.SHIELD),
                "Empty main hand recovers the exact rope into the last slot and keeps off-hand equipment");
        test.assertTrue(test.getLevel().getEntitiesOfClass(ItemEntity.class, target.getBoundingBox().inflate(3),
                        entity -> entity.getItem().is(IronChains.ITEM)).isEmpty(),
                "The refund stays in the inventory rather than becoming a ground item");
        test.succeed();
    }

    @GameTest(structure = ARENA, maxTicks = 120)
    public void unloadedBindingSurvivesNativeNbtAndRejoinsSamePlayer(GameTestHelper test) {
        var level = test.getLevel();
        var identity = profile();
        for (int x = 3; x <= 6; x++) {
            for (int z = 3; z <= 5; z++) test.setBlock(x, 0, z, Blocks.STONE);
        }
        var owner = connected(test, identity, 4, 4);
        var original = villager(test, 5, 4);
        owner.getInventory().setItem(0, new ItemStack(IronChains.ITEM));
        IronChains.interact(owner, InteractionHand.MAIN_HAND, original);
        test.assertTrue(IronChains.isLinked(original) && countChains(owner) == 0, "Original link has escrow");
        var saved = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
        original.saveWithoutId(saved);
        var previousVersion = saved.buildResult();
        var binding = previousVersion.getCompound("fabric:attachments")
                .flatMap(attachments -> attachments.getCompound("kingdomsofmc:iron_chain_link"))
                .orElseThrow(() -> test.assertionException("The linked entity has saved ownership"));
        binding.putBoolean("village_origin", true);
        var payment = binding.getCompound("payment")
                .orElseThrow(() -> test.assertionException("The linked entity has a persisted escrow stack"));
        payment.putString("id", "kingdomsofmc:iron_chain");
        original.discard();
        level.getServer().getPlayerList().remove(owner);

        var reloaded = EntityTypes.VILLAGER.create(level, EntitySpawnReason.COMMAND);
        if (reloaded == null) throw test.assertionException("Could not create reloaded villager");
        reloaded.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), previousVersion));
        test.assertTrue(IronChains.isLinked(reloaded) && IronChains.holderEntityId(reloaded) == -1,
                "World NBT keeps the binding and its item without persisting a stale network entity ID");
        test.assertTrue(level.addFreshEntity(reloaded), "Reloaded target belongs to the arena");
        test.runBeforeTestEnd(reloaded::discard);
        var initial = reloaded.position();
        ServerPlayer[] returning = {null};
        test.startSequence()
                .thenIdle(15)
                .thenWaitUntil(() -> test.assertTrue(IronChains.isLinked(reloaded)
                                && IronChains.holderEntityId(reloaded) == -1
                                && reloaded.position().distanceToSqr(initial) < 0.5D,
                        "The offline owner leaves a durable but paused link"))
                .thenExecute(() -> returning[0] = connected(test, identity, 4, 4))
                .thenWaitUntil(() -> test.assertTrue(returning[0] != null
                                && IronChains.holderEntityId(reloaded) == returning[0].getId(),
                        "The player UUID reconnects the rendering endpoint to their replacement entity"))
                .thenExecute(() -> {
                    var player = returning[0];
                    player.getInventory().setSelectedSlot(1);
                    test.assertValueEqual(countChains(player), 0,
                            "Reconnecting does not grant an extra chain in inventory");
                    test.assertTrue(player.getMainHandItem().isEmpty(), "Select an empty slot before releasing the restored link");
                    use(player, InteractionHand.MAIN_HAND, reloaded, false);
                    test.assertTrue(!IronChains.isLinked(reloaded), "Normal empty-hand use releases the restored ownership");
                    player.getInventory().setSelectedSlot(2);
                    use(player, InteractionHand.MAIN_HAND, reloaded, false);
                    test.assertValueEqual(countChains(player), 1,
                            "Only one chain can be recovered after entity unload and player logout");
                })
                .thenSucceed();
    }

    @GameTest(structure = ARENA, maxTicks = 170)
    public void controlPermissionAndPhysicalFollowingForKingdomGolem(GameTestHelper test) {
        for (int x = 3; x <= 13; x++) {
            for (int z = 3; z <= 8; z++) {
                test.setBlock(x, 0, z, Blocks.STONE);
                for (int y = 1; y <= 4; y++) test.setBlock(x, y, z, Blocks.AIR);
            }
        }
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        var ruler = connected(test, profile(), 4, 4);
        var visitor = connected(test, profile(), 4, 5);
        var owner = ruler.getUUID();
        session.kingdoms.create(owner, "Rope" + owner.toString().substring(0, 8));
        test.runBeforeTestEnd(() -> {
            session.territories.removeRealm(owner);
            session.kingdoms.disband(owner);
        });
        var golem = test.spawn(EntityTypes.IRON_GOLEM, new BlockPos(6, 1, 4));
        golem.setPlayerCreated(true);
        test.runBeforeTestEnd(golem::discard);
        ruler.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(IronChains.ITEM));
        visitor.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(IronChains.ITEM));
        use(ruler, InteractionHand.MAIN_HAND, golem, false);
        test.assertTrue(!IronChains.isLinked(golem) && countChains(ruler) == 1, "Unregistered golems are ineligible");
        session.territories.registerAnimal(owner, owner, golem);
        use(visitor, InteractionHand.MAIN_HAND, golem, false);
        test.assertTrue(!IronChains.isLinked(golem) && countChains(visitor) == 1, "A visitor cannot take a realm's golem");
        use(ruler, InteractionHand.MAIN_HAND, golem, false);
        test.assertTrue(IronChains.isLinked(golem) && IronChains.holderEntityId(golem) == ruler.getId()
                && countChains(ruler) == 0, "The ruler leads the golem with the usual paid link");
        ruler.snapTo(at(test, 12, 4));
        Vec3[] previous = {golem.position()};
        test.onEachTick(() -> {
            var position = golem.position();
            test.assertTrue(position.distanceToSqr(previous[0]) < 1.0, "The controlled golem follows using physical movement");
            previous[0] = position;
        });
        test.startSequence()
                .thenWaitUntil(() -> test.assertTrue(golem.distanceToSqr(ruler) <= 7, "The controlled golem follows its holder"))
                .thenExecute(() -> {
                    use(ruler, InteractionHand.MAIN_HAND, golem, false);
                    test.assertTrue(!IronChains.isLinked(golem) && countChains(ruler) == 1,
                            "Normal empty-hand use also releases the golem");
                })
                .thenSucceed();
    }

    @GameTest(structure = ARENA, maxTicks = 250)
    public void linkedVillagerTakesRealPathAroundAnObstacle(GameTestHelper test) {
        for (int x = 1; x <= 14; x++) {
            for (int z = 1; z <= 14; z++) test.setBlock(x, 0, z, Blocks.STONE);
        }
        for (int y = 1; y <= 3; y++) {
            for (int z = 2; z <= 7; z++) test.setBlock(6, y, z, Blocks.STONE);
        }
        var owner = connected(test, profile(), 3, 4);
        var target = villager(test, 4, 4);
        owner.getInventory().setItem(0, new ItemStack(IronChains.ITEM));
        IronChains.interact(owner, InteractionHand.MAIN_HAND, target);
        test.assertTrue(IronChains.isLinked(target), "The unobstructed first interaction links the villager");
        var contraryOrder = at(test, 1, 4);
        test.assertTrue(!target.getNavigation().moveTo(contraryOrder.x, contraryOrder.y, contraryOrder.z, 1.0),
                "An unrelated navigation order cannot replace the chain route");
        owner.snapTo(at(test, 10, 4));
        Vec3 origin = at(test, 0, 0);
        Vec3 acrossWall = at(test, 1, 0).subtract(origin);
        Vec3 alongWall = at(test, 0, 1).subtract(origin);
        Vec3[] previous = {target.position()};
        boolean[] detour = {false};
        test.onEachTick(() -> {
            var current = target.position();
            test.assertTrue(current.distanceToSqr(previous[0]) < 1.0D, "The target walks without being teleported or pulled");
            previous[0] = current;
            Vec3 offset = current.subtract(origin);
            if (Math.abs(offset.dot(acrossWall) - 6) < 0.5D) {
                double side = offset.dot(alongWall);
                test.assertTrue(side < 1.5D || side >= 7.5D, "The linked villager never crosses the solid wall");
                detour[0] = true;
            }
        });
        test.startSequence().thenWaitUntil(() -> test.assertTrue(detour[0] && target.distanceToSqr(owner) <= 8,
                        "The native navigator reaches the holder via detour, observed " + detour[0]
                                + ", target " + target.position() + ", holder " + owner.position()))
                .thenExecute(() -> test.assertTrue(IronChains.isLinked(target) && countChains(owner) == 0,
                        "Terrain and distance neither break nor refund the link"))
                .thenSucceed();
    }

    private static Vec3 at(GameTestHelper test, int x, int z) {
        return Vec3.atBottomCenterOf(test.absolutePos(new BlockPos(x, 1, z)));
    }

    private static GameProfile profile() {
        UUID id = UUID.randomUUID();
        return new GameProfile(id, "Chain" + id.toString().substring(0, 8));
    }

    private static ServerPlayer connected(GameTestHelper test, GameProfile profile, int x, int z) {
        var level = test.getLevel();
        var server = level.getServer();
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(server, level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        player.connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
        player.setGameMode(GameType.SURVIVAL);
        player.snapTo(at(test, x, z));
        test.runBeforeTestEnd(() -> {
            if (!player.isRemoved()) server.getPlayerList().remove(player);
        });
        return player;
    }

    private static void use(ServerPlayer actor, InteractionHand hand, Entity target, boolean sneak) {
        actor.connection.handleInteract(new ServerboundInteractPacket(target.getId(), hand,
                new Vec3(0, target.getBbHeight() * 0.65, 0), sneak));
    }

    private static Villager villager(GameTestHelper test, int x, int z) {
        var villager = EntityTypes.VILLAGER.create(test.getLevel(), EntitySpawnReason.COMMAND);
        if (villager == null) throw test.assertionException("Could not create a native villager");
        villager.snapTo(at(test, x, z));
        test.assertTrue(test.getLevel().addFreshEntity(villager), "Villager belongs to the fixture level");
        test.runBeforeTestEnd(villager::discard);
        return villager;
    }

    private static int countChains(ServerPlayer player) {
        var inventory = player.getInventory();
        int count = 0;
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            var stack = inventory.getItem(slot);
            if (stack.is(IronChains.ITEM)) count += stack.getCount();
        }
        return count;
    }
}
