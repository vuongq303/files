package dev.kingdomsofmc.fabric.wanderer;

import dev.kingdomsofmc.fabric.BlueprintConstruction;
import dev.kingdomsofmc.fabric.BlueprintConstruction.Worksite;
import dev.kingdomsofmc.fabric.KingdomsMod;
import dev.kingdomsofmc.fabric.medieval.world.KingdomMine;
import dev.kingdomsofmc.fabric.wanderer.Wanderers.Career;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Blueprint definitions supply the workstation, including its rotated position. */
final class CareerWorkplaces {
    private record Requirement(Set<String> blueprints, Set<Block> blocks) {}

    private static final Requirement BARRACKS = new Requirement(Set.of("barracks", "barracks_wide"), Set.of());
    private static final Requirement WAREHOUSE = new Requirement(Set.of("warehouse"), Set.of());
    private static final Map<Career, Requirement> WORKPLACES = Map.ofEntries(
            Map.entry(Career.FARMER, site("farmer", Blocks.COMPOSTER)),
            Map.entry(Career.SMITH, site("smith", Blocks.SMITHING_TABLE)),
            Map.entry(Career.MINER, new Requirement(Set.of(KingdomMine.ID), Set.of())),
            Map.entry(Career.LUMBERJACK, site("carpenter", Blocks.FLETCHING_TABLE)),
            Map.entry(Career.CARPENTER, site("carpenter", Blocks.FLETCHING_TABLE)),
            Map.entry(Career.HUNTER, site("hunter", Blocks.FLETCHING_TABLE)),
            Map.entry(Career.RANCHER, site("rancher", Blocks.LOOM)),
            Map.entry(Career.TRADER, new Requirement(Set.of("market", "merchant"), Set.of())),
            Map.entry(Career.COOK, site("cook", Blocks.SMOKER)),
            Map.entry(Career.PORTER, site("porter", Blocks.BARREL)),
            Map.entry(Career.STOREKEEPER, site("storekeeper", Blocks.BARREL)),
            Map.entry(Career.HEALER, site("healer", Blocks.BREWING_STAND)),
            Map.entry(Career.FISHERMAN, site("fisherman", Blocks.BARREL)),
            Map.entry(Career.SHEPHERD, site("shepherd", Blocks.LOOM)),
            Map.entry(Career.BUTCHER, site("butcher", Blocks.SMOKER)),
            Map.entry(Career.LEATHERWORKER, site("leatherworker", Blocks.CAULDRON)),
            Map.entry(Career.ARMORER, site("armorer", Blocks.BLAST_FURNACE)),
            Map.entry(Career.TOOLSMITH, site("toolsmith", Blocks.SMITHING_TABLE)),
            Map.entry(Career.WEAPONSMITH, site("weaponsmith", Blocks.GRINDSTONE)),
            Map.entry(Career.MASON, site("mason", Blocks.STONECUTTER)),
            Map.entry(Career.CARTOGRAPHER, site("cartographer", Blocks.CARTOGRAPHY_TABLE)),
            Map.entry(Career.CLERIC, site("cleric", Blocks.BREWING_STAND)),
            Map.entry(Career.LIBRARIAN, site("librarian", Blocks.LECTERN)),
            Map.entry(Career.FLETCHER, site("fletcher", Blocks.FLETCHING_TABLE)));

    private CareerWorkplaces() {}

    static Worksite find(ServerLevel level, UUID owner, Villager villager, Career career) {
        Requirement needed = career.role().military() ? BARRACKS : WORKPLACES.get(career);
        return locate(level, owner, villager, needed);
    }

    static Worksite warehouse(ServerLevel level, UUID owner, Villager villager) {
        return locate(level, owner, villager, WAREHOUSE);
    }

    private static Worksite locate(ServerLevel level, UUID owner, Villager villager, Requirement requirement) {
        BlueprintConstruction projects = KingdomsMod.blueprints(level.getServer());
        if (projects == null || requirement == null) return null;
        var site = projects.worksite(level, owner, villager, requirement.blueprints(), requirement.blocks());
        return site != null && projects.worksiteActive(level, site) ? site : null;
    }

    private static Requirement site(String blueprint, Block station) {
        return new Requirement(Set.of(blueprint), Set.of(station));
    }
}
