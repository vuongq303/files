package dev.kingdomsofmc.fabric.client.management;

import static dev.kingdomsofmc.fabric.client.management.ManagementTheme.*;

import dev.kingdomsofmc.fabric.BuildMaterials;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Action;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Feedback;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.MapPoint;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Material;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Page;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Row;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Section;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Snapshot;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

/** Non-pausing view of the current server-authorized management session. */
final class ManagementScreen extends Screen {
    private static final int ROW_HEIGHT = 29;
    private static final int BLUEPRINT_CARD_HEIGHT = 43;
    private static final int NAV_HEIGHT = 20;
    private static final long RESPONSE_TIMEOUT = 8_000_000_000L;

    private final List<AbstractWidget> listWidgets = new ArrayList<>();
    private final List<Label> labels = new ArrayList<>();
    private Snapshot view;
    private Page page;
    private Menu menu;
    private boolean choosingPage;
    private Row selected;
    private Form form;
    private String search = "";
    private Component feedback = Component.empty();
    private Language language = Language.getInstance();
    private boolean success;
    private boolean radial;
    private boolean singleContextAction;
    private boolean mapAsList;
    private boolean showSelectedTab = true;
    private Filter filter = Filter.ALL;
    private int navPage;
    private int listPage;
    private int listPages;
    private int pending;
    private long requestedAt;
    private int left;
    private int top;
    private int right;
    private int bottom;
    private int contentX;
    private int contentWidth;
    private int listTop;
    private int listBottom;
    private int pictureTop = -1;
    private int pictureLeft;
    private int pictureSize;
    private ManagementMap map;

    ManagementScreen(Snapshot view) {
        super(ManagementPayloads.text("ui.title"));
        this.view = view;
        this.page = initialPage(view);
        this.menu = Menu.forPage(page);
        radial = view.quick();
        map = new ManagementMap(view.map());
    }

    @Override
    public Component getNarrationMessage() {
        if (singleContextAction) return view.sections().getFirst().rows().getFirst().actions().getFirst().label();
        if (residentContextOnly()) return residentContextTitle();
        return choosingPage ? menu.nameComponent() : pageName(page);
    }

    @Override
    protected void init() {
        listWidgets.clear();
        labels.clear();
        pictureTop = -1;
        int margin = Math.max(8, (width - 648) / 2);
        left = margin;
        right = width - margin;
        top = Math.max(8, (height - 422) / 2);
        bottom = height - top;
        singleContextAction = false;
        if (confirmingBlueprint()) {
            buildBlueprintConfirmation();
            return;
        }
        Row singleActionRow = singleActionRow();
        singleContextAction = singleActionRow != null;
        if (singleContextAction) {
            int buttonWidth = Math.min(304, right - left);
            left = (width - buttonWidth) / 2;
            right = left + buttonWidth;
            int buttonTop = (height - 28) / 2;
            bottom = buttonTop + 49;
            listPages = 1;
            actionButton(singleActionRow.actions().getFirst(), singleActionRow.id(), left, buttonTop, buttonWidth, 28, false);
            return;
        }
        control(right - 28, top + 10, 19, 18, "×", "", "", false, false,
                view.cancelOnEscape() ? tr("cancel_close") : tr("close"),
                this::leave);
        if (foundingOnly()) {
            buildFounding();
            return;
        }
        if (residentContextOnly()) {
            contentX = left + 14;
            contentWidth = right - contentX - 14;
            if (form == null) buildResidentContext();
            else buildForm();
            return;
        }
        if (radial && form == null) {
            buildRadial();
            return;
        }
        buildNavigation();
        contentWidth = right - contentX - 10;
        if (choosingPage) {
            buildSubpages();
        } else if (form != null) {
            buildForm();
        } else if (selected != null) {
            buildDetail();
        } else if (page == Page.MAP && !mapAsList && !view.map().isEmpty()) {
            buildMap();
        } else {
            buildSection();
        }
    }

    private Row singleActionRow() {
        if (!residentContextOnly()) return null;
        Section section = view.sections().getFirst();
        if (!section.hint().getString().isEmpty() || !section.actions().isEmpty() || section.rows().size() != 1) return null;
        Row row = section.rows().getFirst();
        if (!row.title().getString().isEmpty() || !row.subtitle().getString().isEmpty()
                || !row.status().getString().isEmpty() || !row.details().isEmpty() || row.actions().size() != 1) return null;
        var action = row.actions().getFirst();
        return action.fields().isEmpty() && action.confirmation().getString().isEmpty() ? row : null;
    }

    private boolean residentContextOnly() {
        return page == Page.CONTEXT && view.sections().size() == 1 && view.sections().getFirst().page() == Page.CONTEXT;
    }

    private Component residentContextTitle() {
        var section = view.sections().getFirst();
        return section.hint().getString().isEmpty() ? section.rows().getFirst().title() : section.hint();
    }

    private void buildResidentContext() {
        var section = view.sections().getFirst();
        var resident = section.rows().getFirst();
        boolean selectingProfession = !section.actions().isEmpty();
        int firstY = top + 52;
        if (selectingProfession) {
            actionButton(section.actions().getFirst(), "", contentX, firstY, 104, 20, false);
            firstY += 27;
        } else {
            for (Component detail : resident.details()) {
                label(detail, contentX, firstY, contentWidth, MUTED, 1);
                firstY += 13;
            }
        }
        int columns = contentWidth >= 338 ? 2 : 1;
        int buttonWidth = (contentWidth - (columns - 1) * 5) / columns;
        int count = selectingProfession ? section.rows().size() : resident.actions().size();
        listTop = firstY;
        listBottom = bottom - 45;
        int perPage = columns * Math.max(1, (listBottom - listTop) / 25);
        listPages = pageCount(count, perPage);
        listPage = limitPage(listPage, count, perPage);
        int from = listPage * perPage;
        for (int index = from; index < Math.min(count, from + perPage); index++) {
            int x = contentX + (index - from) % columns * (buttonWidth + 5);
            int y = listTop + (index - from) / columns * 25;
            if (selectingProfession) {
                Row choice = section.rows().get(index);
                Action action = choice.actions().getFirst();
                String name = choice.title().getString();
                String reason = action.lockReason().getString();
                var button = control(x, y, buttonWidth, 22, name, "", action.icon(), false, false,
                        reason.isEmpty() ? name : reason, () -> openAction(action, choice.id()));
                button.active = reason.isEmpty();
            } else {
                actionButton(resident.actions().get(index), resident.id(), x, y, buttonWidth, 22, false);
            }
        }
        if (listPages > 1) {
            pager(contentX, bottom - 40, contentWidth, listPage, listPages, this::changeListPage);
        }
    }

