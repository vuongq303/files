package dev.kingdomsofmc.fabric;

import dev.kingdomsofmc.fabric.management.net.BlueprintVisuals;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Action;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.BlueprintMaterials;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Choice;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Field;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Material;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Page;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Request;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Row;
import dev.kingdomsofmc.fabric.management.net.ManagementPayloads.Section;
import dev.kingdomsofmc.fabric.medieval.world.Blueprint;
import dev.kingdomsofmc.fabric.medieval.world.BlueprintCatalog;
import dev.kingdomsofmc.fabric.medieval.world.BlueprintPlan;
import dev.kingdomsofmc.fabric.territory.Permission;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import static dev.kingdomsofmc.fabric.management.net.ManagementPayloads.text;

/** The existing Buildings tab and Command Stick's authoritative placement mode. */
final class BlueprintMenu {
    private static final Component EMPTY = Component.empty();
    private static final Component CONFIRM = text("panel.confirm");
    private static final int PAGE_SIZE = 72;
    private static final Identifier EMPTY_ID = Identifier.fromNamespaceAndPath("kingdomsofmc", "none");
    private static final List<String> PROVINCES = List.of("plains", "desert", "savanna", "taiga", "snow", "swamp", "jungle");

    private BlueprintMenu() {}

    static final class Selection {
        Blueprint blueprint;
        BlueprintPlan.Plan plan;
        String province;
        BlockPos origin;
        BlockPos entrance;
        Rotation rotation = Rotation.NONE;
        BlueprintConstruction.Quote quote;
        BlueprintConstruction.Admission admission;
        boolean confirming;
        boolean projectsOpen;
        UUID project;
        int page;
        long surveyedAt = Long.MIN_VALUE / 2;
        long stockRevision = Long.MIN_VALUE;
        UUID stockOwner;
        BlueprintMaterials materials;
        ProjectsView displayedProjects;

        void reset() {
            blueprint = null;
            plan = null;
            province = null;
            origin = null;
            entrance = null;
            rotation = Rotation.NONE;
            quote = null;
            admission = null;
            confirming = false;
            projectsOpen = false;
            project = null;
            page = 0;
            surveyedAt = Long.MIN_VALUE / 2;
            stockRevision = Long.MIN_VALUE;
            stockOwner = null;
            materials = null;
            displayedProjects = null;
        }
    }

    record ProjectsView(Section section, UUID realm, List<UUID> ids,
                        List<BlueprintConstruction.ProjectProgress> progress, long stockRevision) {}

    record SurveyUpdate(Component feedback, boolean started) {}

    static Section section(Session session, ServerPlayer player, ManagementService.View view, UUID owner,
                           Row legacy, List<Action> legacyActions) {
        var selection = view.building;
        var rows = new ArrayList<Row>();
        var actions = new ArrayList<Action>();
        if (selection.projectsOpen) {
            var project = selection.project == null ? null : session.blueprints.project(owner, selection.project);
            if (project != null) {
                projectRows(session, owner, rows, actions, selection, project, projectRestriction(session, player, owner));
            } else {
                actions.add(action("blueprint_back", "library", "minecraft:bookshelf", EMPTY, EMPTY));
                actions.addAll(legacyActions);
                if (legacy != null) rows.add(legacy);
                var projects = owner == null ? List.<BlueprintConstruction.View>of() : session.blueprints.projectSummaries(owner);
                var entries = new ArrayList<Row>();
                for (var job : projects) {
                    var issue = projectReason(job);
                    entries.add(new Row(job.id().toString(), title(job.blueprint()),
                            issue.getString().isBlank() ? progress(job) : issue, state(job),
                            List.of(), List.of(action("blueprint_project", "manage", "minecraft:bricks", EMPTY, EMPTY))));
                }
                page(entries, rows, actions, selection.page);
            }
        } else if (selection.blueprint != null) {
            designRows(view, rows, actions, constructionRestriction(owner));
        } else {
            String province = selection.province == null ? localProvince(player) : selection.province;
            var selectedPalette = palette(province);
            for (var design : BlueprintCatalog.definitions()) {
                rows.add(row(design.id().toString(), title(design.id()), EMPTY, List.of(),
                        List.of(action("blueprint_inspect", "inspect", icon(design.category()), EMPTY, EMPTY, selectedPalette))));
            }
            if (owner != null) actions.add(action("blueprint_projects", "manage", "minecraft:bricks", EMPTY, EMPTY));
            String next = PROVINCES.get((PROVINCES.indexOf(province) + 1) % PROVINCES.size());
            actions.add(new Action("blueprint_palette", text("blueprint.palette").copy().append(" · ").append(provinceName(province)),
                    "minecraft:oak_planks", EMPTY, EMPTY, List.of(palette(next))));
        }
        return new Section(Page.BUILDINGS, EMPTY, rows, actions);
    }

