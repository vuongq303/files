package dev.kingdomsofmc.fabric.medieval.world;

import dev.kingdomsofmc.fabric.medieval.KingdomOptions;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;

import java.util.HashSet;

public final class RoyalCityLayoutSmoke {
    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void compactPlanHasEveryJobAndSeparateGarrisons(GameTestHelper helper) {
        BlockPos center = new BlockPos(-448, 67, 544);
        for (var scale : KingdomOptions.Scale.values()) {
            var defaults = KingdomOptions.defaultNewProfile(scale);
            helper.assertTrue(defaults.width() == 128 && defaults.guards() == 80 && defaults.golems() == 8,
                    "Every default profile creates a 128-wide city with 80 soldiers and eight golems");
        }
        for (int width : new int[]{128, 224, 256, 288}) {
            var city = new CityLayout(center, width, KingdomOptions.Scale.MEDIUM, true);
            helper.assertTrue(city.modern() && city.width() == width && city.gates().size() == 1,
                    "A compact city has its configured width and one principal gate");
            helper.assertTrue(city.compact() == (width == 128), "Only the new 128-wide footprint uses compact lots");
            helper.assertTrue(city.professionSites().size() == CityLayout.Job.values().length - 1,
                    "Every occupation has its own primary workplace");
            var assignments = new HashSet<BlockPos>();
            for (var plot : city.professionSites()) {
                var station = plot.workstation(center.getY());
                helper.assertTrue(assignments.add(station) && city.contains(station.getX(), station.getZ(), 0),
                        "Specialized workplaces are distinct and within the city");
            }
            helper.assertTrue(new HashSet<>(CityFortifications.wallPosts(city)).size() == 20
                            && new HashSet<>(CityFortifications.gatePosts(city)).size() == 8
                            && new HashSet<>(RoyalCastle.royalPosts(city)).size() == 12
                            && new HashSet<>(city.innerPosts()).size() == 20
                            && new HashSet<>(city.quarterPosts()).size() == 20
                            && new HashSet<>(city.golemPosts()).size() == 8,
                    "Each military cohort and the golems have distinct duty posts");
            helper.assertTrue(CityFortifications.wallPosts(city).stream().allMatch(post -> post.getY() > center.getY() + 9),
                    "Wall posts use the upper deck elevation");
        }
        helper.succeed();
    }
}