    private boolean foundingOnly() {
        return view.initial() == Page.FOUNDING && view.sections().size() == 1;
    }

    private void buildFounding() {
        var section = view.sections().getFirst();
        contentX = left + 14;
        contentWidth = right - contentX - 14;
        listPages = 1;
        int y = top + 52;
        if (section.rows().isEmpty()) {
            label(section.hint(), contentX, y, contentWidth, MUTED, 3);
        } else {
            var area = section.rows().getFirst();
            label(area.title(), contentX, y, contentWidth, GOLD, 1);
            y += 17;
            for (Component detail : area.details()) {
                var lines = wrap(detail, contentWidth);
                for (var line : lines) {
                    labels.add(new Label(line, contentX, y, TEXT));
                    y += 12;
                }
            }
            label(area.status(), contentX, y + 4, contentWidth, ERROR, 2);
        }
        actionButton(section.actions().getFirst(), "", contentX, bottom - 48, contentWidth, 25, false);
    }

    private void buildNavigation() {
        int navX = left + 10;
        int navWidth = Math.clamp(width / 4, 99, 150);
        int count = Math.max(1, (bottom - top - 89) / 23);
        contentX = navX + navWidth + 10;
        int navTop = top + 48;
        Menu[] menus = Menu.values();
        if (showSelectedTab) {
            navPage = menu.ordinal() / count;
            showSelectedTab = false;
        }
        navPage = limitPage(navPage, menus.length, count);
        int from = navPage * count;
        int to = Math.min(menus.length, from + count);
        for (int i = from; i < to; i++) {
            Menu next = menus[i];
            String name = next.nameComponent().getString();
            var pages = pagesFor(next);
            String unavailable = pages.isEmpty() ? tr("unavailable") : "";
            var button = control(navX, navTop + (i - from) * 23, navWidth, NAV_HEIGHT, name, "",
                    pageIcon(next.icon), next == menu, false, unavailable, () -> visit(next));
            button.active = !pages.isEmpty();
        }
        if (menus.length > count) {
            pager(navX, bottom - 38, navWidth, navPage, pageCount(menus.length, count), this::changeNavPage);
        }
    }

    private void buildSubpages() {
        List<Section> pages = pagesFor(menu);
        int count = Math.max(1, (bottom - top - 100) / ROW_HEIGHT);
        listPage = limitPage(listPage, pages.size(), count);
        int from = listPage * count;
        for (int i = from; i < Math.min(pages.size(), from + count); i++) {
            Section section = pages.get(i);
            Page subpage = section.page();
            control(contentX, top + 49 + (i - from) * ROW_HEIGHT, contentWidth, 25,
                    pageName(subpage).getString(), "", pageIcon(subpage), false, false,
                    section.hint().getString(), () -> navigate(subpage));
        }
        if (pages.size() > count) {
            pager(contentX, bottom - 40, contentWidth, listPage, pageCount(pages.size(), count), this::changeListPage);
        }
    }

    private void backToMenu() {
        chooseMenu(menu);
    }

    private void visit(Menu target) {
        List<Section> pages = pagesFor(target);
        if (pages.size() == 1) {
            navigate(pages.getFirst().page());
        } else {
            chooseMenu(target);
        }
    }

    private void chooseMenu(Menu target) {
        menu = target;
        choosingPage = true;
        form = null;
        selected = null;
        listPage = 0;
        search = "";
        filter = Filter.ALL;
        rebuildWidgets();
    }

    private boolean hasSubpages() {
        return pagesFor(menu).size() > 1;
    }

    private void buildSection() {
        Section section = section();
        if (blueprintPlan(section)) {
            buildBlueprintPlan(section);
            return;
        }
        if (blueprintCatalog(section)) {
            buildBlueprintCatalog(section);
            return;
        }
        int subheaderY = top + 49;
        if (hasSubpages()) {
            control(contentX, subheaderY - 2, 92, 18, tr("back"), "", "", false, false, "", this::backToMenu);
            subheaderY += 21;
        }
        if (section != null && !section.hint().getString().isBlank()) {
            label(section.hint(), contentX, subheaderY, contentWidth, MUTED, 2);
            subheaderY += 25;
        }
        int refreshWidth = 24;
        int mapWidth = page == Page.MAP && !view.map().isEmpty() ? 55 : 0;
        int filterWidth = Math.clamp(contentWidth / 3, 34, 108);
        int inputWidth = contentWidth - refreshWidth - mapWidth - filterWidth - (mapWidth == 0 ? 10 : 15);
        var input = new EditBox(font, contentX, subheaderY, inputWidth, 20,
                Component.literal(tr("search")));
        input.setHint(Component.literal(tr("search_page")));
        input.setMaxLength(100);
        input.setValue(search);
        input.setResponder(value -> {
            search = value;
            listPage = 0;
            buildEntries();
        });
        addRenderableWidget(input);
        List<Filter> filters = filters(section);
        if (!filters.contains(filter)) {
            filter = Filter.ALL;
        }
        var filterButton = control(contentX + inputWidth + 5, subheaderY, filterWidth, 20,
                filter.caption().getString(), "", "minecraft:hopper", false, false, tr("filter"), () -> {
                    filter = filters.get((filters.indexOf(filter) + 1) % filters.size());
                    listPage = 0;
                    rebuildWidgets();
                });
        filterButton.active = filters.size() > 1;
        control(contentX + inputWidth + filterWidth + 10, subheaderY, refreshWidth, 20, "↻", "", "", false, false,
                tr("refresh"), () -> send("refresh", "", List.of(), false));
        if (mapWidth > 0) {
            control(right - 10 - mapWidth, subheaderY, mapWidth, 20, tr("map"), "", pageIcon(Page.MAP),
                    false, false, "", () -> {
                        mapAsList = false;
                        rebuildWidgets();
                    });
        }
        listTop = subheaderY + 26;
        listBottom = bottom - 57;
        buildEntries();
    }