    static void observeProjects(Session session, ServerPlayer player, Selection selection, Section section) {
        if (!selection.projectsOpen || section == null) {
            selection.displayedProjects = null;
            return;
        }
        UUID realm = constructionRealm(session, player);
        var ids = section.rows().stream()
                .filter(row -> row.actions().stream().anyMatch(action -> action.id().equals("blueprint_project"))
                        || selection.project != null && row.id().equals(selection.project.toString()))
                .map(row -> UUID.fromString(row.id())).toList();
        selection.displayedProjects = new ProjectsView(section, realm, ids, shownProgress(session, realm, ids),
                projectStockRevision(session, selection, realm));
    }

    static boolean projectsChanged(Session session, ServerPlayer player, Selection selection) {
        var displayed = selection.displayedProjects;
        if (displayed == null) return false;
        UUID realm = constructionRealm(session, player);
        return !Objects.equals(realm, displayed.realm())
                || projectStockRevision(session, selection, realm) != displayed.stockRevision()
                || !shownProgress(session, realm, displayed.ids()).equals(displayed.progress());
    }

    private static long projectStockRevision(Session session, Selection selection, UUID realm) {
        return realm == null || selection.project == null ? 0 : session.warehouse.stockRevision(realm);
    }

    private static List<BlueprintConstruction.ProjectProgress> shownProgress(Session session, UUID realm, List<UUID> ids) {
        return ids.stream().map(id -> session.blueprints.projectProgress(realm, id)).toList();
    }

    private static void designRows(ManagementService.View view, List<Row> rows, List<Action> actions, Component lock) {
        var selection = view.building;
        var design = selection.blueprint;
        var quote = selection.quote;
        boolean picked = selection.origin != null && quote != null;
        var bounds = picked ? quote.blueprint().bounds() : design.bounds();
        var details = new ArrayList<Component>();
        if (picked) {
            details.add(text("blueprint.position", selection.entrance.toShortString()));
            details.add(text("blueprint.direction", degrees(selection.rotation)));
            if (!quote.valid()) details.add(reason(quote.reasonKey()));
        }
        rows.add(row(design.id().toString(), title(design.id()),
                text("blueprint.size", bounds.getXSpan(), bounds.getZSpan(), bounds.getYSpan()),
                details, List.of()));
        actions.add(action("blueprint_back", "library", "minecraft:bookshelf", EMPTY, EMPTY));
        actions.add(action("blueprint_select", picked ? "reselect" : "select", "minecraft:compass", lock, EMPTY));
        if (picked && view.mode == ManagementService.Mode.BLUEPRINT_SITE) {
            actions.add(action("blueprint_show", "show", "minecraft:spyglass", lock, EMPTY));
            actions.add(action("blueprint_start", "review", "minecraft:bricks",
                    quote.valid() ? lock : reason(quote.reasonKey()), CONFIRM));
        }
    }

