package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.villager.ProfessionActions;
import dev.kingdomsofmc.fabric.wanderer.Wanderers;
import dev.kingdomsofmc.fabric.wanderer.Wanderers.Career;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;

/** Continues the real construction fixture with an actual permanent career and a native work shift. */
final class MiningCareerFixture {
    record Cycle(Villager worker, BlockPos station, BlockPos bed, int initialYield, int foodBefore, int weaponDamageBefore,
                 UUID owner, Session session) {
        void assertUnderground(GameTestHelper test) {
            test.assertTrue(worker.blockPosition().getY() <= station.getY() + 2 && Wanderers.hasWorkCargo(worker),
                    "The villager walks down and finishes one mine cycle at its actual workstation, current "
                            + worker.blockPosition() + ", station " + station);
            test.assertTrue(ProfessionActions.cue(worker) != null
                            && ProfessionActions.cue(worker).action() == ProfessionActions.Action.MINE,
                    "Real underground work publishes a mining pose");
        }

        void assertDeposited(GameTestHelper test) {
            var warehouse = session.warehouse;
            int yield = RealmProgression.unlocked(session.progression.level(owner)).stream()
                    .mapToInt(resource -> warehouse.count(owner, resource.output())).sum();
            test.assertTrue(yield > initialYield && !Wanderers.hasWorkCargo(worker),
                    "The miner physically brings the product back to shared stock at the entrance");
            test.assertTrue(warehouse.count(owner, Items.BREAD) < foodBefore
                            && warehouse.peekTool(owner, stack -> stack.is(Items.IRON_PICKAXE))
                            .getOrDefault(DataComponents.DAMAGE, 0) > weaponDamageBefore,
                    "The successful cycle spends supplied food and wears the actual warehouse pickaxe");
            test.assertTrue(worker.getMainHandItem().isEmpty(), "The profession's displayed tool does not create an item");
        }

        void startNight(GameTestHelper test) {
            long before = test.getLevel().getDefaultClockTime();
            test.runBeforeTestEnd(() -> test.setTime(before));
            test.setTime(13_000);
        }

        void assertAsleep(GameTestHelper test) {
            test.assertTrue(worker.isSleeping() && worker.getSleepingPos().filter(bed::equals).isPresent(),
                    "At night the miner climbs out and sleeps specifically in their assigned bed, current " + worker.blockPosition());
            test.assertTrue(Wanderers.hasWorkCargo(worker), "Night shift carries no additional ore into stock during sleep");
        }
    }

    private MiningCareerFixture() {}

    static Cycle begin(GameTestHelper test, Session session, ServerPlayer player, UUID owner, BlueprintConstruction.Worksite mine) {
        var level = test.getLevel();
        var worker = EntityTypes.VILLAGER.create(level, EntitySpawnReason.COMMAND);
        if (worker == null) throw test.assertionException("Creating a native villager for the mine failed");
        BlockPos start = mine.entrance().pos().south(2);
        for (int z = 0; z <= 5; z++) {
            for (int x = -2; x <= 2; x++) {
                BlockPos ground = mine.entrance().pos().offset(x, -1, z);
                if (level.getBlockState(ground).isAir()) level.setBlockAndUpdate(ground, Blocks.STONE.defaultBlockState());
            }
        }
        worker.snapTo(Vec3.atBottomCenterOf(start));
        test.assertTrue(level.addFreshEntity(worker), "The original miner becomes a native world entity");
        test.runBeforeTestEnd(() -> {
            session.settlements.onReleased(worker);
            session.wanderers.onUnload(worker);
            session.roster.remove(worker.getUUID());
            worker.discard();
        });
        TestManagement.recruit(player, worker);
        session.wanderers.receiveDirectCivilian(worker);
        player.snapTo(Vec3.atBottomCenterOf(start.south()));
        var head = start.offset(3, 0, 3);
        for (BlockPos support : List.of(head, head.south(), head.east())) {
            level.setBlockAndUpdate(support.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(support.above(3), Blocks.STONE.defaultBlockState());
        }
        var bed = Blocks.BED.red().defaultBlockState().setValue(BedBlock.FACING, Direction.NORTH);
        level.setBlockAndUpdate(head, bed.setValue(BedBlock.PART, BedPart.HEAD));
        level.setBlockAndUpdate(head.south(), bed.setValue(BedBlock.PART, BedPart.FOOT));
        session.settlements.designateHome(player, worker, head);
        session.actions.changeCareer(player, worker, Career.MINER);
        var warehouse = session.warehouse;
        test.assertTrue(warehouse.deposit(owner, List.of(new ItemStack(Items.IRON_PICKAXE), new ItemStack(Items.BREAD, 4))),
                "The worker starts with real food and a real shared pickaxe");
        int initialYield = RealmProgression.unlocked(session.progression.level(owner)).stream()
                .mapToInt(resource -> warehouse.count(owner, resource.output())).sum();
        return new Cycle(worker, mine.station().pos(), head, initialYield, warehouse.count(owner, Items.BREAD), 0, owner, session);
    }
}