    private void buildBlueprintCatalog(Section section) {
        filter = Filter.ALL;
        int searchY = top + 49;
        var input = new EditBox(font, contentX, searchY, contentWidth, 20, Component.literal(tr("search")));
        input.setHint(Component.literal(tr("search_page")));
        input.setMaxLength(100);
        input.setValue(search);
        input.setResponder(value -> {
            search = value;
            listPage = 0;
            buildEntries();
        });
        addRenderableWidget(input);
        int width = (contentWidth - 5) / section.actions().size();
        for (int index = 0; index < section.actions().size(); index++) {
            actionButton(section.actions().get(index), "", contentX + index * (width + 5), searchY + 24, width, 19, false);
        }
        listTop = searchY + 49;
        listBottom = bottom - 57;
        buildEntries();
    }

    private void buildBlueprintPlan(Section section) {
        Row design = section.rows().getFirst();
        pictureTop = top + 49;
        pictureLeft = contentX;
        pictureSize = Math.clamp((bottom - top) / 4, 44, 84);
        int labelX = pictureLeft + pictureSize + 8;
        int labelWidth = contentWidth - pictureSize - 8;
        label(design.title(), labelX, pictureTop + 2, labelWidth, GOLD, 1);
        label(design.status(), labelX, pictureTop + 16, labelWidth, TEXT, 2);
        int detailsY = pictureTop + 38;
        for (Component detail : design.details()) {
            int lines = Math.clamp(wrap(detail, labelWidth).size(), 1, 2);
            label(detail, labelX, detailsY, labelWidth, MUTED, lines);
            detailsY += 11 * lines;
        }
        int buttonsY = Math.max(pictureTop + pictureSize + 5, detailsY + 3);
        int columns = contentWidth >= 340 ? 3 : 2;
        int buttonWidth = (contentWidth - (columns - 1) * 4) / columns;
        for (int index = 0; index < section.actions().size(); index++) {
            actionButton(section.actions().get(index), "", contentX + index % columns * (buttonWidth + 4),
                    buttonsY + index / columns * 21, buttonWidth, 19, false);
        }
        int materialsY = buttonsY + ((section.actions().size() + columns - 1) / columns) * 21 + 4;
        if (section.actions().stream().anyMatch(action -> action.id().equals("blueprint_start"))) {
            listPages = 1;
            return;
        }
        label(ManagementPayloads.text("blueprint.required_materials"), contentX, materialsY, contentWidth, GOLD, 1);
        listTop = materialsY + 14;
        listBottom = bottom - 55;
        buildEntries();
    }

    private boolean blueprintCatalog(Section section) {
        return page == Page.BUILDINGS && section != null && section.actions().stream()
                .anyMatch(action -> action.id().equals("blueprint_palette"));
    }

    private boolean blueprintPlan(Section section) {
        return page == Page.BUILDINGS && section != null && section.actions().stream()
                .anyMatch(action -> action.id().equals("blueprint_select"));
    }

    private void buildBlueprintMaterials() {
        List<Material> materials = ManagementClient.blueprintMaterials(view);
        int rowHeight = 18;
        int count = Math.max(1, (listBottom - listTop) / rowHeight);
        listPages = pageCount(materials.size(), count);
        listPage = limitPage(listPage, materials.size(), count);
        int from = listPage * count;
        int to = Math.min(materials.size(), from + count);
        for (int index = from; index < to; index++) {
            int y = listTop + (index - from) * rowHeight;
            listWidgets.add(addRenderableWidget(new MaterialLine(contentX + 2, y, contentWidth - 4, materials.get(index))));
        }
        if (listPages > 1) listWidgets.addAll(pager(contentX, bottom - 40, contentWidth, listPage, listPages,
                next -> { listPage = next; buildEntries(); }));
    }

    private void buildEntries() {
        listWidgets.forEach(this::removeWidget);
        listWidgets.clear();
        Section section = section();
        if (blueprintPlan(section)) {
            buildBlueprintMaterials();
            return;
        }
        boolean catalog = blueprintCatalog(section);
        String query = fold(search);
        var entries = new ArrayList<Entry>();
        if (section != null) {
            if (!catalog) {
                for (Action action : section.actions()) {
                    if (filter.matches(action) && fold(action.label().getString() + " "
                            + action.lockReason().getString()).contains(query)) {
                        entries.add(new Entry(null, action));
                    }
                }
            }
            for (Row row : section.rows()) {
                String searchable = row.title().getString() + " " + row.subtitle().getString() + " " + row.status().getString() + " "
                        + row.details().stream().map(Component::getString).collect(java.util.stream.Collectors.joining(" "));
                if (filter.matches(row) && fold(searchable).contains(query)) {
                    entries.add(new Entry(row, null));
                }
            }
        }
        int rowHeight = catalog ? BLUEPRINT_CARD_HEIGHT : ROW_HEIGHT;
        int count = Math.max(1, (listBottom - listTop) / rowHeight);
        listPages = pageCount(entries.size(), count);
        listPage = limitPage(listPage, entries.size(), count);
        int rowWidth = listPages > 1 ? contentWidth - 14 : contentWidth;
        int from = count * listPage;
        int to = Math.min(entries.size(), from + count);
        for (int i = from; i < to; i++) {
            Entry entry = entries.get(i);
            int y = listTop + (i - from) * rowHeight;
            Row row = entry.row();
            AbstractWidget widget = row == null
                    ? actionButton(entry.action(), "", contentX, y, rowWidth, 25, false)
                    : catalog ? blueprintCard(row, y, rowWidth)
                    : control(contentX, y, rowWidth, 25, row.title().getString(), summary(row), rowIcon(row),
                            false, false, row.title().getString(), () -> showRow(row));
            listWidgets.add(widget);
        }
        if (entries.isEmpty()) {
            var blank = new PassiveLabel(contentX + 5, listTop + 8, contentWidth - 10,
                    section == null ? tr("unavailable")
                            : query.isEmpty() && filter == Filter.ALL ? tr("empty")
                                    : tr("no_matches"));
            listWidgets.add(addRenderableWidget(blank));
        }
        if (listPages > 1) {
            listWidgets.addAll(pager(contentX, bottom - 40, contentWidth, listPage, listPages,
                    next -> { listPage = next; buildEntries(); }));
            listWidgets.add(addRenderableWidget(new ScrollBar(right - 20, listTop, listBottom - listTop)));
        }
    }