    static void refreshMaterials(Session session, ServerPlayer player, ManagementService.View view) {
        if (view == null || view.closedForWorld || !CommandStick.held(player)) return;
        var selection = view.building;
        if (selection.plan == null || selection.origin != null
                || !ServerPlayNetworking.canSend(player, BlueprintMaterials.TYPE)) return;
        UUID owner = constructionRealm(session, player);
        long stockRevision = owner == null ? 0 : session.warehouse.stockRevision(owner);
        var before = selection.materials;
        if (before != null && before.revision() == view.revision && selection.stockRevision == stockRevision
                && Objects.equals(selection.stockOwner, owner)) return;
        var current = materialSnapshot(session, view, owner);
        selection.stockOwner = owner;
        selection.stockRevision = stockRevision;
        selection.materials = current;
        if (!current.equals(before)) ServerPlayNetworking.send(player, current);
    }

    static BlueprintMaterials materialSnapshot(Session session, ManagementService.View view, UUID owner) {
        Map<Item, Integer> stock = owner == null ? Map.of() : session.warehouse.groupedBlueprintStock(owner);
        var materials = BuildMaterials.totals(view.building.plan.required()).entrySet().stream()
                .map(entry -> new Material(BuiltInRegistries.ITEM.getKey(entry.getKey()),
                        stock.getOrDefault(entry.getKey(), 0), entry.getValue()))
                .toList();
        return new BlueprintMaterials(view.token, view.revision, materials);
    }

    private static void projectRows(Session session, UUID owner, List<Row> rows, List<Action> actions,
                                    Selection selection, BlueprintConstruction.View project, Component lock) {
        var state = project.status();
        var details = new ArrayList<Component>();
        var blueprint = BlueprintCatalog.get(project.blueprint(), project.province());
        var entrance = blueprint == null ? project.origin() : project.origin()
                .offset(BlueprintCatalog.frontage(blueprint).entranceOffset().rotate(project.rotation()));
        details.add(text("blueprint.point", entrance.toShortString(), degrees(project.rotation())));
        details.add(text("blueprint.crew", project.builders().size(), project.builderLimit(), project.priority()));
        if (project.phase() != null) details.add(text("blueprint.phase." + project.phase().name().toLowerCase(Locale.ROOT)));
        var issue = projectReason(project);
        boolean paused = !issue.getString().isBlank();
        if (paused) details.add(progress(project));
        rows.add(new Row(project.id().toString(), title(project.blueprint()),
                paused ? issue : progress(project), state(project), details, List.of()));
        actions.add(action("blueprint_projects", "manage", "minecraft:bricks", EMPTY, EMPTY));
        String status = state.name();
        boolean cancelled = status.equals("CANCELLED");
        boolean complete = status.equals("COMPLETE") || status.equals("COMPLETED");
        if (!cancelled && !complete) {
            boolean pause = !status.equals("PAUSED") && !status.equals("BLOCKED");
            actions.add(action(pause ? "blueprint_pause" : "blueprint_resume",
                    pause ? "pause" : "resume", "minecraft:clock", lock, EMPTY));
            actions.add(action("blueprint_raise", "raise", "minecraft:arrow", lock, EMPTY));
            actions.add(action("blueprint_lower", "lower", "minecraft:arrow", lock, EMPTY));
            actions.add(action("blueprint_cancel", "cancel", "minecraft:barrier", lock, CONFIRM));
        }
        if (complete) actions.add(action("blueprint_repair", "repair", "minecraft:anvil", lock, CONFIRM));
        if ((cancelled || complete) && !project.stock().isEmpty()) actions.add(action("blueprint_refund", "refund", "minecraft:chest", lock, EMPTY));
        var escrow = BuildMaterials.totals(project.stock());
        var shared = session.warehouse.groupedBlueprintStock(owner);
        var items = new LinkedHashMap<Item, Integer>(project.missing());
        for (var item : escrow.keySet()) items.putIfAbsent(item, 0);
        var materials = new ArrayList<Row>();
        items.forEach((item, missing) -> {
            int commonStock = shared.getOrDefault(item, 0);
            materials.add(material(item, text("blueprint.project_material",
                    escrow.getOrDefault(item, 0) + commonStock, Math.max(0, missing - commonStock))));
        });
        page(materials, rows, actions, selection.page);
    }

