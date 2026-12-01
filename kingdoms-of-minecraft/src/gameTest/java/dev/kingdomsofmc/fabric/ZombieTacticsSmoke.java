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
import net.minecraft.world.entity.ai.attributes.Attributes;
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
    public void zombiePackSharesTargetsWithoutGateHitPoints(GameTestHelper test) {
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
        territories.found(level, realm, "ZombieTest" + realm.toString().substring(0, 6),
                "Gate", bounds, RealmStyle.DEFAULT);
        var group = new ArrayList<Zombie>();
        var placed = new ArrayList<GateService.Gate>();
        Runnable cleanup = () -> {
            group.forEach(Entity::discard);
            for (var gate : placed) {
                if (gates.inspect(owner, gate.id()).isPresent()) {
                    gates.remove(owner, gate.id());
                }
            }
            territories.removeRealm(realm);
            KingdomsMod.active(level.getServer()).kingdoms.disband(realm);
            level.getServer().getPlayerList().remove(owner);
        };
        for (int x = 1; x <= 15; x++) for (int z = 1; z <= 15; z++) test.setBlock(x, 0, z, Blocks.STONE);
        owner.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(GateKit.ITEM));
        var gate = gates.place(owner, ground, Direction.SOUTH);
        placed.add(gate);
        gates.setLockdown(owner, gate.id(), true);
        // This fixture investigates shared quarry, so remove the otherwise valid Vanilla player target.
        owner.setGameMode(GameType.SPECTATOR);
        var target = test.spawn(EntityTypes.VILLAGER, new BlockPos(8, 1, 5));
        target.setNoAi(true);
        target.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200);
        target.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        target.setHealth(200);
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
        boolean[] assisted = {false};
        test.onEachTick(() -> assisted[0] |= group.stream().skip(1).anyMatch(zombie -> zombie.isAlive() && zombie.getTarget() == target));
        test.runAtTickTime(130, () -> {
            try {
                test.assertTrue(gates.inspect(owner, gate.id()).isPresent(), "The closed gate stays registered");
                test.assertTrue(level.getBlockState(ground.above()).is(Blocks.DARK_OAK_PLANKS),
                        "The native pack cannot apply former HP damage to a physical gate");
                test.assertTrue(assisted[0], "At least one follower assists the first zombie during the closed-gate encounter");
                test.succeed();
            } finally {
                target.discard();
                cleanup.run();
            }
        });
    }
}