    private Control blueprintCard(Row row, int y, int rowWidth) {
        Action inspect = row.actions().getFirst();
        var card = control(contentX, y, rowWidth, BLUEPRINT_CARD_HEIGHT - 3, row.title().getString(), "",
                inspect.icon(), false, false, row.title().getString(), () -> openAction(inspect, row.id()));
        var design = Identifier.tryParse(row.id());
        if (design != null && !inspect.fields().isEmpty()) {
            card.preview(BlueprintPicture.catalogCard(minecraft, design, inspect.fields().getFirst().initial()));
        }
        return card;
    }

    private String rowIcon(Row row) {
        if (page == Page.RECRUITMENT && !row.actions().isEmpty()) {
            return row.actions().getFirst().icon();
        }
        if (page == Page.BUILDINGS && row.actions().isEmpty()) {
            var material = Identifier.tryParse(row.id());
            if (material != null && BuiltInRegistries.ITEM.containsKey(material)) return row.id();
        }
        return pageIcon(page);
    }

    private static List<Filter> filters(Section section) {
        if (section == null) {
            return List.of(Filter.ALL);
        }
        var filters = new ArrayList<Filter>();
        filters.add(Filter.ALL);
        boolean hasActions = !section.actions().isEmpty() || section.rows().stream().anyMatch(row -> !row.actions().isEmpty());
        if (hasActions) {
            filters.add(Filter.AVAILABLE);
            filters.add(Filter.LOCKED);
        }
        section.rows().stream().map(Row::status).filter(status -> !status.getString().isBlank()).distinct()
                .limit(24).map(status -> new Filter(FilterKind.STATUS, status)).forEach(filters::add);
        return filters;
    }

    private void buildDetail() {
        control(contentX, top + 47, 69, 19, tr("back"), "", "", false, false, "",
                this::backToList);
        label(selected.title(), contentX + 78, top + 52, contentWidth - 78, GOLD, 1);
        var lines = new ArrayList<FormattedCharSequence>();
        if (!summary(selected).isBlank()) {
            lines.addAll(wrap(summary(selected), contentWidth - 12));
        }
        for (Component description : selected.details()) {
            lines.addAll(wrap(description, contentWidth - 12));
        }
        var actions = selected.actions();
        int available = Math.max(38, bottom - top - 125);
        int reservedActions = actions.isEmpty() ? 0 : 23;
        int detailsCount = Math.min(Math.max(1, (available - reservedActions) / 13), lines.size());
        int actionCount = Math.max(1, (available - detailsCount * 13) / 23);
        int detailPages = detailsCount == 0 ? 1 : pageCount(lines.size(), detailsCount);
        int actionPages = pageCount(actions.size(), actionCount);
        int pages = Math.max(detailPages, actionPages);
        listPage = Math.clamp(listPage, 0, pages - 1);
        int firstLine = Math.min(listPage, detailPages - 1) * detailsCount;
        for (int i = firstLine; i < Math.min(lines.size(), firstLine + detailsCount); i++) {
            labels.add(new Label(lines.get(i), contentX + 3, top + 76 + (i - firstLine) * 13, TEXT));
        }
        int rowY = top + 81 + detailsCount * 13;
        int firstAction = listPage * actionCount;
        for (int i = firstAction; i < Math.min(actions.size(), firstAction + actionCount); i++) {
            actionButton(actions.get(i), selected.id(), contentX, rowY + (i - firstAction) * 23, contentWidth, 20,
                    false);
        }
        if (pages > 1) {
            pager(contentX, bottom - 40, contentWidth, listPage, pages, this::changeListPage);
        }
    }

    private void buildMap() {
        map.ensureDimension();
        int mapTop = top + 48;
        if (hasSubpages()) {
            control(contentX, mapTop - 1, 92, 18, tr("back"), "", "", false, false, "", this::backToMenu);
            mapTop += 22;
        }
        String dimension = map.dimension();
        var dimensions = control(contentX, mapTop, contentWidth - 94, 20, dimension, "", "minecraft:compass",
                false, false, map.hasOtherDimensions() ? tr("dimension") : "", () -> {
                    map.nextDimension();
                    rebuildWidgets();
                });
        dimensions.active = map.hasOtherDimensions();
        control(right - 99, mapTop, 89, 20, tr("records"), "", "minecraft:writable_book", false,
                false, "", () -> { mapAsList = true; rebuildWidgets(); });
        addRenderableWidget(map.canvas(font, contentX, mapTop + 28, contentWidth, Math.max(20, bottom - mapTop - 74),
                this::showMapPoint));
        label(tr("map_controls"),
                contentX, bottom - 39, contentWidth, MUTED, 1);
    }

