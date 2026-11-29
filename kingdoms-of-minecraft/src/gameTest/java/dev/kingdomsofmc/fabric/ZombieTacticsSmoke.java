package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.territory.RealmStyle;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import dev.kingdomsofmc.fabric.territory.gate.GateKit;
import dev.kingdomsofmc.fabric.territory.gate.GateService;
import dev.kingdomsofmc.fabric.undead.ZombieTactics;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

public final class ZombieTacticsSmoke {
    @GameTest(environment = "kingdoms_game_test:overworld_night")
    public void configuredNightPacksUseZombieTypeOnly(GameTestHelper test) {
        var level = test.getLevel();
        var settings = Settings.current().zombieTactics();
        int expected = settings.nightSpawnMultiplier() == 0 ? 0
                : (int) Math.clamp(Math.round(4 * settings.nightSpawnMultiplier()), 1, 16);
        test.assertValueEqual(ZombieTactics.nightPackSize(level, EntityTypes.ZOMBIE, 4), expected,
                "Ordinary natural nighttime pack and cluster size use the configured scale");
        test.assertValueEqual(ZombieTactics.nightPackSize(level, EntityTypes.SKELETON, 4), 4,
                "Skeleton pack size is unchanged");
        test.assertValueEqual(ZombieTactics.nightPackSize(level, EntityTypes.HUSK, 4), 4,
                "Other zombie family spawn pack sizes are unchanged");
        test.succeed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", environment = "kingdoms_game_test:overworld_night",
            maxTicks = 170)
    public void zombiePackAssistsAndBreaksPartsOnSeparateLanes(GameTestHelper test) {
        var level = test.getLevel();
        var gates = GateService.active(level);
        var territories = KingdomsMod.territories(level.getServer());
        var owner = test.makeMockServerPlayerInLevel();
        owner.setGameMode(GameType.SURVIVAL);
        owner.snapTo(Vec3.atBottomCenterOf(test.absolutePos(new BlockPos(8, 1, 4))));
        var ground = test.absolutePos(new BlockPos(8, 0, 9));
        var realm = owner.getUUID();
        var bounds = TerritoryBounds.between(level.dimension().identifier(), ground.offset(-7, 0, -8),
                ground.offset(7, 0, 0), false);
        var claimant = territories.found(level, realm, "ZombieTest" + realm.toString().substring(0, 6),
                "Gate", bounds, RealmStyle.DEFAULT);
        var group = new ArrayList<Zombie>();
        var placed = new ArrayList<GateService.Gate>();
        Runnable cleanup = () -> {
            group.forEach(Entity::discard);
            for (var gate : placed) {
                if (gates.inspect(owner, gate.id()).filter(current -> current.health() > 0).isPresent()) {
                    gates.remove(owner, gate.id());
                }
            }
            territories.removeRealm(realm);
            level.removePlayerImmediately(owner, Entity.RemovalReason.DISCARDED);
        };
        for (int x = 1; x <= 15; x++) for (int z = 1; z <= 15; z++) test.setBlock(x, 0, z, Blocks.STONE);
        owner.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(GateKit.ITEM));
        var gate = gates.place(owner, ground, Direction.SOUTH);
        placed.add(gate);
        gates.setLockdown(owner, gate.id(), true);
        var target = test.spawn(EntityTypes.VILLAGER, new BlockPos(8, 1, 5));
        target.setNoAi(true);
        for (int x = 1; x <= 15; x++) {
            if (x >= 5 && x <= 11) continue;
            for (int y = 1; y <= 4; y++) test.setBlock(x, y, 9, Blocks.STONE);
        }
        for (int x : List.of(5, 8, 11)) {
            var zombie = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
            if (zombie == null) throw test.assertionException("Ordinary night zombie was rejected");
            zombie.setBaby(false);
            zombie.snapTo(Vec3.atBottomCenterOf(test.absolutePos(new BlockPos(x, 1, 11))));
            test.assertTrue(level.addFreshEntity(zombie), "Zombie joins with native AI");
            group.add(zombie);
        }
        var first = group.getFirst();
        first.setTarget(target);
        var behindStone = ground.offset(-3, 2, 1);
        level.setBlockAndUpdate(behindStone, Blocks.STONE.defaultBlockState());
        test.assertFalse(gates.damageFromZombie(first, gate.id(), ground.offset(-3, 2, 0)),
                "A zombie cannot apply a gate hit through a solid obstruction");
        level.removeBlock(behindStone, false);
        var objective = gates.zombieGate(first, null);
        test.assertTrue(objective.isPresent() && objective.get().id().equals(gate.id()), "The real closed gate is found by the lead zombie");
        test.assertTrue(gates.reachableZombiePart(first, objective.get()).isPresent(), "A physical component is within reach once the stone is gone");

        test.runAtTickTime(130, () -> {
            try {
                var current = gates.inspect(owner, gate.id());
                test.assertTrue(current.isPresent(), "The placed gate remains enlisted during the attack");
                test.assertTrue(current.get().health() <= 420,
                        "The native pack applied repeated hits to the same shared gate health (HP " + current.get().health() + ")");
                test.assertTrue(group.stream().skip(1).anyMatch(zombie -> zombie.getTarget() == target),
                        "At least one follower assisted the first zombie's target");
                long lanes = group.stream().filter(zombie -> zombie.blockPosition().getZ() <= ground.getZ() + 2)
                        .map(zombie -> zombie.blockPosition().getX()).distinct().count();
                test.assertTrue(lanes >= 2, "At least two zombies approached distinct positions along the gate");
                test.assertTrue(gates.ward(level, claimant) == GateService.Ward.SEALED,
                        "Damaging a living gate preserves its existing ward");
                test.succeed();
            } finally {
                target.discard();
                cleanup.run();
            }
        });
    }
}
