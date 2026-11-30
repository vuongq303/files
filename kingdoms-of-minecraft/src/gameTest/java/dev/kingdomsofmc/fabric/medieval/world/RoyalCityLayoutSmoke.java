package dev.kingdomsofmc.fabric.medieval.world;

import dev.kingdomsofmc.fabric.medieval.KingdomOptions;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;

import java.util.HashSet;
import java.util.Set;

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

    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void housingVersionPreservesPostsAndSpreadsAllThreeDesigns(GameTestHelper helper) {
        var center = new BlockPos(496, 77, -752);
        assertHousingPlan(helper, center, 128);
        for (int width = 192; width <= KingdomOptions.MAX_CITY_WIDTH; width += CityLayout.PLOT_SIZE) {
            assertHousingPlan(helper, center, width);
        }
        helper.succeed();
    }

    @GameTest(structure = "kingdoms_game_test:castle_arena")
    public void compactHomeLotsVaryAndAllFrontDoorsJoinTheStreet(GameTestHelper helper) {
        var parcelChoices = new HashSet<BlockPos>();
        for (int index = 0; index < 16; index++) {
            var center = new BlockPos(496 + index * 480, 77, -752 + index * 224);
            var city = CityLayout.generated(center, 128, KingdomOptions.Scale.MEDIUM, true, CityLayout.HOUSE_VERSION);
            var reloaded = new CityLayout(center, 128, KingdomOptions.Scale.MEDIUM, true, CityLayout.HOUSE_VERSION);
            helper.assertTrue(city.houses().equals(reloaded.houses()), "Persisted geometry retains the same houses and variant order");
            helper.assertTrue(city.houses().size() == 3 && city.compactHousesFitHeight(-64, 319),
                    "Every city fits all three houses in the full build height");
            helper.assertTrue(!city.compactHousesFitHeight(70, 319) && !city.compactHousesFitHeight(-64, 99),
                    "A clipped basement or roof rejects the layout");
            var westHouse = city.houses().getFirst();
            parcelChoices.add(new BlockPos(westHouse.x() - center.getX(), westHouse.variant(), westHouse.z() - center.getZ()));
            int streetZ = center.getZ() + 45;
            for (var home : city.houses()) {
                var box = home.bounds(CityFortifications.floor(city));
                helper.assertTrue(city.contains(box.minX(), box.minZ(), -18)
                                && city.contains(box.maxX(), box.maxZ(), -18),
                        "Roofs, balconies, cellars and forecourts are entirely clear of the fortified perimeter");
                for (var job : city.professionSites()) {
                    helper.assertTrue(!box.intersects(job.x() - 4, job.z() - 5, job.x() + 4, job.z() + 5),
                            "House geometry cannot obstruct a trade lot or entrance");
                }
                for (int z = home.entrance(center.getY()).getZ(); z <= streetZ; z++) {
                    helper.assertTrue(city.compactHousingRoad(home.x(), z), "The front door joins a paved connector");
                }
                int minX = Math.min(home.x(), center.getX());
                int maxX = Math.max(home.x(), center.getX());
                for (int x = minX; x <= maxX; x++) {
                    helper.assertTrue(city.compactHousingRoad(x, streetZ), "Every connector reaches the main avenue");
                }
            }
            helper.assertTrue(new HashSet<>(city.innerPosts()).size() == 20, "All twenty inner guard posts remain distinct");
            var visited = new HashSet<BlockPos>();
            for (int guard = 0; guard < 20; guard++) {
                for (var waypoint : city.innerPatrol(guard)) {
                    visited.add(waypoint);
                    helper.assertTrue(city.houses().stream().noneMatch(home -> home.contains(waypoint.getX(), waypoint.getZ())),
                            "Patrol routes stay out of houses");
                }
            }
            helper.assertTrue(city.houses().stream().allMatch(home -> visited.contains(home.entrance(center.getY()))),
                    "The ground patrol network still covers the residential entrances");
        }
        helper.assertTrue(parcelChoices.size() > 1, "Different cities vary both the site and style of their residences");
        helper.succeed();
    }

    private static void assertHousingPlan(GameTestHelper helper, BlockPos center, int width) {
        var original = new CityLayout(center, width, KingdomOptions.Scale.MEDIUM, true);
        var revised = new CityLayout(center, width, KingdomOptions.Scale.MEDIUM, true, CityLayout.HOUSE_VERSION);
        helper.assertTrue(original.houses().isEmpty() && original.houseVersion() == 0, "Older layouts continue with their saved housing design");
        var before = new CityLayout(center, width, KingdomOptions.Scale.MEDIUM, true, 1);
        helper.assertTrue(original.professionSites().equals(before.professionSites()), "Version 1 keeps its established workplaces");
        var expectedSites = new HashSet<>(before.professionSites());
        if (revised.compact()) {
            helper.assertTrue(before.houses().contains(new CityLayout.House(center.getX() - 45, center.getZ() + 37, 0)),
                    "Partly generated version 1 cities retain their saved house locations");
            var weaponForge = expectedSites.stream().filter(plot -> plot.job() == CityLayout.Job.WEAPONSMITH)
                    .findFirst().orElseThrow();
            expectedSites.remove(weaponForge);
            expectedSites.add(new CityLayout.Plot(CityLayout.District.FORGE, center.getX() + 42, center.getZ() + 18,
                    CityLayout.Job.WEAPONSMITH, true));
        }
        helper.assertTrue(expectedSites.equals(new HashSet<>(revised.professionSites())) && original.gates().equals(revised.gates())
                        && original.quarterPosts().equals(revised.quarterPosts()) && original.golemPosts().equals(revised.golemPosts()),
                "Housing preserves every occupation, gate, quarter post and golem post");
        var homes = revised.houses();
        var variants = new HashSet<Integer>();
        for (int i = 0; i < homes.size(); i++) {
            var house = homes.get(i);
            variants.add(house.variant());
            helper.assertTrue(revised.contains(house.x() - 8, house.z() - 9, 0)
                            && revised.contains(house.x() + 8, house.z() + 9, 0),
                    "House and approach are inside the city");
            helper.assertTrue(revised.entrances(CityLayout.District.RESIDENTIAL).contains(house.entrance(center.getY())),
                    "Civilian shelters point to the south approach");
            for (int previous = 0; previous < i; previous++) {
                var other = homes.get(previous);
                helper.assertTrue(Math.abs(house.x() - other.x()) >= 17 || Math.abs(house.z() - other.z()) >= 19,
                        "House, cellar and approach do not overlap neighbouring residences");
            }
        }
        helper.assertTrue(variants.equals(Set.of(0, 1, 2)), "The " + width + "-block housing plan includes all three designs");
    }
}