    private void buildRadial() {
        Section quick = view.sections().stream().filter(section -> section.page() == Page.QUICK)
                .findFirst().orElse(section());
        List<Action> actions = quick == null ? List.of() : quick.actions();
        int centerX = width / 2;
        int centerY = (top + bottom) / 2 + 7;
        int size = Math.min(67, (right - left - 30) / 4);
        int radiusX = Math.min(124, (right - left - size) / 2 - 14);
        int radiusY = Math.min(91, (bottom - top - 101) / 2);
        int perRing = bottom - top < 221 ? 6 : 8;
        listPage = limitPage(listPage, actions.size(), perRing);
        int start = listPage * perRing;
        int count = Math.min(perRing, actions.size() - start);
        for (int i = 0; i < count; i++) {
            double angle = i * (Math.PI * 2) / count - Math.PI / 2;
            int x = (int) Math.round(centerX + Math.cos(angle) * radiusX) - size / 2;
            int y = (int) Math.round(centerY + Math.sin(angle) * radiusY) - 16;
            actionButton(actions.get(start + i), "", x, y, size, 34, true);
        }
        control(centerX - 42, centerY - 17, 84, 34, tr("dashboard"), "",
                pageIcon(Page.OVERVIEW), true, true, "", () -> {
                    radial = false;
                    navigate(view.sections().stream().anyMatch(section -> section.page() == Page.OVERVIEW)
                            ? Page.OVERVIEW : initialPage(view));
                });
        if (actions.size() > perRing) {
            pager(centerX - 57, bottom - 40, 114, listPage, pageCount(actions.size(), perRing), this::changeListPage);
        }
    }

    private void buildForm() {
        Action action = form.action;
        control(contentX, top + 47, 69, 19, tr("back"), "", "", false, false, "", this::backForm);
        label(action.label(), contentX + 78, top + 53, contentWidth - 78, GOLD, 1);
        if (form.reviewing) {
            buildConfirmation();
            return;
        }
        int fieldsPerPage = Math.max(1, (bottom - top - 135) / 35);
        form.page = limitPage(form.page, action.fields().size(), fieldsPerPage);
        int from = form.page * fieldsPerPage;
        int to = Math.min(action.fields().size(), from + fieldsPerPage);
        for (int i = from; i < to; i++) {
            buildField(i, top + 76 + (i - from) * 35);
        }
        int footer = bottom - 47;
        int pages = pageCount(action.fields().size(), fieldsPerPage);
        if (pages > 1) {
            pager(contentX, footer, 86, form.page, pages, next -> { form.page = next; rebuildWidgets(); });
        }
        String next = action.confirmation().getString().isBlank() ? tr("apply") : tr("review");
        control(right - 86, footer, 76, 20, next, "", action.icon(), false, false, "", () -> {
            if (action.confirmation().getString().isBlank()) {
                submitForm(false);
            } else {
                form.reviewing = true;
                rebuildWidgets();
            }
        });
    }

    private void buildField(int index, int y) {
        var field = form.action.fields().get(index);
        label(field.label(), contentX + 1, y, contentWidth - 2, MUTED, 1);
        if (field.choices().isEmpty()) {
            var input = new EditBox(font, contentX, y + 12, contentWidth, 20, field.label());
            input.setMaxLength(field.maxLength());
            input.setHint(field.hint());
            input.setValue(form.values.get(index));
            input.setResponder(value -> form.values.set(index, value));
            addRenderableWidget(input);
            return;
        }
        var choices = field.choices();
        int current = 0;
        for (int i = 0; i < choices.size(); i++) {
            if (choices.get(i).id().equals(form.values.get(index))) {
                current = i;
                break;
            }
        }
        var choice = choices.get(current);
        form.values.set(index, choice.id());
        int next = (current + 1) % choices.size();
        control(contentX, y + 12, contentWidth, 20, choice.label().getString() + "  ›", "", choice.icon(), false, false,
                field.hint().getString(), () -> { form.values.set(index, choices.get(next).id()); rebuildWidgets(); });
        if (choice.color() != 0) {
            var swatch = new PassiveLabel(right - 27, y + 18, 12, "▪", 0xFF000000 | choice.color());
            addRenderableWidget(swatch);
        }
    }

    private void buildConfirmation() {
        var lines = new ArrayList<>(wrap(form.action.confirmation(), contentWidth));
        if (List.of("found", "claim", "resize", "gate_register").contains(form.action.id()) && section() != null) {
            section().rows().stream().filter(row -> row.id().equals("selection")).findFirst().ifPresent(selection -> {
                for (Component detail : selection.details()) {
                    lines.addAll(wrap(detail, contentWidth));
                }
            });
        }
        for (int i = 0; i < form.values.size(); i++) {
            var field = form.action.fields().get(i);
            String value = form.values.get(i);
            String display = field.choices().stream().filter(choice -> choice.id().equals(value))
                    .map(choice -> choice.label().getString()).findFirst().orElse(value);
            lines.addAll(wrap(field.label().getString() + "  ·  " + display, contentWidth));
        }
        int count = Math.max(1, (bottom - top - 132) / 13);
        int pages = pageCount(lines.size(), count);
        form.reviewPage = limitPage(form.reviewPage, lines.size(), count);
        int from = form.reviewPage * count;
        for (int i = from; i < Math.min(lines.size(), from + count); i++) {
            labels.add(new Label(lines.get(i), contentX, top + 77 + (i - from) * 13, TEXT));
        }
        if (pages > 1) {
            pager(contentX, bottom - 47, 86, form.reviewPage, pages,
                    next -> { form.reviewPage = next; rebuildWidgets(); });
        }
        control(right - 99, bottom - 47, 89, 20, tr("confirm"), "", form.action.icon(),
                true, false, "", () -> submitForm(true));
    }

    private boolean confirmingBlueprint() {
        return form != null && form.action.id().equals("blueprint_start");
    }

    private void buildBlueprintConfirmation() {
        int panelWidth = Math.min(width - 16, 320);
        left = (width - panelWidth) / 2;
        right = left + panelWidth;
        contentX = left + 15;
        contentWidth = panelWidth - 30;
        var design = section().rows().getFirst();
        var title = wrap(design.title(), contentWidth);
        var details = design.details().stream().limit(2).flatMap(detail -> wrap(detail, contentWidth).stream()).toList();
        int panelHeight = 77 + title.size() * 12 + details.size() * 12;
        top = Math.max(8, (height - panelHeight) / 2);
        bottom = top + panelHeight;
        int y = top + 13;
        for (var line : title) {
            labels.add(new Label(line, contentX, y, GOLD));
            y += 12;
        }
        y += 9;
        for (var line : details) {
            labels.add(new Label(line, contentX, y, TEXT));
            y += 12;
        }
        int buttonY = bottom - 47;
        int buttonWidth = (contentWidth - 8) / 2;
        control(contentX, buttonY, buttonWidth, 20, CommonComponents.GUI_CANCEL.getString(),
                "", "", false, false, "", this::backForm);
        control(right - 15 - buttonWidth, buttonY, buttonWidth, 20, tr("confirm"), "", form.action.icon(),
                true, false, "", () -> submitForm(true));
    }

