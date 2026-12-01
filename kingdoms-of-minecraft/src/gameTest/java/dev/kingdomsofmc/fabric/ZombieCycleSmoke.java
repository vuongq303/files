package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.castle.Castles;
import dev.kingdomsofmc.fabric.territory.RealmStyle;
import dev.kingdomsofmc.fabric.territory.TerritoryBounds;
import dev.kingdomsofmc.fabric.territory.gate.GateService;
import dev.kingdomsofmc.fabric.territory.protection.TerritoryProtection;
import dev.kingdomsofmc.fabric.undead.ZombieCycle;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public final class ZombieCycleSmoke {
    private static final List<EntityType<? extends Mob>> ZOMBIES = List.of(EntityTypes.ZOMBIE, EntityTypes.HUSK,
            EntityTypes.DROWNED, EntityTypes.ZOMBIE_VILLAGER, EntityTypes.ZOMBIFIED_PIGLIN, EntityTypes.GIANT,
            EntityTypes.ZOMBIE_HORSE, EntityTypes.ZOMBIE_NAUTILUS, EntityTypes.CAMEL_HUSK);

    @GameTest(environment = "kingdoms_game_test:overworld_zombie_day")
    public void daylightRejectsNewZombieSpawns(GameTestHelper test) {
        var level = test.getLevel();
        for (var type : ZOMBIES) {
            for (var reason : EntitySpawnReason.values()) {
                var existing = reason == EntitySpawnReason.LOAD || reason == EntitySpawnReason.DIMENSION_TRAVEL;
                test.assertTrue((type.create(level, reason) != null) == existing, type + " creation at noon for " + reason);
            }
        }
        var pos = test.absolutePos(new BlockPos(1, 1, 1));
        for (var reason : List.of(EntitySpawnReason.NATURAL, EntitySpawnReason.REINFORCEMENT, EntitySpawnReason.SPAWNER)) {
            test.assertFalse(SpawnPlacements.checkSpawnRules(EntityTypes.ZOMBIE, level, reason, pos, level.getRandom()),
                    "Daytime placement is rejected for " + reason);
        }
        test.assertTrue(EntityTypes.SKELETON.create(level, EntitySpawnReason.COMMAND) != null,
                "Skeleton creation is unchanged");
        test.succeed();
    }

    @GameTest(environment = "kingdoms_game_test:overworld_night")
    public void zombieFamilyCanSpawnAtNight(GameTestHelper test) {
        var level = test.getLevel();
        for (var type : ZOMBIES) {
            for (var reason : List.of(EntitySpawnReason.COMMAND, EntitySpawnReason.SPAWNER,
                    EntitySpawnReason.CONVERSION, EntitySpawnReason.STRUCTURE)) {
                test.assertTrue(type.create(level, reason) != null, type + " creation at night for " + reason);
            }
        }
        test.succeed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", environment = "kingdoms_game_test:overworld_zombie_day")
    public void sunlightKillsZombiesInAnIntactFortressOnFirstTick(GameTestHelper test) {
        var level = test.getLevel();
        var session = KingdomsMod.active(level.getServer());
        if (session == null) throw test.assertionException("Kingdoms session is inactive");
        var owner = test.makeMockServerPlayerInLevel();
        var outsider = test.makeMockServerPlayerInLevel();
        var ownerId = owner.getUUID();
        owner.snapTo(Vec3.atBottomCenterOf(test.absolutePos(new BlockPos(5, 1, 5))));
        outsider.snapTo(Vec3.atBottomCenterOf(test.absolutePos(new BlockPos(5, 1, 9))));
        for (int x = 1; x <= 11; x++) {
            for (int z = 1; z <= 11; z++) test.setBlock(x, 0, z, Blocks.STONE);
        }
        for (int x = 4; x <= 6; x++) test.setBlock(x, 1, 8, Blocks.OAK_FENCE_GATE);
        test.setBlock(8, 4, 4, Blocks.STONE);
        var bounds = TerritoryBounds.between(level.dimension().identifier(), test.absolutePos(new BlockPos(1, 1, 1)),
                test.absolutePos(new BlockPos(10, 1, 8)), false);
        var territory = session.territories.found(level, ownerId, "Sun" + ownerId.toString().substring(0, 6),
                "Sunward", bounds, RealmStyle.DEFAULT);
        var gate = session.gates.register(owner, "Sun gate", test.absolutePos(new BlockPos(4, 1, 8)),
                test.absolutePos(new BlockPos(6, 1, 8)));

        test.startSequence().thenIdle(2).thenExecute(() -> {
            try {
                test.assertTrue(session.gates.historicallyGated(level, territory), "The physical gate belongs to the test fortress");
                var exposed = test.absolutePos(new BlockPos(4, 1, 4));
                for (var type : ZOMBIES) {
                    var mob = spawnLoaded(test, type, exposed);
                    test.assertTrue(mob.hasEffect(MobEffects.FIRE_RESISTANCE), "Zombie has the Fire Resistance effect before its tick");
                    test.assertTrue(TerritoryProtection.mayAttackEntity(level, outsider, mob), "A physical gate does not block combat inside");
                    test.assertTrue(TerritoryProtection.mayDamage(level, mob, level.damageSources().genericKill()),
                            "Environmental death still applies inside the fortress");
                    level.tickNonPassenger(mob);
                    test.assertFalse(mob.isAlive(), type + " died on its first direct-sunlight server tick");
                    mob.discard();
                }
                var sheltered = spawnLoaded(test, EntityTypes.ZOMBIE, test.absolutePos(new BlockPos(8, 1, 4)));
                level.tickNonPassenger(sheltered);
                test.assertTrue(sheltered.isAlive(), "A solid roof shelters the zombie during the day");
                sheltered.discard();
            } finally {
                session.gates.remove(owner, gate.id());
                session.territories.abandon(ownerId, territory.id());
                session.kingdoms.disband(ownerId);
                owner.discard();
                outsider.discard();
            }
        }).thenSucceed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena", environment = "kingdoms_game_test:overworld_zombie_transition",
            maxTicks = 100)
    public void daytimeCastleRetainsItsNightGarrison(GameTestHelper test) {
        var level = test.getLevel();
        var origin = test.absolutePos(new BlockPos(1, 1, 1));
        for (int x = 1; x <= 15; x++) {
            for (int z = 1; z <= 15; z++) test.setBlock(x, 0, z, Blocks.STONE);
        }
        var courtyard = Castles.place(level, origin);
        var area = new AABB(courtyard).inflate(12);
        test.assertValueEqual(level.getEntitiesOfClass(Marker.class, area, ZombieCycle::pendingCastleGuard).size(),
                3, "The daytime castle retains three deferred zombie guards");
        test.assertValueEqual(castleGuards(test, area).stream().filter(mob -> mob.getType() == EntityTypes.SKELETON).count(),
                2L, "Skeleton guards appear in the daytime castle");
        test.assertFalse(castleGuards(test, area).stream().anyMatch(mob -> mob.getType() == EntityTypes.ZOMBIE),
                "No new zombie guard appears before night");

        test.setTime(18_000L);
        test.startSequence().thenWaitUntil(() -> {
            test.assertValueEqual(castleGuards(test, area).stream().filter(mob -> mob.getType() == EntityTypes.ZOMBIE).count(),
                    3L, "The original three real zombie guards appear at night");
            test.assertTrue(level.getEntitiesOfClass(Marker.class, area, ZombieCycle::pendingCastleGuard).isEmpty(),
                    "The successful spawns consumed their markers");
        }).thenExecute(() -> castleGuards(test, area).forEach(LivingEntity::discard)).thenSucceed();
    }

    private static List<LivingEntity> castleGuards(GameTestHelper test, AABB area) {
        return test.getLevel().getEntitiesOfClass(LivingEntity.class, area, mob -> mob.entityTags().contains(Castles.GUARD_TAG));
    }

    private static Mob spawnLoaded(GameTestHelper test, EntityType<? extends Mob> type, BlockPos at) {
        var level = test.getLevel();
        var mob = type.create(level, EntitySpawnReason.LOAD);
        if (mob == null) throw test.assertionException("Could not restore " + type);
        mob.setNoAi(true);
        mob.setNoGravity(true);
        mob.snapTo(Vec3.atBottomCenterOf(at));
        test.assertTrue(level.addFreshEntity(mob), "Restored actor enters the live level");
        var helmet = new ItemStack(Items.NETHERITE_HELMET);
        var protection = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.FIRE_PROTECTION);
        helmet.enchant(protection, 4);
        mob.setItemSlot(EquipmentSlot.HEAD, helmet);
        mob.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 600));
        return mob;
    }
}