    static Page apply(Session session, ServerPlayer player, ManagementService.View view, Request request) {
        var selection = view.building;
        switch (request.action()) {
            case "blueprint_inspect" -> {
                String province = request.arguments().getFirst();
                var design = BlueprintCatalog.get(Identifier.parse(request.subject()), province);
                if (design == null) throw denied("invalid_blueprint");
                var plan = BlueprintPlan.compute(design);
                clear(player, view);
                selection.reset();
                view.mode = ManagementService.Mode.NONE;
                selection.province = province;
                selection.blueprint = design;
                selection.plan = plan;
                show(player, view, BlueprintVisuals.Mode.THUMBNAIL, selection.blueprint, BlockPos.ZERO, true);
            }
            case "blueprint_back", "blueprint_projects" -> {
                clear(player, view);
                String province = selection.province;
                selection.reset();
                selection.province = province;
                selection.projectsOpen = request.action().equals("blueprint_projects");
                view.mode = ManagementService.Mode.NONE;
            }
            case "blueprint_palette" -> selection.province = request.arguments().getFirst();
            case "blueprint_previous" -> selection.page = Math.max(0, selection.page - 1);
            case "blueprint_next" -> selection.page++;
            case "blueprint_project" -> {
                clear(player, view);
                var realm = session.actions.realm(player);
                UUID id = UUID.fromString(request.subject());
                if (session.blueprints.project(realm.owner(), id) == null) {
                    throw denied("project_missing");
                }
                String province = selection.province;
                selection.reset();
                selection.province = province;
                selection.projectsOpen = true;
                selection.project = id;
                view.mode = ManagementService.Mode.NONE;
            }
            default -> work(session, player, view, request);
        }
        return Page.BUILDINGS;
    }

    private static void work(Session session, ServerPlayer player, ManagementService.View view, Request request) {
        if (!Settings.current().work()) throw new IllegalStateException("kingdomsofmc.panel.work_disabled");
        var selection = view.building;
        switch (request.action()) {
            case "blueprint_select" -> {
                requireConstructionRealm(session, player);
                requireDesign(selection);
                clear(player, view);
                selection.origin = null;
                selection.entrance = null;
                selection.rotation = Rotation.NONE;
                selection.quote = null;
                selection.admission = null;
                selection.confirming = false;
                view.mode = ManagementService.Mode.BLUEPRINT_SITE;
                view.closedForWorld = true;
            }
            case "blueprint_show" -> {
                UUID realm = requireConstructionRealm(session, player);
                requireSite(view);
                if (selection.admission == null) survey(session, player, realm, view, false);
                view.closedForWorld = true;
            }
            case "blueprint_start" -> {
                UUID realm = requireConstructionRealm(session, player);
                requireSite(view);
                if (!selection.quote.valid()) throw new IllegalStateException(selection.quote.reasonKey());
                var admission = survey(session, player, realm, view, true);
                if (!admission.pending()) finishStart(session, player, view, realm, admission);
            }
            default -> changeProject(session, player, session.actions.require(player, Permission.BUILD).owner(),
                    selection.project, request.action());
        }
    }

    private static void changeProject(Session session, ServerPlayer player, UUID realm, UUID project, String action) {
        if (project == null) throw denied("project_missing");
        boolean changed = switch (action) {
            case "blueprint_raise" -> session.blueprints.changePriority(session, player, realm, project, 1);
            case "blueprint_lower" -> session.blueprints.changePriority(session, player, realm, project, -1);
            default -> session.blueprints.action(session, player, realm, project, BlueprintConstruction.Action.valueOf(
                    action.substring("blueprint_".length()).toUpperCase(Locale.ROOT)));
        };
        if (!changed) throw denied("no_change");
    }