    private Control actionButton(Action action, String subject, int x, int y, int width, int height,
                                 boolean radialButton) {
        String reason = action.lockReason().getString();
        String summary = !radialButton && height >= 25 && !reason.isBlank() ? reason : "";
        boolean confirmBuild = action.id().equals("blueprint_start");
        var button = control(x, y, width, height, action.label().getString(), summary, action.icon(), confirmBuild, radialButton,
                reason, () -> openAction(action, subject));
        button.active = reason.isBlank();
        return button;
    }

    private void openAction(Action action, String subject) {
        if (pending != 0) {
            return;
        }
        if (List.of("blueprint_inspect", "blueprint_back", "blueprint_projects", "blueprint_project",
                "blueprint_start").contains(action.id())) {
            listPage = 0;
            search = "";
            filter = Filter.ALL;
        }
        if (action.id().equals("blueprint_start")) feedback = Component.empty();
        if (action.confirmation().getString().isBlank() && action.fields().stream().allMatch(field -> field.choices().size() == 1)) {
            send(action.id(), subject, action.fields().stream().map(field -> field.choices().getFirst().id()).toList(),
                    false);
        } else {
            form = new Form(action, subject);
            rebuildWidgets();
        }
    }

    private void submitForm(boolean confirmed) {
        send(form.action.id(), form.subject, List.copyOf(form.values), confirmed);
    }

    private boolean send(String action, String subject, List<String> values, boolean confirmed) {
        if (pending != 0) {
            return false;
        }
        pending = ManagementClient.send(view, action, subject, values, confirmed);
        requestedAt = System.nanoTime();
        feedback = ManagementPayloads.text(pending == 0 ? "ui.channel_unavailable" : "ui.waiting");
        success = false;
        return pending != 0;
    }

    void showFeedback(Feedback response) {
        boolean completedForm = pending != 0 && response.sequence() == pending && form != null
                && (response.success() || confirmingBlueprint());
        if (response.sequence() == pending || response.sequence() == 0) {
            pending = 0;
        }
        feedback = response.message();
        success = response.success();
        if (completedForm) {
            form = null;
            rebuildWidgets();
        }
    }

    void update(Snapshot incoming) {
        Snapshot previous = view;
        view = incoming;
        map.replace(incoming.map());
        if (incoming.initial() != previous.initial() || incoming.quick() != previous.quick()) {
            radial = incoming.quick() && (incoming.initial() == Page.QUICK || !previous.quick());
            page = initialPage(incoming);
            menu = Menu.forPage(page);
            choosingPage = false;
            search = "";
            filter = Filter.ALL;
            selected = null;
            form = null;
            listPage = 0;
            showSelectedTab = true;
        } else if (form != null && previous.revision() != incoming.revision()) {
            form = null;
            feedback = ManagementPayloads.text("ui.data_changed");
            success = false;
        }
        if (section() == null) {
            page = initialPage(incoming);
            menu = Menu.forPage(page);
            selected = null;
        } else if (selected != null) {
            String id = selected.id();
            selected = section().rows().stream().filter(row -> row.id().equals(id)).findFirst().orElse(null);
        }
        rebuildWidgets();
    }

    void updateBlueprintMaterials() {
        if (!choosingPage && form == null && selected == null && blueprintPlan(section())) buildEntries();
    }

    void updateBlueprintProjects(Snapshot incoming) {
        if (page == Page.BUILDINGS && form == null && !choosingPage) update(incoming);
        else view = incoming;
    }

