package dev.kingdomsofmc.fabric.medieval.settlement;

import dev.kingdomsofmc.fabric.medieval.KingdomOptions;
import dev.kingdomsofmc.fabric.medieval.world.CityFortifications;
import dev.kingdomsofmc.fabric.medieval.world.CityLayout;
import dev.kingdomsofmc.fabric.medieval.world.RoyalCastle;
import dev.kingdomsofmc.fabric.territory.defense.BorderDefense.PostKind;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;

import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

public final class CityFormationSmoke {
    @GameTest
    public void modernFormationMatchesPhysicalPostsWhileLegacyKeysRemainStable(GameTestHelper test) {
        var center = new BlockPos(0, 75, 0);
        for (int width : new int[]{128, 256}) checkModernFormation(test, center, width);
        var old = new CityLayout(center, 256, KingdomOptions.Scale.SMALL);
        var oldOrders = new CityPopulation(old, List.of(Duty.KING, Duty.FARMER, Duty.GATE_GUARD, Duty.GOLEM)).orders();
        test.assertValueEqual(oldOrders.stream().map(CityPopulation.Order::key).toList(), List.of("0", "1", "2", "3"),
                "A pre-upgrade city keeps its persisted index-based founder keys");
        test.succeed();
    }

    private static void checkModernFormation(GameTestHelper test, BlockPos center, int width) {
        var options = KingdomOptions.defaults();
        var city = new CityLayout(center, width, KingdomOptions.Scale.SMALL, true);
        var target = new SettlementData.Formation(options.profile(KingdomOptions.Scale.SMALL).civilians(),
                options.modernGuardTarget(KingdomOptions.Scale.SMALL), options.modernGolemTarget(KingdomOptions.Scale.SMALL));
        var orders = List.copyOf(new CityPopulation(city, target, options).orders());
        test.assertValueEqual(orders.stream().filter(order -> order.duty().military()).count(), 80L,
                "One complete default city plans exactly eighty trained guards");
        test.assertValueEqual(orders.stream().filter(order -> order.duty() == Duty.GOLEM).count(), 8L,
                "One complete default city plans exactly eight golems");
        test.assertValueEqual(orders.stream().filter(CityPopulation.Order::mobile).count(), 1L,
                "Only the planned mobile golem uses a wider patrol");
        var streetPosts = IntStream.range(0, CityPopulation.INNER_GUARDS).mapToObj(slot -> city.innerPatrol(slot).getFirst()).toList();
        Map.of("wall", CityFortifications.wallPosts(city), "gate", CityFortifications.gatePosts(city),
                "royal", RoyalCastle.royalPosts(city), "inner", streetPosts, "quarter", city.quarterPosts(),
                "golem", city.golemPosts()).forEach((cohort, positions) -> {
                    var found = orders.stream().filter(order -> order.key().startsWith("v2." + cohort + "."))
                            .map(CityPopulation.Order::station).toList();
                    test.assertValueEqual(found, positions, "Founder target matches the physical position of " + cohort);
                });
        test.assertValueEqual(orders.stream().map(CityPopulation.Order::key).distinct().count(), (long) orders.size(),
                "Every founder has a distinct stable key");
        test.assertTrue(orders.stream().filter(order -> order.key().startsWith("v2.wall.")).allMatch(order ->
                order.postKind() == PostKind.WALL && order.duty().military() && !order.followTerrain()
                        && order.patrol().equals(List.of(order.station()))),
                "All twenty wall soldiers use authored deck positions and keep a persisted patrol marker");
        test.assertTrue(orders.stream().anyMatch(order -> order.postKind() == PostKind.WALL && order.duty() == Duty.CROSSBOWMAN),
                "The wall cohort includes actual crossbowmen");
        test.assertTrue(orders.stream().filter(order -> order.key().startsWith("v2.inner.")).allMatch(order ->
                order.postKind() == PostKind.SQUARE && order.patrol().equals(List.of(order.station()))),
                "Every inner soldier starts on the street and keeps a persisted patrol marker");
        for (CityLayout.Plot plot : city.professionSites()) {
            test.assertTrue(orders.stream().anyMatch(order -> order.duty().name().equals(plot.job().name())
                    && order.station().equals(plot.entrance(center.getY()))), "A native worker serves " + plot.job());
        }
        var expanded = List.copyOf(new CityPopulation(city, new SettlementData.Formation(60, 80, 8), options).orders());
        test.assertValueEqual(expanded.stream().filter(order -> order.duty().military()).map(CityPopulation.Order::key).toList(),
                orders.stream().filter(order -> order.duty().military()).map(CityPopulation.Order::key).toList(),
                "Different civilian counts cannot remap a soldier UUID");
    }
}