    static boolean pick(Session session, ServerPlayer player, ManagementService.View view, BlockPos entrance) {
        var selection = view.building;
        if (!view.closedForWorld || selection.origin != null || session.time() - selection.surveyedAt < 8) return false;
        try {
            UUID realm = requireConstructionRealm(session, player);
            requireDesign(selection);
            var frontage = BlueprintCatalog.frontage(selection.blueprint);
            selection.rotation = facing(frontage.facing(), player.position(), player.getDirection(), entrance);
            selection.entrance = entrance.immutable();
            selection.origin = entrance.subtract(frontage.entranceOffset().rotate(selection.rotation));
            survey(session, player, realm, view, false);
            view.expiry = session.time() + ManagementService.VIEW_TICKS;
            return true;
        } catch (IllegalArgumentException | IllegalStateException failure) {
            player.sendSystemMessage(reason(failure.getMessage()), true);
            return false;
        }
    }

    static Rotation facing(Direction frontage, Vec3 player, Direction look, BlockPos entrance) {
        double x = player.x - (entrance.getX() + 0.5);
        double z = player.z - (entrance.getZ() + 0.5);
        double eastWest = Math.abs(x);
        double northSouth = Math.abs(z);
        Direction towardsPlayer;
        if (eastWest <= 0.5 && northSouth <= 0.5) {
            towardsPlayer = look.getOpposite();
        } else if (eastWest > northSouth || eastWest == northSouth && look.getAxis() == Direction.Axis.X) {
            towardsPlayer = x > 0 ? Direction.EAST : Direction.WEST;
        } else {
            towardsPlayer = z > 0 ? Direction.SOUTH : Direction.NORTH;
        }
        if (towardsPlayer == frontage) return Rotation.NONE;
        if (towardsPlayer == frontage.getOpposite()) return Rotation.CLOCKWISE_180;
        return towardsPlayer == frontage.getClockWise() ? Rotation.CLOCKWISE_90 : Rotation.COUNTERCLOCKWISE_90;
    }

    private static BlueprintConstruction.Admission survey(Session session, ServerPlayer player, UUID realm,
                                                           ManagementService.View view, boolean confirming) {
        var selection = view.building;
        selection.surveyedAt = session.time();
        var admission = session.blueprints.review(session, player, realm, selection.blueprint.id().toString(),
                selection.province, selection.origin, selection.rotation);
        selection.quote = admission.quote();
        if (admission.pending()) {
            selection.admission = admission;
            selection.confirming = confirming;
            session.management.queueBlueprintSurvey(player.getUUID());
        } else if (!confirming || !selection.quote.valid()) showPlacement(player, view);
        return admission;
    }

    static SurveyUpdate advanceSurvey(Session session, ServerPlayer player, ManagementService.View view, int budget) {
        var selection = view.building;
        var admission = selection.admission;
        if (admission == null) return null;
        admission.advance(player.level(), budget);
        if (admission.pending()) return null;
        boolean confirming = selection.confirming;
        selection.admission = null;
        selection.confirming = false;
        selection.quote = admission.quote();
        if (!confirming) {
            showPlacement(player, view);
            return new SurveyUpdate(EMPTY, false);
        }
        try {
            finishStart(session, player, view, requireConstructionRealm(session, player), admission);
            return new SurveyUpdate(text("blueprint.stage.mobilizing"), true);
        } catch (IllegalArgumentException | IllegalStateException failure) {
            showPlacement(player, view);
            return new SurveyUpdate(reason(failure.getMessage()), false);
        }
    }

    private static void finishStart(Session session, ServerPlayer player, ManagementService.View view, UUID realm,
                                    BlueprintConstruction.Admission admission) {
        if (!CommandStick.held(player) || !player.isAlive() || player.isSpectator()) {
            throw new IllegalStateException("kingdomsofmc.panel.hold_stick");
        }
        var selection = view.building;
        UUID project = session.blueprints.startReviewed(session, player, realm, admission);
        String province = selection.province;
        clear(player, view);
        selection.reset();
        selection.province = province;
        selection.projectsOpen = true;
        selection.project = project;
        view.mode = ManagementService.Mode.NONE;
    }