    @Override
    public void tick() {
        if (language != Language.getInstance()) {
            language = Language.getInstance();
            rebuildWidgets();
        }
        if (pending != 0 && System.nanoTime() - requestedAt > RESPONSE_TIMEOUT) {
            pending = 0;
            feedback = ManagementPayloads.text("ui.no_response");
            success = false;
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        if (singleContextAction) {
            extractFeedback(graphics, mouseX, mouseY);
            super.extractRenderState(graphics, mouseX, mouseY, delta);
            return;
        }
        graphics.fill(left, top, right, bottom, INK);
        graphics.outline(left, top, right - left, bottom - top, LINE);
        if (confirmingBlueprint()) {
            for (Label label : labels) graphics.text(font, label.text(), label.x(), label.y(), label.color(), false);
            extractFeedback(graphics, mouseX, mouseY);
            super.extractRenderState(graphics, mouseX, mouseY, delta);
            return;
        }
        graphics.fill(left + 1, top + 1, right - 1, top + 40, PANEL);
        graphics.horizontalLine(left + 1, right - 2, top + 40, GOLD);
        Page heading = radial && form == null ? Page.QUICK : page;
        boolean residentOnly = residentContextOnly();
        String category = (residentOnly ? residentContextTitle()
                : choosingPage ? menu.nameComponent() : pageName(heading)).getString();
        icon(graphics, icon(pageIcon(choosingPage ? menu.icon : heading)), left + 11, top + 11, 1);
        graphics.text(font, fit(font, category, right - left - 70), left + 35, top + 8, GOLD, false);
        String realm = view.realm().getString().isBlank() ? tr("no_kingdom") : view.realm().getString();
        String header = view.rank().getString().isBlank() ? realm : realm + "  ·  " + view.rank().getString();
        if (!foundingOnly() && !residentOnly) graphics.text(font, fit(font, header, right - left - 70), left + 35, top + 23, TEXT, false);
        if (!foundingOnly() && !residentOnly && (!radial || form != null)) {
            graphics.verticalLine(contentX - 6, top + 48, bottom - 34, LINE);
        }
        for (Label label : labels) {
            graphics.text(font, label.text(), label.x(), label.y(), label.color(), false);
        }
        if (pictureTop >= 0) {
            graphics.fill(pictureLeft, pictureTop, pictureLeft + pictureSize, pictureTop + pictureSize, PANEL);
            BlueprintPicture.draw(graphics, pictureLeft, pictureTop, pictureSize);
        }
        extractFeedback(graphics, mouseX, mouseY);
        super.extractRenderState(graphics, mouseX, mouseY, delta);
    }

    private void extractFeedback(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
        if (!feedback.getString().isBlank()) {
            int color = pending != 0 ? GOLD : success ? GOOD : ERROR;
            graphics.fill(left + 7, bottom - 18, right - 7, bottom - 4, PANEL);
            graphics.text(font, fit(font, feedback.getString(), right - left - 22), left + 11, bottom - 15, color, false);
            if (mouseY >= bottom - 19 && mouseY <= bottom - 4 && mouseX > left && mouseX < right) {
                graphics.setTooltipForNextFrame(feedback, mouseX, mouseY);
            }
        }
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(0, 0, width, height, 0xB0000000);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        boolean records = !choosingPage && !radial && form == null && selected == null
                && (page != Page.MAP || mapAsList || view.map().isEmpty());
        if (records && vertical != 0 && listPages > 1 && x >= contentX && x < right && y >= listTop && y < listBottom) {
            listPage = Math.clamp(listPage + (vertical < 0 ? 1 : -1), 0, listPages - 1);
            if (residentContextOnly()) rebuildWidgets();
            else buildEntries();
            return true;
        }
        return super.mouseScrolled(x, y, horizontal, vertical);
    }

    @Override
    public void onClose() {
        if (confirmingBlueprint()) {
            backForm();
        } else if (view.cancelOnEscape()) {
            leave();
        } else if (form != null) {
            backForm();
        } else if (selected != null) {
            backToList();
        } else if (!radial && !choosingPage && hasSubpages()) {
            backToMenu();
        } else {
            leave();
        }
    }

    private void leave() {
        ManagementClient.dismiss(view);
        minecraft.gui.setScreen(null);
    }

    private void backForm() {
        if (form.reviewing && !form.values.isEmpty()) {
            form.reviewing = false;
        } else {
            form = null;
        }
        rebuildWidgets();
    }

    private void backToList() {
        selected = null;
        listPage = 0;
        rebuildWidgets();
    }

    private void showRow(Row row) {
        selected = row;
        listPage = 0;
        rebuildWidgets();
    }

    private void showMapPoint(String id) {
        Section current = section();
        List<Row> rows = current == null ? List.of() : current.rows();
        rows.stream().filter(row -> row.id().equals(id)).findFirst()
                .or(() -> view.map().stream().filter(point -> point.id().equals(id)).findFirst()
                        .map(ManagementScreen::pointRow))
                .ifPresent(this::showRow);
    }

    private void navigate(Page next) {
        page = next;
        menu = Menu.forPage(next);
        choosingPage = false;
        showSelectedTab = true;
        form = null;
        selected = null;
        listPage = 0;
        search = "";
        filter = Filter.ALL;
        rebuildWidgets();
    }

    private void changeNavPage(int next) {
        navPage = next;
        rebuildWidgets();
    }

    private void changeListPage(int next) {
        listPage = next;
        rebuildWidgets();
    }

    private Control control(int x, int y, int width, int height, String caption, String subtitle, String icon,
                            boolean selected, boolean radial, String tooltip, Runnable click) {
        return addRenderableWidget(new Control(font, x, y, width, height, caption, subtitle, icon, selected, radial,
                tooltip, ignored -> click.run()));
    }

    private List<AbstractWidget> pager(int x, int y, int width, int pageIndex, int pages,
                                       IntConsumer click) {
        var prev = control(x, y, 24, 18, "‹", "", "", false, false, tr("previous"),
                () -> click.accept(pageIndex - 1));
        var next = control(x + width - 24, y, 24, 18, "›", "", "", false, false,
                tr("next"), () -> click.accept(pageIndex + 1));
        prev.active = pageIndex > 0;
        next.active = pageIndex + 1 < pages;
        var counter = new PassiveLabel(x + 29, y + 5, width - 58, (pageIndex + 1) + " / " + pages);
        return List.of(prev, next, addRenderableWidget(counter));
    }

    private void label(String value, int x, int y, int width, int color, int maxLines) {
        label(Component.literal(value), x, y, width, color, maxLines);
    }

    private void label(Component value, int x, int y, int width, int color, int maxLines) {
        List<FormattedCharSequence> lines = wrap(value, width);
        for (int i = 0; i < Math.min(lines.size(), maxLines); i++) {
            labels.add(new Label(lines.get(i), x, y + i * 11, color));
        }
    }

    private List<FormattedCharSequence> wrap(String value, int width) {
        return wrap(Component.literal(value), width);
    }

    private List<FormattedCharSequence> wrap(Component value, int width) {
        return font.split(value, Math.max(1, width));
    }

    private Section section() {
        Section section = view.sections().stream().filter(entry -> entry.page() == page).findFirst().orElse(null);
        if (page == Page.MAP && section != null && section.rows().isEmpty() && !view.map().isEmpty()) {
            return new Section(page, section.hint(), view.map().stream().map(ManagementScreen::pointRow).toList(),
                    section.actions());
        }
        return section;
    }

    private static Row pointRow(MapPoint point) {
        return new Row(point.id(), point.label(), Component.literal(point.dimension()),
                ManagementPayloads.text("map." + point.kind()), List.of(
                        Component.literal("X " + point.x() + "   Z " + point.z()),
                        Component.literal("X " + point.maxX() + "   Z " + point.maxZ())), List.of());
    }

    private List<Section> pagesFor(Menu target) {
        return target.pages.stream().flatMap(page -> view.sections().stream().filter(section -> section.page() == page))
                .filter(section -> section.page() != Page.CONTEXT || !section.rows().isEmpty()).toList();
    }

    private static Page initialPage(Snapshot view) {
        return view.sections().stream().filter(section -> section.page() == view.initial()).findFirst()
                .or(() -> view.sections().stream().filter(section -> section.page() != Page.QUICK).findFirst())
                .map(Section::page).orElse(Page.OVERVIEW);
    }

    private static String summary(Row row) {
        String status = row.status().getString();
        String description = row.subtitle().getString();
        if (status.isBlank()) {
            return description;
        }
        return description.isBlank() ? status : status + "  ·  " + description;
    }

    private static int pageCount(int size, int perPage) {
        return Math.max(1, (size + perPage - 1) / perPage);
    }

    private static int limitPage(int target, int size, int perPage) {
        return Math.clamp(target, 0, pageCount(size, perPage) - 1);
    }

    private static String fold(String value) {
        return Normalizer.normalize(value.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").replace('đ', 'd');
    }

    private record Entry(Row row, Action action) {}
    private record Label(FormattedCharSequence text, int x, int y, int color) {}

    private enum Menu {
        KINGDOM(Page.OVERVIEW, Page.OVERVIEW, Page.FOUNDING, Page.RANKS, Page.JOURNAL),
        TERRITORY(Page.TERRITORY, Page.TERRITORY, Page.MAP),
        PEOPLE(Page.POPULATION, Page.POPULATION, Page.RECRUITMENT, Page.WANDERERS, Page.PROFESSIONS, Page.CONTEXT),
        ARMY(Page.MILITARY, Page.MILITARY, Page.GUARDS, Page.GOLEMS),
        CONSTRUCTION(Page.BUILDINGS, Page.BUILDINGS),
        RESOURCES(Page.RESOURCES, Page.RESOURCES, Page.ECONOMY),
        DEFENSE(Page.DEFENSE, Page.DEFENSE, Page.ACCESS, Page.GATES),
        SETTINGS(Page.SETTINGS, Page.SETTINGS);

        private final Page icon;
        private final List<Page> pages;

        Menu(Page icon, Page... pages) {
            this.icon = icon;
            this.pages = List.of(pages);
        }

        private Component nameComponent() {
            return ManagementPayloads.text("menu." + name().toLowerCase(Locale.ROOT));
        }

        private static Menu forPage(Page page) {
            for (Menu menu : values()) {
                if (menu.pages.contains(page)) {
                    return menu;
                }
            }
            return KINGDOM;
        }
    }

    private enum FilterKind { ALL, AVAILABLE, LOCKED, STATUS }

    private record Filter(FilterKind kind, Component caption) {
        private static final Filter ALL = new Filter(FilterKind.ALL, ManagementPayloads.text("ui.filter_all"));
        private static final Filter AVAILABLE = new Filter(FilterKind.AVAILABLE, ManagementPayloads.text("ui.filter_available"));
        private static final Filter LOCKED = new Filter(FilterKind.LOCKED, ManagementPayloads.text("ui.filter_locked"));

        private boolean matches(Action action) {
            return switch (kind) {
                case ALL -> true;
                case AVAILABLE -> action.lockReason().getString().isBlank();
                case LOCKED -> !action.lockReason().getString().isBlank();
                case STATUS -> false;
            };
        }

        private boolean matches(Row row) {
            return kind == FilterKind.ALL || (kind == FilterKind.STATUS ? caption.equals(row.status())
                    : row.actions().stream().anyMatch(this::matches));
        }
    }

    private final class ScrollBar extends AbstractWidget {
        private ScrollBar(int x, int y, int height) {
            super(x, y, 9, Math.max(18, height), ManagementPayloads.text("ui.scroll_results"));
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            int thumb = Math.max(12, getHeight() / listPages);
            int offset = (getHeight() - thumb) * listPage / (listPages - 1);
            graphics.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), PANEL);
            graphics.fill(getX() + 1, getY() + offset, getX() + getWidth() - 1, getY() + offset + thumb,
                    isHoveredOrFocused() ? GOLD : LINE);
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean doubleClick) {
            double ratio = (event.y() - getY()) / getHeight();
            listPage = Math.clamp((int) (ratio * listPages), 0, listPages - 1);
            buildEntries();
        }

        @Override
        protected void updateWidgetNarration(net.minecraft.client.gui.narration.NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }

    private static final class Form {
        private final Action action;
        private final String subject;
        private final List<String> values;
        private boolean reviewing;
        private int page;
        private int reviewPage;

        private Form(Action action, String subject) {
            this.action = action;
            this.subject = subject;
            this.values = new ArrayList<>(action.fields().stream().map(field -> {
                var choices = field.choices();
                return choices.isEmpty() || choices.stream().anyMatch(choice -> choice.id().equals(field.initial()))
                        ? field.initial() : choices.getFirst().id();
            }).toList());
            reviewing = action.fields().isEmpty();
        }
    }

    private final class MaterialLine extends AbstractWidget {
        private final ItemStack item;
        private final String quantity;
        private final int color;

        private MaterialLine(int x, int y, int width, Material material) {
            super(x, y, width, 18, Component.empty());
            item = icon(material.item().toString());
            String group = BuildMaterials.translationKey(item.getItem());
            setMessage(group == null ? item.getHoverName() : Component.translatable(group));
            quantity = material.have() + "/" + material.need();
            color = material.have() >= material.need() ? GOOD : ERROR;
            setTooltip(Tooltip.create(getMessage()));
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            int textY = getY() + 5;
            int countX = getX() + getWidth() - font.width(quantity);
            icon(graphics, item, getX(), getY() + 1, 1);
            graphics.text(font, fit(font, getMessage().getString(), countX - getX() - 28), getX() + 20,
                    textY, color, false);
            graphics.text(font, quantity, countX, textY, color, false);
        }

        @Override
        protected void updateWidgetNarration(net.minecraft.client.gui.narration.NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }

    private final class PassiveLabel extends AbstractWidget {
        private final int color;

        private PassiveLabel(int x, int y, int width, String text) {
            this(x, y, width, text, MUTED);
        }

        private PassiveLabel(int x, int y, int width, String text, int color) {
            super(x, y, width, 11, Component.literal(text));
            this.color = color;
            active = false;
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            graphics.text(font, fit(font, getMessage().getString(), getWidth()), getX(), getY(), color, false);
        }

        @Override
        protected void updateWidgetNarration(net.minecraft.client.gui.narration.NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }
}
