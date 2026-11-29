package dev.kingdomsofmc.fabric.client.management;

import static dev.kingdomsofmc.fabric.client.management.ManagementTheme.*;

import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Action;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Feedback;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.MapPoint;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Page;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Row;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Section;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Snapshot;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** Non-pausing view of the current server-authorized management session. */
final class ManagementScreen extends Screen {
    private static final int ROW_HEIGHT = 29;
    private static final int NAV_HEIGHT = 20;
    private static final long RESPONSE_TIMEOUT = 8_000_000_000L;

    private final List<AbstractWidget> listWidgets = new ArrayList<>();
    private final List<Label> labels = new ArrayList<>();
    private Snapshot view;
    private Page page;
    private Row selected;
    private Form form;
    private String search = "";
    private String feedback = "";
    private boolean success;
    private boolean radial;
    private boolean mapAsList;
    private boolean showSelectedTab = true;
    private int navPage;
    private int listPage;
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
    private ManagementMap map;

    ManagementScreen(Snapshot view) {
        super(Component.literal("Kingdoms of Minecraft"));
        this.view = view;
        this.page = initialPage(view);
        radial = view.quick();
        map = new ManagementMap(view.map());
    }

    @Override
    public Component getNarrationMessage() {
        return Component.literal(pageName(page, vietnamese()));
    }

    @Override
    protected void init() {
        listWidgets.clear();
        labels.clear();
        int margin = Math.max(8, (width - 648) / 2);
        left = margin;
        right = width - margin;
        top = Math.max(8, (height - 422) / 2);
        bottom = height - top;
        control(right - 28, top + 10, 19, 18, "×", "", "", false, false,
                view.cancelOnEscape() ? tr("Cancel selection and close", "Hủy vùng chọn và đóng") : tr("Close", "Đóng"),
                this::leave);
        if (radial && form == null) {
            buildRadial();
            return;
        }
        buildNavigation();
        contentWidth = right - contentX - 10;
        if (form != null) {
            buildForm();
        } else if (selected != null) {
            buildDetail();
        } else if (page == Page.MAP && !mapAsList && !view.map().isEmpty()) {
            buildMap();
        } else {
            buildSection();
        }
    }

    private void buildNavigation() {
        int navX = left + 10;
        int navWidth = Math.clamp(width / 4, 99, 150);
        int count = Math.max(1, (bottom - top - 89) / 23);
        contentX = navX + navWidth + 10;
        int navTop = top + 48;
        List<Section> sections = navigation();
        if (showSelectedTab) {
            for (int i = 0; i < sections.size(); i++) {
                if (sections.get(i).page() == page) {
                    navPage = i / count;
                    break;
                }
            }
            showSelectedTab = false;
        }
        navPage = limitPage(navPage, sections.size(), count);
        int from = navPage * count;
        int to = Math.min(sections.size(), from + count);
        for (int i = from; i < to; i++) {
            Page next = sections.get(i).page();
            String name = pageName(next, vietnamese());
            control(navX, navTop + (i - from) * 23, navWidth, NAV_HEIGHT, name, "", pageIcon(next),
                    next == page, false, name, () -> navigate(next));
        }
        if (sections.size() > count) {
            pager(navX, bottom - 38, navWidth, navPage, pageCount(sections.size(), count), this::changeNavPage);
        }
    }

    private void buildSection() {
        Section section = section();
        int subheaderY = top + 49;
        if (section != null && !section.hint().isBlank()) {
            label(section.hint(), contentX, subheaderY, contentWidth, MUTED, 2);
            subheaderY += 25;
        }
        int refreshWidth = 24;
        int mapWidth = page == Page.MAP && !view.map().isEmpty() ? 55 : 0;
        int inputWidth = contentWidth - refreshWidth - mapWidth - (mapWidth == 0 ? 5 : 10);
        var input = new EditBox(font, contentX, subheaderY, inputWidth, 20,
                Component.literal(tr("Search", "Tìm kiếm")));
        input.setHint(Component.literal(tr("Search this page", "Tìm trên trang này")));
        input.setMaxLength(100);
        input.setValue(search);
        input.setResponder(value -> {
            search = value;
            listPage = 0;
            buildEntries();
        });
        addRenderableWidget(input);
        control(contentX + inputWidth + 5, subheaderY, refreshWidth, 20, "↻", "", "", false, false,
                tr("Refresh from server", "Tải lại từ máy chủ"), () -> send("refresh", "", List.of(), false));
        if (mapWidth > 0) {
            control(right - 10 - mapWidth, subheaderY, mapWidth, 20, tr("Map", "Bản đồ"), "", pageIcon(Page.MAP),
                    false, false, "", () -> {
                        mapAsList = false;
                        rebuildWidgets();
                    });
        }
        listTop = subheaderY + 26;
        listBottom = bottom - 57;
        buildEntries();
    }