    private static void showPlacement(ServerPlayer player, ManagementService.View view) {
        var selection = view.building;
        var quote = selection.quote;
        if (quote != null && quote.blueprint() != null && selection.admission == null) {
            show(player, view, BlueprintVisuals.Mode.PLACEMENT, quote.blueprint(), selection.origin, quote.valid());
        }
    }

    private static void show(ServerPlayer player, ManagementService.View view, BlueprintVisuals.Mode mode,
                             Blueprint blueprint, BlockPos origin, boolean valid) {
        if (!ServerPlayNetworking.canSend(player, BlueprintVisuals.TYPE)) return;
        var model = new LinkedHashMap<BlockPos, BlockState>();
        for (var block : blueprint.blocks()) model.put(block.position(), block.state());
        ServerPlayNetworking.send(player, new BlueprintVisuals(view.token, blueprint.id(), mode, origin, valid, model));
    }

    static void clear(ServerPlayer player, ManagementService.View view) {
        if (view.building.blueprint != null && ServerPlayNetworking.canSend(player, BlueprintVisuals.TYPE)) {
            ServerPlayNetworking.send(player, new BlueprintVisuals(view.token, EMPTY_ID, BlueprintVisuals.Mode.CLEAR,
                    BlockPos.ZERO, false, Map.of()));
        }
    }

    static boolean transientAction(String id) {
        return switch (id) {
            case "blueprint_inspect", "blueprint_project", "blueprint_projects", "blueprint_palette", "blueprint_select",
                 "blueprint_back", "blueprint_previous",
                 "blueprint_next", "blueprint_show" -> true;
            default -> false;
        };
    }

    private static void requireDesign(Selection selection) {
        if (selection.blueprint == null) throw denied("invalid_blueprint");
    }

    private static void requireSite(ManagementService.View view) {
        requireDesign(view.building);
        if (view.mode != ManagementService.Mode.BLUEPRINT_SITE || view.building.origin == null
                || view.building.quote == null) throw denied("select_first");
    }

    private static IllegalStateException denied(String key) {
        String group = key.equals("invalid_blueprint") ? "issue" : "reason";
        return new IllegalStateException("kingdomsofmc.blueprint." + group + "." + key);
    }

    private static Component reason(String key) {
        if (key == null || key.isBlank()) return EMPTY;
        if (key.startsWith("kingdomsofmc.")) return Component.translatable(key);
        if (key.contains(" ")) return Component.literal(key);
        return text("blueprint.reason." + key);
    }

    private static UUID constructionRealm(Session session, ServerPlayer player) {
        return session.territories.realmOf(player.getUUID()).filter(owner -> session.kingdoms.realm(owner).isPresent())
                .orElse(null);
    }

    private static UUID requireConstructionRealm(Session session, ServerPlayer player) {
        UUID owner = constructionRealm(session, player);
        if (owner == null) throw new IllegalStateException("kingdomsofmc.blueprint.issue.realm");
        return owner;
    }

    private static Component constructionRestriction(UUID owner) {
        if (!Settings.current().work()) return text("panel.work_disabled");
        return owner == null ? text("blueprint.issue.realm") : EMPTY;
    }

    private static Component projectRestriction(Session session, ServerPlayer player, UUID owner) {
        if (!Settings.current().work()) return text("panel.work_disabled");
        if (owner == null || !session.territories.mayRealm(player.getUUID(), owner, Permission.BUILD)) {
            return text("blueprint.no_access");
        }
        return EMPTY;
    }

