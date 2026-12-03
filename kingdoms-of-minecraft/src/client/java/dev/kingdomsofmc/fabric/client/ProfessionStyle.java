package dev.kingdomsofmc.fabric.client;

import dev.kingdomsofmc.fabric.villager.ProfessionActions.Action;
import dev.kingdomsofmc.fabric.villager.ProfessionActions.WorkCue;
import dev.kingdomsofmc.fabric.villager.VillagerPresentation.ProfessionLook;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.Map;

/** Outfit and hand prop instances are cached locally and never placed in an entity inventory. */
record ProfessionStyle(Identifier texture, ItemStack tool) {
    private static final ItemStack DRAWING_BOW = modeled(Items.BOW, "villager_hunter_bow_drawing");
    private static final ItemStack DRAWN_BOW = modeled(Items.BOW, "villager_hunter_bow_drawn");
    private static final ItemStack CAST_ROD = modeled(Items.FISHING_ROD, "villager_fishing_rod_cast");
    private static final Map<Item, ItemStack> CONSTRUCTION_PROPS = new IdentityHashMap<>();
    private static final Map<ProfessionLook, ProfessionStyle> STYLES = createStyles();

    static ProfessionStyle forJob(ProfessionLook job) {
        return STYLES.get(job);
    }

    static ItemStack constructionProp(WorkCue cue) {
        return cue.prop() == Items.AIR ? ItemStack.EMPTY : CONSTRUCTION_PROPS.computeIfAbsent(cue.prop(), ItemStack::new);
    }

    ItemStack tool(Action action, float elapsed) {
        if (action == null) {
            return tool;
        }
        return switch (action) {
            case AIM_BOW -> elapsed < 7F ? DRAWING_BOW : DRAWN_BOW;
            case CAST_ROD -> elapsed < 8F ? tool : CAST_ROD;
            case REEL_ROD -> elapsed < 8F ? CAST_ROD : tool;
            default -> tool;
        };
    }

    private static Map<ProfessionLook, ProfessionStyle> createStyles() {
        var styles = new EnumMap<ProfessionLook, ProfessionStyle>(ProfessionLook.class);
        for (ProfessionLook job : ProfessionLook.values()) {
            Identifier texture = job == ProfessionLook.CIVILIAN || job.military() ? null
                    : id("textures/entity/villager/profession/" + job.getSerializedName() + ".png");
            ItemStack tool = switch (job) {
                case CIVILIAN, BUILDER -> ItemStack.EMPTY;
                case SMITH, ARMORER, TOOLSMITH, WEAPONSMITH -> modeled(Items.IRON_HOE, "forge_hammer");
                case MINER -> new ItemStack(Items.IRON_PICKAXE);
                case LUMBERJACK -> new ItemStack(Items.IRON_AXE);
                case FARMER -> new ItemStack(Items.IRON_HOE);
                case CARPENTER -> new ItemStack(Items.COPPER_AXE);
                case HUNTER -> new ItemStack(Items.BOW);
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
                case SOLDIER, INFANTRY, GUARD, ARCHER, CROSSBOWMAN, SHIELD_GUARD, CAVALRY, ELITE -> ItemStack.EMPTY;
            };
            styles.put(job, new ProfessionStyle(texture, tool));
        }
        return styles;
    }

    private static ItemStack modeled(Item item, String model) {
        var stack = new ItemStack(item);
        stack.set(DataComponents.ITEM_MODEL, id(model));
        return stack;
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("kingdomsofmc", path);
    }
}
