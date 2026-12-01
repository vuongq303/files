package dev.kingdomsofmc.fabric.villager;

import dev.kingdomsofmc.fabric.KingdomsMod;
import dev.kingdomsofmc.fabric.villager.ProfessionActions.Action;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.behavior.WorkAtPoi;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Native workstation work plus a bounded fishing cycle at a loaded water source. */
public final class ProfessionWorkAtPoi extends WorkAtPoi {
    private static final int CAST_TICKS = 42;
    private static final int WATER_RADIUS = 7;
    private BlockPos cast;
    private long reelAt;

    @Override
    protected void start(ServerLevel level, Villager worker, long now) {
        boolean restock = worker.shouldRestock(level);
        super.start(level, worker, now);
        var job = worker.getVillagerData().profession();
        if (job.is(VillagerProfession.FISHERMAN)) {
            cast = fishingWater(level, worker);
            if (cast != null) {
                reelAt = now + CAST_TICKS;
                look(worker, cast);
                ProfessionActions.play(worker, Action.CAST_ROD, CAST_TICKS);
            }
        } else if (restock) {
            boolean smith = job.is(VillagerProfession.ARMORER) || job.is(VillagerProfession.TOOLSMITH)
                    || job.is(VillagerProfession.WEAPONSMITH);
            ProfessionActions.play(worker, smith ? Action.SMITH : Action.WORK, 20);
        }
    }

    @Override
    protected void tick(ServerLevel level, Villager worker, long now) {
        if (cast == null) return;
        look(worker, cast);
        if (now < reelAt) return;
        var fish = new ItemStack(Items.COD);
        if (usableWater(level, worker, cast) && worker.getInventory().canAddItem(fish)) {
            worker.getInventory().addItem(fish);
            ProfessionActions.play(worker, Action.REEL_ROD, 18);
        } else {
            ProfessionActions.stop(worker);
        }
        cast = null;
    }

    @Override
    protected void stop(ServerLevel level, Villager worker, long now) {
        if (cast != null) {
            cast = null;
            ProfessionActions.stop(worker);
        }
    }

    private static void look(Villager worker, BlockPos water) {
        var center = Vec3.atCenterOf(water.above());
        worker.getLookControl().setLookAt(center.x, center.y, center.z);
    }

    private static BlockPos fishingWater(ServerLevel level, Villager worker) {
        for (BlockPos column : BlockPos.spiralAround(worker.blockPosition(), WATER_RADIUS, Direction.EAST, Direction.SOUTH)) {
            for (int offset = -1; offset <= 1; offset++) {
                BlockPos water = column.above(offset);
                if (usableWater(level, worker, water)) return water.immutable();
            }
        }
        return null;
    }

    private static boolean usableWater(ServerLevel level, Villager worker, BlockPos water) {
        var chunk = ChunkPos.containing(water);
        if (level.getChunkSource().getChunkNow(chunk.x(), chunk.z()) == null
                || !level.getBlockState(water).is(Blocks.WATER)
                || !level.getFluidState(water).isSource()
                || !level.getBlockState(water.above()).isAir()) return false;
        var territories = KingdomsMod.territories(level.getServer());
        if (territories != null) {
            var realm = territories.realmOf(worker);
            var waterRealm = territories.at(level, water);
            if (waterRealm.isPresent() && realm.filter(waterRealm.orElseThrow().realmId()::equals).isEmpty()) return false;
        }
        var hit = level.clip(new ClipContext(worker.getEyePosition(), Vec3.atCenterOf(water),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, worker));
        return hit.getType() == HitResult.Type.MISS;
    }
}