    private void buildEntries() {
        listWidgets.forEach(this::removeWidget);
        listWidgets.clear();
        Section section = section();
        String filter = fold(search);
        var entries = new ArrayList<Entry>();
        if (section != null) {
            for (Action action : section.actions()) {
                if (fold(action.label() + " " + action.lockReason()).contains(filter)) {
                    entries.add(new Entry(null, action));
                }
            }
            for (Row row : section.rows()) {
                String searchable = row.title() + " " + row.subtitle() + " " + row.status() + " "
                        + String.join(" ", row.details());
                if (fold(searchable).contains(filter)) {
                    entries.add(new Entry(row, null));
                }
            }
        }
        int count = Math.max(1, (listBottom - listTop) / ROW_HEIGHT);
        listPage = limitPage(listPage, entries.size(), count);
        int from = count * listPage;
        int to = Math.min(entries.size(), from + count);
        for (int i = from; i < to; i++) {
            Entry entry = entries.get(i);
            int y = listTop + (i - from) * ROW_HEIGHT;
            Row row = entry.row();
            AbstractWidget widget = row == null
                    ? actionButton(entry.action(), "", contentX, y, contentWidth, 25, false)
                    : control(contentX, y, contentWidth, 25, row.title(), summary(row), pageIcon(page),
                            false, false, row.title(), () -> showRow(row));
            listWidgets.add(widget);
        }
        if (entries.isEmpty()) {
            var blank = new PassiveLabel(contentX + 5, listTop + 8, contentWidth - 10,
                    section == null ? tr("This page is unavailable.", "Trang này không khả dụng.")
                            : filter.isEmpty() ? tr("No entries yet.", "Chưa có dữ liệu.")
                                    : tr("No matching entries.", "Không có kết quả phù hợp."));
            listWidgets.add(addRenderableWidget(blank));
        }
        if (entries.size() > count) {
            listWidgets.addAll(pager(contentX, bottom - 40, contentWidth, listPage, pageCount(entries.size(), count),
                    next -> { listPage = next; buildEntries(); }));
        }
    }

