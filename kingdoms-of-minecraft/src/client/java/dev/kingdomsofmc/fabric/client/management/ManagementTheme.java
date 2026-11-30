package dev.kingdomsofmc.fabric.client.management;

import dev.kingdomsofmc.fabric.management.net.ManagementPayloads;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Page;
import java.util.Locale;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

final class ManagementTheme {
    static final int INK = 0xFF181B1D;
    static final int PANEL = 0xFF24282B;
    static final int LINE = 0xFF555750;
    static final int GOLD = 0xFFE5BE71;
    static final int TEXT = 0xFFF0E6D3;
    static final int MUTED = 0xFFB9B8AD;
    static final int ERROR = 0xFFFF9991;
    static final int GOOD = 0xFFABD996;

    private ManagementTheme() {}

    static Component pageName(Page page) {
        return ManagementPayloads.text("page." + page.name().toLowerCase(Locale.ROOT));
    }

    static String tr(String key, Object... values) {
        return ManagementPayloads.text("ui." + key, values).getString();
    }

    static String pageIcon(Page page) {
        return switch (page) {
            case OVERVIEW, QUICK -> "minecraft:golden_helmet";
            case FOUNDING -> "minecraft:grass_block";
            case TERRITORY -> "minecraft:oak_fence";
            case MAP -> "minecraft:filled_map";
            case POPULATION, CONTEXT -> "minecraft:name_tag";
            case WANDERERS, RECRUITMENT -> "minecraft:leather_boots";
            case PROFESSIONS -> "minecraft:smithing_table";
            case MILITARY, WAR -> "minecraft:iron_sword";
            case GUARDS, DIPLOMACY, DEFENSE -> "minecraft:shield";
            case RANKS -> "minecraft:diamond";
            case GATES, ACCESS -> "minecraft:iron_door";
            case BUILDINGS -> "minecraft:stone_bricks";
            case ECONOMY -> "minecraft:emerald";
            case RESOURCES -> "minecraft:chest";
            case GOLEMS -> "minecraft:iron_block";
            case JOURNAL -> "minecraft:writable_book";
            case SETTINGS -> "minecraft:comparator";
        };
    }

    static ItemStack icon(String id) {
        Identifier key = Identifier.tryParse(id);
        return key == null ? ItemStack.EMPTY : BuiltInRegistries.ITEM.get(key)
                .map(item -> new ItemStack(item.value())).orElse(ItemStack.EMPTY);
    }

    static String fit(Font font, String message, int width) {
        if (font.width(message) <= width) {
            return message;
        }
        return font.plainSubstrByWidth(message, Math.max(0, width - font.width("…"))) + "…";
    }

    static void icon(GuiGraphicsExtractor graphics, ItemStack item, int x, int y, float scale) {
        if (!item.isEmpty()) {
            graphics.pose().pushMatrix().translate(x, y).scale(scale);
            graphics.item(item, 0, 0);
            graphics.pose().popMatrix();
        }
    }

    static final class Control extends Button {
        private final Font font;
        private final ItemStack icon;
        private final String subtitle;
        private final boolean selected;
        private final boolean radial;
        private BlueprintPicture.Card blueprint;

        Control(Font font, int x, int y, int width, int height, String caption, String subtitle,
                String icon, boolean selected, boolean radial, String note, OnPress press) {
            super(x, y, width, height, Component.literal(caption), press, DEFAULT_NARRATION);
            this.font = font;
            this.icon = ManagementTheme.icon(icon);
            this.subtitle = subtitle;
            this.selected = selected;
            this.radial = radial;
            int textWidth = width - (radial ? 6 : this.icon.isEmpty() ? 11 : 27);
            String tooltip = !note.isBlank() && !note.equals(caption) ? note
                    : font.width(caption) > textWidth ? caption : "";
            if (!tooltip.isBlank()) {
                setTooltip(Tooltip.create(Component.literal(tooltip)));
            }
        }

        void preview(BlueprintPicture.Card card) {
            blueprint = card;
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float tickDelta) {
            int x = getX();
            int y = getY();
            boolean focused = isHoveredOrFocused() && active;
            int fill = selected ? 0xFF51402B : focused ? 0xFF44473F : 0xFF303637;
            int border = focused || selected ? GOLD : LINE;
            graphics.fill(x, y, x + getWidth(), y + getHeight(), active ? fill : INK);
            graphics.outline(x, y, getWidth(), getHeight(), border);
            String caption = getMessage().getString();
            int text = active ? TEXT : MUTED;
            if (radial) {
                icon(graphics, icon, x + (getWidth() - 16) / 2, y + 3, 1);
                graphics.centeredText(font, fit(font, caption, getWidth() - 6), x + getWidth() / 2,
                        y + getHeight() - 11, text);
                return;
            }
            int inset = 6;
            String detail = subtitle;
            if (blueprint != null) {
                int side = Math.min(36, getHeight() - 4);
                if (!blueprint.draw(graphics, x + 4, y + (getHeight() - side) / 2, side)) {
                    icon(graphics, icon, x + 4 + (side - 16) / 2, y + (getHeight() - 16) / 2, 1);
                }
                inset = side + 9;
                detail = blueprint.dimensions();
            } else if (!icon.isEmpty()) {
                icon(graphics, icon, x + 4, y + (getHeight() - 13) / 2, .8f);
                inset = 22;
            }
            int available = getWidth() - inset - 5;
            if (detail.isBlank()) {
                graphics.text(font, fit(font, caption, available), x + inset,
                        y + (getHeight() - 8) / 2, text, false);
            } else {
                int line = y + (getHeight() - 17) / 2;
                graphics.text(font, fit(font, caption, available), x + inset, line, text, false);
                graphics.text(font, fit(font, detail, available), x + inset, line + 11, MUTED, false);
            }
        }
    }
}
