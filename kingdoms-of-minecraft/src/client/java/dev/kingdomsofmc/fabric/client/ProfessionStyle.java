package dev.kingdomsofmc.fabric.client;

import dev.kingdomsofmc.fabric.villager.VillagerPresentation.ProfessionLook;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.EnumMap;
import java.util.Map;

/** Outfit and hand prop instances are cached locally and never placed in an entity inventory. */
record ProfessionStyle(Identifier texture, ItemStack tool) {
    private static final Map<ProfessionLook, ProfessionStyle> STYLES = createStyles();

    static ProfessionStyle forJob(ProfessionLook job) {
        return STYLES.get(job);
    }

    private static Map<ProfessionLook, ProfessionStyle> createStyles() {
        var styles = new EnumMap<ProfessionLook, ProfessionStyle>(ProfessionLook.class);
        for (ProfessionLook job : ProfessionLook.values()) {
            Identifier texture = job == ProfessionLook.CIVILIAN || job.military() ? null
                    : id("textures/entity/villager/profession/" + job.getSerializedName() + ".png");
            ItemStack tool = switch (job) {
                case CIVILIAN -> ItemStack.EMPTY;
                case BUILDER -> hammer("builder_hammer");
                case SMITH, ARMORER, TOOLSMITH, WEAPONSMITH -> hammer("forge_hammer");
                case MINER -> new ItemStack(Items.IRON_PICKAXE);
                case LUMBERJACK -> new ItemStack(Items.IRON_AXE);
                case FARMER -> new ItemStack(Items.IRON_HOE);
                case CARPENTER -> new ItemStack(Items.COPPER_AXE);
                case HUNTER -> new ItemStack(Items.WOODEN_SPEAR);
                case RANCHER -> new ItemStack(Items.WHEAT);
                case TRADER -> new ItemStack(Items.EMERALD);
                case COOK -> new ItemStack(Items.BOWL);
                case PORTER -> new ItemStack(Items.BUNDLE);
                case STOREKEEPER -> new ItemStack(Items.BARREL);
                case HEALER -> new ItemStack(Items.GLASS_BOTTLE);
                case FISHERMAN -> new ItemStack(Items.FISHING_ROD);
                case SHEPHERD -> new ItemStack(Items.SHEARS);
                case BUTCHER -> new ItemStack(Items.FLINT);
                case LEATHERWORKER -> new ItemStack(Items.LEATHER);
                case MASON -> new ItemStack(Items.BRICK);
                case CARTOGRAPHER -> new ItemStack(Items.MAP);
                case CLERIC -> new ItemStack(Items.BREWING_STAND);
                case LIBRARIAN -> new ItemStack(Items.BOOK);
                case FLETCHER -> new ItemStack(Items.ARROW);
                case ARCHER -> new ItemStack(Items.BOW);
                case CROSSBOWMAN -> new ItemStack(Items.CROSSBOW);
                case CAVALRY -> new ItemStack(Items.IRON_SPEAR);
                case ELITE -> new ItemStack(Items.IRON_AXE);
                case SOLDIER, INFANTRY, GUARD, SHIELD_GUARD -> new ItemStack(Items.IRON_SWORD);
            };
            styles.put(job, new ProfessionStyle(texture, tool));
        }
        return styles;
    }

    private static ItemStack hammer(String model) {
        var stack = new ItemStack(Items.IRON_HOE);
        stack.set(DataComponents.ITEM_MODEL, id(model));
        return stack;
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("kingdomsofmc", path);
    }
}
