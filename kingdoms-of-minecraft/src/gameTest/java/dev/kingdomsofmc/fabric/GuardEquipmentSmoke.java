package dev.kingdomsofmc.fabric;

import com.mojang.authlib.GameProfile;
import dev.kingdomsofmc.fabric.military.VillageDefense;
import dev.kingdomsofmc.simulation.NpcRoster.Role;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.util.Prediction;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

public final class GuardEquipmentSmoke {
    private static final String ARENA = "kingdoms_game_test:castle_arena";

    @GameTest(structure = ARENA, maxTicks = 260)
    public void authorizedNativeDropsEquipOnceAndSaveWithOriginalComponents(GameTestHelper test) {
        var fixture = new Fixture(test);
        var first = fixture.soldier(7, 5);
        var second = fixture.soldier(7, 6);
        var foreign = fixture.drop(fixture.visitor, new ItemStack(Items.NETHERITE_SWORD), first.position());
        var anonymous = new ItemEntity(test.getLevel(), first.getX(), first.getY() + .2, first.getZ(),
                new ItemStack(Items.DIAMOND_SWORD), 0, 0, 0);
        test.assertTrue(test.getLevel().addFreshEntity(anonymous), "The unowned drop is present");
        test.runBeforeTestEnd(anonymous::discard);
        var old = new ItemStack(Items.WOODEN_SWORD);
        old.set(DataComponents.CUSTOM_NAME, Component.literal("One paid wooden sword"));
        var chestplate = new ItemStack(Items.IRON_CHESTPLATE);
        chestplate.set(DataComponents.CUSTOM_NAME, Component.literal("Paid iron chestplate"));
        enchant(test, chestplate, Enchantments.PROTECTION, 3);
        var shield = new ItemStack(Items.SHIELD);
        Villager[] chosen = {null};
        test.startSequence().thenIdle(35).thenExecute(() -> {
            test.assertTrue(first.getMainHandItem().isEmpty() && second.getMainHandItem().isEmpty()
                    && foreign.isAlive() && anonymous.isAlive(), "Neither anonymous loot nor an outsider's offering supplies a soldier");
            fixture.drop(fixture.owner, old.copy(), first.position());
        }).thenWaitUntil(() -> {
            int armed = (first.getMainHandItem().is(Items.WOODEN_SWORD) ? 1 : 0)
                    + (second.getMainHandItem().is(Items.WOODEN_SWORD) ? 1 : 0);
            test.assertValueEqual(armed, 1, "Two nearby soldiers consume the one authorized source exactly once");
            chosen[0] = first.getMainHandItem().is(Items.WOODEN_SWORD) ? first : second;
        }).thenExecute(() -> {
            var guard = chosen[0];
            Villager other = guard == first ? second : first;
            other.snapTo(at(test, 12, 7));
            other.setNoAi(true);
            fixture.drop(fixture.owner, chestplate.copy(), guard.position());
            fixture.drop(fixture.owner, shield.copy(), guard.position());
            fixture.drop(fixture.owner, new ItemStack(Items.DIAMOND_HELMET), guard.position());
            fixture.drop(fixture.owner, new ItemStack(Items.DIAMOND_LEGGINGS), guard.position());
            fixture.drop(fixture.owner, new ItemStack(Items.DIAMOND_BOOTS), guard.position());
            fixture.drop(fixture.owner, new ItemStack(Items.DIAMOND_AXE), guard.position());
        }).thenWaitUntil(() -> {
            var guard = chosen[0];
            test.assertTrue(guard.getMainHandItem().is(Items.DIAMOND_AXE) && guard.getOffhandItem().is(Items.SHIELD)
                            && guard.getItemBySlot(EquipmentSlot.HEAD).is(Items.DIAMOND_HELMET)
                            && guard.getItemBySlot(EquipmentSlot.LEGS).is(Items.DIAMOND_LEGGINGS)
                            && guard.getItemBySlot(EquipmentSlot.FEET).is(Items.DIAMOND_BOOTS)
                            && ItemStack.matches(guard.getItemBySlot(EquipmentSlot.CHEST), chestplate),
                    "Every supplied item reaches its native slot with its original name and enchantment");
            test.assertTrue(guard.getArmorValue() > 0, "Real armor equipment grants armor points");
            var source = test.getLevel().damageSources().mobAttack(fixture.visitor);
            test.assertTrue(EnchantmentHelper.getDamageProtection(test.getLevel(), guard, source) > 0,
                    "The equipped chestplate's Protection contributes to native mitigation");
        }).thenIdle(35).thenExecute(() -> {
            var guard = chosen[0];
            int returned = test.getLevel().getEntitiesOfClass(ItemEntity.class, guard.getBoundingBox().inflate(3),
                    item -> ItemStack.matches(item.getItem(), old)).size();
            test.assertValueEqual(returned, 1, "The replaced sword returns as exactly one unoffered item");
            test.assertTrue(guard.getMainHandItem().is(Items.DIAMOND_AXE), "An old or lower-value drop never causes a swap loop");
            var output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, test.getLevel().registryAccess());
            guard.saveWithoutId(output);
            var restored = EntityTypes.VILLAGER.create(test.getLevel(), EntitySpawnReason.COMMAND);
            if (restored == null) throw test.assertionException("Could not create the native load fixture");
            restored.load(TagValueInput.create(ProblemReporter.DISCARDING, test.getLevel().registryAccess(), output.buildResult()));
            test.assertTrue(restored.getUUID().equals(guard.getUUID()) && VillageDefense.selfEquipped(restored)
                    && restored.getMainHandItem().is(Items.DIAMOND_AXE) && restored.getOffhandItem().is(Items.SHIELD)
                    && ItemStack.matches(restored.getItemBySlot(EquipmentSlot.CHEST), chestplate),
                    "The original soldier UUID and exact gear survive native world serialization");
        }).thenSucceed();
    }

    @GameTest(structure = ARENA, maxTicks = 250)
    public void actualGearControlsAttackStyleAndMeleeEnchantments(GameTestHelper test) {
        var fixture = new Fixture(test);
        Villager guard = fixture.soldier(6, 5);
        var victim = test.spawn(EntityTypes.PIG, new BlockPos(13, 1, 5));
        victim.setNoAi(true);
        victim.getAttribute(Attributes.MAX_HEALTH).setBaseValue(40);
        victim.setHealth(40);
        var meleeVictim = test.spawn(EntityTypes.PIG, new BlockPos(13, 1, 8));
        meleeVictim.setNoAi(true);
        meleeVictim.getAttribute(Attributes.MAX_HEALTH).setBaseValue(40);
        meleeVictim.setHealth(40);
        var sword = new ItemStack(Items.NETHERITE_SWORD);
        enchant(test, sword, Enchantments.SHARPNESS, 5);
        enchant(test, sword, Enchantments.FIRE_ASPECT, 2);
        fixture.drop(fixture.owner, new ItemStack(Items.BOW), guard.position());
        boolean[] attacking = {false};
        boolean[] charging = {false};
        test.onEachTick(() -> {
            if (attacking[0]) VillageDefense.attackOrdered(guard, charging[0] ? meleeVictim : victim, null);
        });
        test.startSequence().thenWaitUntil(() ->
                test.assertTrue(guard.getMainHandItem().is(Items.BOW), "A soldier equips the supplied bow")).thenExecute(() ->
                attacking[0] = true).thenWaitUntil(() ->
                test.assertTrue(victim.getLastDamageSource() != null
                                && victim.getLastDamageSource().getDirectEntity() instanceof AbstractArrow
                                && guard.distanceToSqr(victim) > 16,
                        "The issued sword-role soldier attacks at range with its actual bow")).thenExecute(() -> {
            fixture.drop(fixture.owner, sword.copy(), guard.position());
        }).thenWaitUntil(() ->
                test.assertTrue(ItemStack.matches(guard.getMainHandItem(), sword), "A better weapon replaces the bow intact")).thenExecute(() -> {
            meleeVictim.snapTo(guard.position().add(1.3, 0, 0));
            charging[0] = true;
        }).thenWaitUntil(() ->
                test.assertTrue(meleeVictim.getLastDamageSource() != null && meleeVictim.getLastDamageSource().getDirectEntity() == guard
                                && (meleeVictim.getMaxHealth() - meleeVictim.getHealth()) >= 10 && meleeVictim.isOnFire(),
                        "Actual Netherite and Sharpness damage plus Fire Aspect come from the held sword")).thenSucceed();
    }

    @GameTest(structure = ARENA, maxTicks = 100)
    public void airborneArrowStillHitsWhenTheSoldierHasNoCurrentOrder(GameTestHelper test) {
        var fixture = new Fixture(test);
        var level = test.getLevel();
        var guard = fixture.soldier(6, 5);
        var victim = test.spawn(EntityTypes.PIG, new BlockPos(12, 1, 5));
        victim.setNoAi(true);
        float health = victim.getHealth();
        test.startSequence().thenIdle(20).thenExecute(() -> {
            var arrow = EntityTypes.ARROW.create(level, EntitySpawnReason.COMMAND);
            if (arrow == null) throw test.assertionException("Could not create the native arrow fixture");
            arrow.setOwner(guard);
            var origin = guard.position().add(0, victim.getBbHeight() * 0.5, 0);
            var aim = victim.getBoundingBox().getCenter().subtract(origin);
            arrow.snapTo(origin);
            arrow.shoot(aim.x, aim.y, aim.z, 2, 0);
            test.assertTrue(level.addFreshEntity(arrow), "The soldier's arrow enters the level");
            test.runBeforeTestEnd(arrow::discard);
        }).thenWaitUntil(() -> test.assertTrue(victim.getHealth() < health
                        && victim.getLastDamageSource() != null && victim.getLastDamageSource().getEntity() == guard,
                "A real projectile can deal native damage independently of the guard's current target")).thenSucceed();
    }

    private static void enchant(GameTestHelper test, ItemStack stack,
                                net.minecraft.resources.ResourceKey<net.minecraft.world.item.enchantment.Enchantment> key, int level) {
        stack.enchant(test.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key), level);
    }

    private static Vec3 at(GameTestHelper test, int x, int z) {
        return Vec3.atBottomCenterOf(test.absolutePos(new BlockPos(x, 1, z)));
    }

    private static final class Fixture {
        final GameTestHelper test;
        final Session session;
        final ServerPlayer owner;
        final ServerPlayer visitor;

        Fixture(GameTestHelper test) {
            this.test = test;
            session = KingdomsMod.active(test.getLevel().getServer());
            for (int x = 3; x <= 14; x++) for (int z = 4; z <= 8; z++) {
                test.setBlock(x, 0, z, Blocks.STONE);
                for (int y = 1; y <= 4; y++) test.setBlock(x, y, z, Blocks.AIR);
            }
            owner = player(3, 4);
            visitor = player(3, 8);
            var realm = owner.getUUID();
            session.kingdoms.create(realm, "Gear" + realm.toString().substring(0, 8));
            test.runBeforeTestEnd(() -> session.kingdoms.disband(realm));
        }

        Villager soldier(int x, int z) {
            var guard = test.spawn(EntityTypes.VILLAGER, new BlockPos(x, 1, z));
            var id = guard.getUUID();
            session.kingdoms.recruit(owner.getUUID(), id);
            session.roster.register(id, null, true);
            session.roster.commission(id, Role.INFANTRY);
            VillageDefense.registerUnissuedService(guard);
            test.runBeforeTestEnd(() -> {
                session.roster.remove(id);
                guard.discard();
            });
            return guard;
        }

        ItemEntity drop(ServerPlayer actor, ItemStack stack, Vec3 destination) {
            var item = actor.drop(stack, true, Prediction.SERVER_ONLY);
            if (item == null) throw test.assertionException("The standard player drop did not spawn");
            test.assertTrue(item.getOwner() == actor, "The server traces the actual thrower");
            item.snapTo(destination.add(0, 0.15, 0));
            item.setDeltaMovement(Vec3.ZERO);
            item.setPickUpDelay(0);
            test.runBeforeTestEnd(item::discard);
            return item;
        }

        ServerPlayer player(int x, int z) {
            var level = test.getLevel();
            UUID id = UUID.randomUUID();
            var profile = new GameProfile(id, "Gear" + id.toString().substring(0, 8));
            var cookie = CommonListenerCookie.createInitial(profile, false);
            var actor = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
            var connection = new Connection(PacketFlow.SERVERBOUND);
            var channel = new EmbeddedChannel(connection);
            session.server.getPlayerList().placeNewPlayer(connection, actor, cookie);
            actor.setGameMode(GameType.SURVIVAL);
            actor.snapTo(at(test, x, z));
            test.runBeforeTestEnd(() -> {
                session.server.getPlayerList().remove(actor);
                channel.finishAndReleaseAll();
            });
            return actor;
        }
    }
}