    private static void page(List<Row> source, List<Row> target, List<Action> actions, int page) {
        int offset = Math.min(page, Math.max(0, (source.size() - 1) / PAGE_SIZE)) * PAGE_SIZE;
        target.addAll(source.subList(offset, Math.min(source.size(), offset + PAGE_SIZE)));
        if (offset > 0) actions.add(action("blueprint_previous", "previous", "minecraft:arrow", EMPTY, EMPTY));
        if (offset + PAGE_SIZE < source.size()) actions.add(action("blueprint_next", "next", "minecraft:arrow", EMPTY, EMPTY));
    }

    private static Row material(Item item, Component details) {
        String id = BuiltInRegistries.ITEM.getKey(item).toString();
        String group = BuildMaterials.translationKey(item);
        Component name = group == null ? new ItemStack(item).getHoverName() : Component.translatable(group);
        return row(id, name, details, List.of(), List.of());
    }

    private static Row row(String id, Component name, Component status, List<Component> details, List<Action> actions) {
        return new Row(id, name, EMPTY, status, details, actions);
    }

    private static Component title(Identifier id) {
        return Component.translatable("blueprint.kingdomsofmc." + id.getPath());
    }

    private static Component state(BlueprintConstruction.View project) {
        return switch (project.status()) {
            case ACTIVE -> switch (project.stage()) {
                case MOBILIZING -> text("blueprint.stage.mobilizing");
                case TRAVELLING -> text("blueprint.stage.travelling");
                case CLEARING -> text("blueprint.stage.clearing");
                case BUILDING -> text("blueprint.state.active");
            };
            case WAITING_BUILDERS -> projectReason(project).getString().isBlank()
                    ? text("blueprint.stage.mobilizing") : text("blueprint.state.paused");
            case BLOCKED, PAUSED, WAITING_MATERIALS -> text("blueprint.state.paused");
            default -> text("blueprint.state." + project.status().name().toLowerCase(Locale.ROOT));
        };
    }

    private static Component projectReason(BlueprintConstruction.View project) {
        if (project.status() == BlueprintConstruction.Status.PAUSED
                && (project.reasonKey() == null || project.reasonKey().isBlank())) {
            return text("blueprint.reason.manual_pause");
        }
        return reason(project.reasonKey());
    }

    private static Component progress(BlueprintConstruction.View view) {
        int percent = view.total() == 0 ? 0 : (int) Math.clamp(100L * view.completed() / view.total(), 0L, 100L);
        return text("blueprint.progress", percent, view.completed(), view.total());
    }

    private static Action action(String id, String label, String icon, Component lock, Component confirmation, Field... fields) {
        return new Action(id, text("blueprint.action." + label), icon, lock, confirmation, List.of(fields));
    }

    private static Field palette(String province) {
        return new Field(text("blueprint.palette"), EMPTY, province, 16,
                List.of(new Choice(province, provinceName(province), "", 0)));
    }

    private static Component provinceName(String province) {
        return text("blueprint.region." + province);
    }

    private static String localProvince(ServerPlayer player) {
        var biome = player.level().getBiome(player.blockPosition());
        for (String province : PROVINCES) {
            String tag = province.equals("snow") ? "snowy" : province;
            if (biome.is(TagKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("kingdomsofmc", "has_kingdom_" + tag)))) {
                return province;
            }
        }
        return "plains";
    }

    private static int degrees(Rotation rotation) {
        return switch (rotation) {
            case NONE -> 0;
            case CLOCKWISE_90 -> 90;
            case CLOCKWISE_180 -> 180;
            case COUNTERCLOCKWISE_90 -> 270;
        };
    }

    private static String icon(String category) {
        return "minecraft:" + switch (category) {
            case "houses" -> "oak_door";
            case "villas" -> "cut_copper";
            case "jobs" -> "crafting_table";
            case "barracks" -> "shield";
            case "castles" -> "golden_helmet";
            case "warehouses" -> "barrel";
            case "farms" -> "wheat";
            case "walls" -> "stone_bricks";
            case "gates" -> "iron_bars";
            default -> "lantern";
        };
    }
}
