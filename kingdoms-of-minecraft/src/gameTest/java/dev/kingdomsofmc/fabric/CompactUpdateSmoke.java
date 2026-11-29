package dev.kingdomsofmc.fabric;

import com.google.gson.JsonObject;
import dev.kingdomsofmc.fabric.medieval.KingdomOptions;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;

public final class CompactUpdateSmoke {
    @GameTest
    public void oldDefaultWidthsUpgradeWithoutDiscardingCustomProfiles(GameTestHelper test) {
        var world = new JsonObject();
        var profiles = new JsonObject();
        world.addProperty("citySpacingChunks", 28);
        world.add("profiles", profiles);
        for (var scale : KingdomOptions.Scale.values()) {
            var profile = new JsonObject();
            profile.addProperty("width", 256);
            profile.addProperty("civilians", 55);
            profiles.add(scale.name().toLowerCase(Locale.ROOT), profile);
        }
        for (var profile : Settings.profiles(world).values()) {
            test.assertValueEqual(profile.width(), 128, "Stock 2.5.1 automatic widths adopt the compact plan");
            test.assertValueEqual(profile.civilians(), 55, "The saved population option is preserved");
        }
        profiles.getAsJsonObject("large").addProperty("width", 288);
        var custom = Settings.profiles(world);
        test.assertValueEqual(custom.get(KingdomOptions.Scale.LARGE).width(), 288, "A customized profile keeps its width");
        test.assertValueEqual(custom.get(KingdomOptions.Scale.SMALL).width(), 256, "Other explicit widths remain readable");
        test.succeed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", environment = "kingdoms_game_test:overworld_night")
    public void symmetricCombatContactStillSeparatesBothActors(GameTestHelper test) {
        var level = test.getLevel();
        var soldier = EntityTypes.VILLAGER.create(level, EntitySpawnReason.COMMAND);
        var zombie = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
        if (soldier == null || zombie == null) throw test.assertionException("Expected native living actors");
        var position = Vec3.atBottomCenterOf(test.absolutePos(new BlockPos(5, 1, 5)));
        soldier.snapTo(position);
        zombie.snapTo(position.add(0.45, 0, 0));
        test.assertTrue(level.addFreshEntity(soldier) && level.addFreshEntity(zombie), "Both combat actors join the world");
        test.runBeforeTestEnd(() -> {
            soldier.discard();
            zombie.discard();
        });
        LivingEntity first = soldier.getId() < zombie.getId() ? soldier : zombie;
        LivingEntity second = first == soldier ? zombie : soldier;
        test.startSequence().thenWaitUntil(() -> test.assertTrue(level.isPositionEntityTicking(first.blockPosition()),
                "The lower-id combat actor must tick before coalescing contacts")).thenExecute(() -> {
            soldier.snapTo(position);
            zombie.snapTo(position.add(0.45, 0, 0));
            soldier.setAggressive(true);
            soldier.setDeltaMovement(Vec3.ZERO);
            zombie.setDeltaMovement(Vec3.ZERO);
            push(first, second);
            test.assertTrue(soldier.getDeltaMovement().x < 0 && zombie.getDeltaMovement().x > 0,
                    "The native contact separates both combat actors");
            Vec3 soldierVelocity = soldier.getDeltaMovement();
            Vec3 zombieVelocity = zombie.getDeltaMovement();
            push(second, first);
            test.assertValueEqual(soldier.getDeltaMovement(), soldierVelocity, "The mirrored combat impulse is not applied twice");
            test.assertValueEqual(zombie.getDeltaMovement(), zombieVelocity, "Both entities retain their first impulse");
            soldier.setAggressive(false);
            push(second, first);
            test.assertTrue(!soldier.getDeltaMovement().equals(soldierVelocity), "Ordinary contacts retain native behavior");
        }).thenSucceed();
    }

    private static void push(LivingEntity actor, Entity other) {
        try {
            var push = LivingEntity.class.getDeclaredMethod("doPush", Entity.class);
            push.setAccessible(true);
            push.invoke(actor, other);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot invoke native entity contact", failure);
        }
    }
}
