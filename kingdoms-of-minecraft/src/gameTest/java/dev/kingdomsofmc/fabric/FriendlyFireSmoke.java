package dev.kingdomsofmc.fabric;

import com.mojang.authlib.GameProfile;
import dev.kingdomsofmc.fabric.territory.protection.FriendlyFire;
import io.netty.channel.embedded.EmbeddedChannel;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

public final class FriendlyFireSmoke {
    private static final String ARENA = "kingdoms_game_test:castle_arena";

    @GameTest(structure = ARENA, maxTicks = 120)
    public void meleeAndSweepRespectLiveDiplomacy(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        if (session == null) throw test.assertionException("Kingdoms session is inactive");
        for (int x = 1; x <= 15; x++) {
            for (int z = 1; z <= 15; z++) test.setBlock(x, 0, z, Blocks.STONE);
        }

        ServerPlayer attacker = connectedRuler(test, session, 7, 7);
        ServerPlayer ally = ruler(test, session, 12, 12);
        var soldier = spawn(test, EntityTypes.VILLAGER, 8, 8);
        var king = spawn(test, EntityTypes.VILLAGER, 8, 6);
        var enemy = spawn(test, EntityTypes.VILLAGER, 8, 7);
        var bystander = spawn(test, EntityTypes.VILLAGER, 9, 7);
        var golem = spawn(test, EntityTypes.IRON_GOLEM, 11, 9);
        session.kingdoms.recruit(attacker.getUUID(), soldier.getUUID());
        session.kingdoms.recruit(ally.getUUID(), king.getUUID());
        session.kingdoms.recruit(ally.getUUID(), golem.getUUID());
        var firstRealm = session.kingdoms.realm(attacker.getUUID()).orElseThrow();
        var secondRealm = session.kingdoms.realm(ally.getUUID()).orElseThrow();
        test.assertFalse(FriendlyFire.blocks(level, attacker, ally), "Independent kingdoms have no friendly protection");
        test.assertFalse(session.campaigns.offerAlliance(attacker, secondRealm.name()), "The first ruler proposes a treaty");
        test.assertTrue(session.campaigns.offerAlliance(ally, firstRealm.name()), "The second ruler accepts the treaty");
        test.assertTrue(FriendlyFire.blocks(level, attacker, ally), "The new treaty applies immediately");
        test.assertFalse(FriendlyFire.blocks(level, attacker, attacker), "Self-damage remains permitted");
        test.assertFalse(ally.hurtServer(level, level.damageSources().playerAttack(attacker), 5F),
                "Direct allied player damage is refused");
        test.assertFalse(golem.hurtServer(level, level.damageSources().playerAttack(attacker), 5F),
                "An allied Iron Golem takes no direct damage and cannot retaliate");
        golem.setTarget(attacker);
        test.assertTrue(golem.getTarget() == null, "The allied golem declines a friendly target");

        float soldierHealth = soldier.getHealth();
        float kingHealth = king.getHealth();
        attacker.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_SWORD));
        test.runAfterDelay(30, () -> {
            // An embedded connection need not run the packet listener's ordinary player tick.
            for (int tick = 0; tick < 25 && attacker.getAttackStrengthScale(0.5F) <= 0.9F; tick++) {
                attacker.doTick();
            }
            attacker.snapTo(at(test, 7, 7));
            attacker.setSpeed(0.1F);
            attacker.setKnownMovement(Vec3.ZERO);
            attacker.setSprinting(false);
            attacker.resetFallDistance();
            attacker.setOnGround(true);
            test.assertTrue(attacker.getAttackStrengthScale(0.5F) > 0.9F, "The fixture's sword attack is fully charged");
            float enemyHealth = enemy.getHealth();
            float bystanderHealth = bystander.getHealth();
            Vec3 soldierVelocity = soldier.getDeltaMovement();
            Vec3 kingVelocity = king.getDeltaMovement();
            attacker.attack(enemy);
            test.assertTrue(enemy.getHealth() < enemyHealth, "Native sword attack hit its primary target");
            test.assertTrue(bystander.getHealth() < bystanderHealth, "Native sword sweep hit its independent bystander");
            test.assertTrue(soldier.getHealth() == soldierHealth && soldier.getDeltaMovement().equals(soldierVelocity)
                            && soldier.getLastHurtByMob() == null,
                    "Friendly sweep leaves the soldier's health, velocity and retaliation unchanged");
            test.assertTrue(king.getHealth() == kingHealth && king.getDeltaMovement().equals(kingVelocity)
                            && king.getLastHurtByMob() == null,
                    "The same swing also skips the allied ruler");
            session.campaigns.endAlliance(attacker, secondRealm.name());
            test.assertTrue(king.hurtServer(level, level.damageSources().playerAttack(attacker), 5F),
                    "Ending the treaty immediately restores ordinary combat");
            test.succeed();
        });
    }

    @GameTest(structure = ARENA)
    public void offlineArrowAndTntDoNotHurtOrPushRealmMembers(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        if (session == null) throw test.assertionException("Kingdoms session is inactive");
        ServerPlayer owner = ruler(test, session, 3, 3);
        var friend = spawn(test, EntityTypes.VILLAGER, 7, 8);
        var outsider = spawn(test, EntityTypes.VILLAGER, 10, 8);
        session.kingdoms.recruit(owner.getUUID(), friend.getUUID());
        var arrow = EntityTypes.ARROW.create(level, EntitySpawnReason.COMMAND);
        if (arrow == null) throw test.assertionException("Could not create a native arrow");
        arrow.setOwner(owner);
        arrow.setBaseDamage(6D);
        Vec3 fuse = at(test, 8, 8);
        var tnt = new PrimedTnt(level, fuse.x, fuse.y, fuse.z, owner);
        tnt.setDeltaMovement(Vec3.ZERO);
        tnt.setFuse(1);
        level.getServer().getPlayerList().remove(owner);
        test.assertTrue(arrow.getOwner() == null && tnt.getOwner() == null, "Only the saved owner UUID remains");

        float friendHealth = friend.getHealth();
        Vec3 velocity = friend.getDeltaMovement();
        launch(test, arrow, friend);
        test.assertTrue(friend.getHealth() == friendHealth && friend.getDeltaMovement().equals(velocity)
                        && friend.getLastHurtByMob() == null,
                "An arrow whose shooter logged out cannot hurt, move, or anger a friend");

        float outsiderHealth = outsider.getHealth();
        test.assertTrue(level.addFreshEntity(tnt), "Native TNT entered the arena");
        level.tickNonPassenger(tnt);
        test.assertTrue(tnt.isRemoved() && outsider.getHealth() < outsiderHealth, "The same native blast hurts an outsider");
        test.assertTrue(friend.getHealth() == friendHealth && friend.getDeltaMovement().equals(velocity)
                        && friend.getLastHurtByMob() == null,
                "An attributable TNT blast cannot damage or push a friend after its owner logs out");
        test.succeed();
    }

    @GameTest(structure = ARENA)
    public void nativePotionsBlockAlliedHarmAndKeepBenefits(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        if (session == null) throw test.assertionException("Kingdoms session is inactive");
        ServerPlayer owner = ruler(test, session, 3, 3);
        var friend = spawn(test, EntityTypes.VILLAGER, 7, 8);
        var outsider = spawn(test, EntityTypes.VILLAGER, 8, 8);
        session.kingdoms.recruit(owner.getUUID(), friend.getUUID());
        throwPotion(test, owner, friend, Potions.SLOWNESS);
        test.assertTrue(outsider.hasEffect(MobEffects.SLOWNESS) && !friend.hasEffect(MobEffects.SLOWNESS),
                "A native splash applies the harmful effect only to the independent nearby entity");
        float friendHealth = friend.getHealth();
        float outsiderHealth = outsider.getHealth();
        throwPotion(test, owner, friend, Potions.HARMING);
        test.assertTrue(outsider.getHealth() < outsiderHealth && friend.getHealth() == friendHealth,
                "The same allied veto applies to instant indirect harm");
        throwPotion(test, owner, friend, Potions.SWIFTNESS);
        test.assertTrue(friend.hasEffect(MobEffects.SPEED), "An allied splash still applies a beneficial potion");
        test.succeed();
    }

    @GameTest(structure = ARENA)
    public void lingeringPotionRetainsItsLoggedOutThrower(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        if (session == null) throw test.assertionException("Kingdoms session is inactive");
        var owner = ruler(test, session, 3, 3);
        var friend = spawn(test, EntityTypes.VILLAGER, 7, 8);
        var outsider = spawn(test, EntityTypes.VILLAGER, 8, 8);
        session.kingdoms.recruit(owner.getUUID(), friend.getUUID());

        var lingering = EntityTypes.LINGERING_POTION.create(level, EntitySpawnReason.COMMAND);
        if (lingering == null) throw test.assertionException("Could not create a native lingering potion");
        var item = new ItemStack(Items.LINGERING_POTION);
        item.set(DataComponents.POTION_CONTENTS, new PotionContents(Potions.SLOWNESS));
        lingering.setItem(item);
        lingering.setOwner(owner);
        level.getServer().getPlayerList().remove(owner);
        test.assertTrue(lingering.getOwner() == null, "The thrower left before the potion landed");
        launch(test, lingering, friend);
        var cloud = level.getEntitiesOfClass(AreaEffectCloud.class, friend.getBoundingBox().inflate(3))
                .stream().findFirst().orElseThrow(() -> test.assertionException("The potion left its native lingering cloud"));
        test.runBeforeTestEnd(cloud::discard);
        for (int tick = 0; tick < 20; tick++) level.tickNonPassenger(cloud);
        test.assertTrue(outsider.hasEffect(MobEffects.SLOWNESS) && !friend.hasEffect(MobEffects.SLOWNESS),
                "The cloud spares the thrower's allies even when created after logout");
        test.succeed();
    }

    @GameTest(structure = ARENA)
    public void hostileRespawnPointRemembersItsTriggeringPlayer(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        if (session == null) throw test.assertionException("Kingdoms session is inactive");
        var owner = ruler(test, session, 8, 6);
        var friend = spawn(test, EntityTypes.VILLAGER, 7, 8);
        var outsider = spawn(test, EntityTypes.VILLAGER, 10, 8);
        session.kingdoms.recruit(owner.getUUID(), friend.getUUID());
        BlockPos anchor = test.absolutePos(new BlockPos(8, 1, 8));
        test.assertFalse(RespawnAnchorBlock.canSetSpawn(level, anchor), "Fixture anchor is in a dimension where it explodes");
        level.setBlockAndUpdate(anchor, Blocks.RESPAWN_ANCHOR.defaultBlockState().setValue(RespawnAnchorBlock.CHARGE, 1));
        float friendHealth = friend.getHealth();
        float outsiderHealth = outsider.getHealth();
        Vec3 velocity = friend.getDeltaMovement();
        var use = level.getBlockState(anchor).useWithoutItem(level, owner,
                new BlockHitResult(Vec3.atCenterOf(anchor), Direction.UP, anchor, false));
        test.assertTrue(use.consumesAction() && !level.getBlockState(anchor).is(Blocks.RESPAWN_ANCHOR),
                "The native empty-hand block interaction detonates the anchor");
        test.assertTrue(outsider.getHealth() < outsiderHealth, "The anchor blast damages an independent target");
        test.assertTrue(friend.getHealth() == friendHealth && friend.getDeltaMovement().equals(velocity),
                "The blast checks the triggering player's realm before damage or knockback");
        test.succeed();
    }

    private static ServerPlayer ruler(GameTestHelper test, Session session, int x, int z) {
        return ruler(test, session, test.makeMockServerPlayerInLevel(), x, z);
    }

    private static ServerPlayer connectedRuler(GameTestHelper test, Session session, int x, int z) {
        UUID id = UUID.randomUUID();
        var profile = new GameProfile(id, "Sweep" + id.toString().substring(0, 8));
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(session.server, test.getLevel(), profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        session.server.getPlayerList().placeNewPlayer(connection, player, cookie);
        return ruler(test, session, player, x, z);
    }

    private static ServerPlayer ruler(GameTestHelper test, Session session, ServerPlayer player, int x, int z) {
        player.setGameMode(GameType.SURVIVAL);
        player.snapTo(at(test, x, z));
        UUID id = player.getUUID();
        session.kingdoms.create(id, "Pact" + id.toString().substring(0, 8));
        test.runBeforeTestEnd(() -> {
            session.territories.removeRealm(id);
            if (session.kingdoms.hasRealm(id)) session.kingdoms.disband(id);
            if (!player.isRemoved()) session.server.getPlayerList().remove(player);
        });
        return player;
    }

    private static <T extends LivingEntity> T spawn(GameTestHelper test, EntityType<T> type, int x, int z) {
        T actor = type.create(test.getLevel(), EntitySpawnReason.COMMAND);
        if (actor == null) throw test.assertionException("Could not make a friendly-fire fixture entity");
        if (actor instanceof Mob mob) mob.setNoAi(true);
        actor.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
        actor.setHealth(actor.getMaxHealth());
        actor.snapTo(at(test, x, z));
        test.assertTrue(test.getLevel().addFreshEntity(actor), "Fixture entity entered the arena");
        test.runBeforeTestEnd(actor::discard);
        return actor;
    }

    private static void throwPotion(GameTestHelper test, ServerPlayer owner, LivingEntity directTarget, Holder<Potion> potion) {
        var throwable = EntityTypes.SPLASH_POTION.create(test.getLevel(), EntitySpawnReason.COMMAND);
        if (throwable == null) throw test.assertionException("Could not create a native splash potion");
        var item = new ItemStack(Items.SPLASH_POTION);
        item.set(DataComponents.POTION_CONTENTS, new PotionContents(potion));
        throwable.setItem(item);
        throwable.setOwner(owner);
        launch(test, throwable, directTarget);
    }

    private static void launch(GameTestHelper test, Projectile projectile, LivingEntity target) {
        var level = test.getLevel();
        Vec3 center = target.getBoundingBox().getCenter();
        Vec3 direction = at(test, 0, 1).subtract(at(test, 0, 0));
        projectile.snapTo(center.subtract(direction.scale(3)));
        projectile.shoot(direction.x, direction.y, direction.z, 1.6F, 0F);
        test.assertTrue(level.addFreshEntity(projectile), "Fixture projectile entered the arena");
        for (int tick = 0; tick < 5 && !projectile.isRemoved(); tick++) level.tickNonPassenger(projectile);
        test.assertTrue(projectile.isRemoved(), "Projectile reached the fixture's direct target");
    }

    private static Vec3 at(GameTestHelper test, int x, int z) {
        return Vec3.atBottomCenterOf(test.absolutePos(new BlockPos(x, 1, z)));
    }
}