    private void buildDetail() {
        control(contentX, top + 47, 69, 19, tr("‹ Back", "‹ Quay lại"), "", "", false, false, "",
                this::backToList);
        label(selected.title(), contentX + 78, top + 52, contentWidth - 78, GOLD, 1);
        var lines = new ArrayList<FormattedCharSequence>();
        if (!summary(selected).isBlank()) {
            lines.addAll(wrap(summary(selected), contentWidth - 12));
        }
        for (String description : selected.details()) {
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
        String dimension = map.dimension();
        var dimensions = control(contentX, top + 48, contentWidth - 94, 20, dimension, "", "minecraft:compass",
                false, false, map.hasOtherDimensions() ? tr("Switch dimension", "Đổi chiều không gian") : "", () -> {
                    map.nextDimension();
                    rebuildWidgets();
                });
        dimensions.active = map.hasOtherDimensions();
        control(right - 99, top + 48, 89, 20, tr("Records", "Danh sách"), "", "minecraft:writable_book", false,
                false, "", () -> { mapAsList = true; rebuildWidgets(); });
        addRenderableWidget(map.canvas(font, contentX, top + 76, contentWidth, bottom - top - 122,
                vietnamese(), this::showMapPoint));
        label(tr("Scroll to zoom · Drag to move · Click a marker", "Cuộn để thu phóng · Kéo để di chuyển · Bấm điểm"),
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
        control(centerX - 42, centerY - 17, 84, 34, tr("Dashboard", "Bảng điều khiển"), "",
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
        control(contentX, top + 47, 69, 19, tr("‹ Back", "‹ Quay lại"), "", "", false, false, "", this::backForm);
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
        String next = action.confirmation().isBlank() ? tr("Apply", "Áp dụng") : tr("Review", "Xem lại");
        control(right - 86, footer, 76, 20, next, "", action.icon(), false, false, "", () -> {
            if (action.confirmation().isBlank()) {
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
            var input = new EditBox(font, contentX, y + 12, contentWidth, 20, Component.literal(field.label()));
            input.setMaxLength(field.maxLength());
            input.setHint(Component.literal(field.hint()));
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
        control(contentX, y + 12, contentWidth, 20, choice.label() + "  ›", "", choice.icon(), false, false,
                field.hint(), () -> { form.values.set(index, choices.get(next).id()); rebuildWidgets(); });
        if (choice.color() != 0) {
            var swatch = new PassiveLabel(right - 27, y + 18, 12, "▪", 0xFF000000 | choice.color());
            addRenderableWidget(swatch);
        }
    }

    private void buildConfirmation() {
        var lines = new ArrayList<>(wrap(form.action.confirmation(), contentWidth));
        if (List.of("found", "claim", "resize", "gate_register").contains(form.action.id()) && section() != null) {
            section().rows().stream().filter(row -> row.id().equals("selection")).findFirst().ifPresent(selection -> {
                for (String detail : selection.details()) {
                    lines.addAll(wrap(detail, contentWidth));
                }
            });
        }
        for (int i = 0; i < form.values.size(); i++) {
            var field = form.action.fields().get(i);
            String value = form.values.get(i);
            String display = field.choices().stream().filter(choice -> choice.id().equals(value))
                    .map(choice -> choice.label()).findFirst().orElse(value);
            lines.addAll(wrap(field.label() + "  ·  " + display, contentWidth));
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
        control(right - 99, bottom - 47, 89, 20, tr("Confirm", "Xác nhận"), "", form.action.icon(),
                true, false, "", () -> submitForm(true));
    }

    private Control actionButton(Action action, String subject, int x, int y, int width, int height,
                                 boolean radialButton) {
        String reason = action.lockReason();
        String summary = !radialButton && height >= 25 && !reason.isBlank() ? reason : "";
        var button = control(x, y, width, height, action.label(), summary, action.icon(), false, radialButton,
                reason, () -> openAction(action, subject));
        button.active = reason.isBlank();
        return button;
    }

    private void openAction(Action action, String subject) {
        if (pending != 0) {
            return;
        }
        if (action.confirmation().isBlank() && action.fields().stream().allMatch(field -> field.choices().size() == 1)) {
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
        feedback = pending == 0 ? tr("The management channel is unavailable.", "Kênh quản lý không khả dụng.")
                : tr("Waiting for the server…", "Đang chờ máy chủ…");
        success = false;
        return pending != 0;
    }

    void showFeedback(Feedback response) {
        boolean completedForm = pending != 0 && response.sequence() == pending && response.success() && form != null;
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
            search = "";
            selected = null;
            form = null;
            listPage = 0;
            showSelectedTab = true;
        } else if (form != null && previous.revision() != incoming.revision()) {
            form = null;
            feedback = tr("Data changed. Review the latest information.", "Dữ liệu đã đổi. Kiểm tra lại thông tin.");
            success = false;
        }
        if (section() == null) {
            page = initialPage(incoming);
            selected = null;
        } else if (selected != null) {
            String id = selected.id();
            selected = section().rows().stream().filter(row -> row.id().equals(id)).findFirst().orElse(null);
        }
        rebuildWidgets();
    }

    @Override
    public void tick() {
        if (pending != 0 && System.nanoTime() - requestedAt > RESPONSE_TIMEOUT) {
            pending = 0;
            feedback = tr("No response. Refresh before trying again.", "Chưa có phản hồi. Tải lại trước khi thử.");
            success = false;
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(left, top, right, bottom, INK);
        graphics.outline(left, top, right - left, bottom - top, LINE);
        graphics.fill(left + 1, top + 1, right - 1, top + 40, PANEL);
        graphics.horizontalLine(left + 1, right - 2, top + 40, GOLD);
        String category = pageName(radial && form == null ? Page.QUICK : page, vietnamese());
        icon(graphics, icon(pageIcon(page)), left + 11, top + 11, 1);
        graphics.text(font, fit(font, category, right - left - 70), left + 35, top + 8, GOLD, false);
        String realm = view.realm().isBlank() ? tr("No kingdom", "Chưa có vương quốc") : view.realm();
        String header = view.rank().isBlank() ? realm : realm + "  ·  " + view.rank();
        graphics.text(font, fit(font, header, right - left - 70), left + 35, top + 23, TEXT, false);
        if (!radial || form != null) {
            graphics.verticalLine(contentX - 6, top + 48, bottom - 34, LINE);
        }
        for (Label label : labels) {
            graphics.text(font, label.text(), label.x(), label.y(), label.color(), false);
        }
        if (!feedback.isBlank()) {
            int color = pending != 0 ? GOLD : success ? GOOD : ERROR;
            graphics.fill(left + 7, bottom - 18, right - 7, bottom - 4, PANEL);
            graphics.text(font, fit(font, feedback, right - left - 22), left + 11, bottom - 15, color, false);
            if (mouseY >= bottom - 19 && mouseY <= bottom - 4 && mouseX > left && mouseX < right) {
                graphics.setTooltipForNextFrame(Component.literal(feedback), mouseX, mouseY);
            }
        }
        super.extractRenderState(graphics, mouseX, mouseY, delta);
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
    public void onClose() {
        if (view.cancelOnEscape()) {
            leave();
        } else if (form != null) {
            backForm();
        } else if (selected != null) {
            backToList();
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
        showSelectedTab = true;
        form = null;
        selected = null;
        listPage = 0;
        search = "";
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
                                       java.util.function.IntConsumer click) {
        var prev = control(x, y, 24, 18, "‹", "", "", false, false, tr("Previous page", "Trang trước"),
                () -> click.accept(pageIndex - 1));
        var next = control(x + width - 24, y, 24, 18, "›", "", "", false, false,
                tr("Next page", "Trang sau"), () -> click.accept(pageIndex + 1));
        prev.active = pageIndex > 0;
        next.active = pageIndex + 1 < pages;
        var counter = new PassiveLabel(x + 29, y + 5, width - 58, (pageIndex + 1) + " / " + pages);
        return List.of(prev, next, addRenderableWidget(counter));
    }

    private void label(String value, int x, int y, int width, int color, int maxLines) {
        List<FormattedCharSequence> lines = wrap(value, width);
        for (int i = 0; i < Math.min(lines.size(), maxLines); i++) {
            labels.add(new Label(lines.get(i), x, y + i * 11, color));
        }
    }

    private List<FormattedCharSequence> wrap(String value, int width) {
        return font.split(Component.literal(value), Math.max(1, width));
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
        return new Row(point.id(), point.label(), point.dimension(), point.kind(),
                List.of("X " + point.x() + "   Z " + point.z(), "X " + point.maxX() + "   Z " + point.maxZ()), List.of());
    }

    private List<Section> navigation() {
        return view.sections().stream().filter(section -> section.page() != Page.QUICK).toList();
    }

    private static Page initialPage(Snapshot view) {
        return view.sections().stream().filter(section -> section.page() == view.initial()).findFirst()
                .or(() -> view.sections().stream().filter(section -> section.page() != Page.QUICK).findFirst())
                .map(Section::page).orElse(Page.OVERVIEW);
    }

    private static String summary(Row row) {
        if (row.status().isBlank()) {
            return row.subtitle();
        }
        return row.subtitle().isBlank() ? row.status() : row.status() + "  ·  " + row.subtitle();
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

    private String tr(String english, String vietnamese) {
        return language(vietnamese(), english, vietnamese);
    }

    private boolean vietnamese() {
        return view.locale().toLowerCase(Locale.ROOT).startsWith("vi");
    }

    private record Entry(Row row, Action action) {}
    private record Label(FormattedCharSequence text, int x, int y, int color) {}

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
