package dev.kingdomsofmc.fabric.villager.mixin;

import com.google.common.collect.ImmutableList;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.datafixers.util.Pair;
import dev.kingdomsofmc.fabric.medieval.settlement.CivilianSchedule;
import dev.kingdomsofmc.fabric.villager.ProfessionWorkAtPoi;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.ai.behavior.BehaviorControl;
import net.minecraft.world.entity.ai.behavior.GiveGiftToHero;
import net.minecraft.world.entity.ai.behavior.GoToPotentialJobSite;
import net.minecraft.world.entity.ai.behavior.HarvestFarmland;
import net.minecraft.world.entity.ai.behavior.MoveToTargetSink;
import net.minecraft.world.entity.ai.behavior.RunOne;
import net.minecraft.world.entity.ai.behavior.UseBonemeal;
import net.minecraft.world.entity.ai.behavior.VillagerGoalPackages;
import net.minecraft.world.entity.ai.behavior.WorkAtComposter;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/** Keep vanilla POI, path execution, doors, trading and work without starting competing strolls. */
@Mixin(VillagerGoalPackages.class)
abstract class VillagerRouteGoalsMixin {
    @Unique private static final int KINGDOMS_ROUTE_TIMEOUT = 10 * 60 * 20;

    @ModifyReturnValue(method = "getCorePackage", at = @At("RETURN"))
    private static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super Villager>>> kingdoms$core(
            ImmutableList<Pair<Integer, ? extends BehaviorControl<? super Villager>>> original) {
        // Go to wanted items, yield another villager's workstation, and acquire HOME.
        // The schedule owns bed reservations and decides when to approach a job site.
        return kingdoms$without(original, 12, 15, 16).stream()
                .filter(pair -> !(pair.getSecond() instanceof GoToPotentialJobSite))
                // Commutes can outlast the vanilla 150–250 tick behavior. Navigation
                // still stops when it reaches the destination or fails to make progress.
                .<Pair<Integer, ? extends BehaviorControl<? super Villager>>>map(pair ->
                        pair.getSecond() instanceof MoveToTargetSink
                                ? Pair.of(pair.getFirst(), new MoveToTargetSink(KINGDOMS_ROUTE_TIMEOUT, KINGDOMS_ROUTE_TIMEOUT))
                                : pair)
                .collect(ImmutableList.toImmutableList());
    }

    @ModifyReturnValue(method = "getWorkPackage", at = @At("RETURN"))
    private static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super Villager>>> kingdoms$work(
            ImmutableList<Pair<Integer, ? extends BehaviorControl<? super Villager>>> original,
            Holder<VillagerProfession> profession, float speed) {
        boolean farmer = profession.is(VillagerProfession.FARMER);
        BehaviorControl<? super Villager> work = farmer
                ? new WorkAtComposter() : new ProfessionWorkAtPoi();
        // The vanilla RunOne combines work and random site strolling. Its remaining children do actual work.
        var duties = CivilianSchedule.nativeWork(new RunOne<Villager>(List.of(Pair.of(work, 7),
                Pair.of(new HarvestFarmland(), farmer ? 2 : 5), Pair.of(new UseBonemeal(), farmer ? 4 : 7))));
        return ImmutableList.<Pair<Integer, ? extends BehaviorControl<? super Villager>>>builder()
                .addAll(kingdoms$without(original, 1, 4, 5, 6))
                .add(Pair.of(5, duties)).build();
    }

    @ModifyReturnValue(method = "getIdlePackage", at = @At("RETURN"))
    private static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super Villager>>> kingdoms$idle(
            ImmutableList<Pair<Integer, ? extends BehaviorControl<? super Villager>>> original) {
        return kingdoms$without(original, 0, 7).stream()
                .filter(pair -> !(pair.getSecond() instanceof GiveGiftToHero))
                .collect(ImmutableList.toImmutableList());
    }

    @ModifyReturnValue(method = "getPlayPackage", at = @At("RETURN"))
    private static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super Villager>>> kingdoms$play(
            ImmutableList<Pair<Integer, ? extends BehaviorControl<? super Villager>>> original) {
        return kingdoms$without(original, 2, 3, 4);
    }

    @ModifyReturnValue(method = "getRestPackage", at = @At("RETURN"))
    private static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super Villager>>> kingdoms$rest(
            ImmutableList<Pair<Integer, ? extends BehaviorControl<? super Villager>>> original) {
        return kingdoms$without(original, 0, 3, 5);
    }

    @ModifyReturnValue(method = "getMeetPackage", at = @At("RETURN"))
    private static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super Villager>>> kingdoms$meet(
            ImmutableList<Pair<Integer, ? extends BehaviorControl<? super Villager>>> original) {
        // Bell-area strolling, a standalone walk to the bell, and the vanilla activity clock.
        return kingdoms$without(original, 0, 3, 7).stream()
                .filter(pair -> !(pair.getSecond() instanceof GiveGiftToHero))
                .collect(ImmutableList.toImmutableList());
    }

    @ModifyReturnValue(method = "getPanicPackage", at = @At("RETURN"))
    private static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super Villager>>> kingdoms$panic(
            ImmutableList<Pair<Integer, ? extends BehaviorControl<? super Villager>>> original) {
        return kingdoms$without(original, 1, 2, 3);
    }

    @ModifyReturnValue(method = "getPreRaidPackage", at = @At("RETURN"))
    private static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super Villager>>> kingdoms$preRaid(
            ImmutableList<Pair<Integer, ? extends BehaviorControl<? super Villager>>> original) {
        return kingdoms$without(original, 1, 2);
    }

    @ModifyReturnValue(method = "getRaidPackage", at = @At("RETURN"))
    private static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super Villager>>> kingdoms$raid(
            ImmutableList<Pair<Integer, ? extends BehaviorControl<? super Villager>>> original) {
        return kingdoms$without(original, 0, 2);
    }

    @ModifyReturnValue(method = "getHidePackage", at = @At("RETURN"))
    private static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super Villager>>> kingdoms$hide(
            ImmutableList<Pair<Integer, ? extends BehaviorControl<? super Villager>>> original) {
        return kingdoms$without(original, 1);
    }

    @Unique
    private static ImmutableList<Pair<Integer, ? extends BehaviorControl<? super Villager>>> kingdoms$without(
            ImmutableList<Pair<Integer, ? extends BehaviorControl<? super Villager>>> original, int... suppressed) {
        var remaining = ImmutableList.<Pair<Integer, ? extends BehaviorControl<? super Villager>>>builder();
        for (int index = 0; index < original.size(); index++) {
            boolean keep = true;
            for (int removed : suppressed) {
                if (index == removed) {
                    keep = false;
                    break;
                }
            }
            if (keep) remaining.add(original.get(index));
        }
        return remaining.build();
    }
}
