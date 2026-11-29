package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.territory.Rank;
import dev.kingdomsofmc.fabric.territory.RealmStyle;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import dev.kingdomsofmc.fabric.territory.protection.TerritoryProtection;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

public final class TerritoryProtectionSmoke {
    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void physicalBorderMovementAndTeleport(GameTestHelper test) {
        var level = test.getLevel();
        var territories = KingdomsMod.territories(level.getServer());
        UUID owner = UUID.randomUUID();
        var outsider = test.makeMockServerPlayerInLevel();
        Vec3 outside = at(test, 6, 2, 6);
        Vec3 inside = at(test, 9, 2, 6);
        var claim = territories.found(level, owner, name(owner), "Border",
                bounds(test), RealmStyle.DEFAULT);
        try {
            outsider.snapTo(outside);
            outsider.move(MoverType.SELF, inside.subtract(outside));
            test.assertTrue(outsider.position().equals(outside), "Outsider cannot walk across the physical border");
            outsider.snapTo(outside.add(0, 25, 0));
            outsider.move(MoverType.SELF, inside.subtract(outside));
            test.assertTrue(outsider.position().x == outside.x, "Full-height border also stops flight");
            outsider.snapTo(outside.add(0, -4, 0));
            outsider.move(MoverType.SELF, inside.subtract(outside));
            test.assertTrue(outsider.position().x == outside.x, "Full-height border also stops tunnel entry");
            outsider.snapTo(outside);
            var transition = new TeleportTransition(level, inside, Vec3.ZERO, 0f, 0f,
                    TeleportTransition.DO_NOTHING);
            test.assertTrue(outsider.teleport(transition) == null && outsider.position().equals(outside),
                    "Native same-dimension teleport cannot enter a foreign territory");

            var horse = EntityTypes.HORSE.create(level, EntitySpawnReason.COMMAND);
            test.assertTrue(horse != null, "Mount was created");
            horse.snapTo(outside);
            test.assertTrue(outsider.startRiding(horse, true, false), "Test player mounted the horse");
            horse.move(MoverType.SELF, inside.subtract(outside));
            test.assertTrue(horse.position().equals(outside), "Mounted outsider cannot enter");
            outsider.stopRiding();
            territories.registerAnimal(owner, owner, horse);
            horse.move(MoverType.SELF, inside.subtract(outside));
            test.assertTrue(claim.bounds().contains(horse.blockPosition()), "Registered horse can enter");

            var zombie = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
            test.assertTrue(zombie != null, "Hostile mob was created");
            zombie.snapTo(outside);
            zombie.move(MoverType.SELF, inside.subtract(outside));
            test.assertTrue(zombie.position().equals(outside), "Hostile entity cannot cross by native movement");
            test.assertTrue(TerritoryProtection.denyNaturalSpawn(level, MobCategory.MONSTER, BlockPos.containing(inside)),
                    "Only natural hostile candidates in the protected area are filtered");
            test.assertTrue(!TerritoryProtection.denyNaturalSpawn(level, MobCategory.MONSTER, BlockPos.containing(outside))
                            && !TerritoryProtection.denyNaturalSpawn(level, MobCategory.CREATURE, BlockPos.containing(inside)),
                    "Outside and passive natural candidates remain eligible");

            var upper = TerritoryBounds.between(level.dimension().identifier(),
                    test.absolutePos(new BlockPos(8, 5, 12)), test.absolutePos(new BlockPos(12, 7, 15)), true);
            territories.claim(level, owner, owner, "Upper gallery", upper);
            Vec3 belowUpper = at(test, 7, 3, 13);
            outsider.snapTo(belowUpper);
            outsider.move(MoverType.SELF, new Vec3(2, 0, 0));
            test.assertTrue(outsider.getX() > belowUpper.x, "Optional height bounds leave the lower level open");
            Vec3 outsideUpper = at(test, 7, 6, 13);
            outsider.snapTo(outsideUpper);
            outsider.move(MoverType.SELF, new Vec3(2, 0, 0));
            test.assertTrue(outsider.position().equals(outsideUpper), "The configured upper floor is protected");

            horse.snapTo(belowUpper);
            outsider.snapTo(belowUpper);
            test.assertTrue(outsider.startRiding(horse, true, false), "The outsider mounts below the claim");
            horse.positionRider(outsider);
            Vec3 landing = new Vec3(belowUpper.x + 2, upper.minY() - 0.25D, belowUpper.z);
            Vec3 projectedRider = landing.add(outsider.position().subtract(horse.position()));
            test.assertTrue(!upper.contains(BlockPos.containing(landing))
                            && upper.contains(BlockPos.containing(projectedRider)),
                    "The hypothetical teleport lands the horse below the claim and places its rider in it");
            var mountedTeleport = new TeleportTransition(level, landing, Vec3.ZERO, 0f, 0f,
                    TeleportTransition.DO_NOTHING);
            test.assertTrue(horse.teleport(mountedTeleport) == null && horse.position().equals(belowUpper),
                    "A projected rider inside a protected height slice blocks the mounted teleport");
            outsider.stopRiding();

            territories.appoint(owner, owner, outsider.getUUID(), Rank.COPPER);
            outsider.snapTo(outside);
            outsider.move(MoverType.SELF, inside.subtract(outside));
            test.assertTrue(claim.bounds().contains(outsider.blockPosition()), "Authentic Copper member can pass");
            test.succeed();
        } finally {
            territories.removeRealm(owner);
            level.removePlayerImmediately(outsider, Entity.RemovalReason.DISCARDED);
        }
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void assetsRejectNativeUseDamageArrowsAndExplosion(GameTestHelper test) {
        var level = test.getLevel();
        var territories = KingdomsMod.territories(level.getServer());
        UUID owner = UUID.randomUUID();
        var outsider = test.makeMockServerPlayerInLevel();
        Vec3 outside = at(test, 7, 2, 6);
        BlockPos barrel = test.absolutePos(new BlockPos(8, 2, 6));
        territories.found(level, owner, name(owner), "Protection", bounds(test), RealmStyle.DEFAULT);
        try {
            outsider.snapTo(outside);
            level.setBlockAndUpdate(barrel, Blocks.BARREL.defaultBlockState());
            var hit = new BlockHitResult(Vec3.atCenterOf(barrel), Direction.WEST, barrel, false);
            var empty = outsider.gameMode.useItemOn(outsider, level, ItemStack.EMPTY, InteractionHand.MAIN_HAND, hit);
            test.assertTrue(empty == InteractionResult.FAIL, "Outsider cannot open the actual barrel menu");
            test.assertTrue(!outsider.gameMode.destroyBlock(barrel), "Native player breaking cannot remove an owned block");
            BlockPos support = test.absolutePos(new BlockPos(7, 2, 5));
            BlockPos placement = support.east();
            level.setBlockAndUpdate(support, Blocks.STONE.defaultBlockState());
            var place = new ItemStack(Items.OAK_PLANKS);
            outsider.setItemInHand(InteractionHand.MAIN_HAND, place);
            var face = new BlockHitResult(Vec3.atCenterOf(support), Direction.EAST, support, false);
            outsider.gameMode.useItemOn(outsider, level, place, InteractionHand.MAIN_HAND, face);
            test.assertTrue(level.getBlockState(placement).isAir(), "Placement through an outside block face is denied");

            var villager = test.spawn(EntityTypes.VILLAGER, new BlockPos(9, 2, 7));
            float health = villager.getHealth();
            test.assertTrue(!villager.hurtServer(level, villager.damageSources().playerAttack(outsider), 6F)
                    && villager.getHealth() == health, "Outsider cannot hurt a villager across the border");
            var arrow = EntityTypes.ARROW.create(level, EntitySpawnReason.COMMAND);
            test.assertTrue(arrow != null, "Arrow was created");
            arrow.snapTo(at(test, 7, 3, 8));
            arrow.setOwner(outsider);
            arrow.shoot(1, 0, 0, 4, 0);
            test.assertTrue(level.addFreshEntity(arrow), "Arrow was launched into the server level");
            level.tickNonPassenger(arrow);
            test.assertTrue(arrow.isRemoved(), "A live arrow is removed before it crosses a forbidden border");

            BlockPos wildernessBlock = test.absolutePos(new BlockPos(7, 2, 9));
            BlockPos protectedBlock = test.absolutePos(new BlockPos(8, 2, 9));
            level.setBlockAndUpdate(wildernessBlock, Blocks.DIRT.defaultBlockState());
            level.setBlockAndUpdate(protectedBlock, Blocks.DIRT.defaultBlockState());
            Vec3 blast = at(test, 7, 2, 9);
            level.explode(outsider, blast.x, blast.y + 0.5D, blast.z, 5F, Level.ExplosionInteraction.TNT);
            test.assertTrue(level.getBlockState(wildernessBlock).isAir(), "Explosion still affects wilderness blocks");
            test.assertTrue(level.getBlockState(protectedBlock).is(Blocks.DIRT),
                    "Same explosion cannot damage protected blocks");
            test.succeed();
        } finally {
            territories.removeRealm(owner);
            level.removePlayerImmediately(outsider, Entity.RemovalReason.DISCARDED);
        }
    }

    private static TerritoryBounds bounds(GameTestHelper test) {
        return TerritoryBounds.between(test.getLevel().dimension().identifier(),
                test.absolutePos(new BlockPos(8, 0, 4)), test.absolutePos(new BlockPos(12, 6, 11)), false);
    }

    private static Vec3 at(GameTestHelper test, int x, int y, int z) {
        return Vec3.atBottomCenterOf(test.absolutePos(new BlockPos(x, y, z)));
    }

    private static String name(UUID realm) {
        return "Border" + realm.toString().substring(0, 8);
    }
}
